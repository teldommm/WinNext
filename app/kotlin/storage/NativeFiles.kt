package storage

import platform.Callback
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.function.LongPredicate

class NativeFiles private constructor(private val callback: Callback<File>) {
    private fun copied(path: ByteArray) {
        callback.call(File(path.toString(Charsets.UTF_8)))
    }

    companion object {
        init {
            System.loadLibrary("file_operations")
        }

        @JvmStatic
        fun path(file: File): ByteArray = file.absolutePath.toByteArray()

        @JvmStatic
        fun copy(from: File, to: File, listener: Callback<File>?, mode: Int): Boolean {
            return try {
                copyTree(path(from), path(to), listener?.let(::NativeFiles), mode, null)
                true
            } catch (_: IOException) {
                false
            }
        }

        @JvmStatic
        @Throws(IOException::class)
        external fun copyTree(
            from: ByteArray,
            to: ByteArray,
            listener: NativeFiles?,
            mode: Int,
            progress: LongPredicate?,
        )

        @JvmStatic
        @Throws(IOException::class)
        external fun linkTo(target: ByteArray, file: ByteArray)

        @JvmStatic
        @Throws(IOException::class)
        external fun renameNoReplace(from: ByteArray, to: ByteArray)

        @JvmStatic
        @Throws(IOException::class)
        external fun remove(file: ByteArray, clear: Boolean)

        @JvmStatic
        @Throws(IOException::class)
        external fun empty(file: ByteArray): Boolean

        @JvmStatic
        @Throws(IOException::class)
        external fun equal(a: ByteArray, b: ByteArray): Boolean

        @JvmStatic
        @Throws(IOException::class)
        external fun load(file: ByteArray): ByteArray

        @JvmStatic
        @Throws(IOException::class)
        external fun store(file: ByteArray, data: ByteArray?, input: InputStream?)

        @JvmStatic
        @Throws(IOException::class)
        external fun contains(file: ByteArray, markers: Array<ByteArray>): Boolean
    }
}
