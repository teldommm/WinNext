package com.winlator.cmod.midi

import android.content.Context
import android.net.Uri
import com.winlator.cmod.core.FileUtils
import java.io.File
import java.io.IOException

object MidiManager {
    const val SF2_ASSETS_DIR = "soundfonts"
    const val DEFAULT_SF2_FILE = "wt_210k_G.sf2"
    const val SF_DIR = "soundfonts"
    const val ERROR_UNKNOWN = 0
    const val ERROR_EXIST = 1
    const val ERROR_BADFORMAT = 2

    private const val MAX_SOUNDFONT_BYTES = 128L * 1024 * 1024

    internal fun validName(name: String?): Boolean =
        !name.isNullOrEmpty() && name != "." && name != ".." && name == File(name).name

    @JvmStatic
    fun getSoundFontDir(context: Context): File = File(context.filesDir, SF_DIR)

    @JvmStatic
    fun removeSF2File(context: Context, name: String?): Boolean =
        name != null && validName(name) && File(getSoundFontDir(context), name).delete()

    @Synchronized
    private fun install(context: Context, uri: Uri): Int {
        val name = FileUtils.getUriFileName(context, uri) ?: return ERROR_UNKNOWN
        if (!validName(name)) return ERROR_UNKNOWN
        val directory = getSoundFontDir(context)
        if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) return ERROR_UNKNOWN
        val target = File(directory, name)
        if (target.exists() || name == DEFAULT_SF2_FILE) return ERROR_EXIST

        val staged = File.createTempFile("sf2-", ".tmp", context.filesDir)
        try {
            val input = context.contentResolver.openInputStream(uri) ?: return ERROR_UNKNOWN
            input.use {
                staged.outputStream().use { output ->
                    val buffer = ByteArray(65536)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > MAX_SOUNDFONT_BYTES) return ERROR_BADFORMAT
                        output.write(buffer, 0, count)
                    }
                }
            }
            if (!MidiHandler.accepts(staged)) return ERROR_BADFORMAT
            return if (staged.renameTo(target)) -1 else ERROR_UNKNOWN
        } finally {
            staged.delete()
        }
    }

    @JvmStatic
    fun installSF2File(context: Context, uri: Uri): Int = try {
        install(context.applicationContext, uri)
    } catch (_: IOException) {
        ERROR_UNKNOWN
    } catch (_: SecurityException) {
        ERROR_UNKNOWN
    }
}
