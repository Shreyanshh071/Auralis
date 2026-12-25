package com.auralis.music.windows

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.auralis.music.util.Log
import com.sun.jna.Native
import com.sun.jna.Structure
import com.sun.jna.win32.StdCallLibrary
import org.jetbrains.skiko.SkiaLayer
import org.jetbrains.skiko.SkikoRenderDelegate
import java.awt.Container
import java.awt.Window
import java.lang.management.ManagementFactory
import java.util.concurrent.atomic.AtomicBoolean
import javax.swing.SwingUtilities

internal enum class RenderQualityTier {
    FULL,
    BALANCED,
    REDUCED
}

@Immutable
internal data class RenderQualityProfile(
    val tier: RenderQualityTier,
    val snowFlakeScale: Float,
    val snowTickMs: Long,
    val liquidGlassScaleRatio: Float,
    val blurScale: Float,
    val meshBlurScale: Float,
    val meshTickMs: Long,
    val auraScaleRatio: Float,
    val auraTickMs: Long,
) {
    companion object {
        val FULL = RenderQualityProfile(
            tier = RenderQualityTier.FULL,
            snowFlakeScale = 1f,
            snowTickMs = 33L,
            liquidGlassScaleRatio = 1f,
            blurScale = 1f,
            meshBlurScale = 1f,
            meshTickMs = 0L,
            auraScaleRatio = 1f,
            auraTickMs = 33L,
        )

        val BALANCED = RenderQualityProfile(
            tier = RenderQualityTier.BALANCED,
            snowFlakeScale = 0.65f,
            snowTickMs = 42L,
            liquidGlassScaleRatio = 0.80f,
            blurScale = 0.85f,
            meshBlurScale = 0.72f,
            meshTickMs = 33L,
            auraScaleRatio = 0.85f,
            auraTickMs = 42L,
        )

        val REDUCED = RenderQualityProfile(
            tier = RenderQualityTier.REDUCED,
            snowFlakeScale = 0.40f,
            snowTickMs = 50L,
            liquidGlassScaleRatio = 0.65f,
            blurScale = 0.70f,
            meshBlurScale = 0.50f,
            meshTickMs = 33L,
            auraScaleRatio = 0.70f,
            auraTickMs = 50L,
        )

        fun forTier(tier: RenderQualityTier): RenderQualityProfile = when (tier) {
            RenderQualityTier.FULL -> FULL
            RenderQualityTier.BALANCED -> BALANCED
            RenderQualityTier.REDUCED -> REDUCED
        }
    }
}

internal data class PowerSnapshot(
    val onBattery: Boolean = false,
    val batterySaver: Boolean = false,
)

internal data class HardwareSnapshot(
    val logicalCores: Int,
    val totalRamMb: Long,
    val onBattery: Boolean,
    val batterySaver: Boolean,
    val densityScale: Float,
)

/**
 * Pure, hysteresis-bounded frame render controller that prevents tier flickering when workloads
 * change or when idle decorative timers tick infrequently.
 */
