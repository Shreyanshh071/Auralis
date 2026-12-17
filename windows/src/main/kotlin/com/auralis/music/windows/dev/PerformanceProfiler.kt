package com.auralis.music.windows.dev

import androidx.compose.runtime.snapshots.Snapshot
import com.auralis.music.util.Log
import com.auralis.music.util.PerfTraceHooks
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.WinDef.HWND
import com.sun.jna.win32.StdCallLibrary
import org.jetbrains.skia.Graphics
import org.jetbrains.skia.Canvas as SkiaCanvas
import org.jetbrains.skiko.SkiaLayer
import org.jetbrains.skiko.SkiaLayerAnalytics
import org.jetbrains.skiko.SkikoRenderDelegate
import org.json.JSONArray
import org.json.JSONObject
import java.awt.Container
import java.awt.Window
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Debug-only comprehensive performance profiler for cold-start, frame presentation,
 * Skia/Direct3D GPU pipeline, JVM GC/JIT/classloading, allocations, and thread stalls.
 *
 * Completely inactive (zero hooks, zero reflection, zero threads) unless opted in via
 * `-Dauralis.perfTrace=true`, `-Dauralis.perfProbe=...`, `--trace-perf`, `--perf-probe`,
 * or a `trace-perf` file in [dataDir].
 */
internal object PerformanceProfiler {
    private const val TAG = "PerfProfiler"
    private val isWindows = System.getProperty("os.name").orEmpty().lowercase().contains("win")

    @Volatile
    var enabled: Boolean = false
        private set

    @Volatile
    private var launchNanos: Long = System.nanoTime()

    @Volatile
    private var outFile: File? = null

    private val counters = ConcurrentHashMap<String, AtomicLong>()
    private val markers = java.util.Collections.synchronizedList(mutableListOf<MarkerEvent>())
    private val gcEvents = java.util.Collections.synchronizedList(mutableListOf<GcEvent>())
    private val completedSpans = java.util.Collections.synchronizedList(mutableListOf<SpanReport>())
    private val spanCounts = ConcurrentHashMap<String, AtomicInteger>()

    @Volatile
    private var activeSpan: ActiveSpan? = null
    private val spanLock = Any()

    // Frame stage timestamps (protected by frameLock or volatile per-frame pairing)
    private val edtInFlightStartNs = AtomicLong(0L)
    private val gpuInFlightStartNs = AtomicLong(0L)

    @Volatile
    private var lastEdtRecordNs: Long = 0L

    @Volatile
    private var lastEdtAllocBytes: Long = 0L

    @Volatile
    private var lastGpuPlayNs: Long = 0L

    @Volatile
    private var lastAfterFramePresentNs: Long = 0L

    // Runtime & hardware environment
    @Volatile
    private var renderApiName: String = "unknown"

    @Volatile
    private var adapterName: String = "unknown"

    @Volatile
    private var adapterVramMb: Long = -1L

    @Volatile
    private var contentScale: Float = 1f

    @Volatile
    private var windowDimensions: String = "0x0"

    @Volatile
    private var refreshHz: Double = 60.0

    @Volatile
    private var targetHwnd: Long = 0L

    @Volatile
    private var cdsMapped: Boolean? = null

    // Snapshot write observer tracking
    private val snapshotApplyCount = AtomicLong(0L)
    private val snapshotModifiedClasses = ConcurrentHashMap<String, AtomicLong>()

    // Optional JVM MXBean bridge (not present in minimal jpackage runtime; full metrics available on full JDK runs)
    private val mgmt: JvmMgmtBridge? by lazy {
        runCatching {
            Class.forName("java.lang.management.ManagementFactory")
            Class.forName("com.auralis.music.windows.dev.JvmMgmtBridgeImpl")
                .getDeclaredConstructor().newInstance() as JvmMgmtBridge
        }.getOrNull()
    }
    private val gcListenerInstalled = AtomicBoolean(false)
    private val samplerStarted = AtomicBoolean(false)

    @Volatile
    private var hookedLayer: SkiaLayer? = null

    @Volatile
    private var hookedRedrawer: Any? = null

    @Volatile
    private var currentFrameStats: FrameTraceSample? = null

    private data class MarkerEvent(val timeMs: Double, val name: String, val detail: String)

    private data class GcEvent(
        val timeMs: Double,
        val gcName: String,
        val action: String,
        val cause: String,
        val durationMs: Long,
        val heapBeforeMb: Double,
        val heapAfterMb: Double,
        val span: String?
    )

    internal class FrameTraceSample(
        val index: Int,
        val tMs: Double,
        val span: String?,
        val width: Int,
        val height: Int,
        val edtMs: Double,
        val layoutMs: Double,
        val drawRecMs: Double,
        val gpuPlayMs: Double,
        val gpuSwapTotalMs: Double,
        val gpuFlushAndSwapMs: Double,
        val presentIntervalMs: Double,
        val edtAllocKb: Long,
        val skiaResMb: Double,
        val skiaFontMb: Double,
        val recomposes: Int,
        val snapshotCommits: Int,
        val parts: String?
    )

    private class ActiveSpan(
        val name: String,
        val cycle: Int,
        val startNanos: Long,
        val startCounters: Map<String, Long>,
        val startLoadedClasses: Long,
        val startJitMs: Long,
        val startSnapshotCommits: Long,
        val startAllocByBucket: JvmAllocSnapshot,
        val startDwm: DwmStats?,
        val startGcCount: Int
    ) {
        val frames = mutableListOf<FrameTraceSample>()
        val edtLeafSamples = HashMap<String, Int>()
        val edtAppSamples = HashMap<String, Int>()
        val gpuLeafSamples = HashMap<String, Int>()
        val gpuAppSamples = HashMap<String, Int>()
        val stallStacks = mutableListOf<String>()
        var totalSamples = 0
        var edtBusySamples = 0
        var gpuBusySamples = 0
        var everOccluded = false
    }

