package com.winlite.platform.logging

import android.content.Context
import android.net.Uri
import android.text.format.DateFormat
import androidx.preference.PreferenceManager
import com.winlite.container.AppDefaults
import com.winlite.storage.FileUtils
import java.io.File
import java.util.Date
import java.util.Locale

object DebugLogFile {
    private var fileName: String? = null

    @JvmStatic
    fun setFilename(file: String) {
        fileName = file.substring(0, file.lastIndexOf('.'))
    }

    @JvmStatic
    fun getLogFile(context: Context): File = buildLogFile(context, "")

    @JvmStatic
    fun getWinLiteLogFile(context: Context): File = buildLogFile(context, "_winlite")

    private fun buildLogFile(context: Context, suffix: String): File {
        val preferences = PreferenceManager.getDefaultSharedPreferences(context)
        val resolvedPath = preferences.getString("winlator_path_uri", null)?.let {
            FileUtils.getFilePathFromUri(context, Uri.parse(it))
        }
        val logsDir = File(resolvedPath ?: AppDefaults.DEFAULT_USER_DATA_PATH, "logs")
        if (!logsDir.exists()) logsDir.mkdirs()

        val baseName = fileName?.takeIf { it.isNotEmpty() } ?: "winlite"
        val normalized = baseName.replace(Regex("\\s"), "_").lowercase(Locale.getDefault())
        val timestamp = DateFormat.format("yyyy-MM-dd_HH-mm-ss", Date())
        return File(logsDir, "$normalized${suffix}_$timestamp.txt")
    }
}
