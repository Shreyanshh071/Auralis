// Adapted for Auralis from ReChord 5c30c556. See assets/usb-notices.txt.
package com.auralis.music.data.service.usb

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

@androidx.annotation.OptIn(UnstableApi::class)
class BitPerfectAudioSinkTest {

    /** A DAC that plays only when the test says so, holding [capacityFrames]. */
    internal open class FakeTransport(
        override val sampleRate: Int,
        override val channelCount: Int,
        override val outputBits: Int,
        private val capacityFrames: Int = 8192,
        override val driver: BitPerfectDriver = BitPerfectDriver.ANDROID_MIXER,
    ) : BitPerfectTransport {
        override val deviceName = "Fake DAC"
        override val generation = nextTransportGeneration()
        override val bufferSizeFrames = capacityFrames.toLong()
        val frameBytes = channelCount * outputBits / 8
        val bytes = java.io.ByteArrayOutputStream()
        var written = 0L
        var played = 0L
        var playing = false
        var stopped = false
        var released = false
        var failOnWrite = false
        var faultAfterWrite = false
        var fault: TransportFailure? = null
        var maxWriteFrames = Int.MAX_VALUE
        var staleHealth = false
        /** Frames Android threw away while moving the track: accepted, never presented. */
        var lostFrames = 0
        override var startHeadroomFrames = 0

        override fun write(buffer: ByteBuffer, generation: Long, startFrame: Long): WriteResult {
            assertEquals(this.generation, generation)
            assertEquals(written, startFrame)
            if (failOnWrite) return WriteResult.Failed(TransportFailure(FailureKind.ROUTE_CHANGED, "route_changed"))
            val room = (capacityFrames + lostFrames - (written - played)).toInt()
            val frames = minOf(room, buffer.remaining() / frameBytes, maxWriteFrames)
            if (frames == 0) return WriteResult.Backpressure
            val view = buffer.duplicate()
            repeat(frames * frameBytes) { bytes.write(view.get().toInt()) }
            written += frames
            if (faultAfterWrite) fault = TransportFailure(FailureKind.IO, "failed after accepting a prefix")
            return WriteResult.Accepted(frames)
        }

        override fun play() { playing = true }
        override fun pause() { playing = false }
        override fun flush() { written = 0; played = 0; bytes.reset() }
        override fun requestDrain(finalFrame: Long) {
            assertEquals(written, finalFrame)
            stopped = true
        }
        override fun healthCheck(): HealthSnapshot {
            val state = when {
                released -> TransportState.CLOSED
                fault != null -> TransportState.FAILED
                stopped && played == written -> TransportState.DRAINED
                stopped -> TransportState.DRAINING
                playing -> TransportState.RUNNING
                else -> TransportState.PAUSED
            }
            return HealthSnapshot(if (staleHealth) generation - 1 else generation, state, played, fault)
        }
        override fun close() { released = true }

        fun advance(frames: Long) {
            played = minOf(written, played + frames)
        }
    }

    internal class FakeOutputs : BitPerfectOutputs {
        val opened = mutableListOf<FakeTransport>()
        val statuses = mutableListOf<BitPerfectOutput.Status>()
        var available = true
        var failOpen = false
        val normalConfigurations = mutableListOf<Triple<Int, Int, Int>>()

        /** A DAC that stops here, as one on a capped USB-C dongle does. */
        var dacRate: Int? = null
        var dacBits: Int? = null
        var driver = BitPerfectDriver.ANDROID_MIXER
        var releases = 0
        var policyCurrent = true
        var maxWriteFrames = Int.MAX_VALUE
        private var owner: Any? = null

        override fun canOpen(sampleRate: Int, channels: Int, sourceBits: Int, requester: Any) =
            available && (owner == null || owner === requester)

        override fun open(sampleRate: Int, channels: Int, sourceBits: Int, requester: Any): BitPerfectTransport {
            if (failOpen) throw BitPerfectTransportException("unsupported")
            check(owner == null)
            owner = requester
            return FakeTransport(dacRate ?: sampleRate, channels, dacBits ?: maxOf(sourceBits, 24), driver = driver)
                .apply { maxWriteFrames = this@FakeOutputs.maxWriteFrames }
                .also(opened::add)
        }

