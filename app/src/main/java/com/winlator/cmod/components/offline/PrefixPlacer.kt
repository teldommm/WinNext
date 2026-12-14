package com.winlator.cmod.components.offline

import java.io.File
import java.io.IOException

/** Wine prefix names use Windows case matching. Install replaces a final link without following it. */
object PrefixPlacer {
    init {
        System.loadLibrary("winlite_files")
    }

    private fun path(file: File): ByteArray = file.absolutePath.toByteArray()

    @JvmStatic
    private fun sameName(a: ByteArray, b: ByteArray): Boolean =
        a.toString(Charsets.UTF_8).equals(b.toString(Charsets.UTF_8), ignoreCase = true)

    @JvmStatic
    @Throws(IOException::class)
    private external fun resolvePath(root: ByteArray, relative: ByteArray): ByteArray

    @JvmStatic
    @Throws(IOException::class)
    private external fun install(source: ByteArray, target: ByteArray): Boolean

    @JvmStatic
    @Throws(IOException::class)
    external fun backup(source: ByteArray, target: ByteArray)

    @JvmStatic
    @Throws(IOException::class)
    external fun rollback(target: ByteArray, backup: ByteArray?, link: ByteArray?, size: Long, sha256: ByteArray?, mtime: Long): Boolean

    @JvmStatic
    @Throws(IOException::class)
    fun resolve(prefix: File, rel: String): File =
        File(resolvePath(path(prefix), rel.toByteArray()).toString(Charsets.UTF_8))

    @JvmStatic
    @Throws(IOException::class)
    fun placeResolved(src: File, target: File): Boolean = install(path(src), path(target))
}
