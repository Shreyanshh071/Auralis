// Adapted for Auralis from ReChord 5c30c556 (BitChord/Mornye). See assets/usb-notices.txt.
/*
 * Copyright (C) 2026 BitChord Project
 *
 * Adapted from Mornye (https://github.com/mornyeapp/Mornye),
 * rust_backend/crates/mobile/src/usb_audio/{descriptors.rs (PacketClock), framing.rs},
 * Copyright 2026 zarzet.
 *
 * SPDX-License-Identifier: LGPL-3.0-only
 */
#pragma once

// The realtime arithmetic of the direct USB stream, free of libusb so a host
// compiler can test it: how many frames go into each isochronous packet, and
// how a transfer is completed when the queue runs short.

#include <algorithm>
#include <array>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <cstring>
#include <vector>

namespace usbaudio {

inline constexpr size_t kTargetTransferSlots = 48;
inline constexpr size_t kMaxPacketsPerTransfer = 32;

enum class Encoding : int { Pcm = 0, Dop = 1, DsdBe = 2, DsdLe = 3 };

struct Format {
    uint32_t sampleRate = 0;
    int channels = 0;
    int bits = 0;
    int subslot = 0;
    Encoding encoding = Encoding::Pcm;
};

struct MusicPacket {
    uint64_t generation = 0;
    uint64_t start = 0;
    size_t musicFrames = 0;
};

// Completion order need not match submission order. Keep the filled gaps
// until there is evidence for a contiguous prefix, even during cancellation.
class MusicCompletions {
    struct Range { uint64_t start; uint64_t end; };
    // Up to kTargetTransferSlots slots of kMaxPacketsPerTransfer packets can complete out of order.
    std::array<Range, kTargetTransferSlots * kMaxPacketsPerTransfer> later{};
    size_t count = 0;
    uint64_t generation = 0;
    uint64_t confirmed = 0;

public:
    void restart(uint64_t nextGeneration, uint64_t firstFrame) {
        generation = nextGeneration;
        confirmed = firstFrame;
        count = 0;
    }

    uint64_t frames() const { return confirmed; }

    void nextAttempt(uint64_t nextGeneration) { generation = nextGeneration; }

    uint64_t firstUnresolved(uint64_t frame) const {
        frame = std::max(frame, confirmed);
        for (size_t i = 0; i < count; ++i) {
            if (later[i].start <= frame && frame < later[i].end) return later[i].end;
        }
        return frame;
    }

    size_t unresolvedPrefix(uint64_t frame, size_t maxFrames) const {
        for (size_t i = 0; i < count; ++i) {
            if (later[i].start >= frame) {
                maxFrames = std::min<uint64_t>(maxFrames, later[i].start - frame);
            }
        }
        return maxFrames;
    }