        override fun release(requester: Any) {
            if (owner === requester) {
                releases++
                owner = null
            }
        }
        override fun publish(status: BitPerfectOutput.Status, requester: Any) { statuses += status }
        override fun publishIdle(requester: Any) = Unit
        override fun isPolicyCurrent(transport: BitPerfectTransport) = policyCurrent
        override fun reportAndroidMixerFallback(sampleRate: Int, channels: Int, sourceBits: Int, requester: Any) {
            normalConfigurations.add(Triple(sampleRate, channels, sourceBits))
        }
        var pendingNormal = false
        override fun normalOutputPending() = pendingNormal

        /** Candidates left on the ladder after the one now open. */
        var remainingCandidates = 0
        val recovered = mutableListOf<TransportFailure>()
        override fun recover(transport: BitPerfectTransport, reason: TransportFailure, requester: Any): Boolean {
            if (remainingCandidates == 0) return false
            remainingCandidates--
            recovered += reason
            return true
        }
    }

    private fun format(rate: Int = 44100, encoding: Int = C.ENCODING_PCM_16BIT, delay: Int = 0): Format =
        Format.Builder()
            .setSampleMimeType(MimeTypes.AUDIO_RAW)
            .setPcmEncoding(encoding)
            .setSampleRate(rate)
            .setChannelCount(2)
            .setEncoderDelay(delay)
            .build()

    private fun BitPerfectAudioSink.configure(format: Format) = configure(format, 0, null)

    /** [frames] stereo 16-bit frames whose samples count up from [start]. */
    private fun pcm16(frames: Int, start: Int = 0): ByteBuffer {
        val buffer = ByteBuffer.allocateDirect(frames * 4).order(ByteOrder.LITTLE_ENDIAN)
        repeat(frames * 2) { buffer.putShort((start + it).toShort()) }
        buffer.flip()
        return buffer
    }

    @Test
    fun trimmedTracksShareOneTransportAndKeepTheirOwnTrim() {
        val outputs = FakeOutputs().apply { dacBits = 16 }
        val sink = BitPerfectAudioSink(outputs)
        sink.play()
        sink.configure(trimmed(delay = 1, padding = 2))
        assertTrue(sink.handleBuffer(pcm16(5), 0, 1))
        sink.configure(trimmed(delay = 2, padding = 1))
        assertTrue(sink.handleBuffer(pcm16(6, start = 100), 1_000, 1))
        sink.playToEndOfStream()

        val transport = outputs.opened.single()
        // Frames 1..2 of the first track, then 2..4 of the second.
        assertEquals(
            listOf(2, 3, 4, 5, 104, 105, 106, 107, 108, 109),
            samples(transport),
        )
    }

    @Test
    fun trackShorterThanItsPaddingLeavesThePreviousTailAlone() {
        val outputs = FakeOutputs().apply { dacBits = 16 }
        val sink = BitPerfectAudioSink(outputs)
        sink.play()
        sink.configure(trimmed(delay = 0, padding = 1))
        assertTrue(sink.handleBuffer(pcm16(3), 0, 1))
        sink.configure(trimmed(delay = 0, padding = 8))
        assertTrue(sink.handleBuffer(pcm16(2, start = 100), 1_000, 1))
        sink.configure(trimmed(delay = 0, padding = 0))
        assertTrue(sink.handleBuffer(pcm16(1, start = 200), 2_000, 1))
        sink.playToEndOfStream()

        assertEquals(listOf(0, 1, 2, 3, 200, 201), samples(outputs.opened.single()))
    }

    @Test
    fun aJoinedTrackIsCalledExactOnlyOnceItIsHeard() {
        val outputs = FakeOutputs()
        val sink = BitPerfectAudioSink(outputs)
        sink.play()
        val float = format(encoding = C.ENCODING_PCM_FLOAT)
        sink.configure(float)
        val rounded = ByteBuffer.allocateDirect(8).order(ByteOrder.LITTLE_ENDIAN).putFloat(0.1234567f).putFloat(-0.3f)
        rounded.flip()
        assertTrue(sink.handleBuffer(rounded, 0, 1))

        sink.configure(float.buildUpon().setId("next").build())
        val silence = ByteBuffer.allocateDirect(8).order(ByteOrder.LITTLE_ENDIAN)
        assertTrue(sink.handleBuffer(silence, 1_000, 1))
        assertFalse("the rounded track is still playing", outputs.statuses.last().exact)

        outputs.opened.single().advance(2)
        sink.getCurrentPositionUs(false)
        assertTrue(outputs.statuses.last().exact)
    }

