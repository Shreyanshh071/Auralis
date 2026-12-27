// Adapted for Auralis from ReChord 5c30c556 (BitChord/Mornye). See assets/usb-notices.txt.
/*
 * Copyright (C) 2026 BitChord Project
 *
 * Adapted from Mornye (https://github.com/mornyeapp/Mornye),
 * rust_backend/crates/mobile/src/usb_audio/transport.rs,
 * Copyright 2026 zarzet.
 *
 * SPDX-License-Identifier: LGPL-3.0-only
 */

// A mixer-free USB Audio Class output: Android grants permission and opens
// the device; one worker thread here owns libusb, the claimed interfaces,
// six isochronous OUT transfers and the explicit feedback transfer. No
// resampling or gain happens anywhere below the queue.
//
// Every raw libusb pointer belongs to the worker. Transfer buffers keep
// stable addresses until libusb acknowledges completion or cancellation,
// including on detach and error paths, before any memory is freed. Class
// control requests (the DAC's volume) are queued to the same worker rather
// than issued from another thread.
//
// Descriptor parsing and the choice of alternate setting happen in Kotlin
// (UsbDescriptors.kt); this side is handed the candidates in preference order
// and opens the first one the device accepts.

#include <android/log.h>
#include <time.h>
#include <jni.h>
#include <libusb.h>
#include <sys/resource.h>
#include <poll.h>
#include <pthread.h>
#include <sys/eventfd.h>
#include <unistd.h>
#include <cerrno>
#include <sys/time.h>

#include <algorithm>
#include <atomic>
#include <chrono>
#include <condition_variable>
#include <cstring>
#include <deque>
#include <functional>
#include <future>
#include <memory>
#include <mutex>
#include <stdexcept>
#include <string>
#include <thread>
#include <unordered_map>
#include <vector>

#include "usb_stream.h"

using namespace usbaudio;

namespace {
void require(bool condition, const char *message) {
    if (!condition) throw std::runtime_error(message);
}

/** The DAC is gone: nothing is retried. */
struct DeviceGone : std::runtime_error {
    DeviceGone() : std::runtime_error("USB device disconnected") {}
};

/** The DAC answered that its clock does not offer the rate. */
struct RateNotOffered : std::runtime_error {
    RateNotOffered() : std::runtime_error("USB rate not offered") {}
    explicit RateNotOffered(const std::string &message) : std::runtime_error(message) {}
};

void check(int code) {
    if (code == LIBUSB_ERROR_NO_DEVICE) throw DeviceGone();
    if (code < 0) throw std::runtime_error(std::string("USB error ") + libusb_error_name(code));
}

using Cancelled = std::function<bool()>;

// Class requests polled while a DAC settles use a short timeout, so a slow
// answer costs one poll rather than the whole wait.
constexpr unsigned int kPollTimeoutMs = 100;
constexpr auto kPoll = std::chrono::milliseconds(20);
// How long the DAC may take to report the rate it was given.
constexpr auto kRateReadback = std::chrono::milliseconds(200);
// How long the clock may take to report itself ready; past this, the stream starts anyway.
constexpr auto kClockLock = std::chrono::milliseconds(500);
// Startup/retune budget across control transfers and clock-family switches (e.g. XMOS 44.1 <-> 48k),
// matching the 2.5 s silence cap while fitting a SET_CUR retry now that 1-pin selectors are skipped.
constexpr auto kConfigDeadline = std::chrono::milliseconds(2500);
constexpr unsigned int kSetRateTimeoutMs = 1000;
// One recovery during playback, all attempts together.
constexpr auto kRecoveryLimit = std::chrono::milliseconds(800);

struct Endpoint {
    uint8_t address = 0;
    uint8_t attributes = 0;
    size_t maxPacket = 0;
    int interval = 0;
    bool rateControl = false;
};

/** A UAC2 clock selector on the way to the candidate's clock, and the 1-based pin that leads there. */
struct SelectorPin {
    int id = 0;
    uint8_t pin = 0;
    bool singlePin = false;
};

struct Candidate {
    int control = 0;
    int interface = 0;
    int alternate = 0;
    bool uac2 = false;
    int clock = 0;
    Endpoint data;
    bool hasFeedback = false;
    Endpoint feedback;
    Format format;
    // Outermost first, as seen from the terminal.
    std::array<SelectorPin, 2> selectors{};
    // A clock multiplier sits between terminal and clock: the clock's own rates say nothing.
    bool multiplied = false;
};

constexpr int kCandidateInts = 22;

struct ControlRequest {
    bool input;
    bool endpoint = false;
    uint8_t request;
    uint16_t value;
    uint16_t index;
    std::vector<uint8_t> data;
    std::chrono::steady_clock::time_point deadline;
    std::promise<std::vector<uint8_t>> reply;
};

/** A request to move an open session to another format without giving the DAC up. */
struct RetuneRequest {
    std::vector<Candidate> candidates;
    std::promise<std::pair<int, Format>> reply;
};

struct State {
    const int wakeFd = eventfd(0, EFD_NONBLOCK | EFD_CLOEXEC);
    State() { require(wakeFd >= 0, "USB wake descriptor failed"); }
    ~State() { ::close(wakeFd); }
    void wake() const {
        const uint64_t signal = 1;
        while (::write(wakeFd, &signal, sizeof(signal)) < 0 && errno == EINTR) {}
    }

    std::mutex mutex;
    std::condition_variable changed;
    RingBuffer bytes;
    bool playing = false;
    bool closed = false;
    uint64_t frames = 0;
    std::atomic<uint64_t> confirmed{0};
    std::atomic<bool> draining{false};
    std::atomic<bool> faulted{false};
    std::atomic<bool> stopRequested{false};
    /** Realtime software gain [0.0, 1.0] applied at USB packet packing time; 1.0f = bit-exact bypass. */
    std::atomic<float> softwareGain{1.0f};
    bool fenced = true;
    uint64_t flush = 0;
    uint64_t flushed = 0;
    std::string error;
    // Self-heal and quality counters for diagnostics. Plain atomics, written only when something
    // happens, read without the lock. Order matches UsbHealth: recoveries, last reason (1 transfer
    // error, 2 submit failed, 3 queue empty, 4 feedback transfer failed, 5 clock looked off, 6 clock
    // rate changed), recovery ms, clock reported ready, rate check (0 none, 1 matched, 2 unreadable,
    // 3 wrong), layout shift, clock reprogrammed, underruns, ring caps, feedback reads far from the
    // rate set (count), last such read as a thousandths ratio of nominal frames per packet, and
    // transfers held silent while the clock looked suspect.
    static constexpr int kStats = 12;
    std::atomic<int> stats[kStats] = {};
    /** Peak active worker pump duration (ns) since the last JNI read, for ADPF hints. */
    std::atomic<int64_t> workPeakNs{0};
    std::deque<std::unique_ptr<ControlRequest>> controls;
    std::unique_ptr<RetuneRequest> retune;
};

struct Slot {
    libusb_transfer *transfer = nullptr;
    std::vector<uint8_t> bytes;
    bool pending = false;
    bool submitted = false;
    std::array<MusicPacket, 32> music{};

    Slot(int packets, size_t maxBytes) : bytes(static_cast<size_t>(packets) * maxBytes) {
        transfer = libusb_alloc_transfer(packets);
        require(transfer != nullptr, "USB transfer allocation failed");
    }
    ~Slot() {
        // Freed only if no longer pending in the kernel; if drain() timed out
        // on a wedged transfer, keep the struct alive rather than use-after-free.
        if (transfer && !pending) libusb_free_transfer(transfer);
    }

    static void LIBUSB_CALL completed(libusb_transfer *transfer) {
        static_cast<Slot *>(transfer->user_data)->pending = false;
    }

    // libusb's result; the slot counts as in flight only on success.
    int submit(libusb_device_handle *handle, uint8_t address, const size_t *lengths, int count) {
        size_t total = 0;
        for (int i = 0; i < count; ++i) total += lengths[i];
        libusb_fill_iso_transfer(transfer, handle, address, bytes.data(), static_cast<int>(total), count,
                                 completed, this, 2000);
        for (int i = 0; i < count; ++i) {
            auto &packet = transfer->iso_packet_desc[i];
            packet.length = static_cast<unsigned>(lengths[i]);
            packet.actual_length = 0;
        }
        const int result = libusb_submit_transfer(transfer);
        if (result == 0) {
            pending = true;
            submitted = true;
        }
        return result;
    }

    bool success() const {
        if (transfer->status != LIBUSB_TRANSFER_COMPLETED) return false;
        for (int i = 0; i < transfer->num_iso_packets; ++i) {
            const auto &packet = transfer->iso_packet_desc[i];
            if (packet.status != LIBUSB_TRANSFER_COMPLETED) return false;
            if ((transfer->endpoint & 0x80) == 0 && packet.actual_length != packet.length) return false;
        }
        return true;
    }

    size_t actual() const { return transfer->iso_packet_desc[0].actual_length; }
};

class Session {
    using Clock = std::chrono::steady_clock;
    Clock::time_point configurationDeadline = Clock::now() + kConfigDeadline;

    void checkConfigurationDeadline() const {
        require(Clock::now() < configurationDeadline, "USB startup timed out");
    }

    void waitForConfiguration(std::chrono::milliseconds delay) const {
        std::this_thread::sleep_until(std::min(configurationDeadline, Clock::now() + delay));
        checkConfigurationDeadline();
    }

    // Where configuration or streaming is, for the failure text. Fixed strings only.
public:
    const char *stage = "claim";
private:
    std::string attempts;

