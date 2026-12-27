package com.auralis.music

import androidx.media3.common.C
import com.auralis.music.data.service.PcmSpec
import com.auralis.music.data.service.usb.BitPerfectPcm
import com.auralis.music.data.service.usb.UsbDescriptors
import com.auralis.music.data.service.usb.usbPlans
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test

class DirectUsbTest {
    private fun usbPlans(device: UsbDescriptors.Device, pcm: PcmSpec, preferred: Int?) =
        usbPlans(device, pcm.rate, pcm.channels, requireNotNull(BitPerfectPcm.sourceBits(pcm.encoding)), preferred, false)

    private val mode = UsbDescriptors.Alternate(
        channels = 2, bits = 24, subslot = 4, pcm = true, rates = listOf(44100 to 44100),
        endpoints = listOf(UsbDescriptors.Endpoint(1, 9, 512, 1))
    )
    private val dac = UsbDescriptors.Device(alternates = listOf(mode.copy(bits = 32), mode,
        mode.copy(bits = 16, subslot = 2)))
    private val pcm = PcmSpec(44100, 2, C.ENCODING_PCM_24BIT)

    @Test fun parsesPackedUac1At44100() {
        val descriptors = byteArrayOf(
            9, 4, 1, 1, 1, 1, 2, 0, 0,
            7, 36, 1, 1, 0, 1, 0,
            11, 36, 2, 1, 2, 3, 24, 1, 68, -84, 0,
            7, 5, 1, 9, 0, 2, 1
        )
        val plan = usbPlans(UsbDescriptors.parse(descriptors), pcm, null).single()
        assertEquals(3, plan.format.subslot)
        assertEquals(44100, plan.format.sampleRate)
        assertEquals(24, plan.format.bits)
    }

    @Test fun parsesUac2ClockAnd32BitPcm() {
        val descriptors = byteArrayOf(
            9, 4, 0, 0, 0, 1, 1, 32, 0,
            8, 36, 10, 5, 3, 7, 0, 0,
            17, 36, 2, 1, 1, 1, 0, 5, 2, 0, 0, 0, 0, 0, 0, 0, 0,
            9, 4, 1, 1, 1, 1, 2, 32, 0,
            16, 36, 1, 1, 0, 1, 1, 0, 0, 0, 2, 0, 0, 0, 0, 0,
            6, 36, 2, 1, 4, 32,
            7, 5, 1, 9, 0, 2, 1
        )
        val plan = usbPlans(UsbDescriptors.parse(descriptors), pcm.copy(rate = 96000), 32).single()
        assertEquals(5, plan.alternate.clock)
        assertEquals(32, plan.format.bits)
        assertEquals(96000, plan.format.sampleRate)
    }

    @Test fun choosesSmallestLosslessMode() {
        assertEquals(listOf(24, 32), usbPlans(dac, pcm, null).map { it.format.bits })
        assertEquals(4, usbPlans(dac, pcm, 24).single().format.subslot)
        assertEquals(32, usbPlans(dac, pcm, 32).single().format.bits)
        assertEquals(16, usbPlans(dac, pcm.copy(encoding = C.ENCODING_PCM_16BIT), null).first().format.bits)
    }

    @Test fun refusesResamplingRemixingAndUnsupportedDepth() {
        assertTrue(usbPlans(dac, pcm.copy(rate = 48000), null).isEmpty())
        assertTrue(usbPlans(dac, pcm.copy(channels = 1), null).isEmpty())
        assertTrue(usbPlans(dac.copy(alternates = listOf(mode)), pcm, 32).isEmpty())
    }

    @Test fun refusesTruncation() {
        assertTrue(usbPlans(dac, pcm.copy(encoding = C.ENCODING_PCM_32BIT), 24).isEmpty())
        assertEquals(24, usbPlans(dac, 44100, 2, 32, 24, true).single().format.bits)
    }

    @Test(expected = UsbDescriptors.MalformedDescriptorException::class)
    fun malformedDescriptors() {
        UsbDescriptors.parse(byteArrayOf(9, 4, 1))
    }

    private fun pack(data: ByteArray, encoding: Int, bits: Int): ByteArray {
        val dst = ByteBuffer.allocate(data.size / BitPerfectPcm.bytesPerSample(encoding) * (bits / 8))
        assertTrue(BitPerfectPcm.convert(ByteBuffer.wrap(data), encoding, 1, bits, dst))
        assertFalse(dst.hasRemaining())
        return dst.array()
    }

    @Test fun widensWithoutChangingAmplitude() {
        val src = byteArrayOf(1, -128, -1, 127)
        assertArrayEquals(byteArrayOf(0, 1, -128, 0, -1, 127), pack(src, C.ENCODING_PCM_16BIT, 24))
        assertArrayEquals(byteArrayOf(0, 0, 1, -128, 0, 0, -1, 127), pack(src, C.ENCODING_PCM_16BIT, 32))
    }

    @Test fun preservesSigned24In32AndAll32Bits() {
        val src = byteArrayOf(7, 3, -128, -1, -1, 127)
        val padded = byteArrayOf(0, 7, 3, -128, 0, -1, -1, 127)
        assertArrayEquals(padded, pack(src, C.ENCODING_PCM_24BIT, 32))
        val full = byteArrayOf(1, 2, 3, -128, -1, -1, -1, 127)
        assertArrayEquals(full, pack(full, C.ENCODING_PCM_32BIT, 32))
    }

    @Test fun reconstructsFloat24AndFlagsRounding() {
        val src = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
            .putFloat(-1f).putFloat(1f / 8388608).putFloat(8388607f / 8388608)
        assertArrayEquals(byteArrayOf(0, 0, -128, 1, 0, 0, -1, -1, 127),
            pack(src.array(), C.ENCODING_PCM_FLOAT, 24))
        src.clear()
        src.putFloat(0.1f).flip()
        assertFalse(BitPerfectPcm.convert(src, C.ENCODING_PCM_FLOAT, 1, 24, ByteBuffer.allocate(3)))
    }
}
