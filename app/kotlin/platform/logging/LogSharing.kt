package platform.logging

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File
import java.io.RandomAccessFile

internal object LogSharing {
    private const val MAX_BYTES = 8L * 1024 * 1024

    fun standby(context: Context) = File(context.cacheDir, "winNext-menu.txt")

    fun recent(context: Context): List<File> {
        val dir = DebugLogFile.directory(context).canonicalFile
        val games = dir.listFiles().orEmpty().filter {
            it.name.matches(logName) && it.isFile && it.canonicalFile.parentFile == dir
        }.sortedByDescending { it.lastModified() }.take(8)
        return (listOf(standby(context)) + games).filter { it.isFile && it.length() > 0 }
    }

    private val logName = Regex(""".+_\d{4}-\d{2}-\d{2}_\d{2}-\d{2}-\d{2}\.txt""")

    // Share a bounded snapshot. Never grant access to the live log directory.
    fun snapshot(context: Context, source: File): Intent {
        val dir = File(context.cacheDir, "shared-logs")
        dir.mkdirs()
        dir.listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - 86_400_000L }
            ?.forEach { it.delete() }
        val copy = File.createTempFile("WinNext-", ".txt", dir)
        try {
            RandomAccessFile(source, "r").use { input ->
                val length = input.length()
                var remaining = minOf(length, MAX_BYTES)
                input.seek(length - remaining)
                copy.outputStream().buffered().use { output ->
                    val bytes = ByteArray(32768)
                    while (remaining > 0) {
                        val count = input.read(bytes, 0, minOf(remaining, bytes.size.toLong()).toInt())
                        if (count < 0) break
                        output.write(bytes, 0, count)
                        remaining -= count
                    }
                }
            }
            val uri = FileProvider.getUriForFile(context, context.packageName + ".tileprovider", copy)
            return Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newRawUri("WinNext log", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } catch (error: Exception) {
            copy.delete()
            throw error
        }
    }
}