    @Test
    fun leadInSilencePrecedesTheMusicAndHoldsThePosition() {
        val fake = FakeOutputs().apply { dacBits = 16 }
        var heard = 0
        val outputs = object : BitPerfectOutputs by fake {
            override fun leadInMs(transport: BitPerfectTransport) = 100
            override fun leadInPlayed(transport: BitPerfectTransport) { heard++ }
        }
        val sink = BitPerfectAudioSink(outputs)
        sink.play()
        sink.configure(format(rate = 48000))
        assertTrue(sink.handleBuffer(pcm16(10, start = 1), 2_000_000, 1))
        repeat(4) { sink.tick() }
        val transport = fake.opened.single()
        assertEquals(4_810L, transport.written)
        val written = samples(transport)
        assertTrue(written.take(9_600).all { it == 0 })
        assertEquals((1..20).toList(), written.drop(9_600))

        transport.advance(4_800)
        assertEquals(2_000_000, sink.getCurrentPositionUs(false))
        assertEquals(0, heard)
        assertFalse(fake.statuses.last().androidMixerOutputVerified && heard > 0)
        transport.advance(5)
        assertEquals(2_000_104, sink.getCurrentPositionUs(false))
        assertEquals(1, heard)
    }

    @Test
    fun aTrackShorterThanTheLeadInStillDrains() {
        val fake = FakeOutputs().apply { dacBits = 16 }
        val outputs = object : BitPerfectOutputs by fake {
            override fun leadInMs(transport: BitPerfectTransport) = 100
        }
        val sink = BitPerfectAudioSink(outputs)
        sink.play()
        sink.configure(format(rate = 48000))
        assertTrue(sink.handleBuffer(pcm16(10), 0, 1))
        repeat(4) { sink.tick() }
        sink.playToEndOfStream()
        val transport = fake.opened.single()
        transport.advance(4_810)
        sink.tick()
        assertTrue(sink.isEnded())
    }

    /** Keeps a claim when asked, as Direct USB does, and records what became of it. */
    private class ParkingOutputs(val fake: FakeOutputs = FakeOutputs()) : BitPerfectOutputs by fake {
        var parks = 0
        var discards = 0
        override fun park(requester: Any): Boolean {
            parks++
            fake.release(requester)
            return true
        }
        override fun discardParked(requester: Any) { discards++ }
    }

    @Test
    fun aRateChangeAndASeekParkTheOutputInsteadOfClosingIt() {
        val outputs = ParkingOutputs()
        val sink = BitPerfectAudioSink(outputs)
        sink.play()
        sink.configure(format(rate = 44100))
        assertTrue(sink.handleBuffer(pcm16(441), 0, 1))
        val first = outputs.fake.opened.single()
        sink.configure(format(rate = 96000))
        val next = pcm16(960)
        assertFalse(sink.handleBuffer(next, 10_000, 1))
        first.advance(441)
        assertTrue(sink.handleBuffer(next, 10_000, 1))
        assertEquals(1, outputs.parks)
        assertFalse(first.released)

        sink.flush()
        assertEquals(2, outputs.parks)
        assertEquals(0, outputs.discards)
    }

    @Test
    fun resetClosesTheOutputAndDiscardsAnyClaim() {
        val outputs = ParkingOutputs()
        val sink = BitPerfectAudioSink(outputs)
        sink.play()
        sink.configure(format())
        assertTrue(sink.handleBuffer(pcm16(441), 0, 1))
        sink.reset()
        assertEquals(0, outputs.parks)
        assertEquals(1, outputs.discards)
        assertTrue(outputs.fake.opened.single().released)
    }

    @Test
    fun aReductionScalesTheExclusiveStreamWithoutPenalizingBitPerfectStatus() {
        val fake = FakeOutputs()
        val outputs = object : BitPerfectOutputs by fake {
            override fun reductionGain(transport: BitPerfectTransport) = 0.5f
        }
        val sink = BitPerfectAudioSink(outputs)
        sink.play()
        sink.configure(format())
        assertTrue(sink.handleBuffer(pcm16(441), 0, 1))
        fake.opened.single().advance(441)
        sink.tick()
        val status = fake.statuses.last()
        assertTrue(status.exact)
        assertEquals(0.5f, status.appliedGain, 0f)
    }

