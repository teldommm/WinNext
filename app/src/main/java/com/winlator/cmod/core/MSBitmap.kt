package com.winlator.cmod.core

import android.graphics.Bitmap
import java.io.File
import java.io.IOException

object MSBitmap {
    init {
        System.loadLibrary("winlite_files")
    }

    @JvmStatic
    fun create(bitmap: Bitmap, file: File): Boolean = try {
        encode(NativeFiles.path(file), bitmap, bitmap.width, bitmap.height)
        true
    } catch (_: IOException) {
        false
    }

    @JvmStatic
    @Throws(IOException::class)
    private external fun encode(path: ByteArray, bitmap: Bitmap, width: Int, height: Int)
}
