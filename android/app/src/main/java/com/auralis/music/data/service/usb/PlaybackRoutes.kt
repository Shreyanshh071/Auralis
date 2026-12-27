package com.auralis.music.data.service.usb

import android.os.Build
import com.auralis.music.data.service.PcmSpec

internal fun usbPlans(
    device: UsbDescriptors.Device, rate: Int, channels: Int, bits: Int, preferred: Int?, convert: Boolean
): List<UsbDescriptors.Plan> {
    if (!convert && preferred != null && preferred < bits) return emptyList()
    return UsbDescriptors.dacFormats(device, rate, channels, bits, convert)
        .filter { (_, f) -> (convert || f.channels == channels) && f.bits in listOf(16, 24, 32) &&
            (preferred == null || f.bits == preferred) }
        .mapNotNull { (alternate, format) -> UsbDescriptors.plan(alternate, format) }
}

/** One route per renderer. Never fall back to speakers during a DAC handoff. */
internal class PlaybackRoutes(private val usb: DirectUsb) : BitPerfectOutputs {
    var owner: UsbTarget? = null
    var input: PcmSpec? = null
    private var current: BitPerfectTransport? = null
    private var parked: UsbDirectTransport? = null
    private var retries = 0
    private var failedDriver: BitPerfectDriver? = null
    private var lastUnderruns = 0
    private var retryAt = 0L

    override fun canOpen(sampleRate: Int, channels: Int, sourceBits: Int, requester: Any) =
        owner != null && owner === usb.target

    override fun newStream() {
        failedDriver = null
        retries = 0
    }
    override fun recover(transport: BitPerfectTransport, reason: TransportFailure, requester: Any): Boolean {
        if (owner !== usb.target || reason.kind == FailureKind.ROUTE_CHANGED || retries++ >= 2) return false
        failedDriver = transport.driver
        retryAt = android.os.SystemClock.elapsedRealtime() + 180
        return true
    }
    override fun normalOutputPending() = android.os.SystemClock.elapsedRealtime() < retryAt
    override fun leadInMs(transport: BitPerfectTransport) = owner?.options?.lead ?: 0
    override fun park(requester: Any): Boolean {
        val active = current as? UsbDirectTransport ?: return false
        if (owner !== usb.target || owner?.options?.reconnect != false || !active.park()) return false
        parked = active
        current = null
        usb.transport = null
        android.os.Looper.myLooper()?.let { looper ->
            android.os.Handler(looper).postDelayed({ if (parked === active) discardParked(requester) }, 1800)
        }
        return true
    }
    override fun discardParked(requester: Any) {
        parked?.close()
        parked = null
    }
    override fun release(requester: Any) {
        current = null
        usb.transport = null
    }

    override fun open(sampleRate: Int, channels: Int, sourceBits: Int, requester: Any): BitPerfectTransport {
        val target = owner?.takeIf { it === usb.target } ?: throw BitPerfectTransportException("Output disconnected")
        val o = target.options
        val device = target.device
        val active = if (device != null) {
            val held = parked
            parked = null
            val tuned = held?.let {
                try { it.retune(sampleRate, channels, sourceBits, o.convert, o.bits) }
                catch (_: Exception) { it.close(); null }
            }
            tuned ?: try {
                UsbDirectTransport.open(requireNotNull(usb.manager), device, sampleRate, channels, sourceBits,
                    o.convert, o.volume == UsbVolumeMode.FIXED, { usb.saved(device, it) },
                    o.volume == UsbVolumeMode.SOFTWARE, preferred = o.bits)
            } catch (error: BitPerfectTransportException) {
                if (error.awaitsHandback) retryAt = android.os.SystemClock.elapsedRealtime() + 300
                throw error
            }
        } else openAndroid(target, sampleRate, channels, sourceBits)
        if (target !== usb.target) {
            active.close()
            throw BitPerfectTransportException("Output selection changed")
        }
        current = active
        lastUnderruns = 0
        usb.transport = active as? UsbDirectTransport
        if (active is UsbDirectTransport) OutputDiagnostics.recordUsb(active.setupLabel)
        val level = if (active is UsbDirectTransport) {
            active.volume?.let { DacVolume.fractionOf(it) } ?: active.softwareLevel.takeIf { active.softwareVolume }
        } else null
        usb.update(target) { it.copy(level = level, bufferFrames = active.bufferSizeFrames, underruns = 0) }
        return active
    }

    private fun openAndroid(target: UsbTarget, rate: Int, channels: Int, bits: Int): BitPerfectTransport {
        val device = requireNotNull(target.android)
        val sdk = Build.VERSION.SDK_INT
        val attempts = mutableListOf<String>()
        fun attempt(driver: BitPerfectDriver, block: () -> BitPerfectTransport): BitPerfectTransport? {
            if (failedDriver == driver) return null
            return try { block() } catch (e: Exception) {
                attempts.add("${driver.label} · ${e.message}")
                null
            } catch (_: LinkageError) {
                attempts.add("${driver.label} unavailable")
                null
            }
        }
        for (convert in if (target.options.convert) listOf(false, true) else listOf(false)) {
            if (target.wired && sdk >= 27) attempt(BitPerfectDriver.AAUDIO_EXCLUSIVE) {
                ExclusiveTransport.open(usb.audio, rate, channels, bits, convert, skipExact = convert, targetId = device.id)
            }?.let { return it }
            if (!target.wired && sdk >= 34) attempt(BitPerfectDriver.ANDROID_MIXER) {
                MixerTransport.open(usb.audio, rate, channels, bits, convert, device)
            }?.let { return it }
            if (sdk >= 29) {
                val depths = DirectAudioTrackTransport.candidateDepths()
                val rates = if (convert) BitPerfectPcm.rankRates(rate, device.sampleRates.toList() + rate) else listOf(rate)
                for (r in rates) for (b in depths.sortedBy { if (it >= bits) it else 100 - it }) {
                    if ((r == rate && b >= bits) == convert || !DirectAudioTrackTransport.supports(r, channels, b)) continue
                    attempt(BitPerfectDriver.DIRECT_PCM) {
                        DirectAudioTrackTransport.open(device, r, channels, b, DirectRouting.PINNED, 2000L)
                    }?.let { return it }
                }
            }
        }
        val reason = attempts.distinct().joinToString(" · ").ifEmpty { "No supported direct PCM route" }
        OutputDiagnostics.recordUsb(reason)
        throw BitPerfectTransportException(reason)
    }

    override fun publish(status: BitPerfectOutput.Status, requester: Any) {
        val target = owner ?: return
        val decoded = input
        val wire = if (status.outputBits > 0) UsbDescriptors.OutputFormat(status.sampleRateHz,
            status.channelCount, status.validOutputBits, status.outputBits / 8, UsbDescriptors.Encoding.PCM) else null
        usb.update(target) { it.copy(status = status, wire = wire, input = decoded, exact = status.exact,
            message = status.driver ?: status.fallbackReason ?: "Opening output") }
    }
    override fun publishIdle(requester: Any) {
        owner?.let { target -> usb.update(target) { it.copy(input = null, wire = null, level = null,
            status = BitPerfectOutput.Status(), message = "Waiting for audio") } }
    }
    fun checkHealth() {
        val target = owner ?: return
        val count = (current as? UsbDirectTransport)?.underruns ?: return
        if (lastUnderruns == count) return
        lastUnderruns = count
        usb.update(target) { it.copy(underruns = count) }
    }
}
