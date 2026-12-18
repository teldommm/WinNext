package com.winlite.platform.metrics

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Serializes native metrics sampling and cleanup across visible consumers. */
@OptIn(ExperimentalCoroutinesApi::class)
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

    private val worker = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    init {
        System.loadLibrary("winlite_x11")
    }

    @JvmStatic
    fun every(intervalMs: Long, sample: Runnable): Job = worker.launch {
        while (isActive) {
            try {
                sample.run()
            } catch (e: RuntimeException) {
                Log.w("WinLite-metrics", "Sample failed", e)
            }
            delay(intervalMs)
        }
    }

    @JvmStatic
    fun afterSamples(cleanup: Runnable) {
        worker.launch { cleanup.run() }
    }

    @JvmStatic
    @Synchronized
    external fun stopGpu()

    @JvmStatic
    @Synchronized
    external fun read(mask: Int, values: LongArray)
}
