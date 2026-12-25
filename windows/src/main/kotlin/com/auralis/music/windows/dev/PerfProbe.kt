package com.auralis.music.windows.dev

import com.auralis.music.util.Log
import kotlinx.coroutines.delay
import java.io.File

/**
 * Reproducible fresh-process UI transition probe for Phase 2 controlled experiments.
 * Activated ONLY when `--perf-probe` is passed or `-Dauralis.perfProbe=...` is set.
 */
class PerfProbe(
    val order: String,
    val cycles: Int,
    val initialDelayMs: Long,
    val settleMs: Long,
    val playAudio: Boolean,
    val outFile: File?
) {
    interface Driver {
        fun isWindowVisibleAndReady(): Boolean
        fun setPlayerOpen(open: Boolean)
        fun isPlayerSettled(open: Boolean): Boolean
        fun setLeftSidebarCollapsed(collapsed: Boolean)
        fun isLeftSidebarCollapsed(): Boolean
        fun isLeftSidebarSettled(): Boolean
        fun isPlaying(): Boolean
        fun startPlaybackIfPossible()
    }

    suspend fun run(driver: Driver) {
        val tag = "PerfProbe"
        Log.i(tag, "Waiting for initial UI readiness (order=$order, cycles=$cycles, initialDelayMs=$initialDelayMs, playAudio=$playAudio)")
        while (!driver.isWindowVisibleAndReady()) delay(25)
        PerformanceProfiler.mark("probe_ui_ready")

        if (initialDelayMs > 0L) {
            Log.i(tag, "Waiting ${initialDelayMs}ms before first interactive animation...")
            delay(initialDelayMs)
            PerformanceProfiler.mark("probe_post_idle_ready")
        } else {
            // Let the opening reveal frame commit on screen before firing the first click.
            delay(350)
        }

        if (playAudio && !driver.isPlaying()) {
            driver.startPlaybackIfPossible()
            delay(1500)
        }

        suspend fun openAndClosePlayer(cycleIndex: Int) {
            PerformanceProfiler.mark("probe_player_open_req", "cycle=$cycleIndex")
            driver.setPlayerOpen(true)
            val openDeadline = System.currentTimeMillis() + 6000
            while (!driver.isPlayerSettled(true) && System.currentTimeMillis() < openDeadline) delay(16)
            delay(settleMs)

            PerformanceProfiler.mark("probe_player_close_req", "cycle=$cycleIndex")
            driver.setPlayerOpen(false)
            val closeDeadline = System.currentTimeMillis() + 6000
            while (!driver.isPlayerSettled(false) && System.currentTimeMillis() < closeDeadline) delay(16)
            delay(settleMs)
        }

        suspend fun toggleSidebarBothWays(cycleIndex: Int) {
            val firstTarget = !driver.isLeftSidebarCollapsed()
            PerformanceProfiler.mark(if (firstTarget) "probe_sidebar_collapse_req" else "probe_sidebar_expand_req", "cycle=$cycleIndex")
            driver.setLeftSidebarCollapsed(firstTarget)
            delay(80)
            val cDeadline = System.currentTimeMillis() + 4000
            while (!driver.isLeftSidebarSettled() && System.currentTimeMillis() < cDeadline) delay(16)
            delay(settleMs)

            val secondTarget = !firstTarget
            PerformanceProfiler.mark(if (secondTarget) "probe_sidebar_collapse_req" else "probe_sidebar_expand_req", "cycle=$cycleIndex")
            driver.setLeftSidebarCollapsed(secondTarget)
            delay(80)
            val eDeadline = System.currentTimeMillis() + 4000
            while (!driver.isLeftSidebarSettled() && System.currentTimeMillis() < eDeadline) delay(16)
            delay(settleMs)
        }

        if (order == "sidebar-first") {
            for (c in 1..cycles) toggleSidebarBothWays(c)
            for (c in 1..cycles) openAndClosePlayer(c)
        } else {
            for (c in 1..cycles) openAndClosePlayer(c)
            for (c in 1..cycles) toggleSidebarBothWays(c)
        }

        delay(400)
        PerformanceProfiler.writeReport(
            extraMetadata = mapOf(
                "probeOrder" to order,
                "probeCycles" to cycles,
                "probeInitialDelayMs" to initialDelayMs,
                "probePlayAudio" to playAudio
            ),
            target = outFile
        )
        Log.i(tag, "PerfProbe complete.")
    }

    companion object {
        fun fromArgs(args: Array<String>, dataDir: File): PerfProbe? {
            val prop = System.getProperty("auralis.perfProbe").orEmpty()
            val arg = args.firstOrNull { it == "--perf-probe" || it.startsWith("--perf-probe=") }
            if (prop.isBlank() && arg == null) return null

            val raw = prop.ifBlank { arg?.substringAfter("=", "").orEmpty() }
            val kv = raw.split(',').mapNotNull { part ->
                val idx = part.indexOf('=')
                if (idx <= 0) null else part.substring(0, idx).trim() to part.substring(idx + 1).trim()
            }.toMap()

            return PerfProbe(
                order = kv["order"] ?: "player-first",
                cycles = kv["cycles"]?.toIntOrNull()?.coerceIn(1, 20) ?: 5,
                initialDelayMs = kv["delayMs"]?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L,
                settleMs = kv["settleMs"]?.toLongOrNull()?.coerceAtLeast(100L) ?: 450L,
                playAudio = kv["playback"] == "playing",
                outFile = kv["out"]?.takeIf { it.isNotBlank() }?.let(::File)
            )
        }
    }
}