internal class FrameQualityGovernor(
    private var baseline: RenderQualityTier,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    var currentTier: RenderQualityTier = baseline
        private set

    private var emaRenderMs = 0.0
    private var slowSamples = 0
    private var fastSamples = 0
    private var lastFrameStartNs = 0L
    private var lastSwitchMs = Long.MIN_VALUE

    fun updateBaseline(newBaseline: RenderQualityTier, forcedTier: RenderQualityTier? = null): Boolean {
        baseline = newBaseline
        val target = forcedTier ?: if (currentTier.ordinal < newBaseline.ordinal) newBaseline else currentTier
        return if (target != currentTier) {
            currentTier = target
            slowSamples = 0
            fastSamples = 0
            true
        } else {
            false
        }
    }

    /**
     * Records a completed active frame draw+flush duration. Ignores sparse wakes (> 150 ms apart)
     * so low-frequency idle clocks (e.g. 30 Hz snow) never confuse pacing history.
     */
    fun recordFrame(frameStartNs: Long, renderDurationNs: Long): RenderQualityTier {
        val gapNs = if (lastFrameStartNs == 0L) 0L else (frameStartNs - lastFrameStartNs).coerceAtLeast(0L)
        lastFrameStartNs = frameStartNs
        if (gapNs > MAX_ACTIVE_FRAME_GAP_NS) {
            slowSamples = 0
            fastSamples = 0
            return currentTier
        }
        val durationMs = (renderDurationNs / 1_000_000.0).coerceIn(0.0, 250.0)
        emaRenderMs = if (emaRenderMs == 0.0) durationMs else (emaRenderMs * 0.88 + durationMs * 0.12)

        val now = nowMs()
        if (durationMs > SLOW_FRAME_THRESHOLD_MS && emaRenderMs > SLOW_EMA_THRESHOLD_MS) {
            slowSamples = (slowSamples + 1).coerceAtMost(DOWNGRADE_MIN_SAMPLES)
            fastSamples = 0
            if (slowSamples >= DOWNGRADE_MIN_SAMPLES &&
                currentTier != RenderQualityTier.REDUCED &&
                cooldownElapsed(now, DOWNGRADE_COOLDOWN_MS)
            ) {
                currentTier = when (currentTier) {
                    RenderQualityTier.FULL -> RenderQualityTier.BALANCED
                    RenderQualityTier.BALANCED -> RenderQualityTier.REDUCED
                    RenderQualityTier.REDUCED -> RenderQualityTier.REDUCED
                }
                slowSamples = 0
                fastSamples = 0
                lastSwitchMs = now
            }
        } else if (emaRenderMs < FAST_EMA_THRESHOLD_MS) {
            fastSamples++
            slowSamples = 0
            if (fastSamples >= UPGRADE_MIN_SAMPLES &&
                currentTier.ordinal > baseline.ordinal &&
                cooldownElapsed(now, UPGRADE_COOLDOWN_MS)
            ) {
                currentTier = when (currentTier) {
                    RenderQualityTier.REDUCED -> RenderQualityTier.BALANCED
                    RenderQualityTier.BALANCED -> RenderQualityTier.FULL
                    RenderQualityTier.FULL -> RenderQualityTier.FULL
                }.coerceAtMostLowerBound(baseline)
                slowSamples = 0
                fastSamples = 0
                lastSwitchMs = now
            }
        } else {
            if (durationMs < FAST_EMA_THRESHOLD_MS) slowSamples = 0
            else slowSamples = (slowSamples - 1).coerceAtLeast(0)
            fastSamples = (fastSamples - 1).coerceAtLeast(0)
        }
        return currentTier
    }

    private fun cooldownElapsed(now: Long, requiredMs: Long): Boolean =
        lastSwitchMs == Long.MIN_VALUE || (now - lastSwitchMs) >= requiredMs

    private fun RenderQualityTier.coerceAtMostLowerBound(minTier: RenderQualityTier): RenderQualityTier =
        if (this.ordinal < minTier.ordinal) minTier else this

    companion object {
        private const val MAX_ACTIVE_FRAME_GAP_NS = 150_000_000L
        private const val SLOW_FRAME_THRESHOLD_MS = 18.0
        private const val SLOW_EMA_THRESHOLD_MS = 16.5
        private const val FAST_EMA_THRESHOLD_MS = 8.5
        private const val DOWNGRADE_MIN_SAMPLES = 45
        private const val UPGRADE_MIN_SAMPLES = 120
        private const val DOWNGRADE_COOLDOWN_MS = 5_000L
        private const val UPGRADE_COOLDOWN_MS = 12_000L
    }
}

/**
 * Hardware-, battery-, and frame-pacing-aware quality coordinator for decorative visual effects.
 * Capable AC-powered machines remain at [RenderQualityTier.FULL]; constrained hardware, active
 * Windows Battery Saver, or sustained frame overruns step decorative blur/particle costs down
 * cleanly without altering animation timings or core UI functionality.
 */
internal object AdaptiveRenderQuality {
    private const val TAG = "AdaptiveRenderQuality"
    private const val POWER_REFRESH_INTERVAL_MS = 15_000L