    internal data class SpanReport(
        val name: String,
        val cycle: Int,
        val startOffsetMs: Double,
        val durationMs: Double,
        val frameCount: Int,
        val refreshHz: Double,
        val budgetMs: Double,
        val presentP50Ms: Double,
        val presentP95Ms: Double,
        val presentP99Ms: Double,
        val presentMaxMs: Double,
        val presentMeanMs: Double,
        val presentStdDevMs: Double,
        val edtP50Ms: Double,
        val edtP95Ms: Double,
        val edtMaxMs: Double,
        val gpuTotalP50Ms: Double,
        val gpuTotalP95Ms: Double,
        val gpuTotalMaxMs: Double,
        val gpuPlayMaxMs: Double,
        val gpuFlushSwapMaxMs: Double,
        val missedBudgetCount: Int,
        val dropped60Count: Int,
        val stutter22Count: Int,
        val stutter33Count: Int,
        val loadedClassesDelta: Long,
        val jitCompileMsDelta: Long,
        val gcPauseCount: Int,
        val gcPauseMs: Long,
        val edtAllocMb: Double,
        val skikoAllocMb: Double,
        val workerAllocMb: Double,
        val totalAllocMb: Double,
        val snapshotCommitsDelta: Long,
        val skiaResEndMb: Double,
        val workingSetMb: Double,
        val privateBytesMb: Double,
        val heapUsedMb: Double,
        val cpuLoadPct: Double,
        val dwmDroppedDelta: Long,
        val dwmMissedDelta: Long,
        val occluded: Boolean,
        val counterDeltas: Map<String, Long>,
        val edtTopFrames: List<String>,
        val gpuTopFrames: List<String>,
        val stallStacks: List<String>,
        val frames: List<FrameTraceSample>
    )

    private val snapshotObserverInstalled = AtomicBoolean(false)

    private data class DwmStats(
        val refreshHz: Double,
        val cRefresh: Long,
        val cFramesDropped: Long,
        val cFramesMissed: Long,
        val cFramesLate: Long,
        val cFramesDisplayed: Long
    )

    fun init(args: Array<String>, dataDir: File, startedMillis: Long) {
        val flag = System.getProperty("auralis.perfTrace")?.equals("true", ignoreCase = true) == true
        val probeProp = !System.getProperty("auralis.perfProbe").isNullOrBlank()
        val traceFile = File(dataDir, "trace-perf").isFile
        val argEnabled = args.any { it == "--trace-perf" || it == "--perf-probe" || it.startsWith("--perf-probe=") }
        enabled = flag || probeProp || traceFile || argEnabled
        if (!enabled) return

        launchNanos = System.nanoTime() - ((System.currentTimeMillis() - startedMillis).coerceAtLeast(0L) * 1_000_000L)
        outFile = System.getProperty("auralis.perfOut")?.takeIf { it.isNotBlank() }?.let(::File)
            ?: File(dataDir, "perf-report.json")
        PerfTraceHooks.countSink = { count(it) }
        PerfTraceHooks.flagChecker = { PerfFlags.off(it) }
        FrameLog.enabled = true

        mgmt?.enableThreadMetrics()
        installGcListener()
        installSnapshotObserver()
        startStackSampler()
        cdsMapped = detectCdsMapped()
        refreshHz = queryDwmStats(0L)?.refreshHz ?: 60.0
        mark("profiler_init", "cds=$cdsMapped, mgmt=${mgmt != null}, refreshHz=${"%.2f".format(refreshHz)}, isWindows=$isWindows")
        Log.i(TAG, "PerformanceProfiler enabled (out=${outFile?.absolutePath}, mgmt=${mgmt != null}, refreshHz=${"%.2f".format(refreshHz)}, cds=$cdsMapped)")
    }

    fun count(metric: String) {
        if (!enabled) return
        counters.computeIfAbsent(metric) { AtomicLong() }.incrementAndGet()
    }

    fun mark(name: String, detail: String = "") {
        if (!enabled) return
        val ms = elapsedMs()
        markers += MarkerEvent(ms, name, detail)
        Log.i(TAG, "[mark @${"%.1f".format(ms)}ms] $name${if (detail.isNotEmpty()) " ($detail)" else ""}")
    }

    fun beginSpan(name: String): Int {
        if (!enabled) return 0
        val cycle = spanCounts.computeIfAbsent(name) { AtomicInteger() }.incrementAndGet()
        synchronized(spanLock) {
            if (activeSpan != null) {
                endSpanLocked()
            }
            activeSpan = ActiveSpan(
                name = name,
                cycle = cycle,
                startNanos = System.nanoTime(),
                startCounters = counters.mapValues { it.value.get() },
                startLoadedClasses = mgmt?.totalLoadedClassCount() ?: -1L,
                startJitMs = mgmt?.totalJitCompileMs() ?: -1L,
                startSnapshotCommits = snapshotApplyCount.get(),
                startAllocByBucket = captureAllocSnapshot(),
                startDwm = queryDwmStats(targetHwnd),
                startGcCount = gcEvents.size
            )
        }
        Log.i(TAG, "[span-start] $name#$cycle @${"%.1f".format(elapsedMs())}ms")
        return cycle
    }

    fun endSpan(expectedName: String? = null) {
        if (!enabled) return
        val report = synchronized(spanLock) {
            val current = activeSpan ?: return
            if (expectedName != null && current.name != expectedName) return
            endSpanLocked()
        } ?: return
        logSpanSummary(report)
    }

