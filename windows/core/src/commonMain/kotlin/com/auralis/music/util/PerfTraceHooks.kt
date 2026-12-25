package com.auralis.music.util

/**
 * Lightweight, zero-overhead instrumentation hook for debug performance tracing.
 * Remains null (a single volatile null check) in normal production runs.
 */
object PerfTraceHooks {
    @Volatile
    var countSink: ((String) -> Unit)? = null

    @Volatile
    var flagChecker: ((String) -> Boolean)? = null

    inline fun count(metric: String) {
        countSink?.invoke(metric)
    }

    fun isFeatureOff(feature: String): Boolean = flagChecker?.invoke(feature) == true
}
