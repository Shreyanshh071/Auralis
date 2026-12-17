package com.auralis.music.windows

import kotlin.test.Test
import kotlin.test.assertEquals

class AdaptiveRenderQualityTest {
    @Test fun capableAcDesktopStaysAtFullQuality() {
        val hw = HardwareSnapshot(
            logicalCores = 20,
            totalRamMb = 24_576L,
            onBattery = false,
            batterySaver = false,
            densityScale = 1.0f,
        )
        assertEquals(RenderQualityTier.FULL, AdaptiveRenderQuality.evaluateHardwareTier(hw))
        if (System.getProperty("os.name").orEmpty().lowercase().contains("win")) {
            val detected = AdaptiveRenderQuality.detectHardware(1.0f)
            assertEquals(true, detected.totalRamMb > 1024L, "Windows physical RAM detection must succeed cleanly")
        }
    }

    @Test fun batterySaverForcesReducedQuality() {
        val hw = HardwareSnapshot(
            logicalCores = 12,
            totalRamMb = 16_384L,
            onBattery = true,
            batterySaver = true,
            densityScale = 1.0f,
        )
        assertEquals(RenderQualityTier.REDUCED, AdaptiveRenderQuality.evaluateHardwareTier(hw))
    }

    @Test fun lowRamOrConstrainedLaptopStepsDownCleanly() {
        assertEquals(
            RenderQualityTier.REDUCED,
            AdaptiveRenderQuality.evaluateHardwareTier(
                HardwareSnapshot(logicalCores = 4, totalRamMb = 4_096L, onBattery = false, batterySaver = false, densityScale = 1.0f)
            )
        )
        assertEquals(
            RenderQualityTier.REDUCED,
            AdaptiveRenderQuality.evaluateHardwareTier(
                HardwareSnapshot(logicalCores = 4, totalRamMb = 8_192L, onBattery = true, batterySaver = false, densityScale = 1.0f)
            )
        )
        assertEquals(
            RenderQualityTier.BALANCED,
            AdaptiveRenderQuality.evaluateHardwareTier(
                HardwareSnapshot(logicalCores = 4, totalRamMb = 16_384L, onBattery = false, batterySaver = false, densityScale = 1.0f)
            )
        )
        assertEquals(
            RenderQualityTier.BALANCED,
            AdaptiveRenderQuality.evaluateHardwareTier(
                HardwareSnapshot(logicalCores = 8, totalRamMb = 16_384L, onBattery = false, batterySaver = false, densityScale = 1.5f)
            )
        )
    }

    @Test fun governorRequiresSustainedSlowFramesAndCooldownWithoutFlicker() {
        var clockMs = 1_000L
        val governor = FrameQualityGovernor(RenderQualityTier.FULL, nowMs = { clockMs })
        var tsNs = 10_000_000_000L

        // Transient single 45ms spike must never downgrade quality.
        governor.recordFrame(tsNs, 45_000_000L)
        tsNs += 16_666_667L
        assertEquals(RenderQualityTier.FULL, governor.currentTier)

        // Idle gaps (30Hz ticks when interval < 150ms vs 200ms gaps) shouldn't accumulate false slow ticks.
        repeat(80) {
            tsNs += 200_000_000L
            governor.recordFrame(tsNs, 25_000_000L)
        }
        assertEquals(RenderQualityTier.FULL, governor.currentTier)

        // Sustained active slow rendering (>= 25 ms per frame at 60 Hz) steps down to BALANCED.
        repeat(55) {
            tsNs += 16_666_667L
            clockMs += 17L
            governor.recordFrame(tsNs, 26_000_000L)
        }
        assertEquals(RenderQualityTier.BALANCED, governor.currentTier)

        // Immediately sending slow frames inside 5s cooldown must NOT trigger a rapid second drop.
        clockMs += 1_000L
        repeat(50) {
            tsNs += 16_666_667L
            governor.recordFrame(tsNs, 28_000_000L)
        }
        assertEquals(RenderQualityTier.BALANCED, governor.currentTier)

        // Sustained fast recovery (EMA decays below threshold then counts 120 samples) returns smoothly to FULL.
        clockMs += 13_000L
        repeat(150) {
            tsNs += 16_666_667L
            governor.recordFrame(tsNs, 4_000_000L)
        }
        assertEquals(RenderQualityTier.FULL, governor.currentTier)
    }
}