    private fun endSpanLocked(): SpanReport? {
        val span = activeSpan ?: return null
        activeSpan = null
        val endNanos = System.nanoTime()
        val durationMs = (endNanos - span.startNanos) / 1_000_000.0
        val endAlloc = captureAllocSnapshot()
        val endDwm = queryDwmStats(targetHwnd)
        val hz = endDwm?.refreshHz?.takeIf { it > 1.0 } ?: refreshHz
        val budgetMs = 1000.0 / hz

        val presentIntervals = span.frames.map { it.presentIntervalMs }.filter { it > 0.0 && it < 2000.0 }
        val edtTimes = span.frames.map { it.edtMs }
        val gpuTimes = span.frames.map { it.gpuSwapTotalMs }
        val gpuPlayMax = span.frames.maxOfOrNull { it.gpuPlayMs } ?: 0.0
        val gpuFlushMax = span.frames.maxOfOrNull { it.gpuFlushAndSwapMs } ?: 0.0

        val gcInSpan = synchronized(gcEvents) {
            if (span.startGcCount < gcEvents.size) gcEvents.subList(span.startGcCount, gcEvents.size).toList() else emptyList()
        }
        val counterDeltas = counters.entries.mapNotNull { (k, v) ->
            val delta = v.get() - (span.startCounters[k] ?: 0L)
            if (delta > 0L) k to delta else null
        }.sortedByDescending { it.second }.toMap()

        val procMem = queryWindowsProcessMemoryMb()
        val rt = Runtime.getRuntime()
        val heapUsed = (rt.totalMemory() - rt.freeMemory()) / (1024.0 * 1024.0)
        val skiaResMb = runCatching { Graphics.resourceCacheTotalUsed / (1024.0 * 1024.0) }.getOrDefault(0.0)
        val cpuPct = mgmt?.processCpuLoadPct() ?: -1.0

        fun formatTop(map: Map<String, Int>) = map.entries.sortedByDescending { it.value }.take(12)
            .map { "${it.value * 4}ms ${it.key}" }

        val report = SpanReport(
            name = span.name,
            cycle = span.cycle,
            startOffsetMs = (span.startNanos - launchNanos) / 1_000_000.0,
            durationMs = durationMs,
            frameCount = span.frames.size,
            refreshHz = hz,
            budgetMs = budgetMs,
            presentP50Ms = percentile(presentIntervals, 50.0),
            presentP95Ms = percentile(presentIntervals, 95.0),
            presentP99Ms = percentile(presentIntervals, 99.0),
            presentMaxMs = presentIntervals.maxOrNull() ?: 0.0,
            presentMeanMs = if (presentIntervals.isEmpty()) 0.0 else presentIntervals.average(),
            presentStdDevMs = stdDev(presentIntervals),
            edtP50Ms = percentile(edtTimes, 50.0),
            edtP95Ms = percentile(edtTimes, 95.0),
            edtMaxMs = edtTimes.maxOrNull() ?: 0.0,
            gpuTotalP50Ms = percentile(gpuTimes, 50.0),
            gpuTotalP95Ms = percentile(gpuTimes, 95.0),
            gpuTotalMaxMs = gpuTimes.maxOrNull() ?: 0.0,
            gpuPlayMaxMs = gpuPlayMax,
            gpuFlushSwapMaxMs = gpuFlushMax,
            missedBudgetCount = presentIntervals.count { it > budgetMs * 1.25 },
            dropped60Count = presentIntervals.count { it > 20.0 },
            stutter22Count = presentIntervals.count { it > 22.0 },
            stutter33Count = presentIntervals.count { it > 33.34 },
            loadedClassesDelta = ((mgmt?.totalLoadedClassCount() ?: -1L) - span.startLoadedClasses).let { if (span.startLoadedClasses < 0L) -1L else it },
            jitCompileMsDelta = ((mgmt?.totalJitCompileMs() ?: -1L) - span.startJitMs).let { if (span.startJitMs < 0L) -1L else it },
            gcPauseCount = gcInSpan.size,
            gcPauseMs = gcInSpan.sumOf { it.durationMs },
            edtAllocMb = (endAlloc.edtBytes - span.startAllocByBucket.edtBytes).coerceAtLeast(0L) / (1024.0 * 1024.0),
            skikoAllocMb = (endAlloc.skikoBytes - span.startAllocByBucket.skikoBytes).coerceAtLeast(0L) / (1024.0 * 1024.0),
            workerAllocMb = (endAlloc.workerBytes - span.startAllocByBucket.workerBytes).coerceAtLeast(0L) / (1024.0 * 1024.0),
            totalAllocMb = (endAlloc.totalBytes - span.startAllocByBucket.totalBytes).coerceAtLeast(0L) / (1024.0 * 1024.0),
            snapshotCommitsDelta = snapshotApplyCount.get() - span.startSnapshotCommits,
            skiaResEndMb = skiaResMb,
            workingSetMb = procMem.first,
            privateBytesMb = procMem.second,
            heapUsedMb = heapUsed,
            cpuLoadPct = cpuPct,
            dwmDroppedDelta = ((endDwm?.cFramesDropped ?: 0L) - (span.startDwm?.cFramesDropped ?: 0L)).coerceAtLeast(0L),
            dwmMissedDelta = ((endDwm?.cFramesMissed ?: 0L) - (span.startDwm?.cFramesMissed ?: 0L)).coerceAtLeast(0L),
            occluded = span.everOccluded || com.auralis.music.windows.media.WindowOcclusion.covered.value,
            counterDeltas = counterDeltas,
            edtTopFrames = formatTop(span.edtAppSamples) + formatTop(span.edtLeafSamples).take(6),
            gpuTopFrames = formatTop(span.gpuAppSamples) + formatTop(span.gpuLeafSamples).take(6),
            stallStacks = span.stallStacks.take(24),
            frames = span.frames.toList()
        )
        completedSpans += report
        return report
    }

    private fun logSpanSummary(r: SpanReport) {
        Log.i(
            TAG,
            "[span-end] ${r.name}#${r.cycle} dur=${"%.1f".format(r.durationMs)}ms frames=${r.frameCount} " +
                "present(p50=${"%.2f".format(r.presentP50Ms)} p95=${"%.2f".format(r.presentP95Ms)} p99=${"%.2f".format(r.presentP99Ms)} max=${"%.2f".format(r.presentMaxMs)}ms) " +
                "edtMax=${"%.2f".format(r.edtMaxMs)}ms gpuMax=${"%.2f".format(r.gpuTotalMaxMs)}ms(play=${"%.2f".format(r.gpuPlayMaxMs)} swap=${"%.2f".format(r.gpuFlushSwapMaxMs)}) " +
                "drop60=${r.dropped60Count} stutter22=${r.stutter22Count} " +
                "cls=+${r.loadedClassesDelta} jit=+${r.jitCompileMsDelta}ms gc=${r.gcPauseCount}(${r.gcPauseMs}ms) " +
                "alloc(edt=${"%.2f".format(r.edtAllocMb)}MB skiko=${"%.2f".format(r.skikoAllocMb)}MB) " +
                "ws=${"%.1f".format(r.workingSetMb)}MB heap=${"%.1f".format(r.heapUsedMb)}MB skia=${"%.2f".format(r.skiaResEndMb)}MB occ=${r.occluded}"
        )
    }