    @Test
    fun trimmedRateChangeStillReopens() {
        val outputs = FakeOutputs()
        val sink = BitPerfectAudioSink(outputs)
        sink.play()
        sink.configure(trimmed(delay = 1, padding = 1))
        assertTrue(sink.handleBuffer(pcm16(4), 0, 1))
        val first = outputs.opened.single()
        sink.configure(format(rate = 96000, delay = 1))
        val next = pcm16(4)
        assertFalse(sink.handleBuffer(next, 10_000, 1))
        first.advance(2)
        assertTrue(sink.handleBuffer(next, 10_000, 1))
        assertTrue(first.released)
        assertEquals(3L, outputs.opened.last().written)
    }

    private fun trimmed(delay: Int, padding: Int): Format =
        format(delay = delay).buildUpon().setEncoderPadding(padding).build()

    private fun samples(transport: FakeTransport): List<Int> {
        val pcm = ByteBuffer.wrap(transport.bytes.toByteArray()).order(ByteOrder.LITTLE_ENDIAN)
        return List(pcm.remaining() / 2) { pcm.short.toInt() }
    }

    @Test
    fun nextTrimmedTrackStaysOnTheOpenTransport() {
        val outputs = FakeOutputs().apply { driver = BitPerfectDriver.USB_DIRECT }
        val sink = BitPerfectAudioSink(outputs)
        sink.configure(format(delay = 1))
        sink.play()
        assertTrue(sink.handleBuffer(pcm16(4), 0, 1))
        val transport = outputs.opened.single()
        assertTrue(outputs.statuses.last().openingUsb)
        transport.advance(3)
        sink.getCurrentPositionUs(false)
        assertTrue(outputs.statuses.last().dacOutputVerified)

        sink.configure(format(delay = 2))
        assertTrue(sink.handleBuffer(pcm16(4, start = 10), 0, 1))
        assertEquals(1, outputs.opened.size)
        assertFalse(transport.released)
        // Four frames, less one of priming, then four less two.
        assertEquals(5L, transport.written)
        assertTrue(outputs.statuses.last().dacOutputVerified)
    }

    @Test
    fun opensAtTheFirstBufferAndWritesSamplesUnchanged() {
        val outputs = FakeOutputs()
        val sink = BitPerfectAudioSink(outputs)
        sink.configure(format())
        assertTrue("nothing opens before audio arrives", outputs.opened.isEmpty())

        sink.play()
        assertTrue(sink.handleBuffer(pcm16(4), 1_000_000, 1))
        val transport = outputs.opened.single()
        assertTrue(transport.playing)
        val out = ByteBuffer.wrap(transport.bytes.toByteArray()).order(ByteOrder.LITTLE_ENDIAN)
        // 16-bit samples left-aligned into the 24-bit wire format.
        repeat(8) { index ->
            val sample = (out.get().toInt() and 255) or ((out.get().toInt() and 255) shl 8) or (out.get().toInt() shl 16)
            assertEquals(index shl 8, sample)
        }
        assertTrue(outputs.statuses.last().active)
        assertTrue(outputs.statuses.last().exact)
    }

    @Test
    fun positionFollowsFramesTheDeviceActuallyPlayed() {
        val outputs = FakeOutputs()
        val sink = BitPerfectAudioSink(outputs)
        sink.configure(format(rate = 48000))
        sink.play()
        assertEquals(AudioSink.CURRENT_POSITION_NOT_SET, sink.getCurrentPositionUs(false))
        sink.handleBuffer(pcm16(4800), 2_000_000, 1)
        assertEquals(2_000_000, sink.getCurrentPositionUs(false))
        outputs.opened.single().advance(2400)
        assertEquals(2_050_000, sink.getCurrentPositionUs(false))
    }

    @Test
    fun sameFormatContinuesGaplesslyOnOneTransport() {
        val outputs = FakeOutputs()
        val sink = BitPerfectAudioSink(outputs)
        sink.play()
        sink.configure(format())
        assertTrue(sink.handleBuffer(pcm16(441), 0, 1))
        // The next track: a new configure, same stream shape.
        sink.configure(format().buildUpon().setId("next").build())
        assertTrue(sink.handleBuffer(pcm16(441), 10_000, 1))
        assertEquals(1, outputs.opened.size)
        assertFalse(outputs.opened.single().stopped)
    }

