package com.winlite.platform.util

import android.content.Context
import java.util.Locale
import kotlin.math.log10
import kotlin.math.pow

object StringUtils {
    private val labelSuffix = Regex(""" *\(([^)]+)\)$""")
    private val labelSeparator = Regex("""( \+ )+| +""")
    private val byteUnits = arrayOf("bytes", "KB", "MB", "GB", "TB")

    @JvmStatic
    fun addEndSlash(value: String): String = if (value.endsWith('/')) value else "$value/"

    @JvmStatic
    fun replace(text: String, start: Int, end: Int, value: String?): String =
        text.substring(0, start) + value + text.substring(end)

    @JvmStatic
    fun parseIdentifier(text: Any): String = text.toString().lowercase(Locale.ENGLISH)
        .replace(labelSuffix, "")
        .replace(labelSeparator, "-")

    @JvmStatic
    fun getString(context: Context?, resName: String?): String? {
        if (context == null || resName == null) return null
        return try {
            val name = resName.lowercase(Locale.ENGLISH)
            val id = context.resources.getIdentifier(name, "string", context.packageName)
            context.getString(id)
        } catch (_: Exception) {
            null
        }
    }

    @JvmStatic
    @JvmOverloads
    fun formatBytes(bytes: Long, withSuffix: Boolean = true): String {
        if (bytes <= 0) return "0 bytes"
        val group = (log10(bytes.toDouble()) / log10(1024.0)).toInt()
        val suffix = if (withSuffix) " ${byteUnits[group]}" else ""
        return String.format(Locale.ENGLISH, "%.2f", bytes / 1024.0.pow(group)) + suffix
    }
}