    fun attachWindow(window: Window, windowHandle: Long) {
        if (!enabled) return
        targetHwnd = windowHandle
        refreshHz = queryDwmStats(windowHandle)?.refreshHz ?: refreshHz
        val layer = findSkiaLayer(window) ?: return
        if (hookedLayer === layer) return
        hookedLayer = layer
        renderApiName = runCatching { layer.renderApi.name }.getOrDefault("unknown")
        contentScale = runCatching { layer.contentScale }.getOrDefault(1f)
        windowDimensions = "${window.width}x${window.height}"

        val originalDelegate = layer.renderDelegate
        if (originalDelegate != null) {
            layer.renderDelegate = object : SkikoRenderDelegate {
                override fun onRender(canvas: SkiaCanvas, width: Int, height: Int, nanoTime: Long) {
                    ensureRedrawerHooked(layer)
                    windowDimensions = "${width}x${height}"
                    val t0 = System.nanoTime()
                    edtInFlightStartNs.set(t0)
                    val alloc0 = currentThreadAllocatedBytes()
                    try {
                        originalDelegate.onRender(canvas, width, height, nanoTime)
                    } finally {
                        val t1 = System.nanoTime()
                        edtInFlightStartNs.set(0L)
                        lastEdtRecordNs = t1 - t0
                        val alloc1 = currentThreadAllocatedBytes()
                        lastEdtAllocBytes = if (alloc0 >= 0L && alloc1 >= alloc0) alloc1 - alloc0 else -1L
                    }
                }
            }
        }
        ensureRedrawerHooked(layer)
        mark("window_hooks_attached", "api=$renderApiName adapter=$adapterName vram=${adapterVramMb}MB scale=$contentScale")
    }

    private fun ensureRedrawerHooked(layer: SkiaLayer) {
        val manager = runCatching {
            SkiaLayer::class.java.getDeclaredField("redrawerManager").apply { isAccessible = true }.get(layer)
        }.getOrNull() ?: return
        val redrawer: Any = runCatching {
            manager.javaClass.getMethod("getRedrawer").invoke(manager)
        }.getOrNull() ?: return
        if (hookedRedrawer === redrawer) return
        hookedRedrawer = redrawer
        runCatching {
            val adapterField = redrawer.javaClass.getDeclaredField("adapterName").apply { isAccessible = true }
            adapterName = adapterField.get(redrawer) as? String ?: adapterName
            val memField = redrawer.javaClass.getDeclaredField("adapterMemorySize").apply { isAccessible = true }
            adapterVramMb = ((memField.getLong(redrawer)) / (1024L * 1024L))
        }
        runCatching {
            val contextHandlerField = redrawer.javaClass.getDeclaredField("contextHandler").apply { isAccessible = true }
            val handler = contextHandlerField.get(redrawer)
            if (handler != null) {
                if (adapterName == "unknown") {
                    runCatching {
                        val info = handler.javaClass.getMethod("rendererInfo").invoke(handler) as? String
                        if (!info.isNullOrBlank()) adapterName = info.lineSequence().firstOrNull()?.take(120) ?: adapterName
                    }
                }
                val baseClass = generateSequence<Class<*>>(handler.javaClass) { it.superclass }
                    .firstOrNull { c -> c.declaredFields.any { it.name == "drawContent" } }
                if (baseClass != null) {
                    val drawContentField = baseClass.getDeclaredField("drawContent").apply { isAccessible = true }
                    @Suppress("UNCHECKED_CAST")
                    val origDraw = drawContentField.get(handler) as? Function1<SkiaCanvas, Unit>
                    if (origDraw != null) {
                        val wrapped: Function1<SkiaCanvas, Unit> = { canvas ->
                            val p0 = System.nanoTime()
                            try {
                                origDraw.invoke(canvas)
                            } finally {
                                lastGpuPlayNs = System.nanoTime() - p0
                            }
                        }
                        drawContentField.set(handler, wrapped)
                    }
                }
            }
        }
        runCatching {
            val awtBase = generateSequence<Class<*>>(redrawer.javaClass) { it.superclass }
                .firstOrNull { c -> c.declaredFields.any { it.name == "deviceAnalytics" } } ?: return
            val field = awtBase.getDeclaredField("deviceAnalytics").apply { isAccessible = true }
            val original = field.get(redrawer) ?: return
            val iface = field.type
            val wrapped = java.lang.reflect.Proxy.newProxyInstance(
                iface.classLoader,
                arrayOf(iface)
            ) { proxy, method, methodArgs ->
                when (method.name) {
                    "beforeFrameRender" -> {
                        gpuInFlightStartNs.set(System.nanoTime())
                        if (methodArgs == null) method.invoke(original) else method.invoke(original, *methodArgs)
                    }
                    "afterFrameRender" -> {
                        val res = if (methodArgs == null) method.invoke(original) else method.invoke(original, *methodArgs)
                        val now = System.nanoTime()
                        val gpuStart = gpuInFlightStartNs.getAndSet(0L)
                        val prevPresent = lastAfterFramePresentNs
                        lastAfterFramePresentNs = now
                        val gpuTotalNs = if (gpuStart > 0L) now - gpuStart else 0L
                        val playNs = lastGpuPlayNs
                        val flushSwapNs = (gpuTotalNs - playNs).coerceAtLeast(0L)
                        val intervalMs = if (prevPresent > 0L) (now - prevPresent) / 1_000_000.0 else 0.0
                        recordPresentedFrame(
                            presentNs = now,
                            edtNs = lastEdtRecordNs,
                            edtAllocBytes = lastEdtAllocBytes,
                            gpuPlayNs = playNs,
                            gpuTotalNs = gpuTotalNs,
                            gpuFlushSwapNs = flushSwapNs,
                            presentIntervalMs = intervalMs
                        )
                        res
                    }
                    "equals" -> proxy === methodArgs?.firstOrNull()
                    "hashCode" -> System.identityHashCode(proxy)
                    "toString" -> "PerfProxy($original)"
                    else -> if (methodArgs == null) method.invoke(original) else method.invoke(original, *methodArgs)
                }
            }
            field.set(redrawer, wrapped)
        }.onFailure {
            Log.w(TAG, "DeviceAnalytics hook unavailable: ${it.message}")
        }
    }

