package com.winlator.cmod.core

import java.io.File
import java.io.IOException
import java.nio.ByteBuffer

object NativeCloudFiles {
    init {
        System.loadLibrary("winlite_files")
    }

    @JvmStatic
    @Throws(IOException::class)
    fun saves(folder: File, recursive: Boolean): List<String> {
        val data = listFiles(NativeFiles.path(folder), recursive)
        val result = ArrayList<String>()
        // Refuse undecodable paths so a malformed name cannot address a different file.
        val decoder = Charsets.UTF_8.newDecoder()
        var start = 0
        for (index in data.indices) {
            if (data[index] != 0.toByte()) continue
            result.add(decoder.decode(ByteBuffer.wrap(data, start, index - start)).toString())
            start = index + 1
        }
        return result
    }

    /** Null denotes a missing file. Incomplete reads throw. */
    @JvmStatic
    @Throws(IOException::class)
    fun sha(file: File): String? = checksum(NativeFiles.path(file))

    @JvmStatic
    @Throws(IOException::class)
    fun readUpload(file: File, hash: String): ByteArray =
        upload(NativeFiles.path(file), hash.toByteArray(Charsets.US_ASCII))

    @JvmStatic
    @Throws(IOException::class)
    fun stageDownload(file: File, data: ByteArray, hash: String) {
        stage(NativeFiles.path(file), data, hash.toByteArray(Charsets.US_ASCII))
    }

    @JvmStatic
    @Throws(IOException::class)
    fun copyVerified(from: File, to: File, hash: String, previous: String?) {
        copyChecked(
            NativeFiles.path(from), NativeFiles.path(to),
            hash.toByteArray(Charsets.US_ASCII), previous?.toByteArray(Charsets.US_ASCII),
        )
    }

    @JvmStatic
    @Throws(IOException::class)
    private external fun listFiles(folder: ByteArray, recursive: Boolean): ByteArray

    @JvmStatic
    @Throws(IOException::class)
    private external fun checksum(file: ByteArray): String?

    @JvmStatic
    @Throws(IOException::class)
    private external fun upload(file: ByteArray, expected: ByteArray): ByteArray

    @JvmStatic
    @Throws(IOException::class)
    private external fun stage(file: ByteArray, data: ByteArray, expected: ByteArray)

    @JvmStatic
    @Throws(IOException::class)
    private external fun copyChecked(from: ByteArray, to: ByteArray, expected: ByteArray, previous: ByteArray?)
}