    bool complete(const MusicPacket &packet, size_t wholeFrames) {
        const auto end = packet.start + std::min(wholeFrames, packet.musicFrames);
        if (packet.generation != generation || packet.musicFrames == 0 || end <= confirmed || end == packet.start) {
            return true;
        }
        Range merged{packet.start, end};
        for (size_t i = 0; i < count;) {
            if (later[i].end < merged.start || later[i].start > merged.end) {
                ++i;
                continue;
            }
            merged.start = std::min(merged.start, later[i].start);
            merged.end = std::max(merged.end, later[i].end);
            later[i] = later[--count];
            i = 0;
        }
        if (merged.start <= confirmed) {
            confirmed = merged.end;
            return true;
        }
        if (count == later.size()) return false;
        later[count++] = merged;
        return true;
    }
};

// What one feedback value says about the DAC's clock.
enum class Feedback {
    Good,        // Within 2% of the rate set: packets follow it.
    WrongFamily, // Steady at the other rate family (44.1 kHz against 48 kHz): the clock did not move.
    Unverified,  // Fits only after rescaling by a power of two, which a clock stuck at
                 // twice or half the rate looks like too: not followed until the
                 // clock's rate is read back right (trustLayout()).
    Unusable,    // Unreadable, or too far off to act on.
    Ignored,     // Rescaled feedback intentionally ignored after unreadable GET_CUR (nominal pacing).
};

// UAC2 Layout 3 RANGE parameter block check (section 5.2.3.1.3): each subrange
// is (dMIN, dMAX, dRES). Returns false only when the block is well-formed and
// every subrange excludes [sampleRate]; any ambiguity returns true.
inline bool uac2RangeOffers(const uint8_t *bytes, size_t size, uint32_t sampleRate) {
    if (!bytes || size < 2) return true;
    const unsigned count = bytes[0] | (static_cast<unsigned>(bytes[1]) << 8);
    if (count == 0 || count > 64 || size < 2 + 12 * count) return true;
    for (unsigned i = 0; i < count; ++i) {
        uint32_t low = 0;
        uint32_t high = 0;
        uint32_t res = 0;
        std::memcpy(&low, bytes + 2 + 12 * i, 4);
        std::memcpy(&high, bytes + 6 + 12 * i, 4);
        std::memcpy(&res, bytes + 10 + 12 * i, 4);
        if (high == 0 || low > high) return true;
        if (low == high) {
            if (sampleRate == low) return true;
        } else if (sampleRate >= low && sampleRate <= high) {
            if (res == 0 || (sampleRate - low) % res == 0) return true;
        }
    }
    return false;
}

// Frames per packet at the nominal rate, or at the rate the DAC's feedback
// endpoint reports. Fractional rates (44.1 kHz in 1 ms packets) accumulate a
// remainder so the long-run count is exact.
class PacketClock {
    double nominal;
    double feedbackFrames = 0;
    bool hasFeedback = false;
    double remainder = 0;
    int shift = 0;
    bool shiftKnown = false;
    bool shiftTrusted = false;
    bool ignoreUnverified = false;

public:
    PacketClock(uint32_t rate, uint32_t intervalUs)
        : nominal(static_cast<double>(rate) * intervalUs / 1000000.0) {}

    // Frames per packet as the value reads in the standard layout: 10.14 in
    // three bytes, 16.16 in four, per frame (full speed) or microframe (high
    // speed). 0 when it cannot be read.
    static double decode(const uint8_t *bytes, size_t size, bool highSpeed, uint32_t intervalUs) {
        uint32_t value = 0;
        double scale;
        if (size == 3) {
            value = bytes[0] | (bytes[1] << 8) | (bytes[2] << 16);
            scale = 16384.0;
        } else if (size == 4) {
            std::memcpy(&value, bytes, 4);
            scale = 65536.0;
        } else {
            return 0;
        }
        return value / scale * intervalUs / (highSpeed ? 125.0 : 1000.0);
    }

    // Some DACs send the value in another fixed-point layout, which reads as
    // the true value times a power of two (as Linux's snd-usb-audio allows).
    // The first usable value fixes that factor for the stream; a factor other
    // than 1 is followed only once trusted. A value more than 2% from nominal
    // is never followed.
    Feedback feedback(const uint8_t *bytes, size_t size, bool highSpeed, uint32_t intervalUs) {
        const double frames = decode(bytes, size, highSpeed, intervalUs);
        if (!std::isfinite(frames) || frames <= 0) return Feedback::Unusable;
        // The other rate family stays visible whatever the layout.
        double ratio = frames / nominal;
        while (ratio >= 1.5) ratio /= 2;
        while (ratio < 0.75) ratio *= 2;
        if (std::fabs(ratio - 48000.0 / 44100.0) <= 0.005 || std::fabs(ratio - 44100.0 / 48000.0) <= 0.005) {
            return Feedback::WrongFamily;
        }
        if (!shiftKnown) {
            for (int candidate : {0, -1, 1, -2, 2, -3, 3}) {
                if (std::fabs(std::ldexp(frames, candidate) - nominal) <= nominal * 0.02) {
                    shift = candidate;
                    shiftKnown = true;
                    break;
                }
            }
            if (!shiftKnown) return Feedback::Unusable;
        }
        const double shifted = std::ldexp(frames, shift);
        if (std::fabs(shifted - nominal) > nominal * 0.02) return Feedback::Unusable;
        if (shift != 0 && !shiftTrusted) return ignoreUnverified ? Feedback::Ignored : Feedback::Unverified;
        feedbackFrames = shifted;
        hasFeedback = true;
        return Feedback::Good;
    }