    static std::string sanitized(const std::string &text, size_t limit) {
        std::string out;
        for (const char ch : text) {
            const bool ok = (ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z') || (ch >= '0' && ch <= '9') ||
                            std::strchr("_@:;/=. -", ch) != nullptr;
            if (ok && ch != '\0') out.push_back(ch);
            if (out.size() >= limit) break;
        }
        return out;
    }

    // "<reason> | <attempts>": the reason first, so the app can still match it exactly.
    std::string withAttempts(const std::string &reason) const {
        if (attempts.empty() || reason.find(" | ") != std::string::npos) return reason;
        return reason + " | " + attempts;
    }

public:
    libusb_context *context = nullptr;
    libusb_device_handle *handle = nullptr;
    std::vector<int> claimed;
    Candidate chosen;
    int chosenIndex = -1;
    int deviceSpeed = LIBUSB_SPEED_UNKNOWN;
    bool highSpeed = false;
    uint32_t interval = 0;
    std::vector<std::unique_ptr<Slot>> slots;
    std::unique_ptr<Slot> feedbackSlot;

    Session(int fd, const std::vector<Candidate> &candidates) {
        try {
            // NO_DEVICE_DISCOVERY is required on Android: the USB permission grant
            // is the file descriptor, not a scan of /dev.
            libusb_init_option option{};
            option.option = LIBUSB_OPTION_NO_DEVICE_DISCOVERY;
            check(libusb_init_context(&context, &option, 1));
            check(libusb_wrap_sys_device(context, static_cast<intptr_t>(fd), &handle));
            deviceSpeed = libusb_get_device_speed(libusb_get_device(handle));
            highSpeed = deviceSpeed >= LIBUSB_SPEED_HIGH;
            check(libusb_set_auto_detach_kernel_driver(handle, 1));
            start(candidates, false);
        } catch (...) {
            closeDevice();
            throw;
        }
    }

    // Configures the first candidate that will and allocates its transfers. With
    // keepClaims a refused candidate only has its stream stopped: the interfaces
    // stay claimed, so the DAC never goes back to Android between formats.
    void start(const std::vector<Candidate> &candidates, bool keepClaims) {
        attempts.clear();
        try {
            startCandidates(candidates, keepClaims);
        } catch (const DeviceGone &) {
            throw;
        } catch (const RateNotOffered &e) {
            throw RateNotOffered(withAttempts(e.what()));
        } catch (const std::exception &e) {
            throw std::runtime_error(withAttempts(e.what()));
        }
    }

    void startCandidates(const std::vector<Candidate> &candidates, bool keepClaims) {
        std::string failure = "No supported USB endpoint";
        // Reported as such only when the DAC turned down every candidate's rate.
        bool onlyNotOffered = !candidates.empty();
        for (size_t i = 0; i < candidates.size(); ++i) {
            checkConfigurationDeadline();
            try {
                configure(candidates[i]);
            } catch (const DeviceGone &) {
                throw;
            } catch (const std::exception &e) {
                if (attempts.size() < 400) {
                    attempts += "c" + std::to_string(i) + ":" + std::to_string(candidates[i].format.sampleRate) + "/" +
                                std::to_string(candidates[i].format.bits) + "/alt" +
                                std::to_string(candidates[i].alternate) + "=" + sanitized(e.what(), 60) + "@" + stage + ";";
                    attempts = sanitized(attempts, 480);
                }
                if (dynamic_cast<const RateNotOffered *>(&e) == nullptr) {
                    failure = e.what();
                    onlyNotOffered = false;
                }
                if (!keepClaims) {
                    release();
                } else if (chosen.alternate > 0) {
                    libusb_set_interface_alt_setting(handle, chosen.interface, 0);
                }
                checkConfigurationDeadline();
                continue;
            }
            chosenIndex = static_cast<int>(i);
            const int packets = packetsPerTransfer();
            // 48 x 4 ms = 192 ms kernel isochronous cushion to absorb background app-switch
            // preemptions on Android 14-17; smaller xHCI rings auto-cap via activeSlots.
            for (size_t s = 0; s < kTargetTransferSlots; ++s) {
                slots.push_back(std::make_unique<Slot>(packets, chosen.data.maxPacket));
            }
            if (chosen.hasFeedback) feedbackSlot = std::make_unique<Slot>(1, chosen.feedback.maxPacket);
            controlBuffer.reserve(LIBUSB_CONTROL_SETUP_SIZE + 1024);
            checkConfigurationDeadline();
            configurationDeadline = Clock::time_point::max();
            return;
        }
        if (onlyNotOffered) throw RateNotOffered();
        throw std::runtime_error(failure);
    }

    // Only after run() has returned, with every transfer drained.
    void retune(const std::vector<Candidate> &candidates) {
        if (chosen.alternate > 0) check(libusb_set_interface_alt_setting(handle, chosen.interface, 0));
        slots.clear();
        feedbackSlot.reset();
        chosenIndex = -1;
        configurationDeadline = Clock::now() + kConfigDeadline;
        start(candidates, true);
    }

    ~Session() {
        bool drained = drain();
        if (!drained && activeControl && controlTransfer) {
            libusb_cancel_transfer(controlTransfer.get());
            const auto deadline = std::chrono::steady_clock::now() + std::chrono::milliseconds(100);
            auto anyPending = [&]() {
                if (activeControl) return true;
                if (feedbackSlot && feedbackSlot->pending) return true;
                for (const auto &slot : slots) {
                    if (slot && slot->pending) return true;
                }
                return false;
            };
            while (anyPending() && std::chrono::steady_clock::now() < deadline) {
                timeval timeout{0, 1000};
                libusb_handle_events_timeout(context, &timeout);
            }
            drained = !anyPending();
        }
        if (!drained) {
            for (auto &slot : slots) {
                if (slot && slot->pending) slot.release();
            }
            if (feedbackSlot && feedbackSlot->pending) feedbackSlot.release();
            if (activeControl) controlTransfer.release();
            slots.clear();
            feedbackSlot.reset();
            return;
        }
        slots.clear();
        feedbackSlot.reset();
        controlTransfer.reset();
        closeDevice();
    }

    void closeDevice() {
        release();
        if (handle) libusb_close(handle);
        if (context) libusb_exit(context);
    }

    int packetsPerTransfer() const {
        return static_cast<int>(std::min<uint32_t>(
            std::max<uint32_t>(4000 / interval, 1),
            static_cast<uint32_t>(kMaxPacketsPerTransfer)));
    }

    int tryControl(bool input, uint8_t request, uint16_t value, uint16_t index, uint8_t *data, uint16_t size,
                   bool endpoint, unsigned int defaultTimeoutMs = 500) {
        const uint8_t kind = (input ? 0x80 : 0) | 0x20 | (endpoint ? 2 : 1);
        unsigned int timeoutMs = defaultTimeoutMs;
        if (configurationDeadline != Clock::time_point::max()) {
            const auto remaining = configurationDeadline - Clock::now();
            require(remaining > Clock::duration::zero(), "USB startup timed out");
            // A timeout of zero disables libusb's deadline.
            const auto milliseconds = std::chrono::ceil<std::chrono::milliseconds>(remaining).count();
            timeoutMs = static_cast<unsigned int>(std::min<int64_t>(milliseconds, defaultTimeoutMs));
        }
        return libusb_control_transfer(handle, kind, request, value, index, data, size, timeoutMs);
    }

    void control(bool input, uint8_t request, uint16_t value, uint16_t index, uint8_t *data, uint16_t size,
                 bool endpoint) {
        const int n = tryControl(input, request, value, index, data, size, endpoint);
        check(n);
        require(n == size, "Short USB control response");
    }

    // UAC2 RANGE of the candidate's clock. False only when the DAC answers
    // plainly and every range it lists leaves the rate out; any doubt keeps
    // the candidate, which is then tried as before.
    bool rateOffered(const Candidate &c) {
        if (!c.uac2 || c.multiplied) return true;
        const uint16_t index = static_cast<uint16_t>((c.clock << 8) | c.control);
        uint8_t head[2] = {};
        if (tryControl(true, 2, 0x100, index, head, 2, false, kPollTimeoutMs) != 2) return true;
        const unsigned count = head[0] | (head[1] << 8);
        if (count == 0 || count > 64) return true;
        std::vector<uint8_t> all(2 + 12 * count);
        const int got = tryControl(true, 2, 0x100, index, all.data(), static_cast<uint16_t>(all.size()), false,
                                   kPollTimeoutMs);
        if (got != static_cast<int>(all.size()) || (all[0] | (all[1] << 8)) != static_cast<int>(count)) return true;
        return uac2RangeOffers(all.data(), all.size(), c.format.sampleRate);
    }

    // Points each clock selector on the path at the candidate's clock, innermost
    // first, as Linux does. True when one was written.
    bool selectClock(const Candidate &c, bool force) {
        bool moved = false;
        for (auto it = c.selectors.rbegin(); it != c.selectors.rend(); ++it) {
            const auto &selector = *it;
            if (selector.id == 0 || selector.singlePin) continue;
            const uint16_t index = static_cast<uint16_t>((selector.id << 8) | c.control);
            uint8_t current = 0;
            if (!force && tryControl(true, 1, 0x100, index, &current, 1, false, kPollTimeoutMs) == 1 &&
                current == selector.pin) {
                continue;
            }
            uint8_t wanted = selector.pin;
            const int written = tryControl(false, 1, 0x100, index, &wanted, 1, false);
            if (written == LIBUSB_ERROR_NO_DEVICE) throw DeviceGone();
            current = 0;
            const int read = tryControl(true, 1, 0x100, index, &current, 1, false, kPollTimeoutMs);
            if (read == LIBUSB_ERROR_NO_DEVICE) throw DeviceGone();
            // A selector that cannot be read back is trusted when it took the write.
            const bool confirmed = read == 1 ? current == selector.pin : written == 1;
            if (!confirmed) throw std::runtime_error("USB clock selector refused");
            moved = moved || written == 1;
        }
        return moved;
    }

    // After SET_CUR the clock may take a moment to report the new rate.
    void confirmRate(uint16_t index, const uint8_t *rate) {
        const auto limit = Clock::now() + kRateReadback;
        for (;;) {
            waitForConfiguration(kPoll);
            uint8_t current[4] = {};
            const int got = tryControl(true, 1, 0x100, index, current, 4, false, kPollTimeoutMs);
            if (got == 4 && std::memcmp(current, rate, 4) == 0) return;
            if (got == LIBUSB_ERROR_PIPE) {
                __android_log_print(ANDROID_LOG_WARN, "AuralisUsb",
                                    "UAC2 clock GET_CUR stalled after SET_CUR; proceeding");
                return;
            }
            if (got < 0 && got != LIBUSB_ERROR_TIMEOUT) check(got);
            require(Clock::now() < limit, "USB clock rate could not be verified");
        }
    }

    // Waits until the clock reports itself valid, which ends the wait at once on
    // a DAC that locks quickly. True only when it said so; a DAC that cannot
    // say, or is still not ready at the limit, is streamed to anyway.
    bool awaitClock(const Candidate &c, const Cancelled &cancelled) {
        const uint16_t index = static_cast<uint16_t>((c.clock << 8) | c.control);
        const auto limit = std::min(Clock::now() + kClockLock,
                                    configurationDeadline - std::chrono::milliseconds(kPollTimeoutMs));
        for (;;) {
            uint8_t valid = 0;
            const int got = tryControl(true, 1, 0x200, index, &valid, 1, false, kPollTimeoutMs);
            if (got == 1 && valid != 0) return true;
            if (got == LIBUSB_ERROR_NO_DEVICE) throw DeviceGone();
            if (got != 1 && got != LIBUSB_ERROR_TIMEOUT) return false;
            if (cancelled() || Clock::now() + kPoll >= limit) return false;
            std::this_thread::sleep_for(kPoll);
        }
    }

    // Some XMOS DACs briefly time out the first SET_CUR right after Android's
    // kernel driver detaches or across clock-family switches (44.1 <-> 48 kHz).
    int writeRateControl(uint16_t index, uint8_t *rate) {
        int written = tryControl(false, 1, 0x100, index, rate, 4, false, kSetRateTimeoutMs);
        if (written == LIBUSB_ERROR_TIMEOUT &&
            Clock::now() + std::chrono::milliseconds(100) < configurationDeadline) {
            waitForConfiguration(std::chrono::milliseconds(50));
            written = tryControl(false, 1, 0x100, index, rate, 4, false, kSetRateTimeoutMs);
        }
        return written;
    }

    // Selector, rate and alternate, in Linux's order, with fallbacks for
    // SET_IFACE_FIRST DACs and DACs that reset their clock on SET_INTERFACE.
    // [force] writes all of them again, as a recovery needs. True when the DAC
    // reported its clock ready.
    bool setSampleRate(const Candidate &c, bool verifyUac1, bool force, const Cancelled &cancelled) {
        const auto &ep = c.data;
        bool changed = false;
        bool altSet = false;
        if (c.uac2) {
            stage = "select-clock";
            changed = selectClock(c, force);
            const uint16_t index = static_cast<uint16_t>((c.clock << 8) | c.control);
            uint8_t rate[4];
            std::memcpy(rate, &c.format.sampleRate, 4);
            // A read-only clock already at the exact rate needs no SET_CUR; if GET_CUR stalls, try SET_CUR anyway.
            uint8_t current[4] = {};
            const bool atRate = tryControl(true, 1, 0x100, index, current, 4, false, kPollTimeoutMs) == 4 &&
                                std::memcmp(current, rate, 4) == 0;
            if (!atRate || force) {
                stage = "set-rate";
                int written = writeRateControl(index, rate);
                if (written == LIBUSB_ERROR_PIPE) {
                    // Some UAC2 DACs require the active alternate before accepting SET_CUR (Linux SET_IFACE_FIRST).
                    checkConfigurationDeadline();
                    stage = "set-alt";
                    check(libusb_set_interface_alt_setting(handle, c.interface, c.alternate));
                    altSet = true;
                    stage = "set-rate";
                    written = writeRateControl(index, rate);
                }
                if (written == 4) {
                    confirmRate(index, rate);
                    changed = true;
                } else if (!atRate) {
                    check(written);
                    throw std::runtime_error("Short USB control response");
                }
                // Otherwise a fixed clock already at the rate turned the write down: nothing to change.
            }
            checkConfigurationDeadline();
            if (!altSet) {
                stage = "set-alt";
                check(libusb_set_interface_alt_setting(handle, c.interface, c.alternate));
                // Some DACs reset their clock on SET_INTERFACE. Give a brief settle if GET_CUR
                // temporarily differs while relocking, and ignore a pipe stall on a read-only clock.
                uint8_t postAlt[4] = {};
                int postGot = tryControl(true, 1, 0x100, index, postAlt, 4, false, kPollTimeoutMs);
                if (postGot == 4 && std::memcmp(postAlt, rate, 4) != 0) {
                    waitForConfiguration(kPoll);
                    postGot = tryControl(true, 1, 0x100, index, postAlt, 4, false, kPollTimeoutMs);
                }
                uint32_t postRate = 0;
                if (postGot == 4) std::memcpy(&postRate, postAlt, 4);
                if (postGot == 4 && postRate != 0 && postRate != c.format.sampleRate) {
                    stage = "set-rate-post-alt";
                    const int rewritten = writeRateControl(index, rate);
                    if (rewritten == 4) {
                        confirmRate(index, rate);
                        changed = true;
                    } else if (!atRate) {
                        check(rewritten);
                        throw std::runtime_error("Short USB control response");
                    }
                }
            }
            // The alternate is live by now: wait on CLOCK_VALID only when the clock was changed or forced,
            // so DACs with broken CLOCK_VALID=0 firmware do not pay 500 ms per unchanged candidate.
            stage = "clock-valid";
            return (changed || force) && awaitClock(c, cancelled);
        }
        checkConfigurationDeadline();
        stage = "set-alt";
        check(libusb_set_interface_alt_setting(handle, c.interface, c.alternate));
        if (ep.rateControl) {
            stage = "uac1-rate";
            uint8_t rate[3] = {static_cast<uint8_t>(c.format.sampleRate), static_cast<uint8_t>(c.format.sampleRate >> 8),
                               static_cast<uint8_t>(c.format.sampleRate >> 16)};
            control(false, 1, 0x100, ep.address, rate, 3, true);
            waitForConfiguration(std::chrono::milliseconds(30));
            if (verifyUac1) {
                uint8_t current[3] = {};
                const int got = tryControl(true, 0x81, 0x100, ep.address, current, 3, true);
                if (got == LIBUSB_ERROR_PIPE || (got >= 0 && got < 3)) {
                    __android_log_print(ANDROID_LOG_WARN, "AuralisUsb",
                                        "UAC1 endpoint GET_CUR unsupported (rc=%d); proceeding", got);
                } else {
                    check(got);
                    require(std::memcmp(current, rate, 3) == 0, "USB clock rate could not be verified");
                }
            }
        }
        return false;
    }

    void configure(const Candidate &c) {
        const auto &ep = c.data;
        require(ep.interval >= 1 && ep.interval <= 4 && ep.maxPacket > 0 && ep.maxPacket <= 3072,
                "Unsupported USB interval/packet size");
        const bool hs = (deviceSpeed == LIBUSB_SPEED_UNKNOWN)
                            ? (c.uac2 || ep.maxPacket > 1023 || ep.interval > 1)
                            : (deviceSpeed >= LIBUSB_SPEED_HIGH);
        const uint32_t period = (hs ? 125u : 1000u) * (1u << (ep.interval - 1));
        const uint64_t maximumFrames = (static_cast<uint64_t>(c.format.sampleRate) * period + 999999) / 1000000;
        require(maximumFrames * c.format.channels * c.format.subslot <= ep.maxPacket,
                "USB endpoint bandwidth too small");
        stage = "claim";
        for (int interface : {c.control, c.interface}) {
            if (std::find(claimed.begin(), claimed.end(), interface) != claimed.end()) continue;
            checkConfigurationDeadline();
            check(libusb_claim_interface(handle, interface));
            claimed.push_back(interface);
        }
        // Costs no attempt at a rate the DAC says it does not have.
        stage = "rate-list";
        if (!rateOffered(c)) throw RateNotOffered();
        chosen = c;
        checkConfigurationDeadline();
        stage = "set-alt0";
        check(libusb_set_interface_alt_setting(handle, c.interface, 0));
        setSampleRate(c, true, false, [] { return false; });
        stage = "settle";
        waitForConfiguration(std::chrono::milliseconds(15));
        highSpeed = hs;
        interval = period;
    }

    void events() {
        timeval timeout{};
        check(libusb_handle_events_timeout(context, &timeout));
    }

    // Cancellation is asynchronous: keep every buffer and the context alive
    // until libusb acknowledges it, or time out safely if the kernel wedges.
    bool drain() {
        auto any = [this] {
            for (auto &slot : slots) if (slot->pending) return true;
            return activeControl || (feedbackSlot && feedbackSlot->pending);
        };
        for (auto &slot : slots) if (slot->pending) libusb_cancel_transfer(slot->transfer);
        if (feedbackSlot && feedbackSlot->pending) libusb_cancel_transfer(feedbackSlot->transfer);
        if (activeControl) libusb_cancel_transfer(controlTransfer.get());
        const auto deadline = std::chrono::steady_clock::now() + std::chrono::milliseconds(500);
        while (any() && std::chrono::steady_clock::now() < deadline) {
            timeval timeout{0, 1000};
            libusb_handle_events_timeout(context, &timeout);
        }
        if (any()) {
            __android_log_print(ANDROID_LOG_WARN, "AuralisUsb", "drain timed out with pending transfers");
            return false;
        }
        return true;
    }

    // Takes the stream down to alternate 0 and programs selector, rate and
    // alternate afresh. True when the DAC reported its clock ready.
    bool restoreInterface(const Cancelled &cancelled) {
        check(libusb_set_interface_alt_setting(handle, chosen.interface, 0));
        return setSampleRate(chosen, false, true, cancelled);
    }

    void release() {
        if (!handle) return;
        if (chosen.alternate > 0) libusb_set_interface_alt_setting(handle, chosen.interface, 0);
        for (auto it = claimed.rbegin(); it != claimed.rend(); ++it) libusb_release_interface(handle, *it);
        claimed.clear();
        chosen = Candidate{};
    }

    std::unique_ptr<ControlRequest> activeControl;
    std::vector<uint8_t> controlBuffer;
    std::unique_ptr<libusb_transfer, decltype(&libusb_free_transfer)> controlTransfer{nullptr, libusb_free_transfer};

    static void LIBUSB_CALL controlComplete(libusb_transfer *transfer) {
        auto &session = *static_cast<Session *>(transfer->user_data);
        auto request = std::move(session.activeControl);
        if (transfer->status != LIBUSB_TRANSFER_COMPLETED ||
            static_cast<size_t>(transfer->actual_length) != request->data.size()) {
            request->reply.set_exception(std::make_exception_ptr(std::runtime_error("USB control transfer failed")));
            return;
        }
        if (request->input) {
            std::copy_n(libusb_control_transfer_get_data(transfer), request->data.size(), request->data.begin());
        }
        request->reply.set_value(std::move(request->data));
    }

    void startControl(std::unique_ptr<ControlRequest> request) {
        try {
            const auto remaining = request->deadline - std::chrono::steady_clock::now();
            require(remaining > std::chrono::steady_clock::duration::zero(), "USB control request expired");
            const auto remainingMs = std::chrono::ceil<std::chrono::milliseconds>(remaining).count();
            const unsigned int timeoutMs = static_cast<unsigned int>(std::min<int64_t>(remainingMs, 500));
            if (!controlTransfer) controlTransfer.reset(libusb_alloc_transfer(0));
            require(controlTransfer != nullptr, "USB control allocation failed");
            controlBuffer.resize(LIBUSB_CONTROL_SETUP_SIZE + request->data.size());
            const uint8_t reqType = static_cast<uint8_t>((request->input ? 0x80 : 0) | 0x20 |
                                                         (request->endpoint ? 2 : 1));
            libusb_fill_control_setup(controlBuffer.data(),
                reqType, request->request, request->value, request->index,
                static_cast<uint16_t>(request->data.size()));
            if (!request->input) std::copy(request->data.begin(), request->data.end(),
                controlBuffer.begin() + LIBUSB_CONTROL_SETUP_SIZE);
            libusb_fill_control_transfer(controlTransfer.get(), handle, controlBuffer.data(), controlComplete, this,
                                         timeoutMs);
            check(libusb_submit_transfer(controlTransfer.get()));
            activeControl = std::move(request);
        } catch (...) {
            request->reply.set_exception(std::current_exception());
        }
    }

    static void LIBUSB_CALL onPollFdChanged(int, short, void *userData) {
        *static_cast<bool *>(userData) = true;
    }
    static void LIBUSB_CALL onPollFdRemoved(int, void *userData) {
        *static_cast<bool *>(userData) = true;
    }

    void run(State &state) {
        stage = "stream";
        const size_t frame = static_cast<size_t>(chosen.format.subslot) * chosen.format.channels;
        const int packets = packetsPerTransfer();
        PacketClock clock(chosen.format.sampleRate, interval);
        uint8_t marker = 0x05;
        float currentGain = state.softwareGain.load(std::memory_order_acquire);
        const float gainRampStep = chosen.format.sampleRate > 0
            ? 1.0f / std::max(1.0f, static_cast<float>(chosen.format.sampleRate) * 0.012f)
            : 1.0f;
        auto lastFeedback = std::chrono::steady_clock::now();
        auto lastUnderrunLog = std::chrono::steady_clock::time_point{};
        bool started = false;
        bool hadInFlight = false;
        uint64_t generation = 1;
        uint64_t reserved = 0;
        MusicCompletions completions;
        completions.restart(generation, 0);
        auto reconcile = [&] {
            auto error = LIBUSB_TRANSFER_COMPLETED;
            for (auto &slot : slots) {
                if (slot->pending || !slot->submitted) continue;
                for (int i = 0; i < slot->transfer->num_iso_packets; ++i) {
                    const auto &packet = slot->transfer->iso_packet_desc[i];
                    const size_t actual = packet.status == LIBUSB_TRANSFER_COMPLETED
                        ? std::min(packet.actual_length, packet.length) / frame : 0;
                    require(completions.complete(slot->music[i], actual), "USB completion window exceeded");
                }
                if (!slot->success() && error != LIBUSB_TRANSFER_NO_DEVICE) {
                    error = slot->transfer->status == LIBUSB_TRANSFER_COMPLETED
                        ? LIBUSB_TRANSFER_ERROR : slot->transfer->status;
                }
                slot->submitted = false;
            }
            const auto confirmed = completions.frames();
            state.bytes.consume((confirmed - state.frames) * frame);
            state.frames = confirmed;
            state.confirmed.store(confirmed, std::memory_order_release);
            return error;
        };
        auto rewind = [&] {
            reserved = state.frames;
            completions.nextAttempt(++generation);
        };
        auto settle = [&] {
            const auto deadline = std::chrono::steady_clock::now() + std::chrono::milliseconds(100);
            while (std::any_of(slots.begin(), slots.end(), [](const auto &slot) { return slot->pending; }) &&
                   std::chrono::steady_clock::now() < deadline) {
                timeval timeout{0, 1000};
                libusb_handle_events_timeout(context, &timeout);
            }
            return drain();
        };
        bool priming = true;
        auto primingSince = std::chrono::steady_clock::now();
        const size_t primeTarget = std::min(
            state.bytes.capacity() / 2,
            std::max<size_t>(static_cast<size_t>(chosen.format.sampleRate) * frame / 4, 16384)
        ) / frame * frame;
        constexpr size_t kMinSlots = 6;
        size_t activeSlots = slots.size();
        bool pollFdsDirty = true;
        // Faults that need a recovery. At most 3 in 5 s, and 6 in one stream
        // until it has played 30 s without one: a DAC that keeps failing ends
        // the stream, and the app moves on, instead of retrying for ever.
        int transientRecoveries = 0;
        auto recoveryWindowStart = std::chrono::steady_clock::now();
        int softRefills = 0;
        auto softRefillWindowStart = std::chrono::steady_clock::now();
        int streamFaults = 0;
        auto lastFault = std::chrono::steady_clock::now();
        auto countFault = [&](const char *message, bool windowed) {
            const std::string what = message;
            const int reason = what == "USB audio stream kept stopping" ? 3
                             : what == "USB feedback transfer failed" ? 4
                             : what == "USB clock did not change" ? 5
                             : what == "USB clock rate changed" ? 6 : 1;
            state.stats[0].fetch_add(1, std::memory_order_relaxed);
            state.stats[1].store(reason, std::memory_order_relaxed);
            const auto now = std::chrono::steady_clock::now();
            if (now - lastFault > std::chrono::seconds(30)) streamFaults = 0;
            lastFault = now;
            require(++streamFaults <= 6, message);
            if (!windowed) return;
            if (now - recoveryWindowStart > std::chrono::seconds(5)) {
                recoveryWindowStart = now;
                transientRecoveries = 0;
            }
            require(transientRecoveries++ < 3, message);
        };
        // A recovery's waits end early when the stream is being stopped or moved.
        auto stopping = [&] {
            std::lock_guard<std::mutex> guard(state.mutex);
            return state.closed || state.retune != nullptr || !state.playing ||
                   state.stopRequested.load(std::memory_order_acquire);
        };
        auto pauseUnless = [&](std::chrono::milliseconds pause, std::chrono::steady_clock::time_point limit) {
            const auto until = std::min(std::chrono::steady_clock::now() + pause, limit);
            while (std::chrono::steady_clock::now() < until && !stopping()) {
                std::this_thread::sleep_for(std::min<std::chrono::steady_clock::duration>(
                    kPoll, until - std::chrono::steady_clock::now()));
            }
        };
        // Set while feedback suggests the clock is not at the rate set: the other
        // rate family, or a value that fits only rescaled (twice or half the
        // rate looks the same) and is not yet confirmed. Silence is sent meanwhile.
        bool clockSuspect = false;
        bool clockWrongFamily = false;
        auto clockSuspectSince = std::chrono::steady_clock::now();
        // The clock is reprogrammed for this at most once per stream; the next time the stream ends.
        bool clockReprogrammed = false;
        // One read of the clock's rate while streaming, when feedback cannot be trusted.
        bool rateChecked = false;
        std::future<std::vector<uint8_t>> rateCheck;
        // Never returns with the interface left on alternate 0: every attempt
        // ends on the alternate, or the worker ends.
        auto recover = [&](std::unique_lock<std::mutex> &lock) {
            lock.unlock();
            const bool drained = settle();
            lock.lock();
            const auto error = reconcile();
            require(drained, "USB transfer cancellation timed out");
            if (error == LIBUSB_TRANSFER_NO_DEVICE) throw DeviceGone();
            rewind();
            lock.unlock();
            // A DAC that reports its clock ready goes on at once; one that
            // cannot say gets a pause, longer with each fault in this stream.
            static constexpr std::chrono::milliseconds pauses[] = {
                std::chrono::milliseconds(20), std::chrono::milliseconds(100), std::chrono::milliseconds(300)};
            const auto limit = std::chrono::steady_clock::now() + kRecoveryLimit;
            const auto settlePause = pauses[std::min(std::max(streamFaults, 1), 3) - 1];
            std::string failure = "USB audio transfer failed";
            bool restored = false;
            bool ready = false;
            const auto began = std::chrono::steady_clock::now();
            stage = "recover";
            {
                // Every request and wait of the recovery ends by its limit.
                struct DeadlineGuard {
                    Clock::time_point &deadline;
                    ~DeadlineGuard() { deadline = Clock::time_point::max(); }
                } guard{configurationDeadline};
                configurationDeadline = limit;
                for (int attempt = 0; attempt < 3 && !restored; ++attempt) {
                    try {
                        ready = restoreInterface(stopping);
                        if (!ready) pauseUnless(settlePause, limit);
                        restored = true;
                    } catch (const DeviceGone &) {
                        throw;
                    } catch (const std::exception &e) {
                        failure = e.what();
                        if (stopping() || std::chrono::steady_clock::now() + pauses[attempt] >= limit) break;
                        pauseUnless(pauses[attempt], limit);
                    }
                }
            }
            lock.lock();
            state.stats[2].store(static_cast<int>(std::chrono::duration_cast<std::chrono::milliseconds>(
                                     std::chrono::steady_clock::now() - began).count()), std::memory_order_relaxed);
            state.stats[3].store(ready ? 1 : 0, std::memory_order_relaxed);
            if (!restored) throw std::runtime_error(failure);
            stage = "stream";
            if (feedbackSlot) feedbackSlot->submitted = false;
            clock = PacketClock(chosen.format.sampleRate, interval);
            marker = 0x05;
            hadInFlight = false;
            softRefills = 0;
            priming = true;
            primingSince = std::chrono::steady_clock::now();
            lastFeedback = primingSince;
            clockSuspect = false;
            clockWrongFamily = false;
            rateChecked = false;
            rateCheck = {};
        };
        libusb_set_pollfd_notifiers(context, onPollFdChanged, onPollFdRemoved, &pollFdsDirty);
        struct PollFdGuard {
            libusb_context *ctx;
            ~PollFdGuard() { libusb_set_pollfd_notifiers(ctx, nullptr, nullptr, nullptr); }
        } pollFdGuard{context};
        std::vector<pollfd> pollFds;
        auto pump = [&] {
            for (;;) {
                const auto cycleStart = std::chrono::steady_clock::now();
                events();
                std::unique_lock<std::mutex> lock(state.mutex);
                if (state.stopRequested.load(std::memory_order_acquire)) state.playing = false;
                if (state.closed || state.retune) {
                    lock.unlock();
                    const bool drained = settle();
                    lock.lock();
                    reconcile();
                    require(drained, "USB transfer cancellation timed out");
                    break;
                }
                if (state.flush != state.flushed) {
                    lock.unlock();
                    require(drain(), "USB cancellation timed out");
                    lock.lock();
                    state.bytes.clear();
                    state.frames = 0;
                    state.confirmed.store(0, std::memory_order_release);
                    state.flushed = state.flush;
                    state.draining = false;
                    state.fenced = true;
                    for (auto &slot : slots) slot->submitted = false;
                    reserved = 0;
                    completions.restart(++generation, 0);
                    if (feedbackSlot) feedbackSlot->submitted = false;
                    clock = PacketClock(chosen.format.sampleRate, interval);
                    clockSuspect = false;
                    clockWrongFamily = false;
                    rateChecked = false;
                    rateCheck = {};
                    marker = 0x05;
                    currentGain = state.softwareGain.load(std::memory_order_acquire);
                    started = false;
                    hadInFlight = false;
                    softRefills = 0;
                    priming = true;
                    primingSince = std::chrono::steady_clock::now();
                    state.changed.notify_all();
                }
                // Account for transfers that completed, playing or not, so a pause
                // does not hold back the frame count by what was in flight.
                const auto error = reconcile();
                if (error == LIBUSB_TRANSFER_NO_DEVICE) throw DeviceGone();
                if (error != LIBUSB_TRANSFER_COMPLETED && state.playing) {
                    if (error == LIBUSB_TRANSFER_TIMED_OUT && activeSlots > kMinSlots) {
                        activeSlots = (activeSlots > 12) ? 12 : (activeSlots > 8) ? 8 : kMinSlots;
                    }
                    countFault("USB audio transfer failed", true);
                    recover(lock);
                    continue;
                }
                if (!state.playing) {
                    if (hadInFlight) {
                        lock.unlock();
                        const bool drained = settle();
                        lock.lock();
                        const auto settledError = reconcile();
                        require(drained, "USB transfer cancellation timed out");
                        require(settledError != LIBUSB_TRANSFER_NO_DEVICE, "USB device disconnected");
                        rewind();
                        if (feedbackSlot) feedbackSlot->submitted = false;
                        clock = PacketClock(chosen.format.sampleRate, interval);
                        clockSuspect = false;
                        clockWrongFamily = false;
                        rateChecked = false;
                        rateCheck = {};
                        marker = 0x05;
                    }
                    started = false;
                    currentGain = state.softwareGain.load(std::memory_order_acquire);
                    hadInFlight = false;
                    softRefills = 0;
                    priming = true;
                    primingSince = std::chrono::steady_clock::now();
                    if (state.playing) continue;
                    state.fenced = true;
                }
                if (state.playing) {
                    size_t inFlight = 0;
                    for (auto &slot : slots) if (slot->pending) ++inFlight;
                    if (hadInFlight && inFlight == 0) {
                        // All transfers completed with LIBUSB_TRANSFER_COMPLETED, meaning the
                        // worker was simply preempted (e.g. during an app switch). Refill the
                        // live ring immediately without tearing down alt setting 0 or re-priming
                        // silence; only escalate to full recover() if it repeats rapidly.
                        const auto now = std::chrono::steady_clock::now();
                        if (now - lastFault > std::chrono::seconds(30)) streamFaults = 0;
                        if (now - softRefillWindowStart > std::chrono::seconds(5)) {
                            softRefillWindowStart = now;
                            softRefills = 0;
                        }
                        if (++softRefills < 3 && streamFaults < 6) {
                            lastFault = now;
                            ++streamFaults;
                            __android_log_print(
                                ANDROID_LOG_WARN,
                                "AuralisUsb",
                                "xHCI ring drained cleanly (0 slots in flight) — fast refilling (%d/3, total %d/6)",
                                softRefills,
                                streamFaults);
                            state.stats[7].fetch_add(1, std::memory_order_relaxed);
                            rewind();
                            clock = PacketClock(chosen.format.sampleRate, interval);
                            clockSuspect = false;
                            clockWrongFamily = false;
                            rateChecked = false;
                            rateCheck = {};
                            hadInFlight = false;
                        } else {
                            softRefills = 0;
                            __android_log_print(ANDROID_LOG_WARN, "AuralisUsb",
                                                "hardware xHCI underrun (0 slots in flight) — recovering USB interface");
                            countFault("USB audio stream kept stopping", false);
                            recover(lock);
                            continue;
                        }
                    }
                    if (!started) {
                        lastFeedback = std::chrono::steady_clock::now();
                        started = true;
                    }
                    if (state.draining) priming = false;
                    if (priming) {
                        const size_t queued = state.bytes.size();
                        if (queued == 0) {
                            primingSince = std::chrono::steady_clock::now();
                        } else if (queued >= primeTarget ||
                                   std::chrono::steady_clock::now() - primingSince >= std::chrono::milliseconds(350)) {
                            priming = false;
                        }
                    }
                    if (feedbackSlot) {
                        const auto now = std::chrono::steady_clock::now();
                        if (!feedbackSlot->pending) {
                            const size_t got = std::min(feedbackSlot->actual(), feedbackSlot->bytes.size());
                            if (feedbackSlot->submitted && got > 0 && feedbackSlot->success()) {
                                switch (clock.feedback(feedbackSlot->bytes.data(), got, highSpeed, interval)) {
                                    case Feedback::Good:
                                        lastFeedback = now;
                                        clockSuspect = false;
                                        clockWrongFamily = false;
                                        break;
                                    case Feedback::WrongFamily:
                                        clockWrongFamily = true;
                                        if (!clockSuspect) clockSuspectSince = now;
                                        clockSuspect = true;
                                        break;
                                    case Feedback::Unverified:
                                        if (!chosen.uac2 && !chosen.data.rateControl) {
                                            // Fixed single-rate UAC1 DAC: rate is guaranteed by descriptor.
                                            clock.trustLayout();
                                            state.stats[5].store(clock.layoutShift(), std::memory_order_relaxed);
                                            clock.feedback(feedbackSlot->bytes.data(), got, highSpeed, interval);
                                            lastFeedback = now;
                                            clockSuspect = false;
                                        } else {
                                            if (!clockSuspect) clockSuspectSince = now;
                                            clockSuspect = true;
                                        }
                                        break;
                                    case Feedback::Ignored:
                                        break;
                                    case Feedback::Unusable: {
                                        // A readable value far from the rate set: the DAC's own clock may
                                        // not be running at it. Counted, never followed.
                                        const double read = PacketClock::decode(
                                            feedbackSlot->bytes.data(), got, highSpeed, interval);
                                        const double nominal = static_cast<double>(chosen.format.sampleRate) *
                                                               interval / 1000000.0;
                                        if (std::isfinite(read) && read > 0 && nominal > 0) {
                                            state.stats[9].fetch_add(1, std::memory_order_relaxed);
                                            state.stats[10].store(static_cast<int>(read / nominal * 1000.0),
                                                                  std::memory_order_relaxed);
                                        }
                                        break;
                                    }
                                }
                            }
                            const size_t length = chosen.feedback.maxPacket;
                            const int submitted = feedbackSlot->submit(handle, chosen.feedback.address, &length, 1);
                            if (submitted != 0) {
                                if (submitted == LIBUSB_ERROR_NO_DEVICE) throw DeviceGone();
                                countFault("USB feedback transfer failed", true);
                                recover(lock);
                                continue;
                            }
                        }
                        // Feedback silent or unreadable for 1 s, or readable only after rescaling:
                        // read the clock's rate once. Never a blocking request while streaming.
                        const bool canReadRate = chosen.uac2 || chosen.data.rateControl;
                        if (canReadRate && !rateChecked &&
                            (now - lastFeedback >= std::chrono::seconds(1) || clockSuspect)) {
                            rateChecked = true;
                            auto request = std::make_unique<ControlRequest>();
                            request->input = true;
                            request->endpoint = !chosen.uac2;
                            request->request = chosen.uac2 ? 1 : 0x81;
                            request->value = 0x100;
                            request->index = chosen.uac2
                                ? static_cast<uint16_t>((chosen.clock << 8) | chosen.control)
                                : static_cast<uint16_t>(chosen.data.address);
                            request->data.assign(chosen.uac2 ? 4 : 3, 0);
                            request->deadline = now + std::chrono::seconds(1);
                            rateCheck = request->reply.get_future();
                            state.controls.push_front(std::move(request));
                        }
                        // Process a completed rate-check reply before checking the clock-suspect timeout,
                        // so a reply arriving right around 1 s is never lost to a premature recovery.
                        if (rateCheck.valid() &&
                            rateCheck.wait_for(std::chrono::seconds(0)) == std::future_status::ready) {
                            const size_t expectedSize = chosen.uac2 ? 4 : 3;
                            bool wrongRate = false;
                            bool unreadable = false;
                            try {
                                const auto reply = rateCheck.get();
                                uint32_t rate = 0;
                                if (reply.size() == expectedSize) {
                                    for (size_t b = 0; b < expectedSize; ++b) {
                                        rate |= static_cast<uint32_t>(reply[b]) << (b * 8);
                                    }
                                    wrongRate = rate != chosen.format.sampleRate;
                                    state.stats[4].store(wrongRate ? 3 : 1, std::memory_order_relaxed);
                                    if (!wrongRate) {
                                        // Read back exactly right: rescaled feedback is only this DAC's layout.
                                        clock.trustLayout();
                                        state.stats[5].store(clock.layoutShift(), std::memory_order_relaxed);
                                        if (!clockWrongFamily) clockSuspect = false;
                                    }
                                } else {
                                    unreadable = true;
                                    state.stats[4].store(2, std::memory_order_relaxed);
                                }
                            } catch (const std::exception &) {
                                unreadable = true;
                                state.stats[4].store(2, std::memory_order_relaxed);
                            }
                            if (unreadable && clockSuspect && !clockWrongFamily && std::abs(clock.layoutShift()) >= 2) {
                                // A DAC whose GET_CUR stalls while streaming should not silence and crash on
                                // known layout quirks (shift +/-2 or +/-3: 10.14 in 4 bytes, FS/HS); fall back
                                // to nominal pacing. Shift +/-1 may be a real 2x/0.5x clock error, so keep it strict.
                                clock.ignoreUnverifiedFeedback();
                                clockSuspect = false;
                            }
                            rateCheck = {};
                            if (wrongRate) {
                                // Reprogrammed once per stream, as for feedback; a clock that moves away again ends it.
                                require(!clockReprogrammed, "USB clock did not change");
                                clockReprogrammed = true;
                                state.stats[6].fetch_add(1, std::memory_order_relaxed);
                                __android_log_print(ANDROID_LOG_WARN, "AuralisUsb",
                                                    "clock reads another rate while streaming; reprogramming it");
                                countFault("USB clock rate changed", false);
                                recover(lock);
                                continue;
                            }
                        }
                        // For 1.2 s the clock looked off its rate and nothing confirmed it (allowing the
                        // 1 s async rate-check request to settle first): reprogram once, else end stream.
                        if (clockSuspect && now - clockSuspectSince >= std::chrono::milliseconds(1200)) {
                            require(!clockReprogrammed, "USB clock did not change");
                            clockReprogrammed = true;
                            state.stats[6].fetch_add(1, std::memory_order_relaxed);
                            __android_log_print(ANDROID_LOG_WARN, "AuralisUsb",
                                                "feedback says the clock is off its rate; reprogramming it");
                            countFault("USB clock did not change", false);
                            recover(lock);
                            continue;
                        }
                    }
                    bool submitFailed = false;
                    for (size_t s = 0; s < activeSlots; ++s) {
                        if (state.stopRequested.load(std::memory_order_acquire)) break;
                        auto &slot = slots[s];
                        if (slot->pending || slot->submitted) continue;
                        size_t lengths[32];
                        size_t total = 0;
                        auto nextClock = clock;
                        // A fast DAC clock never asks for more than the endpoint carries: the rest waits.
                        const size_t packetFrames = chosen.data.maxPacket / frame;
                        for (int i = 0; i < packets; ++i) {
                            lengths[i] = nextClock.next(packetFrames) * frame;
                            total += lengths[i];
                        }
                        reserved = completions.firstUnresolved(reserved);
                        const size_t offset = (reserved - state.frames) * frame;
                        const size_t bytes = completions.unresolvedPrefix(reserved, total / frame) * frame;
                        // Silence, not off-pitch music, while the clock is at the wrong family.
                        const bool hold = priming || clockSuspect;
                        if (clockSuspect) state.stats[11].fetch_add(1, std::memory_order_relaxed);
                        const size_t available = hold ? 0 : state.bytes.peek(slot->bytes.data(), bytes, offset);
                        if (!hold && available < total) {
                            const auto now = std::chrono::steady_clock::now();
                            if (!state.draining.load(std::memory_order_relaxed)) {
                                state.stats[7].fetch_add(1, std::memory_order_relaxed);
                            }
                            if (now - lastUnderrunLog >= std::chrono::seconds(1)) {
                                lastUnderrunLog = now;
                                __android_log_print(ANDROID_LOG_WARN, "AuralisUsb", "underrun: available=%zu total=%zu", available, total);
                            }
                        }
                        const float targetGain = state.softwareGain.load(std::memory_order_acquire);
                        float nextGain = currentGain;
                        if (available > 0) {
                            applyPcmGain(slot->bytes.data(), available, chosen.format, targetGain, nextGain, gainRampStep);
                        }
                        auto nextMarker = marker;
                        finishTransfer(slot->bytes.data(), total, available, chosen.format, nextMarker);
                        size_t remaining = available / frame;
                        uint64_t start = reserved;
                        for (int i = 0; i < packets; ++i) {
                            const size_t count = std::min(lengths[i] / frame, remaining);
                            slot->music[i] = {generation, start, count};
                            start += count;
                            remaining -= count;
                        }
                        const int submitted = slot->submit(handle, chosen.data.address, lengths, packets);
                        if (submitted != 0) {
                            if (submitted == LIBUSB_ERROR_NO_DEVICE) throw DeviceGone();
                            if (inFlight >= kMinSlots) {
                                activeSlots = inFlight;
                                state.stats[8].fetch_add(1, std::memory_order_relaxed);
                                __android_log_print(ANDROID_LOG_WARN, "AuralisUsb",
                                                    "xHCI ring capped at %zu slots (~%zums)", activeSlots, activeSlots * 4);
                                break;
                            }
                            submitFailed = true;
                            break;
                        }
                        currentGain = nextGain;
                        marker = nextMarker;
                        clock = nextClock;
                        reserved += available / frame;
                        ++inFlight;
                        hadInFlight = true;
                    }
                    if (submitFailed) {
                        countFault("USB audio transfer failed", true);
                        recover(lock);
                        continue;
                    }
                }
                if (!activeControl && !state.controls.empty()) {
                    auto request = std::move(state.controls.front());
                    state.controls.pop_front();
                    lock.unlock();
                    startControl(std::move(request));
                    lock.lock();
                }
                state.changed.notify_all();
                const bool controlsReady = !activeControl && !state.controls.empty();
                const bool wasPlaying = state.playing;
                lock.unlock();
                if (wasPlaying) {
                    const int64_t workNs = std::chrono::duration_cast<std::chrono::nanoseconds>(
                        std::chrono::steady_clock::now() - cycleStart).count();
                    int64_t prev = state.workPeakNs.load(std::memory_order_relaxed);
                    while (workNs > prev && !state.workPeakNs.compare_exchange_weak(
                        prev, workNs, std::memory_order_relaxed)) {}
                }
                if (controlsReady) continue;
                timeval next{};
                const int hasDeadline = libusb_get_next_timeout(context, &next);
                check(hasDeadline);
                const int timeout = hasDeadline == 1
                    ? static_cast<int>(next.tv_sec * 1000 + (next.tv_usec + 999) / 1000) : -1;
                if (pollFdsDirty) {
                    pollFds.clear();
                    pollFds.push_back({state.wakeFd, POLLIN, 0});
                    const auto descriptors = libusb_get_pollfds(context);
                    require(descriptors != nullptr, "USB poll descriptors unavailable");
                    for (size_t i = 0; descriptors[i]; ++i) {
                        pollFds.push_back({descriptors[i]->fd, descriptors[i]->events, 0});
                    }
                    libusb_free_pollfds(descriptors);
                    pollFdsDirty = false;
                }
                const int ready = poll(pollFds.data(), pollFds.size(), timeout);
                const int pollError = ready < 0 ? errno : 0;
                require(ready >= 0 || pollError == EINTR, "USB poll failed");
                if (ready > 0 && (pollFds.front().revents & POLLIN)) {
                    uint64_t signal;
                    while (::read(state.wakeFd, &signal, sizeof(signal)) < 0 && errno == EINTR) {}
                }
            }
        };
        try {
            pump();
        } catch (...) {
            // Keep the last contiguous prefix available to handoff even when
            // the worker exits due to a poll, interface or submission fault.
            settle();
            std::lock_guard<std::mutex> lock(state.mutex);
            reconcile();
            throw;
        }
    }
};

class Output {
    State state;
    std::thread worker;
    std::atomic<int> workerTid{0};
    size_t frameBytes = 0;
    size_t capacity = 0;

