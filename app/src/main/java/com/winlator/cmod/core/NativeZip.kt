package com.winlator.cmod.core

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.Arrays
import java.util.regex.Pattern

/** ZIP operations cross JNI once per archive. The caller owns the input stream. */
object NativeZip {
    init {
        System.loadLibrary("winlite_files")
    }

    private val separator = Pattern.compile("\u0000")

    private fun encode(names: List<String>?): Array<ByteArray>? =
        names?.map { it.toByteArray() }?.toTypedArray()

    private fun text(value: String?): ByteArray = value.orEmpty().toByteArray()

    @JvmStatic
    @Throws(IOException::class)
    fun discover(profile: File, name: String?, exe: String?, wmClass: String?): List<String> {
        val result = discoverNative(NativeFiles.path(profile.canonicalFile), text(name), text(exe), text(wmClass))
        if (result.isEmpty()) return emptyList()
        return Arrays.asList(*separator.split(result.toString(Charsets.UTF_8)))
    }

    @JvmStatic
    @Throws(IOException::class)
    fun backup(profile: File, roots: List<String>?, output: File, skipUnchanged: Boolean): Int =
        backupNative(NativeFiles.path(profile.canonicalFile), encode(roots), NativeFiles.path(output), skipUnchanged)

    @JvmStatic
    @Throws(IOException::class)
    fun restore(profile: File, roots: List<String>?, archive: File, game: File): Int =
        restoreNative(NativeFiles.path(profile.canonicalFile), encode(roots), NativeFiles.path(archive), NativeFiles.path(game))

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
    private external fun discoverNative(profile: ByteArray, name: ByteArray, exe: ByteArray, wmClass: ByteArray): ByteArray

    @JvmStatic
    @Throws(IOException::class)
    private external fun backupNative(profile: ByteArray, roots: Array<ByteArray>?, output: ByteArray, skipUnchanged: Boolean): Int

    @JvmStatic
    @Throws(IOException::class)
    private external fun restoreNative(profile: ByteArray, roots: Array<ByteArray>?, input: ByteArray, game: ByteArray): Int

    @JvmStatic
    @Throws(IOException::class)
    private external fun unpackNative(source: InputStream, root: ByteArray, required: Array<ByteArray>?)

    @JvmStatic
    @Throws(IOException::class)
    external fun single(data: ByteArray, expectedSize: Int): ByteArray
}