    // Non-zero when the DAC's values only fit after rescaling.
    int layoutShift() const { return shiftKnown ? shift : 0; }

    // The clock read back at exactly the rate set: the rescaled values are its layout.
    void trustLayout() {
        shiftTrusted = true;
        ignoreUnverified = false;
    }

    // The clock cannot be read back while streaming: keep nominal pacing rather than
    // holding silence on unverified rescaled feedback. Wrong-family feedback is still caught.
    void ignoreUnverifiedFeedback() {
        ignoreUnverified = true;
        hasFeedback = false;
    }

    // Never more than [maxFrames]: what does not fit is carried to the next packet.
    size_t next(size_t maxFrames = SIZE_MAX) {
        remainder += hasFeedback ? feedbackFrames : nominal;
        auto frames = static_cast<size_t>(std::floor(remainder));
        if (frames > maxFrames) frames = maxFrames;
        remainder -= static_cast<double>(frames);
        if (remainder > static_cast<double>(maxFrames)) remainder = static_cast<double>(maxFrames);
        return frames;
    }
};

// Applies software volume gain to little-endian signed integer PCM in-place
// right before USB isochronous submission, bypassing untouched at unity gain
// or on non-PCM (DSD / DoP) streams so bit-perfect output stays exact.
inline void applyPcmGain(
    uint8_t *bytes,
    size_t realBytes,
    const Format &format,
    float targetGain,
    float &currentGain,
    float rampStepPerFrame
) {
    if (format.encoding != Encoding::Pcm || realBytes == 0) return;
    if (!std::isfinite(targetGain)) targetGain = 1.0f;
    targetGain = std::clamp(targetGain, 0.0f, 1.0f);
    if (!std::isfinite(currentGain)) currentGain = targetGain;
    currentGain = std::clamp(currentGain, 0.0f, 1.0f);
    if (targetGain == 1.0f && currentGain == 1.0f) return;
    if (targetGain == 0.0f && currentGain == 0.0f) {
        std::memset(bytes, 0, realBytes);
        return;
    }

    const int subslot = format.subslot;
    const int channels = format.channels;
    if (subslot < 2 || subslot > 4 || channels < 1 || channels > 2) return;
    const size_t frameBytes = static_cast<size_t>(subslot) * static_cast<size_t>(channels);
    const int containerBits = subslot * 8;
    const int validBits = std::clamp(format.bits, 8, containerBits);
    const int padding = containerBits - validBits;
    const int64_t maxSample = (int64_t{1} << (validBits - 1)) - 1;
    const int64_t minSample = -(int64_t{1} << (validBits - 1));
    const float step = (std::isfinite(rampStepPerFrame) && rampStepPerFrame > 0.0f)
        ? rampStepPerFrame : 1.0f;

    for (size_t at = 0; at + frameBytes <= realBytes; at += frameBytes) {
        if (currentGain < targetGain) {
            currentGain = std::min(targetGain, currentGain + step);
        } else if (currentGain > targetGain) {
            currentGain = std::max(targetGain, currentGain - step);
        }
        const double g = static_cast<double>(currentGain);
        for (int ch = 0; ch < channels; ++ch) {
            uint8_t *p = bytes + at + static_cast<size_t>(ch) * static_cast<size_t>(subslot);
            int32_t sample = 0;
            if (subslot == 2) {
                sample = static_cast<int16_t>(
                    static_cast<uint16_t>(p[0]) | (static_cast<uint16_t>(p[1]) << 8)
                );
            } else if (subslot == 3) {
                uint32_t u = static_cast<uint32_t>(p[0])
                    | (static_cast<uint32_t>(p[1]) << 8)
                    | (static_cast<uint32_t>(p[2]) << 16);
                if (u & 0x800000u) u |= 0xFF000000u;
                sample = static_cast<int32_t>(u);
            } else {
                uint32_t u = static_cast<uint32_t>(p[0])
                    | (static_cast<uint32_t>(p[1]) << 8)
                    | (static_cast<uint32_t>(p[2]) << 16)
                    | (static_cast<uint32_t>(p[3]) << 24);
                sample = static_cast<int32_t>(u);
            }
            const int64_t shifted = static_cast<int64_t>(sample) >> padding;
            const double scaledFloat = static_cast<double>(shifted) * g;
            const int64_t rounded = static_cast<int64_t>(scaledFloat >= 0.0 ? scaledFloat + 0.5 : scaledFloat - 0.5);
            const int64_t scaled = std::clamp(rounded, minSample, maxSample);
            const uint32_t out = static_cast<uint32_t>(scaled) << padding;
            p[0] = static_cast<uint8_t>(out & 0xFFu);
            p[1] = static_cast<uint8_t>((out >> 8) & 0xFFu);
            if (subslot >= 3) p[2] = static_cast<uint8_t>((out >> 16) & 0xFFu);
            if (subslot == 4) p[3] = static_cast<uint8_t>((out >> 24) & 0xFFu);
        }
    }
}

// Completes an underrun without putting PCM zero words into a DSD stream.
// DoP markers describe wire frames, so they continue through silence too.
inline void finishTransfer(uint8_t *bytes, size_t total, size_t realBytes, const Format &format, uint8_t &marker) {
    std::memset(bytes + realBytes, format.encoding == Encoding::Pcm ? 0 : 0x69, total - realBytes);
    if (format.encoding != Encoding::Dop) return;
    const size_t subslot = static_cast<size_t>(format.subslot);
    const size_t frame = subslot * static_cast<size_t>(format.channels);
    for (size_t at = 0; at + frame <= total; at += frame) {
        for (size_t sample = at; sample < at + frame; sample += subslot) {
            bytes[sample + subslot - 1] = marker;
            if (subslot == 4) bytes[sample] = 0;
        }
        marker ^= 0xff;
    }
}

// Pre-allocated contiguous ring buffer so the realtime USB worker never
// allocates or frees blocks under the queue mutex.
class RingBuffer {
    std::vector<uint8_t> buf_;
    size_t head_ = 0;
    size_t tail_ = 0;
    size_t count_ = 0;

public:
    explicit RingBuffer(size_t capacityBytes = 0) : buf_(capacityBytes) {}

