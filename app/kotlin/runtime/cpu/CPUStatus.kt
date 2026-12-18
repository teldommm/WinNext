package com.winlite.runtime.cpu

import com.winlite.platform.metrics.NativeMetrics

/** A missing counter or an unprimed baseline is not a CPU frequency estimate. */
internal object CPUStatus {
    fun panelLabel(values: LongArray): String {
        val percent = values[NativeMetrics.USAGE].toInt()
        val mhz = values[NativeMetrics.MHZ]
        return if (percent < 0 && mhz > 0) "$mhz MHz" else label(percent)
    }

    fun label(percent: Int): String = if (percent in 0..100) "$percent%" else "N/A"
}
