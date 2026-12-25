package com.auralis.music.windows.dev

import java.lang.management.CompilationMXBean
import java.lang.management.ManagementFactory
import javax.management.NotificationEmitter
import javax.management.NotificationListener
import javax.management.openmbean.CompositeData

internal data class JvmAllocSnapshot(
    val edtBytes: Long,
    val skikoBytes: Long,
    val workerBytes: Long,
    val totalBytes: Long
)

internal interface JvmMgmtBridge {
    fun enableThreadMetrics()
    fun totalLoadedClassCount(): Long
    fun totalJitCompileMs(): Long
    fun processCpuLoadPct(): Double
    fun currentThreadAllocatedBytes(): Long
    fun captureAllocSnapshot(): JvmAllocSnapshot
    fun isCdsConfigured(): Boolean
    fun installGcListener(
        onGc: (gcName: String, action: String, cause: String, durationMs: Long, heapBeforeMb: Double, heapAfterMb: Double) -> Unit
    )
}

internal class JvmMgmtBridgeImpl : JvmMgmtBridge {
    private val classLoadingBean = ManagementFactory.getClassLoadingMXBean()
    private val compilationBean: CompilationMXBean? = ManagementFactory.getCompilationMXBean()
    private val osBean = ManagementFactory.getOperatingSystemMXBean() as? com.sun.management.OperatingSystemMXBean
    private val sunThreadBean = ManagementFactory.getThreadMXBean() as? com.sun.management.ThreadMXBean

    override fun enableThreadMetrics() {
        sunThreadBean?.let { bean ->
            runCatching {
                if (bean.isThreadAllocatedMemorySupported && !bean.isThreadAllocatedMemoryEnabled) {
                    bean.isThreadAllocatedMemoryEnabled = true
                }
                if (bean.isThreadCpuTimeSupported && !bean.isThreadCpuTimeEnabled) {
                    bean.isThreadCpuTimeEnabled = true
                }
            }
        }
    }

    override fun totalLoadedClassCount(): Long =
        runCatching { classLoadingBean.totalLoadedClassCount }.getOrDefault(-1L)

    override fun totalJitCompileMs(): Long =
        runCatching { compilationBean?.totalCompilationTime ?: -1L }.getOrDefault(-1L)

    override fun processCpuLoadPct(): Double {
        val v = runCatching { (osBean?.processCpuLoad ?: -1.0) * 100.0 }.getOrDefault(-1.0)
        return if (v < 0.0) -1.0 else v
    }

    override fun currentThreadAllocatedBytes(): Long {
        val bean = sunThreadBean ?: return -1L
        return runCatching { bean.getThreadAllocatedBytes(Thread.currentThread().threadId()) }.getOrDefault(-1L)
    }

    override fun captureAllocSnapshot(): JvmAllocSnapshot {
        val bean = sunThreadBean ?: return JvmAllocSnapshot(0, 0, 0, 0)
        return runCatching {
            val ids = bean.allThreadIds
            val infos = bean.getThreadInfo(ids, 0)
            val bytes = bean.getThreadAllocatedBytes(ids)
            var edt = 0L; var skiko = 0L; var worker = 0L; var total = 0L
            for (i in ids.indices) {
                val b = bytes[i].coerceAtLeast(0L)
                total += b
                val name = infos[i]?.threadName.orEmpty()
                when {
                    name.startsWith("AWT-EventQueue") -> edt += b
                    name.startsWith("pool-") || name.contains("Skiko", ignoreCase = true) -> skiko += b
                    name.startsWith("DefaultDispatcher") -> worker += b
                }
            }
            JvmAllocSnapshot(edt, skiko, worker, total)
        }.getOrDefault(JvmAllocSnapshot(0, 0, 0, 0))
    }

    override fun isCdsConfigured(): Boolean = runCatching {
        ManagementFactory.getRuntimeMXBean().inputArguments.any { it.startsWith("-XX:SharedArchiveFile=") }
    }.getOrDefault(false)

    override fun installGcListener(
        onGc: (gcName: String, action: String, cause: String, durationMs: Long, heapBeforeMb: Double, heapAfterMb: Double) -> Unit
    ) {
        val listener = NotificationListener { notification, _ ->
            if (notification.type != com.sun.management.GarbageCollectionNotificationInfo.GARBAGE_COLLECTION_NOTIFICATION) {
                return@NotificationListener
            }
            val cd = notification.userData as? CompositeData ?: return@NotificationListener
            val info = com.sun.management.GarbageCollectionNotificationInfo.from(cd)
            val beforeHeap = info.gcInfo.memoryUsageBeforeGc.values.sumOf { it.used } / (1024.0 * 1024.0)
            val afterHeap = info.gcInfo.memoryUsageAfterGc.values.sumOf { it.used } / (1024.0 * 1024.0)
            onGc(info.gcName, info.gcAction, info.gcCause, info.gcInfo.duration, beforeHeap, afterHeap)
        }
        ManagementFactory.getGarbageCollectorMXBeans().forEach { gc ->
            (gc as? NotificationEmitter)?.addNotificationListener(listener, null, null)
        }
    }
}