    void throwIfFailed() {
        require(!state.closed, "USB output closed");
        if (!state.error.empty()) throw std::runtime_error(state.error);
    }

    // About 1 second of audio, floored at 768 KiB and capped at 2 MiB so ultra-high
    // rates (384-768 kHz) stay lean on low-end DAPs and software volume stays responsive.
    static size_t ringCapacity(const Format &fmt) {
        const size_t fBytes = static_cast<size_t>(fmt.subslot) * fmt.channels;
        const size_t oneSecond = static_cast<size_t>(fmt.sampleRate) * fBytes;
        const size_t rawCap = std::clamp<size_t>(oneSecond, 768 * 1024, 2 * 1024 * 1024);
        return (rawCap / fBytes) * fBytes;
    }

    // Sizes the queue for the format now configured and starts it from nothing.
    // The caller holds state.mutex.
    void resetStream(const Format &fmt) {
        frameBytes = static_cast<size_t>(fmt.subslot) * fmt.channels;
        capacity = ringCapacity(fmt);
        state.bytes.reset(capacity);
        state.playing = false;
        state.fenced = true;
        state.frames = 0;
        state.confirmed.store(0, std::memory_order_release);
        state.draining.store(false, std::memory_order_release);
        state.stopRequested.store(false, std::memory_order_release);
        state.flushed = state.flush;
        state.workPeakNs.store(0, std::memory_order_relaxed);
        for (auto &stat : state.stats) stat.store(0, std::memory_order_relaxed);
    }

public:
    Format format;
    int chosen = -1;

