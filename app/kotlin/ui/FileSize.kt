package com.winlite.ui

import java.util.Locale

internal fun formatBinarySize(bytes: Long, locale: Locale = Locale.US): String {
    if (bytes < 1024) return "$bytes B"
    val unit = (63 - java.lang.Long.numberOfLeadingZeros(bytes)) / 10
    return String.format(locale, "%.1f %sB", bytes.toDouble() / (1L shl (unit * 10)), " KMGTPE"[unit])
}