    void reset(size_t capacityBytes) {
        buf_.assign(capacityBytes, 0);
        head_ = 0;
        tail_ = 0;
        count_ = 0;
    }

    void clear() {
        head_ = 0;
        tail_ = 0;
        count_ = 0;
    }

    size_t size() const { return count_; }
    size_t capacity() const { return buf_.size(); }
    size_t freeSpace() const { return buf_.size() - count_; }

    size_t write(const uint8_t *data, size_t len) {
        const size_t n = std::min(len, freeSpace());
        if (n == 0) return 0;
        const size_t first = std::min(n, buf_.size() - tail_);
        std::memcpy(buf_.data() + tail_, data, first);
        if (n > first) {
            std::memcpy(buf_.data(), data + first, n - first);
        }
        tail_ = (tail_ + n) % buf_.size();
        count_ += n;
        return n;
    }

    size_t read(uint8_t *dest, size_t maxBytes) {
        const size_t n = peek(dest, maxBytes);
        consume(n);
        return n;
    }

    size_t peek(uint8_t *dest, size_t maxBytes, size_t offset = 0) const {
        if (offset >= count_) return 0;
        const size_t n = std::min(maxBytes, count_ - offset);
        if (n == 0) return 0;
        const size_t start = (head_ + offset) % buf_.size();
        const size_t first = std::min(n, buf_.size() - start);
        std::memcpy(dest, buf_.data() + start, first);
        if (n > first) {
            std::memcpy(dest + first, buf_.data(), n - first);
        }
        return n;
    }

    void consume(size_t len) {
        const size_t n = std::min(len, count_);
        if (n == 0) return;
        head_ = (head_ + n) % buf_.size();
        count_ -= n;
    }
};

} // namespace usbaudio