    Output(int fd, std::vector<Candidate> candidates) {
        require(fd >= 0 && !candidates.empty() && candidates.size() <= 32, "Invalid USB device/configuration");
        std::promise<std::pair<int, Format>> opened;
        auto result = opened.get_future();
        worker = std::thread([this, fd, candidates = std::move(candidates), opened = std::move(opened)]() mutable {
            pthread_setname_np(pthread_self(), "AuralisUsbOut");
            workerTid.store(static_cast<int>(gettid()), std::memory_order_release);
            if (setpriority(PRIO_PROCESS, 0, -19) != 0 && setpriority(PRIO_PROCESS, 0, -16) != 0) {
                __android_log_print(ANDROID_LOG_WARN, "AuralisUsb", "Could not raise USB worker priority: errno=%d", errno);
            }
            std::unique_ptr<Session> session;
            try {
                // Android owns the descriptor and keeps it open until this
                // worker has joined.
                session = std::make_unique<Session>(fd, candidates);
                const auto &fmt = session->chosen.format;
                {
                    std::lock_guard<std::mutex> lock(state.mutex);
                    resetStream(fmt);
                }
                opened.set_value({session->chosenIndex, fmt});
            } catch (...) {
                opened.set_exception(std::current_exception());
                return;
            }
            try {
                for (;;) {
                    session->run(state);
                    std::unique_ptr<RetuneRequest> request;
                    {
                        std::lock_guard<std::mutex> lock(state.mutex);
                        if (state.closed || !state.retune) break;
                        request = std::move(state.retune);
                    }
                    try {
                        session->retune(request->candidates);
                        const auto &fmt = session->chosen.format;
                        {
                            std::lock_guard<std::mutex> lock(state.mutex);
                            resetStream(fmt);
                            format = fmt;
                            chosen = session->chosenIndex;
                        }
                        request->reply.set_value({session->chosenIndex, fmt});
                    } catch (...) {
                        request->reply.set_exception(std::current_exception());
                        throw;
                    }
                }
            } catch (const std::exception &e) {
                std::lock_guard<std::mutex> lock(state.mutex);
                state.error = e.what();
                if (session) state.error += std::string("@") + session->stage;
                state.playing = false;
                state.faulted.store(true, std::memory_order_release);
            }
            session.reset();
            std::lock_guard<std::mutex> lock(state.mutex);
            for (auto &request : state.controls) {
                request->reply.set_exception(std::make_exception_ptr(std::runtime_error("USB output closed")));
            }
            state.controls.clear();
            if (state.retune) {
                state.retune->reply.set_exception(std::make_exception_ptr(std::runtime_error("USB output closed")));
                state.retune.reset();
            }
            state.changed.notify_all();
        });
        try {
            auto [index, chosenFormat] = result.get();
            chosen = index;
            format = chosenFormat;
        } catch (...) {
            worker.join();
            throw;
        }
    }

