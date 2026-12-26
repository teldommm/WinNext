package platform.logging

import android.content.Context
import android.net.Uri
import android.text.format.DateFormat
import androidx.preference.PreferenceManager
import container.AppDefaults
import storage.FileUtils
import java.io.File
import java.util.Date
import java.util.Locale

object DebugLogFile {
    private var fileName: String? = null

    @JvmStatic
    fun setFilename(file: String) {
        fileName = File(file).nameWithoutExtension
    }

    @JvmStatic
    fun getLogFile(context: Context): File = buildLogFile(context, "")

    @JvmStatic
    fun getAppLogFile(context: Context): File = buildLogFile(context, "_winlite")

    internal fun directory(context: Context): File {
        val preferences = PreferenceManager.getDefaultSharedPreferences(context)
        val resolvedPath = preferences.getString("winlator_path_uri", null)?.let {
            FileUtils.getFilePathFromUri(context, Uri.parse(it))
        }
        return File(resolvedPath ?: AppDefaults.DEFAULT_USER_DATA_PATH, "logs")
    }

    private fun buildLogFile(context: Context, suffix: String): File {
        val logsDir = directory(context)
        if (!logsDir.exists()) logsDir.mkdirs()

        val baseName = fileName?.takeIf { it.isNotEmpty() } ?: "winlite"
        val normalized = baseName.replace(Regex("\\s"), "_").lowercase(Locale.getDefault())
        val timestamp = DateFormat.format("yyyy-MM-dd_HH-mm-ss", Date())
        return File(logsDir, "$normalized${suffix}_$timestamp.txt")
    }
}
