package storage.windows

import storage.NativeFiles
import java.io.File

object NativePe {
    init {
        System.loadLibrary("file_operations")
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