    ~Output() { close(); }

    int tid() const { return workerTid.load(std::memory_order_acquire); }

    int64_t takeWorkPeakNs() { return state.workPeakNs.exchange(0, std::memory_order_relaxed); }

    // Nonblocking: takes what fits in the bounded ring (768 KiB to 2 MiB).
    int write(const uint8_t *data, size_t size) {
        require(size <= 256 * 1024 && size % frameBytes == 0, "Invalid USB frame buffer");
        std::lock_guard<std::mutex> lock(state.mutex);
        throwIfFailed();
        const size_t before = state.bytes.size();
        const size_t aligned = std::min(size, state.bytes.freeSpace()) / frameBytes * frameBytes;
        const size_t n = state.bytes.write(data, aligned);
        if (n > 0 && before < capacity / 2) state.wake();
        state.changed.notify_all();
        return static_cast<int>(n);
    }

    size_t capacityFrames() const { return capacity / frameBytes; }

    // Moves a stopped stream to another format while the DAC stays claimed. Any
    // failure ends the session, and the caller closes it.
    void retune(std::vector<Candidate> candidates) {
        require(!candidates.empty() && candidates.size() <= 32, "Invalid USB configuration");
        auto request = std::make_unique<RetuneRequest>();
        request->candidates = std::move(candidates);
        auto reply = request->reply.get_future();
        {
            std::lock_guard<std::mutex> lock(state.mutex);
            throwIfFailed();
            require(!state.playing && state.fenced && !state.retune, "USB output is not stopped");
            state.retune = std::move(request);
            state.wake();
            state.changed.notify_all();
        }
        // Up to 600 ms to stop the stream, then the 2 s set-up limit.
        require(reply.wait_for(std::chrono::milliseconds(2700)) == std::future_status::ready, "USB retune timed out");
        reply.get();
    }