    @Test
    fun formatChangeDrainsTheOldStreamBeforeReopening() {
        val outputs = FakeOutputs()
        val sink = BitPerfectAudioSink(outputs)
        sink.play()
        sink.configure(format(rate = 44100))
        assertTrue(sink.handleBuffer(pcm16(441), 0, 1))
        val first = outputs.opened.single()

        sink.configure(format(rate = 96000))
        val next = pcm16(960)
        assertFalse("must wait for the 44.1 kHz tail", sink.handleBuffer(next, 10_000, 1))
        assertTrue(first.stopped)
        assertEquals(1, outputs.opened.size)

        first.advance(441)
        assertTrue(sink.handleBuffer(next, 10_000, 1))
        assertTrue(first.released)
        assertEquals(96000, outputs.opened.last().sampleRate)
        assertEquals(10_000, sink.getCurrentPositionUs(false))
    }

    @Test
    fun endsOnlyOnceTheDeviceHasPlayedEverything() {
        val outputs = FakeOutputs()
        val sink = BitPerfectAudioSink(outputs)
        sink.play()
        sink.configure(format())
        sink.handleBuffer(pcm16(100), 0, 1)
        sink.playToEndOfStream()
        val transport = outputs.opened.single()
        assertTrue(transport.stopped)
        assertFalse(sink.isEnded())
        assertTrue(sink.hasPendingData())
        transport.advance(100)
        sink.getCurrentPositionUs(true)
        assertTrue(sink.isEnded())
    }

    @Test
    fun backpressureKeepsTheRemainderForTheNextCall() {
        val outputs = FakeOutputs()
        val sink = BitPerfectAudioSink(outputs)
        sink.play()
        sink.configure(format())
        val big = pcm16(20_000)
        assertFalse(sink.handleBuffer(big, 0, 1))
        val transport = outputs.opened.single()
        assertEquals(8192L, transport.written)
        transport.advance(8192)
        // Re-handed the same buffer, as the renderer does.
        while (!sink.handleBuffer(big, 0, 1)) transport.advance(8192)
        assertEquals(20_000L, transport.written)
        assertFalse(big.hasRemaining())
    }

    @Test
    fun flushFencesTheOldGenerationAndRestartsTheClock() {
        val outputs = FakeOutputs()
        val sink = BitPerfectAudioSink(outputs)
        sink.play()
        sink.configure(format())
        sink.handleBuffer(pcm16(441), 0, 1)
        sink.flush()
        assertEquals(AudioSink.CURRENT_POSITION_NOT_SET, sink.getCurrentPositionUs(false))
        sink.handleBuffer(pcm16(441), 30_000_000, 1)
        assertEquals(2, outputs.opened.size)
        assertTrue(outputs.opened.first().released)
        assertEquals(30_000_000, sink.getCurrentPositionUs(false))
    }

    @Test
    fun primedPcmRequestsDedicatedOutputAndTrimsAcrossBuffers() {
        val outputs = FakeOutputs().apply { dacBits = 16 }
        val sink = BitPerfectAudioSink(outputs)
        val decoded = format(rate = 48000, delay = 2).buildUpon().setEncoderPadding(1).build()
        assertTrue(sink.canAccept(decoded))
        sink.configure(decoded)
        sink.play()

        assertTrue(sink.handleBuffer(pcm16(1), 0, 1))
        assertTrue(sink.handleBuffer(pcm16(4, start = 2), 21, 1))
        sink.playToEndOfStream()

        val transport = outputs.opened.single()
        assertEquals(2L, transport.written)
        val pcm = ByteBuffer.wrap(transport.bytes.toByteArray()).order(ByteOrder.LITTLE_ENDIAN)
        for (sample in 4..7) assertEquals(sample, pcm.short.toInt())
    }

    @Test
    fun floatThatIsNotIntegerPcmIsReportedNotExact() {
        val outputs = FakeOutputs()
        val sink = BitPerfectAudioSink(outputs)
        sink.play()
        sink.configure(format(encoding = C.ENCODING_PCM_FLOAT))
        val buffer = ByteBuffer.allocateDirect(8).order(ByteOrder.LITTLE_ENDIAN).putFloat(0.1234567f).putFloat(-0.3f)
        buffer.flip()
        sink.handleBuffer(buffer, 0, 1)
        assertFalse(outputs.statuses.last().exact)
    }

