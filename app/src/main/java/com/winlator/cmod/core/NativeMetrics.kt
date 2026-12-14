package com.winlator.cmod.core

import android.os.Process
import android.util.Log
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** One serial worker for all visible metrics consumers. Idle threads expire. */
object NativeMetrics {
    const val CPU = 1
    const val MEMORY = 2
    const val TEMPERATURE = 4
    const val GPU = 8
    const val POWER = 16
    const val FREQUENCY = 32

    const val USAGE = 0
    const val TOTAL_KIB = 1
    const val AVAILABLE_KIB = 2
    const val CELSIUS = 3
    const val BUSY = 4
    const val CURRENT = 5
    const val VOLTAGE = 6
    const val WATTS = 7
    const val MHZ = 8
    const val COUNT = 9

    private val worker = ScheduledThreadPoolExecutor(1) { job ->
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            job.run()
        }, "WinLite-metrics")
    }

    init {
        System.loadLibrary("ludashix11")
        worker.removeOnCancelPolicy = true
        worker.setKeepAliveTime(5, TimeUnit.SECONDS)
        worker.allowCoreThreadTimeOut(true)
    }

    @JvmStatic
    fun every(intervalMs: Long, sample: Runnable): ScheduledFuture<*> =
        worker.scheduleWithFixedDelay({
            try {
                sample.run()
            } catch (e: RuntimeException) {
                Log.w("WinLite-metrics", "Sample failed", e)
            }
        }, 0, intervalMs, TimeUnit.MILLISECONDS)

    @JvmStatic
    fun afterSamples(cleanup: Runnable) = worker.execute(cleanup)

    @JvmStatic
    @Synchronized
    external fun stopGpu()

    @JvmStatic
    @Synchronized
    external fun read(mask: Int, values: LongArray)
}