    // Diagnostics counters; no lock taken.
    void stats(jint *out) const {
        for (int i = 0; i < State::kStats; ++i) out[i] = state.stats[i].load(std::memory_order_relaxed);
    }

    // Why the worker stopped, or empty while it runs.
    std::string error() {
        std::lock_guard<std::mutex> lock(state.mutex);
        return state.error;
    }

    void setPlaying(bool playing) {
        std::lock_guard<std::mutex> lock(state.mutex);
        throwIfFailed();
        state.playing = playing;
        if (playing) state.fenced = false;
        state.wake();
        state.changed.notify_all();
    }

    void setSoftwareGain(float gain) {
        const float clamped = std::isfinite(gain) ? std::clamp(gain, 0.0f, 1.0f) : 1.0f;
        state.softwareGain.store(clamped, std::memory_order_release);
    }

    void requestDrain() {
        require(!failed(), "USB output failed");
        state.draining.store(true, std::memory_order_release);
        state.wake();
    }

    void requestFence() {
        state.stopRequested.store(true, std::memory_order_release);
        state.wake();
    }

    bool fence() {
        std::unique_lock<std::mutex> lock(state.mutex);
        state.playing = false;
        state.wake();
        return state.changed.wait_for(lock, std::chrono::milliseconds(650), [this] {
            return state.fenced || !state.error.empty() || state.closed;
        }) && state.fenced;
    }