    private val isWindows = System.getProperty("os.name").orEmpty().lowercase().contains("win")
    private val governor = FrameQualityGovernor(evaluateHardwareTier(detectHardware(1f)))
    private val powerPollRunning = AtomicBoolean(false)
    @Volatile private var lastPowerPollMs = 0L
    @Volatile private var currentDensityScale = 1f

    var profile by mutableStateOf(RenderQualityProfile.forTier(resolveInitialTier()))
        private set

    internal fun evaluateHardwareTier(hw: HardwareSnapshot): RenderQualityTier = when {
        hw.batterySaver -> RenderQualityTier.REDUCED
        hw.totalRamMb in 1L..6_144L -> RenderQualityTier.REDUCED
        hw.logicalCores <= 4 && (hw.onBattery || hw.totalRamMb in 1L..8_448L) -> RenderQualityTier.REDUCED
        hw.onBattery -> RenderQualityTier.BALANCED
        hw.logicalCores <= 4 -> RenderQualityTier.BALANCED
        hw.totalRamMb in 1L..8_448L -> RenderQualityTier.BALANCED
        hw.densityScale >= 1.5f && hw.logicalCores <= 8 -> RenderQualityTier.BALANCED
        else -> RenderQualityTier.FULL
    }

    fun parseForcedTier(): RenderQualityTier? {
        val raw = System.getProperty("auralis.renderQuality")?.trim()?.lowercase().orEmpty()
        return when (raw) {
            "full", "high" -> RenderQualityTier.FULL
            "balanced", "medium" -> RenderQualityTier.BALANCED
            "reduced", "low" -> RenderQualityTier.REDUCED
            else -> null
        }
    }

    private fun resolveInitialTier(): RenderQualityTier {
        val forced = parseForcedTier()
        if (forced != null) {
            governor.updateBaseline(forced, forced)
            return forced
        }
        return governor.currentTier
    }

    fun refreshHardware(window: Window? = null) {
        val forced = parseForcedTier()
        val density = window?.graphicsConfiguration?.defaultTransform?.scaleX?.toFloat()?.takeIf { it > 0f }
            ?: currentDensityScale
        currentDensityScale = density
        val hw = detectHardware(density)
        val baseline = evaluateHardwareTier(hw)
        val next = synchronized(governor) {
            governor.updateBaseline(baseline, forced)
            governor.currentTier
        }
        publishTier(next)
        Log.i(
            TAG,
            "Quality=${next.name} (baseline=${baseline.name}, cores=${hw.logicalCores}, " +
                "ramMb=${hw.totalRamMb}, onBattery=${hw.onBattery}, batterySaver=${hw.batterySaver}, " +
                "dpiScale=${"%.2f".format(hw.densityScale)})"
        )
    }

    fun attachWindow(window: Window) {
        refreshHardware(window)
        val layer = findSkiaLayer(window) ?: return
        val existing = layer.renderDelegate ?: return
        if (existing is MonitoredDelegate) return
        layer.renderDelegate = MonitoredDelegate(window, existing)
    }

    internal fun detectHardware(densityScale: Float): HardwareSnapshot {
        val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        val ramMb = runCatching {
            val bean = ManagementFactory.getOperatingSystemMXBean() as? com.sun.management.OperatingSystemMXBean
            val bytes = bean?.totalMemorySize ?: -1L
            if (bytes > 0L) bytes / (1024L * 1024L) else -1L
        }.getOrDefault(-1L).let { mxMb ->
            if (mxMb > 0L) mxMb else queryWindowsTotalRamMb()
        }
        val power = queryWindowsPowerSnapshot()
        return HardwareSnapshot(
            logicalCores = cores,
            totalRamMb = ramMb,
            onBattery = power.onBattery,
            batterySaver = power.batterySaver,
            densityScale = densityScale,
        )
    }

    private fun queryWindowsTotalRamMb(): Long {
        if (!isWindows) return -1L
        return runCatching {
            val mem = com.sun.jna.platform.win32.WinBase.MEMORYSTATUSEX()
            if (com.sun.jna.platform.win32.Kernel32.INSTANCE.GlobalMemoryStatusEx(mem)) {
                mem.ullTotalPhys.toLong() / (1024L * 1024L)
            } else -1L
        }.getOrDefault(-1L)
    }

