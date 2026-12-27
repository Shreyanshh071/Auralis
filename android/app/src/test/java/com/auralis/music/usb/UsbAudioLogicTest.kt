// Adapted for Auralis from ReChord 5c30c556. See assets/usb-notices.txt.
/*
 * Copyright (C) 2026 BitChord Project
 *
 * Adapted from Mornye (https://github.com/mornyeapp/Mornye),
 * rust_backend/crates/mobile/src/usb_audio/{descriptors,volume}.rs tests,
 * Copyright 2026 zarzet.
 *
 * SPDX-License-Identifier: LGPL-3.0-only
 */
package com.auralis.music.data.service.usb

import com.auralis.music.data.service.usb.UsbDescriptors.Alternate
import com.auralis.music.data.service.usb.UsbDescriptors.Device
import com.auralis.music.data.service.usb.UsbDescriptors.Encoding
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class UsbAudioLogicTest {

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    // ---- Descriptors ----------------------------------------------------------------------

    @Test
    fun parsesUac1FixedRateHeadsetWithoutClockControls() {
        val raw = bytes(
            9, 4, 0, 0, 0, 1, 1, 0, 0, 9, 4, 1, 1, 1, 1, 2, 0, 0, 7, 0x24, 1, 1, 1, 1, 0, 11, 0x24,
            2, 1, 2, 2, 16, 1, 0x80, 0xbb, 0, 9, 5, 1, 0x0d, 192, 0, 1, 0, 0, 7, 0x25, 1, 0, 0, 0,
            0,
        )
        val device = UsbDescriptors.parse(raw)
        val matches = UsbDescriptors.formats(device, 48000, 2, 16, dsd = false, dop = false)
        assertEquals(1, matches.size)
        val a = matches[0].first
        assertEquals(1, a.interface_)
        assertFalse(a.endpoints[0].rateControl)
        assertEquals(1, a.endpoints[0].address)
        assertEquals(192, a.endpoints[0].maxPacket)
        assertEquals(1, a.endpoints[0].interval)
        assertEquals(0x0d, a.endpoints[0].attributes)
        assertEquals(0, a.endpoints[0].syncAddress)
        assertTrue(UsbDescriptors.formats(device, 44100, 2, 16, dsd = false, dop = false).isEmpty())
        // Fixed at 48 kHz with no rate control: a plan only for exactly that rate.
        assertNotNull(UsbDescriptors.plan(a, matches[0].second))
    }

    @Test
    fun resolvesUac2TerminalClockAndExplicitFeedback() {
        val raw = bytes(
            9, 4, 2, 0, 0, 1, 1, 0x20, 0, 17, 0x24, 2, 7, 1, 1, 0, 9, 2, 3, 0, 0, 0, 0, 0, 0, 0, 9,
            4, 3, 1, 2, 1, 2, 0x20, 0, 16, 0x24, 1, 7, 0, 1, 1, 0, 0, 0, 2, 3, 0, 0, 0, 0, 6, 0x24,
            2, 1, 4, 24, 7, 5, 1, 5, 0, 4, 1, 7, 5, 0x81, 0x11, 4, 0, 4,
        )
        val device = UsbDescriptors.parse(raw)
        val matches = UsbDescriptors.formats(device, 96000, 2, 24, dsd = false, dop = false)
        assertEquals(1, matches.size)
        assertEquals(2, matches[0].first.control)
        assertEquals(9, matches[0].first.clock)
        assertEquals(0x81, matches[0].first.endpoints[1].address)
        assertEquals(4, matches[0].second.subslot)
        assertTrue(UsbDescriptors.formats(device, 96000, 2, 32, dsd = false, dop = false).isEmpty())
        val plan = UsbDescriptors.plan(matches[0].first, matches[0].second)!!
        assertEquals(1, plan.data.address)
        assertEquals(0x81, plan.feedback!!.address)
    }

    @Test
    fun untrustedDescriptorsAreBounded() {
        for (data in listOf(bytes(0, 4), bytes(9, 4, 0), bytes(1), ByteArray(18) { -1 })) {
            try {
                UsbDescriptors.parse(data)
                fail("accepted malformed descriptor")
            } catch (_: UsbDescriptors.MalformedDescriptorException) {
            }
        }
        assertTrue(UsbDescriptors.parse(ByteArray(0)).alternates.isEmpty())
    }

    @Test
    fun unknownDsdDeviceRequiresExplicitDop() {
        val a = Alternate(uac2 = true, clock = 1, channels = 2, bits = 24, subslot = 3, pcm = true)
        val device = Device(alternates = listOf(a))
        assertTrue(UsbDescriptors.formats(device, 2822400, 2, 1, dsd = true, dop = false).isEmpty())
        val f = UsbDescriptors.formats(device, 2822400, 2, 1, dsd = true, dop = true)
        assertEquals(176400, f[0].second.sampleRate)
        assertEquals(Encoding.DOP, f[0].second.encoding)
        assertTrue(UsbDescriptors.formats(device, 96000, 2, 32, dsd = false, dop = false).isEmpty())
    }

    @Test
    fun nativeRequiresExactFirmwareAndAltsetting() {
        val a = Alternate(uac2 = true, alternate = 2, clock = 1, channels = 2, subslot = 4, bits = 32, pcm = true)
        val device = Device(vendor = 0x16d0, product = 0x071a, revision = 0x0199, alternates = listOf(a))
        assertEquals(Encoding.DSD_LE, UsbDescriptors.formats(device, 2822400, 2, 1, dsd = true, dop = false)[0].second.encoding)
        assertTrue(UsbDescriptors.formats(device.copy(revision = 0x100), 2822400, 2, 1, dsd = true, dop = false).isEmpty())
    }

    @Test
    fun implicitFeedbackIsPlanned() {
        val a = Alternate(
            uac2 = true,
            clock = 1,
            channels = 2,
            bits = 24,
            subslot = 4,
            pcm = true,
            // Asynchronous OUT endpoint (sync type 1) with no explicit feedback endpoint.
            endpoints = listOf(UsbDescriptors.Endpoint(address = 1, attributes = 0x05, maxPacket = 512, interval = 1)),
        )
        val format = UsbDescriptors.formats(Device(alternates = listOf(a)), 96000, 2, 24, dsd = false, dop = false)
        val plan = UsbDescriptors.plan(format[0].first, format[0].second)
        assertNotNull(plan)
        assertNull(plan!!.feedback)
    }

    @Test
    fun ignoresAdditionalUsbConfigurations() {
        val raw = bytes(
            // Configuration 1 + UAC1 streaming alt
            9, 2, 0, 0, 1, 1, 0, 0x80, 50,
            9, 4, 0, 0, 0, 1, 1, 0, 0,
            9, 4, 1, 1, 1, 1, 2, 0, 0,
            7, 0x24, 1, 1, 1, 1, 0,
            11, 0x24, 2, 1, 2, 2, 16, 1, 0x80, 0xbb, 0,
            9, 5, 1, 0x0d, 192, 0, 1, 0, 0,
            // Configuration 2 (should be ignored without throwing)
            9, 2, 0, 0, 1, 2, 0, 0x80, 50,
        )
        val device = UsbDescriptors.parse(raw)
        assertEquals(1, UsbDescriptors.formats(device, 48000, 2, 16, dsd = false, dop = false).size)
    }

    @Test
    fun resolvesUac2ClockSelectorAndMultiplier() {
        val raw = bytes(
            9, 4, 2, 0, 0, 1, 1, 0x20, 0,
            // Clock Source id=11 (subtype 0x0A, len=8)
            8, 0x24, 0x0a, 11, 1, 1, 0, 0,
            // Clock Multiplier id=10 (subtype 0x0C, len=7, bCSourceID=11)
            7, 0x24, 0x0c, 10, 11, 0, 0,
            // Clock Selector id=9 (subtype 0x0B, len=7, bNrInPins=1, baCSourceID[0]=10)
            7, 0x24, 0x0b, 9, 1, 10, 0,
            // Input Terminal id=7 (subtype 2, bCSourceID=9)
            17, 0x24, 2, 7, 1, 1, 0, 9, 2, 3, 0, 0, 0, 0, 0, 0, 0,
            // AS interface 3 alt 1
            9, 4, 3, 1, 1, 1, 2, 0x20, 0,
            16, 0x24, 1, 7, 0, 1, 1, 0, 0, 0, 2, 3, 0, 0, 0, 0,
            6, 0x24, 2, 1, 4, 24,
            7, 5, 1, 5, 0, 4, 1,
        )
        val device = UsbDescriptors.parse(raw)
        val matches = UsbDescriptors.formats(device, 96000, 2, 24, dsd = false, dop = false)
        assertEquals(1, matches.size)
        assertEquals(11, matches[0].first.clock)
        // One pin: a refused write is tolerated. The multiplier means the clock's own rates say nothing.
        assertEquals(listOf(UsbDescriptors.ClockSelector(9, 1, singlePin = true)), matches[0].first.selectors)
        assertTrue(matches[0].first.multiplied)
    }

    // ---- Volume ---------------------------------------------------------------------------

    /** UAC2 control at one level, ranging -96..0 dB in 1 dB steps. */
    private class Fake(var db: Int, val mismatch: Boolean = false) : UsbControl {
        override fun transfer(input: Boolean, request: Int, value: Int, index: Int, data: ByteArray) {
            if (!input) {
                if (!mismatch) db = (data[0].toInt() and 255) or (data[1].toInt() shl 8)
            } else if (request == 2) {
                val range = bytes(1, 0, 0, 0xa0, 0, 0, 0, 1)
                range.copyInto(data, 0, 0, data.size)
            } else {
                data[0] = db.toByte()
                data[1] = (db shr 8).toByte()
            }
        }

        private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }
    }

    private val master = UsbVolume.Feature(unit = 2, interface_ = 0, uac2 = true, channels = listOf(0))

    @Test
    fun startupPreservesExistingLevelAndRoundsDownOnSet() {
        val io = Fake(0)
        val volume = UsbVolume.Volume.open(io, master)
        assertEquals(0.0, volume.snapshot.currentDb, 0.0)
        assertEquals(-26.0, volume.set(io, -25.2).currentDb, 0.0)
        io.db = -70 * 256
        assertEquals(-70.0, UsbVolume.Volume.open(io, master).snapshot.currentDb, 0.0)
    }

    /** The attenuator lives in the DAC: closing the stream hands it to Android's volume. */
    @Test
    fun releaseNeverRaisesLevelsOrRestoresSilentChannels() {
        class Stereo(val levels: IntArray) : UsbControl {
            override fun transfer(input: Boolean, request: Int, value: Int, index: Int, data: ByteArray) {
                val channel = (value and 255) - 1
                if (!input) {
                    levels[channel] = (data[0].toInt() and 255) or (data[1].toInt() shl 8)
                } else if (request == 2) {
                    byteArrayOf(1, 0, 0, 0xa0.toByte(), 0, 0, 0, 1).copyInto(data, 0, 0, data.size)
                } else {
                    data[0] = levels[channel].toByte()
                    data[1] = (levels[channel] shr 8).toByte()
                }
            }
        }
        val io = Stereo(intArrayOf(0, Short.MIN_VALUE.toInt()))
        val volume = UsbVolume.Volume.open(io, UsbVolume.Feature(2, 0, true, listOf(1, 2)))
        volume.set(io, -12.0)
        assertEquals(-12 * 256, io.levels[0])
        volume.release(io)
        assertEquals(-12 * 256, io.levels[0])
        assertEquals(Short.MIN_VALUE.toInt(), io.levels[1])
        // Where Android cannot set the volume, the DAC stops short of full.
        volume.release(io, 0.6f)
        assertTrue(io.levels[0] < 0)
        assertEquals(Short.MIN_VALUE.toInt(), io.levels[1])
        volume.release(io)

        // Starting raises a quiet channel too, and leaves a silent one silent.
        volume.set(io, -90.0)
        assertEquals(0.4f, volume.start(io, 0.4f, fallback = 0.4f))
        assertEquals(-48 * 256, io.levels[0])
        assertEquals(Short.MIN_VALUE.toInt(), io.levels[1])
    }

    @Test
    fun aLevelTheDacRefusesFallsBackOnceToTheStartingLevel() {
        var writes = 0
        val io = Fake(0)
        val refusesFirst = UsbControl { input, request, value, index, data ->
            if (!input && writes++ == 0) error("refused")
            io.transfer(input, request, value, index, data)
        }
        val volume = UsbVolume.Volume.open(refusesFirst, master)
        assertEquals(0.4f, volume.start(refusesFirst, 0.9f, fallback = 0.4f))
        assertEquals(2, writes)

        writes = 0
        val refusesAll = UsbControl { input, request, value, index, data ->
            if (!input) { writes++; error("refused") }
            io.transfer(input, request, value, index, data)
        }
        runCatching { volume.start(refusesAll, 0.9f, fallback = 0.4f) }.onSuccess { fail("expected a refusal") }
        assertEquals(2, writes)
    }

    @Test
    fun failedReadbackCannotReportSafeVolume() {
        val io = Fake(0, mismatch = true)
        var settles = 0
        val volume = UsbVolume.Volume.open(io, master, settle = { settles++ })
        try {
            volume.set(io, -20.0)
            fail("expected a read-back failure")
        } catch (error: IllegalStateException) {
            val msg = error.message.orEmpty()
            assertEquals(1, settles)
            assertTrue(msg.contains("ch=0"))
            assertTrue(msg.contains("target="))
            assertTrue(msg.contains("actual="))
            assertTrue(msg.contains("min="))
            assertTrue(msg.contains("max="))
        }
    }

    @Test
    fun targetJustBelowMinClampsInsteadOfThrowing() {
        val io = Fake(0)
        val volume = UsbVolume.Volume.open(io, master, settle = {})
        // Simulate floating-point floor landing 1 unit below channel min (-96 * 256).
        val snapshot = volume.setTargets(io, listOf(-96 * 256 - 1))
        assertEquals(-96.0, snapshot.currentDb, 0.0)
        assertEquals(-96 * 256, io.db)
    }

    @Test
    fun slowSettlingReadbackSucceedsAfterSingleSettle() {
        var settled = false
        var actual = 0
        var pending = 0
        var settles = 0
        val io = UsbControl { input, request, _, _, data ->
            if (!input) {
                pending = (data[0].toInt() and 255) or (data[1].toInt() shl 8)
                settled = false
            } else if (request == 2) {
                bytes(1, 0, 0, 0xa0, 0, 0, 0, 1).copyInto(data, 0, 0, data.size)
            } else {
                val value = if (settled) pending else actual
                data[0] = value.toByte()
                data[1] = (value shr 8).toByte()
            }
        }
        val volume = UsbVolume.Volume.open(io, master, settle = {
            settles++
            settled = true
            actual = pending
        })
        val snap = volume.set(io, -24.0)
        assertEquals(1, settles)
        assertEquals(-24.0, snap.currentDb, 0.0)
    }

    @Test
    fun restoreRetriesOnceAfterClockSwitchTransientFailure() {
        var writes = 0
        var settles = 0
        val io = Fake(-12 * 256)
        val flaky = UsbControl { input, request, value, index, data ->
            if (!input && writes++ == 0) error("clock busy")
            io.transfer(input, request, value, index, data)
        }
        val volume = UsbVolume.Volume.open(flaky, master, settle = { settles++ })
        val snap = volume.restore(flaky, listOf(-18 * 256))
        assertEquals(1, settles)
        assertEquals(2, writes)
        assertEquals(-18.0, snap.currentDb, 0.0)
    }

    @Test
    fun openVolumeCachesHardwareRejectionPerAttachmentAndCapsSoftwareVolume() {
        val deviceId = 90_123
        UsbDirectTransport.clearDeviceSession(deviceId)
        try {
            var transfers = 0
            val rejecting = UsbControl { input, request, value, index, data ->
                transfers++
                Fake(0, mismatch = true).transfer(input, request, value, index, data)
            }
            val notes = mutableListOf<String>()
            val saved: (com.auralis.music.data.service.usb.VolumeKind) -> Float? = { kind ->
                if (kind == com.auralis.music.data.service.usb.VolumeKind.DIRECT_SOFTWARE) 0.72f else 0.50f
            }

            // First open: probes hardware volume, fails safely, logs 1 recordUsb note, caps startup at 0.40f software volume.
            val first = UsbDirectTransport.openVolume(
                deviceId = deviceId,
                usbIds = "20b1:301f",
                feature = master,
                control = rejecting,
                savedLevel = saved,
                settle = {},
                recordDiagnostic = notes::add,
            )
            assertNull(first.control)
            assertEquals(0.4f, first.startLevel, 0.0001f)
            assertEquals(1, notes.size)
            assertTrue(notes.single().contains("20b1:301f"))

            // Second open (e.g. uncached song resolution): skips hardware probe completely, caps startup at 0.40f, zero new notes.
            transfers = 0
            val second = UsbDirectTransport.openVolume(
                deviceId = deviceId,
                usbIds = "20b1:301f",
                feature = master,
                control = rejecting,
                savedLevel = saved,
                settle = {},
                recordDiagnostic = notes::add,
            )
            assertNull(second.control)
            assertEquals(0.4f, second.startLevel, 0.0001f)
            assertEquals(0, transfers)
            assertEquals(1, notes.size)

            // Detach clears session cache so replugging probes again once.
            UsbDirectTransport.clearDeviceSession(deviceId)
            val third = UsbDirectTransport.openVolume(
                deviceId = deviceId,
                usbIds = "20b1:301f",
                feature = master,
                control = rejecting,
                savedLevel = saved,
                settle = {},
                recordDiagnostic = notes::add,
            )
            assertNull(third.control)
            assertEquals(0.4f, third.startLevel, 0.0001f)
            assertTrue(transfers > 0)
            assertEquals(2, notes.size)
        } finally {
            UsbDirectTransport.clearDeviceSession(deviceId)
        }
    }

    @Test
    fun transientOpenVolumeFailureCapsStartLevelAndRecoversOnNextOpen() {
        val deviceId = 90_124
        UsbDirectTransport.clearDeviceSession(deviceId)
        try {
            var failWrites = true
            val io = Fake(0)
            val flaky = UsbControl { input, request, value, index, data ->
                if (!input && failWrites) throw java.io.IOException("transient usb stall")
                io.transfer(input, request, value, index, data)
            }
            val saved: (com.auralis.music.data.service.usb.VolumeKind) -> Float? = { kind ->
                if (kind == com.auralis.music.data.service.usb.VolumeKind.DIRECT_SOFTWARE) 0.85f else 0.55f
            }

            // First open hits transient IO error: capped safely to START_CAP (0.4f) and NOT permanently cached.
            val first = UsbDirectTransport.openVolume(
                deviceId = deviceId,
                usbIds = "1234:5678",
                feature = master,
                control = flaky,
                savedLevel = saved,
                settle = {},
                recordDiagnostic = {},
            )
            assertNull(first.control)
            assertEquals(0.4f, first.startLevel, 0.0001f)

            // Next open succeeds: hardware volume recovers cleanly without needing replug.
            failWrites = false
            val second = UsbDirectTransport.openVolume(
                deviceId = deviceId,
                usbIds = "1234:5678",
                feature = master,
                control = flaky,
                savedLevel = saved,
                settle = {},
                recordDiagnostic = {},
            )
            assertNotNull(second.control)
            assertEquals(0.4f, second.startLevel, 0.0001f)
        } finally {
            UsbDirectTransport.clearDeviceSession(deviceId)
        }
    }

    @Test
    fun startupPreservesSilentChannels() {
        val io = Fake(Short.MIN_VALUE.toInt())
        val volume = UsbVolume.Volume.open(io, master)
        assertEquals(-128.0, volume.snapshot.currentDb, 0.0)
        assertEquals(Short.MIN_VALUE.toInt(), io.db)
    }

    @Test
    fun topologySelectsPlaybackNotCapture() {
        val raw = bytes(
            9, 4, 0, 0, 0, 1, 1, 0x20, 0, 18, 0x24, 6, 2, 1, 12, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
            0, 12, 0x24, 3, 3, 1, 3, 0, 2, 1, 0, 0, 0,
        )
        assertEquals(2, UsbVolume.feature(raw, 0, 1, 2)!!.unit)
        assertNull(UsbVolume.feature(raw, 0, 9, 2))
        assertNull(UsbVolume.feature(raw, 1, 1, 2))
    }

    @Test
    fun uac1ControlUsesMinMaxResolutionAndVerifiedCurrent() {
        class Uac1(var db: Int) : UsbControl {
            override fun transfer(input: Boolean, request: Int, value: Int, index: Int, data: ByteArray) {
                assertEquals(0x200, value)
                assertEquals(0x200, index)
                if (!input) {
                    assertEquals(1, request)
                    db = (data[0].toInt() and 255) or (data[1].toInt() shl 8)
                } else {
                    val v = when (request) {
                        0x81 -> db
                        0x82 -> -80 * 256
                        0x83 -> 0
                        0x84 -> 128
                        else -> error("Unexpected UAC1 request")
                    }
                    data[0] = v.toByte()
                    data[1] = (v shr 8).toByte()
                }
            }
        }
        val raw = bytes(
            9, 4, 0, 0, 0, 1, 1, 0, 0, 10, 0x24, 6, 2, 1, 1, 3, 0, 0, 0, 9, 0x24, 3, 3, 1, 3, 0, 2,
            0,
        )
        val control = Uac1(-10 * 256)
        val volume = UsbVolume.Volume.open(control, UsbVolume.feature(raw, 0, 1, 2)!!)
        assertEquals(-10.0, volume.snapshot.currentDb, 0.0)
        assertEquals(-23.5, volume.set(control, -23.1).currentDb, 0.0)
        for (invalid in listOf(Double.NaN, 2.0)) {
            try {
                volume.set(control, invalid)
                fail("accepted $invalid dB")
            } catch (_: IllegalArgumentException) {
            }
        }
    }

    @Test
    fun startupKeepsIndependentChannelsAtOrBelowTheirOldLevels() {
        class Stereo(val levels: IntArray) : UsbControl {
            override fun transfer(input: Boolean, request: Int, value: Int, index: Int, data: ByteArray) {
                val channel = (value and 255) - 1
                if (!input) {
                    levels[channel] = (data[0].toInt() and 255) or (data[1].toInt() shl 8)
                } else if (request == 2) {
                    byteArrayOf(1, 0, 0, 0xa0.toByte(), 0, 0, 0, 1).copyInto(data, 0, 0, data.size)
                } else {
                    data[0] = levels[channel].toByte()
                    data[1] = (levels[channel] shr 8).toByte()
                }
            }
        }
        val io = Stereo(intArrayOf(-70 * 256, -10 * 256))
        val volume = UsbVolume.Volume.open(io, UsbVolume.Feature(2, 0, true, listOf(1, 2)))
        assertEquals(-70 * 256, io.levels[0])
        assertEquals(-10 * 256, io.levels[1])
        assertEquals(-70.0, volume.snapshot.restoreLimitDb, 0.0)
    }

    @Test
    fun usbVolumeTraversesSelectorAndMultipleOutputs() {
        val raw = bytes(
            9, 4, 0, 0, 0, 1, 1, 0, 0,
            // Feature Unit id=2 <- source id=1 (10 bytes, UAC1 master writable)
            10, 0x24, 6, 2, 1, 1, 3, 0, 0, 0,
            // Selector Unit id=4 <- source id=2 (6 bytes)
            6, 0x24, 5, 4, 1, 2,
            // Output Terminal 1 id=3 <- source id=4
            9, 0x24, 3, 3, 1, 3, 0, 4, 0,
            // Output Terminal 2 id=5 <- source id=4
            9, 0x24, 3, 5, 2, 3, 0, 4, 0,
        )
        val feature = UsbVolume.feature(raw, 0, 1, 2)
        assertNotNull(feature)
        assertEquals(2, feature!!.unit)
    }

    @Test
    fun resolvesMultiPinUac2ClockSelectorAndMonoOnStereoDac() {
        val raw = bytes(
            9, 4, 2, 0, 0, 1, 1, 0x20, 0,
            // Clock Source id=11, id=12
            8, 0x24, 0x0a, 11, 1, 1, 0, 0,
            8, 0x24, 0x0a, 12, 1, 1, 0, 0,
            // Clock Selector id=9 (bNrInPins=2, pins=[11, 12], len=9)
            9, 0x24, 0x0b, 9, 2, 11, 12, 0, 0,
            // Input Terminal id=7 (bCSourceID=9)
            17, 0x24, 2, 7, 1, 1, 0, 9, 2, 3, 0, 0, 0, 0, 0, 0, 0,
            // AS interface 3 alt 1 (2 channels, 24-bit)
            9, 4, 3, 1, 1, 1, 2, 0x20, 0,
            16, 0x24, 1, 7, 0, 1, 1, 0, 0, 0, 2, 3, 0, 0, 0, 0,
            6, 0x24, 2, 1, 4, 24,
            7, 5, 1, 5, 0, 4, 1,
        )
        val device = UsbDescriptors.parse(raw)
        val monoMatches = UsbDescriptors.formats(device, 96000, 1, 24, dsd = false, dop = false)
        assertEquals(2, monoMatches.size)
        assertEquals(listOf(11, 12), monoMatches.map { it.first.clock })
        assertEquals(2, monoMatches[0].second.channels)
        // Each clock keeps the pin that leads to it, so the selector can be pointed there.
        assertEquals(
            listOf(
                listOf(UsbDescriptors.ClockSelector(9, 1, singlePin = false)),
                listOf(UsbDescriptors.ClockSelector(9, 2, singlePin = false)),
            ),
            monoMatches.map { it.first.selectors },
        )
        assertFalse(monoMatches[0].first.multiplied)
    }

    /** Any order of rates and depths: each track opens on a setup holding every bit, and none switches needlessly. */
    @Test
    fun everyFormatChangeLandsOnALosslessSetup() {
        val raw = bytes(
            9, 4, 2, 0, 0, 1, 1, 0x20, 0,
            8, 0x24, 0x0a, 11, 1, 1, 0, 0,
            17, 0x24, 2, 7, 1, 1, 0, 11, 2, 3, 0, 0, 0, 0, 0, 0, 0,
            // Alt 1: 16 bits in 2 bytes; alt 2: 24 bits in 3 bytes.
            9, 4, 3, 1, 1, 1, 2, 0x20, 0,
            16, 0x24, 1, 7, 0, 1, 1, 0, 0, 0, 2, 3, 0, 0, 0, 0,
            6, 0x24, 2, 1, 2, 16,
            7, 5, 1, 5, 0, 4, 1,
            9, 4, 3, 2, 1, 1, 2, 0x20, 0,
            16, 0x24, 1, 7, 0, 1, 1, 0, 0, 0, 2, 3, 0, 0, 0, 0,
            6, 0x24, 2, 1, 3, 24,
            7, 5, 1, 5, 0, 4, 1,
        )
        val rates = listOf(44_100, 48_000, 88_200, 96_000, 176_400, 192_000, 352_800, 384_000)
        val formats = rates.flatMap { rate -> listOf(16, 24).map { rate to it } }
        for ((fromRate, fromBits) in formats) {
            val current = UsbDirectTransport.plans(raw, fromRate, 2, fromBits, convert = false).first()
            for ((rate, bits) in formats) {
                val next = UsbDirectTransport.keepCurrent(
                    current, UsbDirectTransport.plans(raw, rate, 2, bits, convert = false), bits,
                ).first()
                val change = "$fromRate/$fromBits -> $rate/$bits"
                assertEquals(change, rate, next.format.sampleRate)
                assertTrue(change, next.format.bits >= bits)
                if (rate == fromRate && current.format.bits >= bits) assertEquals(change, current, next)
            }
        }
    }

    @Test
    fun widerContainerMovesFirstOnlyWhenItHoldsEveryBit() {
        fun plan(rate: Int, subslot: Int, bits: Int) = UsbDescriptors.Plan(
            UsbDescriptors.Alternate(alternate = subslot, bits = bits, subslot = subslot),
            UsbDescriptors.OutputFormat(rate, 2, bits, subslot, UsbDescriptors.Encoding.PCM),
            UsbDescriptors.Endpoint(),
            null,
        )
        val s16 = plan(44_100, 2, 16)
        val s24in3 = plan(44_100, 3, 24)
        val s24in4 = plan(44_100, 4, 24)
        val other = plan(48_000, 4, 32)
        assertEquals(listOf(s24in3, s16, s24in4, other), UsbDirectTransport.widerFirst(listOf(s16, s24in3, s24in4, other)))
        // Nothing wider at that rate: order kept.
        assertEquals(listOf(s24in4, other), UsbDirectTransport.widerFirst(listOf(s24in4, other)))
    }

    @Test
    fun usbVolumeIgnoresConfig2AndZeroPinSelector() {
        val raw = bytes(
            9, 2, 0, 0, 1, 1, 0, 0x80, 50,
            9, 4, 0, 0, 0, 1, 1, 0, 0,
            10, 0x24, 6, 2, 1, 1, 3, 0, 0, 0,
            // 0-pin Selector Unit (should be ignored)
            6, 0x24, 5, 4, 0, 2,
            9, 0x24, 3, 3, 1, 3, 0, 2, 0,
            // Config 2 with bogus feature unit (should be ignored)
            9, 2, 0, 0, 1, 2, 0, 0x80, 50,
            9, 4, 0, 0, 0, 1, 1, 0, 0,
            10, 0x24, 6, 9, 1, 1, 3, 0, 0, 0,
        )
        val feature = UsbVolume.feature(raw, 0, 1, 2)
        assertNotNull(feature)
        assertEquals(2, feature!!.unit)
    }

    @Test
    fun prefersInternalUac2ClockSourceOverExternal() {
        val raw = bytes(
            9, 4, 2, 0, 0, 1, 1, 0x20, 0,
            // Clock Source id=11: external (bmAttributes = 0)
            8, 0x24, 0x0a, 11, 0, 1, 0, 0,
            // Clock Source id=12: internal fixed/variable (bmAttributes = 1)
            8, 0x24, 0x0a, 12, 1, 1, 0, 0,
            // Clock Selector id=9 (pins=[11, 12])
            9, 0x24, 0x0b, 9, 2, 11, 12, 0, 0,
            // Input Terminal id=7 (bCSourceID=9)
            17, 0x24, 2, 7, 1, 1, 0, 9, 2, 3, 0, 0, 0, 0, 0, 0, 0,
            // AS interface 3 alt 1
            9, 4, 3, 1, 1, 1, 2, 0x20, 0,
            16, 0x24, 1, 7, 0, 1, 1, 0, 0, 0, 2, 3, 0, 0, 0, 0,
            6, 0x24, 2, 1, 4, 24,
            7, 5, 1, 5, 0, 4, 1,
        )
        val device = UsbDescriptors.parse(raw)
        val matches = UsbDescriptors.formats(device, 96000, 2, 24, dsd = false, dop = false)
        assertEquals(listOf(12, 11), matches.map { it.first.clock })
    }

    @Test
    fun matchesFeedbackEndpointWithZeroUsageTypeAndSmallPacket() {
        val a = Alternate(
            uac2 = true,
            clock = 1,
            channels = 2,
            bits = 24,
            subslot = 4,
            pcm = true,
            endpoints = listOf(
                UsbDescriptors.Endpoint(address = 1, attributes = 0x05, maxPacket = 512, interval = 1),
                // Buggy firmware sets usage type 0 instead of 0x10 on a 4-byte ISO IN feedback endpoint.
                UsbDescriptors.Endpoint(address = 0x81, attributes = 0x01, maxPacket = 4, interval = 4),
            ),
        )
        val format = UsbDescriptors.formats(Device(alternates = listOf(a)), 96000, 2, 24, dsd = false, dop = false)
        val plan = UsbDescriptors.plan(format[0].first, format[0].second)!!
        assertNotNull(plan.feedback)
        assertEquals(0x81, plan.feedback!!.address)
    }

    @Test
    fun hardwareVolumePreservesMuteDuringStartupToleratesQuantizationAndRejectsAmbiguousSelector() {
        // UAC2 Feature Unit with writable mute (bits 1..0 = 3) and volume (bits 3..2 = 3) => 0x0f.
        val raw = bytes(
            9, 4, 0, 0, 0, 1, 1, 0x20, 0,
            18, 0x24, 6, 2, 1, 0x0f, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
            12, 0x24, 3, 3, 1, 3, 0, 2, 1, 0, 0, 0,
        )
        val feature = UsbVolume.feature(raw, 0, 1, 2)!!
        assertEquals(listOf(0), feature.muteChannels)
        val ops = mutableListOf<String>()
        var db = 0
        val control = UsbControl { input, request, value, _, data ->
            if (!input && (value and 0xff00) == 0x100) {
                ops += "unmute:${data[0].toInt()}"
            } else if (!input && (value and 0xff00) == 0x200) {
                val requested = (data[0].toInt() and 255) or (data[1].toInt() shl 8)
                // Simulate a DAC that quantizes internally to 0.5 dB (128 units) despite reporting 1/256 dB res.
                db = (requested / 128) * 128
                ops += "vol:$db"
            } else if (input && request == 2) {
                bytes(1, 0, 0, 0xa0, 0, 0, 1, 0).copyInto(data, 0, 0, data.size)
            } else {
                data[0] = db.toByte()
                data[1] = (db shr 8).toByte()
            }
        }
        val volume = UsbVolume.Volume.open(control, feature)
        volume.start(control, 0.4f, fallback = 0.4f)
        assertEquals(listOf("vol:-12288"), ops)
        // Small quantization difference is accepted and reflected in snapshot.
        val snap = volume.set(control, -20.25)
        assertEquals(-20.0, snap.currentDb, 0.5)

        // Multi-input selector (bNrInPins = 2) is ambiguous and must return null.
        val ambiguous = bytes(
            9, 4, 0, 0, 0, 1, 1, 0, 0,
            10, 0x24, 6, 2, 1, 1, 3, 0, 0, 0,
            7, 0x24, 5, 4, 2, 2, 9,
            9, 0x24, 3, 3, 1, 3, 0, 4, 0,
        )
        assertNull(UsbVolume.feature(ambiguous, 0, 1, 2))
    }
}
