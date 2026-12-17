package com.winlator.cmod.core

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Path
import java.util.function.Predicate

/** JNI boundary for the TAR engine. Each invocation owns its native reader or writer. */
class NativeArchive private constructor(
    private val root: Path?,
    private val listener: OnExtractFileListener?,
    private val filter: Predicate<File>?,
) {
    @Throws(IOException::class)
    private fun map(name: ByteArray, size: Long): ByteArray? {
        val extractionRoot = checkNotNull(root)
        val file = extractionRoot.resolve(name.toString(Charsets.UTF_8)).toFile()
        val mapped = checkNotNull(listener).onExtractFile(file, size) ?: return null
        if (mapped === file) return name
        val target = mapped.toPath().toAbsolutePath().normalize()
        if (!target.startsWith(extractionRoot)) throw IOException("Destination outside extraction root")
        return extractionRoot.relativize(target).toString().toByteArray()
    }

    private fun include(name: ByteArray): Boolean =
        checkNotNull(filter).test(File(name.toString(Charsets.UTF_8)))

    @Throws(IOException::class)
    private external fun read(source: InputStream, root: ByteArray, codec: Int, links: Int, map: Boolean)

    @Throws(IOException::class)
    private external fun write(files: Array<ByteArray>, target: ByteArray, codec: Int, level: Int, filter: Boolean)

    companion object {
        init {
            System.loadLibrary("winlite_files")
        }

        const val TAR = 0
        const val XZ = 1
        const val ZSTD = 2
        const val NO_LINKS = 0
        const val INTERNAL_LINKS = 1
        const val BUNDLED_LINKS = 2

        @JvmStatic
        @Throws(IOException::class)
        fun extract(source: InputStream, destination: File, codec: Int, links: Int, listener: OnExtractFileListener?) {
            if (!destination.isDirectory && !destination.mkdirs() && !destination.isDirectory) {
                throw IOException("Cannot create extraction directory")
            }
            val root = destination.toPath().toAbsolutePath().normalize()
            val bridge = NativeArchive(root, listener, null)
            bridge.read(source, root.toString().toByteArray(), codec, links, listener != null)
        }

        @JvmStatic
        @Throws(IOException::class)
        fun create(files: Array<File>, output: File, codec: Int, level: Int, filter: Predicate<File>?) {
            val sources = Array(files.size) { files[it].absolutePath.toByteArray() }
            val bridge = NativeArchive(null, null, filter)
            bridge.write(sources, output.absolutePath.toByteArray(), codec, level, filter != null)
        }
    }
}