    private fun queryWindowsPowerSnapshot(): PowerSnapshot {
        if (!isWindows) return PowerSnapshot()
        return runCatching {
            val status = SystemPowerStatus()
            if (!Kernel32Power.INSTANCE.GetSystemPowerStatus(status)) return PowerSnapshot()
            // ACLineStatus: 0 = Offline (battery), 1 = Online, 255 = Unknown
            // SystemStatusFlag: 1 = Battery Saver is ON (Windows 10+)
            val onBattery = status.acLineStatus.toInt() == 0
            val saver = (status.systemStatusFlag.toInt() and 0x01) != 0
            PowerSnapshot(onBattery = onBattery, batterySaver = saver)
        }.getOrDefault(PowerSnapshot())
    }

    private fun onFrameRendered(window: Window, frameStartNs: Long, renderDurationNs: Long) {
        val forced = parseForcedTier()
        val nowMs = System.currentTimeMillis()
        if (isWindows && forced == null && (nowMs - lastPowerPollMs) >= POWER_REFRESH_INTERVAL_MS &&
            powerPollRunning.compareAndSet(false, true)
        ) {
            lastPowerPollMs = nowMs
            val density = window.graphicsConfiguration?.defaultTransform?.scaleX?.toFloat()?.takeIf { it > 0f }
                ?: currentDensityScale
            Thread({
                try {
                    val hw = detectHardware(density)
                    val baseline = evaluateHardwareTier(hw)
                    val updated = synchronized(governor) {
                        governor.updateBaseline(baseline, null)
                        governor.currentTier
                    }
                    publishTierIfChanged(updated)
                } finally {
                    powerPollRunning.set(false)
                }
            }, "auralis-power-poll").apply { isDaemon = true; start() }
        }
        if (forced != null) return
        val next = synchronized(governor) {
            governor.recordFrame(frameStartNs, renderDurationNs)
        }
        publishTierIfChanged(next)
    }

    private fun publishTierIfChanged(next: RenderQualityTier) {
        if (profile.tier == next) return
        publishTier(next)
    }

    private fun publishTier(next: RenderQualityTier) {
        val nextProfile = RenderQualityProfile.forTier(next)
        if (SwingUtilities.isEventDispatchThread()) {
            profile = nextProfile
        } else {
            SwingUtilities.invokeLater { profile = nextProfile }
        }
    }

    private class MonitoredDelegate(
        private val window: Window,
        private val delegate: SkikoRenderDelegate,
    ) : SkikoRenderDelegate {
        override fun onRender(canvas: org.jetbrains.skia.Canvas, width: Int, height: Int, nanoTime: Long) {
            val start = System.nanoTime()
            try {
                delegate.onRender(canvas, width, height, nanoTime)
            } finally {
                onFrameRendered(window, start, System.nanoTime() - start)
            }
        }
    }

    private fun findSkiaLayer(container: Container): SkiaLayer? {
        for (child in container.components) {
            if (child is SkiaLayer) return child
            if (child is Container) findSkiaLayer(child)?.let { return it }
        }
        return null
    }

    @Structure.FieldOrder(
        "acLineStatus",
        "batteryFlag",
        "batteryLifePercent",
        "systemStatusFlag",
        "batteryLifeTime",
        "batteryFullLifeTime"
    )
    open class SystemPowerStatus : Structure() {
        @JvmField var acLineStatus: Byte = 0
        @JvmField var batteryFlag: Byte = 0
        @JvmField var batteryLifePercent: Byte = 0
        @JvmField var systemStatusFlag: Byte = 0
        @JvmField var batteryLifeTime: Int = 0
        @JvmField var batteryFullLifeTime: Int = 0
    }

    private interface Kernel32Power : StdCallLibrary {
        fun GetSystemPowerStatus(lpSystemPowerStatus: SystemPowerStatus): Boolean

        companion object {
            val INSTANCE: Kernel32Power by lazy { Native.load("kernel32", Kernel32Power::class.java) }
        }
    }
}