    private fun recordPresentedFrame(
        presentNs: Long,
        edtNs: Long,
        edtAllocBytes: Long,
        gpuPlayNs: Long,
        gpuTotalNs: Long,
        gpuFlushSwapNs: Long,
        presentIntervalMs: Double
    ) {
        val skiaResMb = runCatching { Graphics.resourceCacheTotalUsed / (1024.0 * 1024.0) }.getOrDefault(0.0)
        val skiaFontMb = runCatching { Graphics.fontCacheUsed / (1024.0 * 1024.0) }.getOrDefault(0.0)
        synchronized(spanLock) {
            val span = activeSpan ?: return
            if (com.auralis.music.windows.media.WindowOcclusion.covered.value) span.everOccluded = true
            val dims = windowDimensions.split('x')
            val w = dims.getOrNull(0)?.toIntOrNull() ?: 0
            val h = dims.getOrNull(1)?.toIntOrNull() ?: 0
            val sample = FrameTraceSample(
                index = span.frames.size,
                tMs = (presentNs - span.startNanos) / 1_000_000.0,
                span = "${span.name}#${span.cycle}",
                width = w,
                height = h,
                edtMs = edtNs / 1_000_000.0,
                layoutMs = 0.0,
                drawRecMs = 0.0,
                gpuPlayMs = gpuPlayNs / 1_000_000.0,
                gpuSwapTotalMs = gpuTotalNs / 1_000_000.0,
                gpuFlushAndSwapMs = gpuFlushSwapNs / 1_000_000.0,
                presentIntervalMs = presentIntervalMs,
                edtAllocKb = if (edtAllocBytes >= 0L) edtAllocBytes / 1024L else -1L,
                skiaResMb = skiaResMb,
                skiaFontMb = skiaFontMb,
                recomposes = 0,
                snapshotCommits = snapshotApplyCount.get().toInt(),
                parts = null
            )
            span.frames += sample
            currentFrameStats = sample
        }
    }

    private fun startStackSampler() {
        if (!samplerStarted.compareAndSet(false, true)) return
        Thread({
            var lastEdtStallRecordNs = 0L
            var lastGpuStallRecordNs = 0L
            while (enabled) {
                val spanActive = synchronized(spanLock) { activeSpan != null }
                val now = System.nanoTime()
                val edtStart = edtInFlightStartNs.get()
                val gpuStart = gpuInFlightStartNs.get()
                val edtElapsedMs = if (edtStart > 0L) (now - edtStart) / 1_000_000.0 else 0.0
                val gpuElapsedMs = if (gpuStart > 0L) (now - gpuStart) / 1_000_000.0 else 0.0
                val edtStalled = edtElapsedMs > 12.0
                val gpuStalled = gpuElapsedMs > 12.0

                if (spanActive || edtStalled || gpuStalled) {
                    val traces = Thread.getAllStackTraces()
                    val edtEntry = traces.entries.firstOrNull { it.key.name.startsWith("AWT-EventQueue") }
                    val skikoEntries = traces.entries.filter {
                        it.key.name.startsWith("pool-") || it.key.name.contains("Skiko", ignoreCase = true)
                    }

                    synchronized(spanLock) {
                        val span = activeSpan
                        if (span != null) {
                            span.totalSamples++
                            val edtStack = edtEntry?.value
                            if (edtStack != null && !isEdtIdle(edtStack)) {
                                span.edtBusySamples++
                                span.edtLeafSamples.merge("${edtStack[0].className}.${edtStack[0].methodName}", 1, Int::plus)
                                edtStack.firstOrNull { it.className.startsWith("com.auralis") }?.let {
                                    span.edtAppSamples.merge("${it.className}.${it.methodName}:${it.lineNumber}", 1, Int::plus)
                                }
                            }
                            for (skiko in skikoEntries) {
                                val st = skiko.value
                                if (!isWorkerIdle(st)) {
                                    span.gpuBusySamples++
                                    span.gpuLeafSamples.merge("${st[0].className}.${st[0].methodName}", 1, Int::plus)
                                    st.firstOrNull { it.className.startsWith("com.auralis") || it.className.startsWith("org.jetbrains.skiko") }?.let {
                                        span.gpuAppSamples.merge("${it.className}.${it.methodName}:${it.lineNumber}", 1, Int::plus)
                                    }
                                }
                            }
                            if (edtStalled && edtEntry != null && now - lastEdtStallRecordNs > 25_000_000L && span.stallStacks.count { it.contains("EDT(") } < 24) {
                                lastEdtStallRecordNs = now
                                span.stallStacks += buildString {
                                    append("t=${"%.1f".format((now - span.startNanos) / 1e6)}ms EDT(${"%.1f".format(edtElapsedMs)}ms): ")
                                    append(edtEntry.value.take(14).joinToString(" <- ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" })
                                }
                            }
                            if (gpuStalled && now - lastGpuStallRecordNs > 25_000_000L && span.stallStacks.count { it.contains("GPU(") } < 20) {
                                val busySkiko = skikoEntries.firstOrNull { !isWorkerIdle(it.value) }
                                if (busySkiko != null) {
                                    lastGpuStallRecordNs = now
                                    span.stallStacks += buildString {
                                        append("t=${"%.1f".format((now - span.startNanos) / 1e6)}ms GPU(${"%.1f".format(gpuElapsedMs)}ms): ")
                                        append(busySkiko.value.take(14).joinToString(" <- ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" })
                                    }
                                }
                            }
                        }
                    }
                    Thread.sleep(4)
                } else {
                    Thread.sleep(20)
                }
            }
        }, "perf-stack-sampler").apply { isDaemon = true; priority = Thread.MAX_PRIORITY; start() }
    }

    private fun isEdtIdle(stack: Array<StackTraceElement>): Boolean =
        stack.isEmpty() || stack.take(8).any { it.methodName == "getNextEvent" || it.methodName == "park" && stack.any { f -> f.methodName == "getNextEvent" } }

    private fun isWorkerIdle(stack: Array<StackTraceElement>): Boolean =
        stack.isEmpty() || stack.take(6).any { it.methodName == "getTask" }