    @Test
    fun directUsbVerifiesNative32BitOnlyAfterFramesAdvance() {
        val outputs = FakeOutputs().apply { driver = BitPerfectDriver.USB_DIRECT }
        val sink = BitPerfectAudioSink(outputs)
        sink.play()
        sink.configure(format(rate = 96000, encoding = C.ENCODING_PCM_32BIT))
        val pcm = ByteBuffer.allocateDirect(8).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(0x71234567).putInt(-0x71234567)
        pcm.flip()
        assertTrue(sink.handleBuffer(pcm, 0, 1))
        val transport = outputs.opened.single()
        assertFalse(outputs.statuses.last().dacOutputVerified)
        transport.advance(1)
        sink.getCurrentPositionUs(false)
        val status = outputs.statuses.last()
        assertTrue(status.dacOutputVerified)
        assertTrue(status.exact)
        assertEquals(32, status.validOutputBits)
        assertEquals(96000, status.sampleRateHz)
        assertEquals(2, status.channelCount)
        assertEquals(0x71234567, ByteBuffer.wrap(transport.bytes.toByteArray()).order(ByteOrder.LITTLE_ENDIAN).int)
    }

    @Test
    fun trackBeyondTheDacIsConvertedAndNotCalledBitPerfect() {
        val outputs = FakeOutputs().apply { dacRate = 48000; dacBits = 16 }
        val sink = BitPerfectAudioSink(outputs)
        sink.play()
        sink.configure(format(rate = 96000, encoding = C.ENCODING_PCM_24BIT))
        val frames = 9600
        val buffer = ByteBuffer.allocateDirect(frames * 6).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put(ByteArray(frames * 6))
        buffer.flip()
        assertTrue(sink.handleBuffer(buffer, 0, 1))
        sink.playToEndOfStream()

        val transport = outputs.opened.single()
        assertEquals(frames / 2L, transport.written)
        val status = outputs.statuses.last()
        assertTrue(status.dacLimited)
        assertFalse(status.exact)
        assertEquals(48000, status.sampleRateHz)
        assertEquals(16, status.outputBits)
        assertEquals(96000, status.sourceRateHz)
        assertEquals(24, status.sourceBits)

        // The clock runs at the DAC's rate: half the output frames is 50 ms of the track.
        transport.advance(2400)
        assertEquals(50_000, sink.getCurrentPositionUs(false))
        assertFalse(sink.isEnded())
        transport.advance(2400)
        sink.getCurrentPositionUs(true)
        assertTrue(sink.isEnded())
    }

    @Test
    fun trackTheDacCanTakeIsNotConverted() {
        val outputs = FakeOutputs().apply { dacRate = 44100; dacBits = 24 }
        val sink = BitPerfectAudioSink(outputs)
        sink.play()
        sink.configure(format(rate = 44100))
        sink.handleBuffer(pcm16(4), 0, 1)
        assertFalse(outputs.statuses.last().dacLimited)
        assertTrue(outputs.statuses.last().exact)
    }

    @Test
    fun failedOpenIsRaisedAsRecoverable() {
        val outputs = FakeOutputs().apply { failOpen = true }
        val sink = BitPerfectAudioSink(outputs)
        sink.configure(format())
        try {
            sink.handleBuffer(pcm16(10), 0, 1)
            fail("expected an initialization failure")
        } catch (error: AudioSink.InitializationException) {
            assertTrue(error.isRecoverable)
        }
    }

    @Test
    fun routeLossSurfacesAsRecoverableWriteError() {
        val outputs = FakeOutputs()
        val sink = BitPerfectAudioSink(outputs)
        sink.play()
        sink.configure(format())
        sink.handleBuffer(pcm16(10), 0, 1)
        outputs.opened.single().failOnWrite = true
        try {
            sink.handleBuffer(pcm16(10), 226, 1)
            fail("expected a write failure")
        } catch (error: AudioSink.WriteException) {
            assertTrue(error.isRecoverable)
        }
    }

    // ---- Idle release ---------------------------------------------------------------------