    // Cancels in-flight transfers, clears queued audio and resets the frame count.
    void flush() {
        std::unique_lock<std::mutex> lock(state.mutex);
        state.playing = false;
        state.flush++;
        state.wake();
        state.changed.notify_all();
        const bool done = state.changed.wait_for(lock, std::chrono::seconds(2), [this] {
            return state.flushed == state.flush || !state.error.empty() || state.closed;
        });
        throwIfFailed();
        require(done, "USB cancellation timed out");
    }

    // Completed USB frames since the last flush, excluding inserted silence.
    uint64_t frames() const { return state.confirmed.load(std::memory_order_acquire); }

    bool failed() const { return state.faulted.load(std::memory_order_acquire); }

    std::vector<uint8_t> control(bool input, int request, int value, int index, std::vector<uint8_t> data) {
        auto pending = std::make_unique<ControlRequest>();
        pending->input = input;
        pending->request = static_cast<uint8_t>(request);
        pending->value = static_cast<uint16_t>(value);
        pending->index = static_cast<uint16_t>(index);
        pending->data = std::move(data);
        pending->deadline = std::chrono::steady_clock::now() + std::chrono::seconds(1);
        auto reply = pending->reply.get_future();
        {
            std::lock_guard<std::mutex> lock(state.mutex);
            throwIfFailed();
            require(state.controls.size() < 8, "USB control requests busy");
            state.controls.push_back(std::move(pending));
            state.wake();
            state.changed.notify_all();
        }
        require(reply.wait_for(std::chrono::milliseconds(1500)) == std::future_status::ready, "USB control request timed out");
        return reply.get();
    }

