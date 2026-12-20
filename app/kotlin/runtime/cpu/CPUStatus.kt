package runtime.cpu

import platform.metrics.NativeMetrics

internal object CPUStatus {
    fun label(values: LongArray): String {
        val usage = values[NativeMetrics.USAGE]
        val estimate = values[NativeMetrics.FREQUENCY_PERCENT]
        return when {
            usage in 0L..100L -> "$usage%"
            estimate in 0L..100L -> "~$estimate%"
            else -> ""
        }
    }
}