    @Test
    fun longPauseReleasesTheDeviceAndResumesAtTheSameFrame() {
        var now = 0L
        val outputs = FakeOutputs().apply { driver = BitPerfectDriver.USB_DIRECT }
        val sink = BitPerfectAudioSink(outputs) { now }
        sink.configure(format(rate = 48000))
        sink.play()
        assertTrue(sink.handleBuffer(pcm16(4800), 0, 1))
        val first = outputs.opened.single()
        first.advance(1200)
        sink.pause()

        // Paused, Media3 keeps offering buffers: taken while there is room, the device kept open.
        now = BitPerfectAudioSink.IDLE_RELEASE_MS - 1
        val more = pcm16(4800, start = 9600)
        assertFalse(sink.handleBuffer(more, 100_000, 1))
        assertFalse(first.released)

        now = BitPerfectAudioSink.IDLE_RELEASE_MS
        assertFalse(sink.handleBuffer(more, 100_000, 1))
        assertTrue(first.released)
        assertEquals(1, outputs.releases)
        assertEquals(1, outputs.opened.size)
        assertTrue(sink.hasPendingData())
        assertFalse(sink.isEnded())

        sink.play()
        // The kept 8192 frames fill the new device; the 208 converted after them wait.
        assertFalse(sink.handleBuffer(more, 100_000, 1))
        val second = outputs.opened.last()
        assertEquals(2, outputs.opened.size)
        assertTrue(second.playing)
        assertEquals(25_000, sink.getCurrentPositionUs(false))
        // The new device starts with exactly what the old one had not played.
        val kept = first.bytes.toByteArray().copyOfRange(1200 * first.frameBytes, first.bytes.size())
        assertTrue(kept.contentEquals(second.bytes.toByteArray()))

        second.advance(2400)
        assertTrue(sink.handleBuffer(more, 100_000, 1))
        assertEquals(8192L + 208, second.written)
        assertEquals(75_000, sink.getCurrentPositionUs(false))
    }

    @Test
    fun anotherAppTakingTheAudioReleasesTheDacQuickly() {
        var now = 0L
        val wakes = mutableListOf<Pair<Long, () -> Unit>>()
        val fake = FakeOutputs().apply { driver = BitPerfectDriver.USB_DIRECT }
        var taken = false
        val outputs = object : BitPerfectOutputs by fake {
            override fun audioTakenByAnotherApp() = taken
        }
        val sink = BitPerfectAudioSink(outputs, { delay, check -> wakes += delay to check }) { now }
        sink.configure(format())
        sink.play()
        sink.handleBuffer(pcm16(441), 0, 1)
        sink.pause()
        taken = true
        now = BitPerfectAudioSink.FOCUS_RELEASE_MS - 1
        sink.tick()
        assertFalse(fake.opened.single().released)

        now = wakes.first().first
        wakes.first().second()
        assertTrue(fake.opened.single().released)
    }

    @Test
    fun aReleasedDacIsClaimedOnlyOnceTheAudioStaysOurs() {
        var now = 0L
        val fake = FakeOutputs().apply { driver = BitPerfectDriver.USB_DIRECT }
        var taken = false
        val outputs = object : BitPerfectOutputs by fake {
            override fun audioTakenByAnotherApp() = taken
        }
        val sink = BitPerfectAudioSink(outputs) { now }
        sink.configure(format())
        sink.play()
        sink.handleBuffer(pcm16(441), 0, 1)
        sink.pause()
        taken = true
        now = BitPerfectAudioSink.FOCUS_RELEASE_MS
        sink.tick()

        // The audio returns, and is taken again inside the wait.
        taken = false
        sink.play()
        now += BitPerfectAudioSink.RECLAIM_DELAY_MS - 1
        assertFalse(sink.handleBuffer(pcm16(441), 10_000, 1))
        sink.pause()
        now += 10
        sink.tick()
        assertEquals(1, fake.opened.size)

        sink.play()
        sink.flush()
        assertFalse(sink.handleBuffer(pcm16(441), 10_000, 1))
        now += BitPerfectAudioSink.RECLAIM_DELAY_MS
        sink.handleBuffer(pcm16(441), 10_000, 1)
        assertEquals(2, fake.opened.size)
    }

    @Test
    fun aListenersPlayClaimsAReleasedDacAtOnce() {
        var now = 0L
        val fake = FakeOutputs().apply { driver = BitPerfectDriver.USB_DIRECT }
        var taken = false
        var presses = 0
        val outputs = object : BitPerfectOutputs by fake {
            override fun audioTakenByAnotherApp() = taken
            override fun listenerActions() = presses
        }
        val sink = BitPerfectAudioSink(outputs) { now }
        sink.configure(format())
        sink.play()
        sink.handleBuffer(pcm16(441), 0, 1)
        sink.pause()
        taken = true
        now = BitPerfectAudioSink.FOCUS_RELEASE_MS
        sink.tick()

        taken = false
        presses++
        sink.play()
        sink.handleBuffer(pcm16(441), 10_000, 1)
        assertEquals(2, fake.opened.size)
    }

