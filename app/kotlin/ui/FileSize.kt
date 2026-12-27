package ui

import app.resources.R
import java.util.Locale

internal fun formatBinarySize(bytes: Long, locale: Locale = Locale.US): String {
    if (bytes < 1024) return uiStr(R.string.ui_bytes, bytes)
    val unit = (63 - java.lang.Long.numberOfLeadingZeros(bytes)) / 10
    return String.format(locale, uiStr(R.string.ui_binary_size), bytes.toDouble() / (1L shl (unit * 10)), " KMGTPE"[unit])
}