    void close() {
        {
            std::lock_guard<std::mutex> lock(state.mutex);
            state.closed = true;
            state.wake();
            state.changed.notify_all();
        }
        if (worker.joinable()) worker.join();
    }
};

void report(JNIEnv *env, const std::exception &error) {
    env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), error.what());
}

std::mutex handlesMutex;
std::unordered_map<jlong, std::shared_ptr<Output>> handles;
jlong nextHandle = 1;

std::shared_ptr<Output> get(jlong id) {
    std::lock_guard<std::mutex> lock(handlesMutex);
    auto it = handles.find(id);
    require(it != handles.end(), "USB output handle closed");
    return it->second;
}

std::vector<Candidate> decode(const jint *v, jsize length) {
    require(length > 0 && length % kCandidateInts == 0, "Invalid USB candidate list");
    std::vector<Candidate> result;
    for (jsize at = 0; at < length; at += kCandidateInts) {
        const jint *c = v + at;
        Candidate candidate;
        candidate.control = c[0];
        candidate.interface = c[1];
        candidate.alternate = c[2];
        candidate.uac2 = c[3] != 0;
        candidate.clock = c[4];
        candidate.data.address = static_cast<uint8_t>(c[5]);
        candidate.data.attributes = static_cast<uint8_t>(c[6]);
        candidate.data.maxPacket = static_cast<size_t>(c[7]);
        candidate.data.interval = c[8];
        candidate.data.rateControl = c[9] != 0;
        candidate.hasFeedback = c[10] >= 0;
        candidate.feedback.address = static_cast<uint8_t>(c[10]);
        candidate.feedback.maxPacket = static_cast<size_t>(c[11]);
        candidate.format.sampleRate = static_cast<uint32_t>(c[12]);
        candidate.format.channels = c[13];
        candidate.format.subslot = c[14];
        candidate.format.bits = c[15];
        require(c[16] >= 0 && c[16] <= 3, "Invalid USB encoding");
        candidate.format.encoding = static_cast<Encoding>(c[16]);
        require(candidate.format.channels >= 1 && candidate.format.channels <= 2 && candidate.format.subslot >= 2 &&
                    candidate.format.subslot <= 4 && candidate.format.sampleRate > 0,
                "Invalid USB format");
        candidate.selectors[0] = {c[17], static_cast<uint8_t>(c[18]), (c[21] & 1) != 0};
        candidate.selectors[1] = {c[19], static_cast<uint8_t>(c[20]), (c[21] & 2) != 0};
        candidate.multiplied = (c[21] & 4) != 0;
        require(c[17] >= 0 && c[17] <= 255 && c[19] >= 0 && c[19] <= 255, "Invalid USB clock selector");
        result.push_back(candidate);
    }
    return result;
}
} // namespace

#define JNI_USB(name) Java_com_auralis_music_data_service_usb_UsbDirectNative_##name

extern "C" {
JNIEXPORT jlong JNICALL JNI_USB(open)(JNIEnv *env, jobject, jint fd, jintArray candidates) {
    try {
        const jsize length = env->GetArrayLength(candidates);
        std::vector<jint> values(static_cast<size_t>(length));
        env->GetIntArrayRegion(candidates, 0, length, values.data());
        auto output = std::make_shared<Output>(fd, decode(values.data(), length));
        std::lock_guard<std::mutex> lock(handlesMutex);
        const jlong id = nextHandle++;
        handles.emplace(id, std::move(output));
        return id;
    } catch (const std::exception &e) {
        report(env, e);
        return 0;
    }
}
JNIEXPORT void JNICALL JNI_USB(retune)(JNIEnv *env, jobject, jlong handle, jintArray candidates) {
    try {
        const jsize length = env->GetArrayLength(candidates);
        std::vector<jint> values(static_cast<size_t>(length));
        env->GetIntArrayRegion(candidates, 0, length, values.data());
        get(handle)->retune(decode(values.data(), length));
    } catch (const std::exception &e) {
        report(env, e);
    }
}
JNIEXPORT jint JNICALL JNI_USB(chosen)(JNIEnv *env, jobject, jlong handle) {
    try { return get(handle)->chosen; } catch (const std::exception &e) { report(env, e); return -1; }
}
JNIEXPORT jint JNICALL JNI_USB(workerTid)(JNIEnv *, jobject, jlong handle) {
    try { return static_cast<jint>(get(handle)->tid()); } catch (const std::exception &) { return 0; }
}
JNIEXPORT jlong JNICALL JNI_USB(workNs)(JNIEnv *, jobject, jlong handle) {
    try { return static_cast<jlong>(get(handle)->takeWorkPeakNs()); } catch (const std::exception &) { return 0; }
}
JNIEXPORT jint JNICALL JNI_USB(capacity)(JNIEnv *env, jobject, jlong handle) {
    try { return static_cast<jint>(get(handle)->capacityFrames()); } catch (const std::exception &e) { report(env, e); return 0; }
}
JNIEXPORT jint JNICALL JNI_USB(write)(JNIEnv *env, jobject, jlong handle, jobject buffer, jint offset, jint count) {
    try {
        auto *data = static_cast<uint8_t *>(env->GetDirectBufferAddress(buffer));
        const auto size = env->GetDirectBufferCapacity(buffer);
        require(data && offset >= 0 && count >= 0 && offset <= size && count <= size - offset, "Invalid PCM buffer");
        return get(handle)->write(data + offset, static_cast<size_t>(count));
    } catch (const std::exception &e) {
        report(env, e);
        return 0;
    }
}
JNIEXPORT void JNICALL JNI_USB(setPlaying)(JNIEnv *env, jobject, jlong handle, jboolean playing) {
    try { get(handle)->setPlaying(playing); } catch (const std::exception &e) { report(env, e); }
}
JNIEXPORT void JNICALL JNI_USB(setSoftwareGain)(JNIEnv *, jobject, jlong handle, jfloat gain) {
    try { get(handle)->setSoftwareGain(gain); } catch (const std::exception &) {}
}
JNIEXPORT void JNICALL JNI_USB(flush)(JNIEnv *env, jobject, jlong handle) {
    try { get(handle)->flush(); } catch (const std::exception &e) { report(env, e); }
}
JNIEXPORT jlong JNICALL JNI_USB(frames)(JNIEnv *env, jobject, jlong handle) {
    try { return static_cast<jlong>(get(handle)->frames()); } catch (const std::exception &e) { report(env, e); return 0; }
}
JNIEXPORT jstring JNICALL JNI_USB(error)(JNIEnv *env, jobject, jlong handle) {
    try {
        const auto text = get(handle)->error();
        return text.empty() ? nullptr : env->NewStringUTF(text.c_str());
    } catch (const std::exception &) {
        return nullptr;
    }
}
JNIEXPORT jintArray JNICALL JNI_USB(stats)(JNIEnv *env, jobject, jlong handle) {
    try {
        jint values[State::kStats];
        get(handle)->stats(values);
        jintArray out = env->NewIntArray(State::kStats);
        if (out != nullptr) env->SetIntArrayRegion(out, 0, State::kStats, values);
        return out;
    } catch (const std::exception &) {
        return nullptr;
    }
}
JNIEXPORT jboolean JNICALL JNI_USB(failed)(JNIEnv *, jobject, jlong handle) {
    try { return get(handle)->failed(); } catch (const std::exception &) { return true; }
}
JNIEXPORT void JNICALL JNI_USB(requestDrain)(JNIEnv *env, jobject, jlong handle) {
    try { get(handle)->requestDrain(); } catch (const std::exception &e) { report(env, e); }
}
JNIEXPORT void JNICALL JNI_USB(requestFence)(JNIEnv *env, jobject, jlong handle) {
    try { get(handle)->requestFence(); } catch (const std::exception &e) { report(env, e); }
}
JNIEXPORT jboolean JNICALL JNI_USB(fence)(JNIEnv *, jobject, jlong handle) {
    try { return get(handle)->fence(); } catch (const std::exception &) { return false; }
}
JNIEXPORT jbyteArray JNICALL JNI_USB(control)(JNIEnv *env, jobject, jlong handle, jboolean input, jint request,
                                              jint value, jint index, jbyteArray data) {
    try {
        const jsize length = env->GetArrayLength(data);
        require(length >= 0 && length <= 1024, "Invalid USB control length");
        std::vector<uint8_t> bytes(static_cast<size_t>(length));
        env->GetByteArrayRegion(data, 0, length, reinterpret_cast<jbyte *>(bytes.data()));
        auto reply = get(handle)->control(input, request, value, index, std::move(bytes));
        auto result = env->NewByteArray(static_cast<jsize>(reply.size()));
        if (result) env->SetByteArrayRegion(result, 0, static_cast<jsize>(reply.size()),
                                            reinterpret_cast<const jbyte *>(reply.data()));
        return result;
    } catch (const std::exception &e) {
        report(env, e);
        return nullptr;
    }
}
JNIEXPORT jlong JNICALL JNI_USB(close)(JNIEnv *, jobject, jlong handle) {
    std::shared_ptr<Output> output;
    {
        std::lock_guard<std::mutex> lock(handlesMutex);
        auto it = handles.find(handle);
        if (it == handles.end()) return 0;
        output = std::move(it->second);
        handles.erase(it);
    }
    output->close();
    return static_cast<jlong>(output->frames());
}
}
