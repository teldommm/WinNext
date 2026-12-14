package com.winlator.cmod.core

import android.util.Log
import java.io.File
import java.io.IOException
import java.util.function.BiConsumer

object NativeLibraryIndex {
    init {
        System.loadLibrary("winlite_files")
    }

    private const val CONTAINERS = 0
    private const val DESKTOP = 1
    private const val INSTALLED = 2
    private const val STEAM_SHORTCUT = 3

    @JvmStatic
    @Throws(IOException::class)
    private external fun scan(
        folder: ByteArray,
        kind: Int,
        filter: ByteArray,
        strict: Boolean,
        visitor: BiConsumer<ByteArray, ByteArray?>,
    )

    private fun visit(dir: File, kind: Int, filter: String, strict: Boolean, visitor: BiConsumer<File, String?>) {
        try {
            scan(NativeFiles.path(dir), kind, filter.toByteArray(), strict) { name, data ->
                visitor.accept(File(dir, name.toString(Charsets.UTF_8)), data?.toString(Charsets.UTF_8))
            }
        } catch (e: IOException) {
            if (strict) throw IllegalStateException("Cannot verify Steam installations", e)
            Log.w("LibraryIndex", "Cannot scan $dir", e)
        }
    }

    @JvmStatic
    fun containers(home: File, user: String, visitor: BiConsumer<File, String?>) =
        visit(home, CONTAINERS, "$user-", false, visitor)

    /** Null content denotes an unconverted Windows shortcut. */
    @JvmStatic
    fun desktop(dir: File, visitor: BiConsumer<File, String?>) = visit(dir, DESKTOP, "", false, visitor)

    @JvmStatic
    fun installed(filesDir: File, strict: Boolean, visitor: BiConsumer<Int, String?>) {
        visit(File(filesDir, "steam-library"), INSTALLED, "", strict) { file, data ->
            visitor.accept(file.name.dropLast(5).toInt(), data)
        }
    }

    @JvmStatic
    fun steamShortcut(dir: File, appId: Int): File? {
        var result: File? = null
        visit(dir, STEAM_SHORTCUT, "steamAppId=$appId", false) { file, _ -> result = file }
        return result
    }
}
