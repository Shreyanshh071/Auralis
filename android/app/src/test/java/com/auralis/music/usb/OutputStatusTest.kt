package com.auralis.music.data.service.usb

import androidx.media3.common.C
import com.auralis.music.data.service.PcmSpec
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test

class OutputStatusTest {
    private val exact = DirectState(
        input = PcmSpec(44100, 2, C.ENCODING_PCM_24BIT),
        wire = UsbDescriptors.OutputFormat(44100, 2, 24, 4, UsbDescriptors.Encoding.PCM),
        status = BitPerfectOutput.Status(sourceBits = 24, dacOutputVerified = true)
    )

    @Test fun savedVolumeCannotUnmuteOrExceedStartupCap() {
        assertEquals(0f, DacMemory.startLevel(0f), 0f)
        assertEquals(0.25f, DacMemory.startLevel(0.25f), 0f)
        assertEquals(0.4f, DacMemory.startLevel(1f), 0f)
        assertEquals(0.4f, DacMemory.startLevel(null), 0f)
    }

    @Test fun verdictRequiresConfirmation() {
        assertTrue(exact.verdict(24, "FLAC").startsWith("Exact"))
        assertFalse(exact.copy(status = exact.status.copy(dacOutputVerified = false)).verdict(24, "FLAC").startsWith("Exact"))
    }

    @Test fun noExactClaimAfterConversionOrGain() {
        for (status in listOf(exact.status.copy(dacLimited = true), exact.status.copy(appliedGain = 0.5f))) {
            assertFalse(exact.copy(status = status).verdict(24, "FLAC").startsWith("Exact"))
        }
        assertFalse(exact.copy(exact = false).verdict(24, "FLAC").startsWith("Exact"))
        assertFalse(exact.verdict(32, "FLAC").startsWith("Exact"))
        assertFalse(exact.verdict(null, "DSD64").startsWith("Exact"))
    }

    @Test fun dsfStereoBlockAndDecimation() {
        val header = ByteBuffer.allocate(40).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(1).putInt(0).putInt(2).putInt(2).putInt(2822400).putInt(1)
            .putLong(32768).putInt(4096).putInt(0).array()
        val format = DsdHeaders.dsf(header, 92L, 8192L)
        assertEquals(176400, format.pcmRate)
        assertEquals(2048L, format.pcmFrames)
        assertTrue(runCatching { DsdHeaders.dsf(header, 92L, 8191L) }.isFailure)
    }
}
