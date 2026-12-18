package com.winlite.storage.network

import android.content.Context
import com.winlite.storage.NativeFiles
import java.io.File
import java.io.IOException
import java.io.InputStream

/** Streaming SHA-256 for versioning packaged components. */
object Sha256Util {
    init {
        System.loadLibrary("winlite_files")
    }

    @JvmStatic
    @Throws(IOException::class)
    fun calculate(context: Context, asset: String): ByteArray =
        context.assets.open(asset).use(::calculate)

    @JvmStatic
    @Throws(IOException::class)
    fun calculate(input: InputStream): ByteArray = stream(input)

    @JvmStatic
    @Throws(IOException::class)
    fun fileHash(file: File): String = fileHex(NativeFiles.path(file))

    @JvmStatic
    fun matches(file: File, expected: ByteArray?): Boolean =
        expected != null && marker(NativeFiles.path(file), expected)

    @JvmStatic
    @Throws(IOException::class)
    fun write(marker: File, digest: ByteArray) {
        NativeFiles.store(NativeFiles.path(marker), digest, null)
    }

    @JvmStatic
    @Throws(IOException::class)
    private external fun stream(input: InputStream): ByteArray

    @JvmStatic external fun hex(data: ByteArray): String

    @JvmStatic
    @Throws(IOException::class)
    external fun verify(data: ByteArray, hex: ByteArray): Boolean

    @JvmStatic
    @Throws(IOException::class)
    private external fun fileHex(file: ByteArray): String

    @JvmStatic private external fun marker(file: ByteArray, expected: ByteArray): Boolean
}
