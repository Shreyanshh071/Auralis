package com.auralis.music

import com.auralis.music.data.service.OutputState
import com.auralis.music.data.service.PcmSpec
import com.auralis.music.data.service.outputChanges
import org.junit.Assert.*
import org.junit.Test

class AudioOutputPolicyTest {
    private val pcm = PcmSpec(44100, 2, 2)
    private fun reason(input: PcmSpec? = pcm, out: PcmSpec = pcm, bits: Int? = 16,
                       unity: Boolean = true, tempo: Boolean = true, skip: Boolean = false) =
        outputChanges(input, out, 44100, bits, 2, unity, if (tempo) 1f else 1.25f, 1f, skip, false).firstOrNull()

    @Test fun matchingPcmDoesNotHideALostUsbPreference() {
        val wired = OutputState(decoded = pcm, sink = pcm, bypass = true)
        assertEquals("PCM format preserved to AudioTrack", wired.pipelineSummary)
        val lost = wired.copy(usb = true, usbDevice = 42, routeId = 42, bypass = false,
            status = "USB preference lost")
        assertEquals(lost.status, lost.pipelineSummary)
        assertEquals("USB preference confirmed", lost.copy(usbConfirmed = true).pipelineSummary)
        assertEquals("Waiting for playback", OutputState(usbDevice = 42).pipelineSummary)
    }

    @Test fun reportsConcurrentChangesEvenWhenStudioIsBypassed() {
        val changes = outputChanges(pcm, pcm.copy(rate = 48000), 44100, 24, 2,
            false, 1.25f, .9f, true, true)
        assertEquals(7, changes.size)
        assertTrue(changes.contains("Sample rate changed"))
        assertTrue(changes.contains("PCM depth conversion"))
    }

    @Test fun matchingPcmCanRequestMixer() {
        assertNull(reason())
        assertNull(reason(bits = null))
    }

    @Test fun conversionAndMissingDataBlockRequests() {
        assertNotNull(reason(input = null))
        assertNotNull(reason(out = pcm.copy(rate = 48000)))
        assertNotNull(reason(out = pcm.copy(channels = 1)))
        assertNotNull(reason(input = pcm.copy(encoding = 4)))
        assertNotNull(reason(bits = 24))
    }

    @Test fun playbackChangesBlockRequests() {
        assertNotNull(reason(unity = false))
        assertNotNull(reason(tempo = false))
        assertNotNull(reason(skip = true))
    }
    @Test fun bypassPreservesSamplesAndRestoresProcessing() {
        val fx = com.auralis.music.studio.AudioFxService()
        fx.settings = fx.settings.copy(clarity = fx.settings.clarity.copy(enabled = true))
        var bypass = true
        val processor = com.auralis.music.studio.StudioProcessor(fx) { bypass }
        processor.configure(androidx.media3.common.audio.AudioProcessor.AudioFormat(44100, 2, 2))
        processor.flush()
        val samples = ByteArray(4096) { (it * 31).toByte() }
        fun render(): ByteArray {
            val input = java.nio.ByteBuffer.allocateDirect(samples.size).order(java.nio.ByteOrder.nativeOrder())
            input.put(samples).flip()
            processor.queueInput(input)
            val out = processor.output
            return ByteArray(out.remaining()).also { out.get(it) }
        }
        assertArrayEquals(samples, render())
        bypass = false
        assertFalse(samples.contentEquals(render()))
        bypass = true
        assertArrayEquals(samples, render())
        fx.settings = fx.settings.copy(volume = 0.25f)
        assertFalse(samples.contentEquals(render()))
    }
}