    private fun installGcListener() {
        if (!gcListenerInstalled.compareAndSet(false, true)) return
        val bridge = mgmt ?: return
        bridge.installGcListener { gcName, action, cause, durationMs, beforeHeap, afterHeap ->
            val spanName = activeSpan?.let { "${it.name}#${it.cycle}" }
            val ev = GcEvent(
                timeMs = elapsedMs(),
                gcName = gcName,
                action = action,
                cause = cause,
                durationMs = durationMs,
                heapBeforeMb = beforeHeap,
                heapAfterMb = afterHeap,
                span = spanName
            )
            gcEvents += ev
            if (durationMs >= 5L || spanName != null) {
                Log.i(TAG, "[gc @${"%.1f".format(ev.timeMs)}ms] ${ev.gcName} (${ev.cause}) ${ev.durationMs}ms ${"%.1f".format(ev.heapBeforeMb)}->${"%.1f".format(ev.heapAfterMb)}MB span=${ev.span}")
            }
        }
    }

    private fun installSnapshotObserver() {
        if (!snapshotObserverInstalled.compareAndSet(false, true)) return
        Snapshot.registerApplyObserver { modified, _ ->
            snapshotApplyCount.incrementAndGet()
            if (activeSpan != null) {
                for (item in modified) {
                    val key = item.javaClass.simpleName.ifBlank { item.javaClass.name }
                    snapshotModifiedClasses.computeIfAbsent(key) { AtomicLong() }.incrementAndGet()
                }
            }
        }
    }

    private fun currentThreadAllocatedBytes(): Long =
        mgmt?.currentThreadAllocatedBytes() ?: -1L

    private fun captureAllocSnapshot(): JvmAllocSnapshot =
        mgmt?.captureAllocSnapshot() ?: JvmAllocSnapshot(0, 0, 0, 0)

    private fun detectCdsMapped(): Boolean? =
        mgmt?.isCdsConfigured()
            ?: System.getProperty("auralis.cdsArchive")?.takeIf { it.isNotBlank() }?.let { name ->
                File(System.getProperty("java.home").orEmpty()).parentFile?.resolve("app/$name")?.isFile
                    ?: File(System.getProperty("compose.application.resources.dir").orEmpty()).parentFile?.resolve(name)?.isFile
            }

    fun writeReport(extraMetadata: Map<String, Any?> = emptyMap(), target: File? = outFile): File? {
        if (!enabled) return null
        val file = target ?: outFile ?: return null
        val root = JSONObject()
        val env = JSONObject().apply {
            put("pid", ProcessHandle.current().pid())
            put("os", System.getProperty("os.name"))
            put("javaVersion", System.getProperty("java.version"))
            put("jpackageVersion", System.getProperty("jpackage.app-version") ?: "dev")
            put("renderApi", renderApiName)
            put("adapterName", adapterName)
            put("adapterVramMb", adapterVramMb)
            put("contentScale", contentScale)
            put("windowDimensions", windowDimensions)
            put("refreshHz", refreshHz)
            put("cdsConfigured", cdsMapped)
            put("skiaResourceCacheLimitMb", runCatching { Graphics.resourceCacheTotalLimit / (1024.0 * 1024.0) }.getOrDefault(-1.0))
            put("skiaResourceCacheUsedMb", runCatching { Graphics.resourceCacheTotalUsed / (1024.0 * 1024.0) }.getOrDefault(-1.0))
            put("perfOff", PerfFlags.activeList().joinToString(","))
            put("totalLoadedClasses", mgmt?.totalLoadedClassCount() ?: -1L)
            put("totalJitCompileMs", mgmt?.totalJitCompileMs() ?: -1L)
            put("jvmMgmtAvailable", mgmt != null)
            val mem = queryWindowsProcessMemoryMb()
            put("workingSetMb", mem.first)
            put("privateBytesMb", mem.second)
            val rt = Runtime.getRuntime()
            put("heapUsedMb", (rt.totalMemory() - rt.freeMemory()) / (1024.0 * 1024.0))
            put("heapCommittedMb", rt.totalMemory() / (1024.0 * 1024.0))
            extraMetadata.forEach { (k, v) -> put(k, v) }
        }
        root.put("environment", env)

        val markersJson = JSONArray()
        synchronized(markers) {
            markers.forEach { m ->
                markersJson.put(JSONObject().apply {
                    put("tMs", m.timeMs)
                    put("name", m.name)
                    put("detail", m.detail)
                })
            }
        }
        root.put("markers", markersJson)

        val gcsJson = JSONArray()
        synchronized(gcEvents) {
            gcEvents.forEach { g ->
                gcsJson.put(JSONObject().apply {
                    put("tMs", g.timeMs)
                    put("name", g.gcName)
                    put("cause", g.cause)
                    put("durationMs", g.durationMs)
                    put("heapBeforeMb", g.heapBeforeMb)
                    put("heapAfterMb", g.heapAfterMb)
                    put("span", g.span)
                })
            }
        }
        root.put("gcEvents", gcsJson)

        val spansJson = JSONArray()
        synchronized(completedSpans) {
            completedSpans.forEach { s ->
                spansJson.put(JSONObject().apply {
                    put("name", s.name)
                    put("cycle", s.cycle)
                    put("startOffsetMs", s.startOffsetMs)
                    put("durationMs", s.durationMs)
                    put("frameCount", s.frameCount)
                    put("refreshHz", s.refreshHz)
                    put("budgetMs", s.budgetMs)
                    put("presentP50Ms", s.presentP50Ms)
                    put("presentP95Ms", s.presentP95Ms)
                    put("presentP99Ms", s.presentP99Ms)
                    put("presentMaxMs", s.presentMaxMs)
                    put("presentMeanMs", s.presentMeanMs)
                    put("presentStdDevMs", s.presentStdDevMs)
                    put("edtP50Ms", s.edtP50Ms)
                    put("edtP95Ms", s.edtP95Ms)
                    put("edtMaxMs", s.edtMaxMs)
                    put("gpuTotalP50Ms", s.gpuTotalP50Ms)
                    put("gpuTotalP95Ms", s.gpuTotalP95Ms)
                    put("gpuTotalMaxMs", s.gpuTotalMaxMs)
                    put("gpuPlayMaxMs", s.gpuPlayMaxMs)
                    put("gpuFlushSwapMaxMs", s.gpuFlushSwapMaxMs)
                    put("missedBudgetCount", s.missedBudgetCount)
                    put("dropped60Count", s.dropped60Count)
                    put("stutter22Count", s.stutter22Count)
                    put("stutter33Count", s.stutter33Count)
                    put("loadedClassesDelta", s.loadedClassesDelta)
                    put("jitCompileMsDelta", s.jitCompileMsDelta)
                    put("gcPauseCount", s.gcPauseCount)
                    put("gcPauseMs", s.gcPauseMs)
                    put("edtAllocMb", s.edtAllocMb)
                    put("skikoAllocMb", s.skikoAllocMb)
                    put("workerAllocMb", s.workerAllocMb)
                    put("totalAllocMb", s.totalAllocMb)
                    put("snapshotCommitsDelta", s.snapshotCommitsDelta)
                    put("skiaResEndMb", s.skiaResEndMb)
                    put("workingSetMb", s.workingSetMb)
                    put("privateBytesMb", s.privateBytesMb)
                    put("heapUsedMb", s.heapUsedMb)
                    put("cpuLoadPct", s.cpuLoadPct)
                    put("dwmDroppedDelta", s.dwmDroppedDelta)
                    put("dwmMissedDelta", s.dwmMissedDelta)
                    put("occluded", s.occluded)
                    put("counters", JSONObject(s.counterDeltas))
                    put("edtTopFrames", JSONArray(s.edtTopFrames))
                    put("gpuTopFrames", JSONArray(s.gpuTopFrames))
                    put("stallStacks", JSONArray(s.stallStacks))
                    put("frames", JSONArray().apply {
                        s.frames.forEach { f ->
                            put(JSONObject().apply {
                                put("i", f.index)
                                put("tMs", f.tMs)
                                put("edtMs", f.edtMs)
                                put("gpuPlayMs", f.gpuPlayMs)
                                put("gpuSwapTotalMs", f.gpuSwapTotalMs)
                                put("gpuFlushSwapMs", f.gpuFlushAndSwapMs)
                                put("presentIntervalMs", f.presentIntervalMs)
                                put("edtAllocKb", f.edtAllocKb)
                                put("skiaResMb", f.skiaResMb)
                            })
                        }
                    })
                })
            }
        }
        root.put("spans", spansJson)

        val globalCounters = JSONObject()
        counters.forEach { (k, v) -> globalCounters.put(k, v.get()) }
        root.put("totalCounters", globalCounters)

        val modClasses = JSONObject()
        snapshotModifiedClasses.entries.sortedByDescending { it.value.get() }.take(25)
            .forEach { (k, v) -> modClasses.put(k, v.get()) }
        root.put("snapshotModifiedClasses", modClasses)

        file.parentFile?.mkdirs()
        file.writeText(root.toString(2))
        Log.i(TAG, "Wrote performance report to ${file.absolutePath}")
        return file
    }

