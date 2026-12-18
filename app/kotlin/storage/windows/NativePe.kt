package com.winlite.storage.windows

import com.winlite.storage.NativeFiles
import java.io.File

object NativePe {
    init {
        System.loadLibrary("winlite_files")
    }

    interface Decoder<T> {
        fun png(data: ByteArray): T
        fun argb(pixels: IntArray, width: Int, height: Int): T
    }

    @JvmStatic
    fun <T> icon(file: File, decoder: Decoder<T>): T? = read(NativeFiles.path(file), decoder)

    @JvmStatic
    private external fun <T> read(path: ByteArray, decoder: Decoder<T>): T?
}
