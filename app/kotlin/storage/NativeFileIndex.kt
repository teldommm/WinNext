package storage

import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.function.BooleanSupplier

object NativeFileIndex {
    init {
        System.loadLibrary("file_operations")
    }

    private const val NAMES = 0
    private const val FOLDERS = 1
    private const val REGULAR = 2
    private const val PROFILES = 3
    private const val RUNTIMES = 4
    private const val ANY_ENTRY = 5

    fun interface Visitor {
        fun entry(name: String, folder: Boolean, size: Long, modified: Long)
    }

    @JvmStatic
    fun list(dir: File, hideDots: Boolean, foldersOnly: Boolean, visitor: Visitor): Boolean {
        val data = try {
            snapshot(NativeFiles.path(dir), hideDots, foldersOnly)
        } catch (_: IOException) {
            return false
        }
        val rows = ByteBuffer.wrap(data).order(ByteOrder.nativeOrder())
        while (rows.hasRemaining()) {
            val size = rows.long
            val modified = rows.long
            val length = rows.short.toInt() and 0xffff
            val folder = rows.get() != 0.toByte()
            val name = String(data, rows.position(), length, Charsets.UTF_8)
            rows.position(rows.position() + length)
            visitor.entry(name, folder, size, modified)
        }
        return true
    }

    class Size internal constructor(
        @JvmField val bytes: Long,
        @JvmField val partial: Boolean,
    )

    @JvmStatic
    fun measure(root: File, limit: Int, millis: Long, cancel: BooleanSupplier?): Size {
        val totals = LongArray(2)
        scan(NativeFiles.path(root), limit, millis, cancel, totals, collectPaths = false, allFiles = false)
        return Size(totals[0], totals[1] != 0L)
    }

    @JvmStatic
    @Throws(IOException::class)
    fun transferSize(root: File, cancel: BooleanSupplier?): Long {
        val size = measure(root, 0, 0L, cancel)
        if (size.partial) throw IOException("Incomplete scan or unsupported file in $root")
        return size.bytes
    }

    @JvmStatic
    fun executables(root: File): List<String> =
        decode(scan(NativeFiles.path(root), 0, 0L, null, null, collectPaths = true, allFiles = false)).apply { sort() }

    /** Returns false if a directory was inaccessible or the walk was interrupted. */
    internal fun scanExecutables(root: File, cancel: BooleanSupplier, found: (File) -> Unit): Boolean {
        val totals = LongArray(2)
        val paths = scan(NativeFiles.path(root), 0, 0L, cancel, totals, collectPaths = true, allFiles = false)
        if (cancel.asBoolean) return false
        for (path in decode(paths)) found(File(root, path))
        return totals[1] == 0L
    }

    private fun decode(paths: ByteArray): ArrayList<String> {
        val result = ArrayList<String>()
        var start = 0
        for (index in paths.indices) {
            if (paths[index] != 0.toByte()) continue
            result.add(String(paths, start, index - start, Charsets.UTF_8))
            start = index + 1
        }
        return result
    }

    private fun files(root: File, paths: List<String>): Array<File> =
        Array(paths.size) { File(root, paths[it]) }

    private fun names(dir: File, mode: Int, filter: String): List<String> =
        decode(select(NativeFiles.path(dir), mode, filter.toByteArray()))

    // An unreadable directory has a different result from an empty directory.
    private fun entries(dir: File, mode: Int, suffix: String): Array<File>? = try {
        files(dir, names(dir, mode, suffix))
    } catch (_: IOException) {
        null
    }

    @JvmStatic fun entries(dir: File): Array<File>? = entries(dir, NAMES, "")
    @JvmStatic fun folders(dir: File): Array<File>? = entries(dir, FOLDERS, "")
    @JvmStatic fun regular(dir: File): Array<File>? = entries(dir, REGULAR, "")
    @JvmStatic fun endingIn(dir: File, suffix: String): Array<File>? = entries(dir, NAMES, suffix)
    @JvmStatic fun profiles(dir: File, file: String): Array<File>? = entries(dir, PROFILES, file)

    @JvmStatic
    fun names(dir: File): List<String>? = try {
        names(dir, NAMES, "")
    } catch (_: IOException) {
        null
    }

    @JvmStatic
    fun populated(dir: File): Boolean = try {
        names(dir, ANY_ENTRY, "").isNotEmpty()
    } catch (_: IOException) {
        false
    }

    @JvmStatic
    fun runtimes(dir: File, prefix: String): List<String> = try {
        names(dir, RUNTIMES, prefix)
    } catch (_: IOException) {
        ArrayList()
    }

    @JvmStatic
    fun walkFiles(root: File): List<File> {
        val paths = decode(scan(NativeFiles.path(root), 0, 0L, null, null, collectPaths = true, allFiles = true))
        paths.sort()
        return files(root, paths).toCollection(ArrayList(paths.size))
    }

    @JvmStatic
    private fun matchesUnicode(name: ByteArray, query: String): Boolean =
        name.toString(Charsets.UTF_8).lowercase(Locale.ROOT).contains(query)

    @JvmStatic
    @Throws(IOException::class)
    fun documents(root: File, query: String): Array<File> {
        val needle = query.lowercase(Locale.ROOT)
        return files(root, decode(search(NativeFiles.path(root), needle.toByteArray(), needle)))
    }

    @JvmStatic
    fun runtime(identifier: String): Array<String>? =
        runtimeParts(identifier.toByteArray())?.let { decode(it).toTypedArray() }

    @JvmStatic
    private external fun runtimeParts(identifier: ByteArray): ByteArray?

    @JvmStatic
    @Throws(IOException::class)
    private external fun search(dir: ByteArray, query: ByteArray, needle: String): ByteArray

    @JvmStatic
    @Throws(IOException::class)
    private external fun select(dir: ByteArray, mode: Int, filter: ByteArray): ByteArray

    @JvmStatic
    @Throws(IOException::class)
    private external fun snapshot(root: ByteArray, hideDots: Boolean, foldersOnly: Boolean): ByteArray

    @JvmStatic
    private external fun scan(
        root: ByteArray,
        limit: Int,
        ms: Long,
        cancel: BooleanSupplier?,
        totals: LongArray?,
        collectPaths: Boolean,
        allFiles: Boolean,
    ): ByteArray
}