    private fun elapsedMs(): Double = (System.nanoTime() - launchNanos) / 1_000_000.0

    private fun findSkiaLayer(container: Container): SkiaLayer? {
        for (child in container.components) {
            if (child is SkiaLayer) return child
            if (child is Container) findSkiaLayer(child)?.let { return it }
        }
        return null
    }

    private fun percentile(values: List<Double>, p: Double): Double {
        if (values.isEmpty()) return 0.0
        val sorted = values.sorted()
        val idx = ((p / 100.0) * (sorted.size - 1)).coerceIn(0.0, (sorted.size - 1).toDouble())
        val lo = idx.toInt()
        val hi = (lo + 1).coerceAtMost(sorted.size - 1)
        val frac = idx - lo
        return sorted[lo] * (1.0 - frac) + sorted[hi] * frac
    }

    private fun stdDev(values: List<Double>): Double {
        if (values.size < 2) return 0.0
        val mean = values.average()
        return sqrt(values.sumOf { (it - mean).pow(2) } / values.size)
    }

    private fun queryDwmStats(hwndLong: Long): DwmStats? {
        if (!isWindows) return null
        return runCatching {
            val info = DwmTimingInfo()
            val hwnd = if (hwndLong != 0L) HWND(Pointer(hwndLong)) else null
            // On Windows 8+, DwmGetCompositionTimingInfo requires NULL hwnd (returns E_INVALIDARG for non-null).
            var hr = DwmApi.INSTANCE.DwmGetCompositionTimingInfo(null, info)
            if (hr != 0 && hwnd != null) {
                hr = DwmApi.INSTANCE.DwmGetCompositionTimingInfo(hwnd, info)
            }
            if (hr != 0) return null
            val num = info.rateRefresh.uiNumerator.toDouble()
            val den = info.rateRefresh.uiDenominator.toDouble().coerceAtLeast(1.0)
            DwmStats(
                refreshHz = num / den,
                cRefresh = info.cRefresh,
                cFramesDropped = info.cFramesDropped,
                cFramesMissed = info.cFramesMissed,
                cFramesLate = info.cFramesLate,
                cFramesDisplayed = info.cFramesDisplayed
            )
        }.getOrNull()
    }

    private fun queryWindowsProcessMemoryMb(): Pair<Double, Double> {
        if (!isWindows) return -1.0 to -1.0
        return runCatching {
            val counters = ProcessMemoryCountersEx()
            val ok = PsapiExt.INSTANCE.GetProcessMemoryInfo(Kernel32.INSTANCE.GetCurrentProcess(), counters, counters.size())
            if (!ok) return -1.0 to -1.0
            val wsMb = counters.WorkingSetSize.toLong() / (1024.0 * 1024.0)
            val privMb = counters.PrivateUsage.toLong() / (1024.0 * 1024.0)
            wsMb to privMb
        }.getOrDefault(-1.0 to -1.0)
    }

    private interface DwmApi : StdCallLibrary {
        fun DwmGetCompositionTimingInfo(hwnd: HWND?, pTimingInfo: DwmTimingInfo): Int

        companion object {
            val INSTANCE: DwmApi by lazy { Native.load("dwmapi", DwmApi::class.java) }
        }
    }

    private interface PsapiExt : StdCallLibrary {
        fun GetProcessMemoryInfo(hProcess: com.sun.jna.platform.win32.WinNT.HANDLE, ppsmemCounters: ProcessMemoryCountersEx, cb: Int): Boolean