    @Test
    fun directPcmOutputIsNeverReleasedIdle() {
        var now = 0L
        val outputs = FakeOutputs().apply { driver = BitPerfectDriver.DIRECT_PCM }
        val sink = BitPerfectAudioSink(outputs) { now }
        sink.configure(format())
        sink.play()
        sink.handleBuffer(pcm16(441), 0, 1)
        sink.pause()
        now = 10 * BitPerfectAudioSink.IDLE_RELEASE_MS
        sink.handleBuffer(pcm16(441), 10_000, 1)
        assertFalse(outputs.opened.single().released)
    }

    @Test
    fun androidMixerOutputReleasesWhenIdleOrFocusTaken() {
        var now = 0L
        var taken = false
        val fake = FakeOutputs().apply { driver = BitPerfectDriver.ANDROID_MIXER }
        val outputs = object : BitPerfectOutputs by fake {
            override fun audioTakenByAnotherApp() = taken
        }
        val sink = BitPerfectAudioSink(outputs) { now }
        sink.configure(format())
        sink.play()
        sink.handleBuffer(pcm16(441), 0, 1)
        sink.pause()
        taken = true
        now = BitPerfectAudioSink.FOCUS_RELEASE_MS
        sink.tick()
        assertTrue(fake.opened.single().released)
    }

    @Test
    fun failoverTimeoutNotifiesOutputsBeforeLatchingFinalFailure() {
        var now = 0L
        var timeouts = 0
        val fake = FakeOutputs().apply {
            driver = BitPerfectDriver.USB_DIRECT
            pendingNormal = true
        }
        val outputs = object : BitPerfectOutputs by fake {
            override fun open(sampleRate: Int, channels: Int, sourceBits: Int, requester: Any): BitPerfectTransport =
                throw BitPerfectTransportException("warming", kind = FailureKind.FORMAT_REJECTED, awaitsHandback = true)
            override fun onFailoverTimeout(sampleRate: Int, channels: Int, sourceBits: Int, requester: Any) {
                timeouts++
            }
        }
        val sink = BitPerfectAudioSink(outputs) { now }
        sink.configure(format())
        sink.play()
        assertFalse(sink.handleBuffer(pcm16(441), 0, 1))
        now = BitPerfectAudioSink.FAILOVER_LIMIT_MS
        sink.tick()
        assertEquals(1, timeouts)
        assertNotNull(sink.pendingFailure())
    }

    @Test
    fun seekDuringALongPauseReopensOnlyAtPlay() {
        var now = 0L
        val outputs = FakeOutputs().apply { driver = BitPerfectDriver.AAUDIO_EXCLUSIVE }
        val sink = BitPerfectAudioSink(outputs) { now }
        sink.configure(format())
        sink.play()
        sink.handleBuffer(pcm16(441), 0, 1)
        sink.pause()
        now = BitPerfectAudioSink.IDLE_RELEASE_MS
        sink.handleBuffer(pcm16(441), 10_000, 1)
        assertTrue(outputs.opened.single().released)

        sink.flush()
        val seeked = pcm16(441)
        assertFalse(sink.handleBuffer(seeked, 60_000_000, 1))
        assertEquals(1, outputs.opened.size)

        sink.play()
        assertTrue(sink.handleBuffer(seeked, 60_000_000, 1))
        assertEquals(2, outputs.opened.size)
        assertEquals(441L, outputs.opened.last().written)
        assertEquals(60_000_000, sink.getCurrentPositionUs(false))
    }

    @Test
    fun newTrackAfterIdleReleaseIsAcceptedWhilePaused() {
        var now = 0L
        val outputs = FakeOutputs().apply { driver = BitPerfectDriver.AAUDIO_EXCLUSIVE }
        val sink = BitPerfectAudioSink(outputs) { now }
        sink.configure(format())
        sink.play()
        sink.handleBuffer(pcm16(441), 0, 1)
        sink.pause()
        now = BitPerfectAudioSink.IDLE_RELEASE_MS
        sink.handleBuffer(pcm16(441), 10_000, 1)
        assertTrue(outputs.opened.single().released)

        // A new track while still paused: the player needs it accepted to reach READY.
        sink.flush()
        sink.configure(format())
        assertTrue(sink.handleBuffer(pcm16(441), 0, 1))
        assertEquals(2, outputs.opened.size)
    }
}
