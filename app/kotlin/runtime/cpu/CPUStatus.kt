package runtime.cpu

import ui.uiStr
import app.resources.R
import platform.metrics.NativeMetrics

internal object CPUStatus {
    fun label(values: LongArray): String {
        val usage = values[NativeMetrics.USAGE]
        val estimate = values[NativeMetrics.FREQUENCY_PERCENT]
        return when {
            usage in 0L..100L -> uiStr(R.string.ui_percent_value, usage)
            estimate in 0L..100L -> uiStr(R.string.ui_percent_value, estimate)
            else -> ""
        }
    }
}