        companion object {
            val INSTANCE: PsapiExt by lazy { Native.load("psapi", PsapiExt::class.java) }
        }
    }

    @Structure.FieldOrder("uiNumerator", "uiDenominator")
    class UnsignedRatio : Structure(ALIGN_NONE) {
        @JvmField var uiNumerator: Int = 0
        @JvmField var uiDenominator: Int = 1
    }

    @Structure.FieldOrder(
        "cbSize", "rateRefresh", "qpcRefreshPeriod", "rateCompose", "qpcVBlank",
        "cRefresh", "cDXRefresh", "qpcCompose", "cFrame", "cDXPresent", "cRefreshFrame",
        "cFrameSubmitted", "cDXPresentSubmitted", "cFrameConfirmed", "cDXPresentConfirmed",
        "cRefreshConfirmed", "cDXRefreshConfirmed", "cFramesLate", "cFramesOutstanding",
        "cFrameDisplayed", "qpcFrameDisplayed", "cRefreshFrameDisplayed", "cFrameComplete",
        "qpcFrameComplete", "cFramePending", "qpcFramePending", "cFramesDisplayed",
        "cFramesComplete", "cFramesPending", "cFramesAvailable", "cFramesDropped",
        "cFramesMissed", "cRefreshNextDisplayed", "cRefreshNextPresented",
        "cRefreshesDisplayed", "cRefreshesPresented", "cRefreshStarted",
        "cPixelsReceived", "cPixelsDrawn", "cBuffersEmpty"
    )
    class DwmTimingInfo : Structure(ALIGN_NONE) {
        @JvmField var cbSize: Int = 292
        @JvmField var rateRefresh: UnsignedRatio = UnsignedRatio()
        @JvmField var qpcRefreshPeriod: Long = 0
        @JvmField var rateCompose: UnsignedRatio = UnsignedRatio()
        @JvmField var qpcVBlank: Long = 0
        @JvmField var cRefresh: Long = 0
        @JvmField var cDXRefresh: Int = 0
        @JvmField var qpcCompose: Long = 0
        @JvmField var cFrame: Long = 0
        @JvmField var cDXPresent: Int = 0
        @JvmField var cRefreshFrame: Long = 0
        @JvmField var cFrameSubmitted: Long = 0
        @JvmField var cDXPresentSubmitted: Int = 0
        @JvmField var cFrameConfirmed: Long = 0
        @JvmField var cDXPresentConfirmed: Int = 0
        @JvmField var cRefreshConfirmed: Long = 0
        @JvmField var cDXRefreshConfirmed: Int = 0
        @JvmField var cFramesLate: Long = 0
        @JvmField var cFramesOutstanding: Int = 0
        @JvmField var cFrameDisplayed: Long = 0
        @JvmField var qpcFrameDisplayed: Long = 0
        @JvmField var cRefreshFrameDisplayed: Long = 0
        @JvmField var cFrameComplete: Long = 0
        @JvmField var qpcFrameComplete: Long = 0
        @JvmField var cFramePending: Long = 0
        @JvmField var qpcFramePending: Long = 0
        @JvmField var cFramesDisplayed: Long = 0
        @JvmField var cFramesComplete: Long = 0
        @JvmField var cFramesPending: Long = 0
        @JvmField var cFramesAvailable: Long = 0
        @JvmField var cFramesDropped: Long = 0
        @JvmField var cFramesMissed: Long = 0
        @JvmField var cRefreshNextDisplayed: Long = 0
        @JvmField var cRefreshNextPresented: Long = 0
        @JvmField var cRefreshesDisplayed: Long = 0
        @JvmField var cRefreshesPresented: Long = 0
        @JvmField var cRefreshStarted: Long = 0
        @JvmField var cPixelsReceived: Long = 0
        @JvmField var cPixelsDrawn: Long = 0
        @JvmField var cBuffersEmpty: Long = 0

        init {
            cbSize = size()
        }
    }

    @Structure.FieldOrder(
        "cb", "PageFaultCount", "PeakWorkingSetSize", "WorkingSetSize",
        "QuotaPeakPagedPoolUsage", "QuotaPagedPoolUsage", "QuotaPeakNonPagedPoolUsage",
        "QuotaNonPagedPoolUsage", "PagefileUsage", "PeakPagefileUsage", "PrivateUsage"
    )
    class ProcessMemoryCountersEx : Structure() {
        @JvmField var cb: Int = size()
        @JvmField var PageFaultCount: Int = 0
        @JvmField var PeakWorkingSetSize: com.sun.jna.platform.win32.BaseTSD.SIZE_T = com.sun.jna.platform.win32.BaseTSD.SIZE_T(0)
        @JvmField var WorkingSetSize: com.sun.jna.platform.win32.BaseTSD.SIZE_T = com.sun.jna.platform.win32.BaseTSD.SIZE_T(0)
        @JvmField var QuotaPeakPagedPoolUsage: com.sun.jna.platform.win32.BaseTSD.SIZE_T = com.sun.jna.platform.win32.BaseTSD.SIZE_T(0)
        @JvmField var QuotaPagedPoolUsage: com.sun.jna.platform.win32.BaseTSD.SIZE_T = com.sun.jna.platform.win32.BaseTSD.SIZE_T(0)
        @JvmField var QuotaPeakNonPagedPoolUsage: com.sun.jna.platform.win32.BaseTSD.SIZE_T = com.sun.jna.platform.win32.BaseTSD.SIZE_T(0)
        @JvmField var QuotaNonPagedPoolUsage: com.sun.jna.platform.win32.BaseTSD.SIZE_T = com.sun.jna.platform.win32.BaseTSD.SIZE_T(0)
        @JvmField var PagefileUsage: com.sun.jna.platform.win32.BaseTSD.SIZE_T = com.sun.jna.platform.win32.BaseTSD.SIZE_T(0)
        @JvmField var PeakPagefileUsage: com.sun.jna.platform.win32.BaseTSD.SIZE_T = com.sun.jna.platform.win32.BaseTSD.SIZE_T(0)
        @JvmField var PrivateUsage: com.sun.jna.platform.win32.BaseTSD.SIZE_T = com.sun.jna.platform.win32.BaseTSD.SIZE_T(0)
    }
}
