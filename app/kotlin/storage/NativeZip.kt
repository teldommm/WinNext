package com.winlator.cmod.core

import java.io.File
import java.io.IOException
import java.io.InputStream

/** ZIP operations cross JNI once per archive. The caller owns the input stream. */
object NativeZip {
    init {
        System.loadLibrary("winlite_files")
    }

    private fun encode(names: List<String>?): Array<ByteArray>? =
        names?.map { it.toByteArray() }?.toTypedArray()

    @JvmStatic
    @Throws(IOException::class)
    fun unpack(source: InputStream, destination: File, required: List<String>?) {
        if (!destination.isDirectory && !destination.mkdirs() && !destination.isDirectory) {
            throw IOException("Cannot create ZIP destination")
        }
        if (required != null && required.isEmpty()) throw IOException("Empty bundle layout")
        unpackNative(source, NativeFiles.path(destination.canonicalFile), encode(required))
    }

    @JvmStatic
    @Throws(IOException::class)
    private external fun unpackNative(source: InputStream, root: ByteArray, required: Array<ByteArray>?)

    @JvmStatic
    @Throws(IOException::class)
    external fun single(data: ByteArray, expectedSize: Int): ByteArray
}
