package com.winlator.cmod.components.offline

import java.io.Closeable
import java.io.File
import java.io.IOException

/** Ordered Wine registry snapshot. Explicit save lets failed component installs discard edits. */
class WineRegistryFile @JvmOverloads @Throws(IOException::class) constructor(
    path: File,
    allowMissing: Boolean = false,
) : Closeable {
    private var handle = nativeOpen(path.absolutePath.toByteArray(), allowMissing)

    private fun openHandle(): Long {
        check(handle != 0L) { "Registry is closed" }
        return handle
    }

    @Synchronized
    override fun close() {
        if (handle != 0L) nativeClose(handle)
        handle = 0L
    }

    @Synchronized
    @Throws(IOException::class)
    fun save() = nativeSave(openHandle(), false)

    @Synchronized
    fun get(key: String, name: String?): String? = nativeGet(openHandle(), key, name)

    @Synchronized
    fun put(key: String, name: String?, raw: String?): Boolean =
        nativePut(openHandle(), key, name, raw, true)

    @Synchronized
    fun set(key: String, name: String?, kind: String?, data: Any?, create: Boolean): Boolean {
        val line = requireNotNull(valueLine(name.orEmpty(), kind, data)) { "Invalid registry type" }
        return nativePut(openHandle(), key, name, line, create)
    }

    @Synchronized
    fun removeKeyIfEmpty(key: String): Boolean = nativeKey(openHandle(), key, 1)

    @Synchronized
    fun removeKey(key: String, tree: Boolean): Boolean = nativeKey(openHandle(), key, if (tree) 3 else 2)

    fun interface Journal {
        @Throws(IOException::class)
        fun prepare(changes: Array<String?>)
    }

    companion object {
        init {
            System.loadLibrary("winlite_files")
        }

        /** Persist undo data before publishing a hive so a failure discards staged edits. */
        @JvmStatic
        @Throws(IOException::class)
        fun transact(file: File, edits: List<RegValue>, journal: Journal) {
            if (edits.isEmpty()) return
            val batch = arrayOfNulls<String>(Math.multiplyExact(edits.size, 3))
            val hiveName = edits[0].hive
            var index = 0
            for (edit in edits) {
                require(hiveName == edit.hive) { "Mixed hives" }
                batch[index++] = edit.key
                batch[index++] = if (edit.type == "key") null else edit.name
                batch[index++] = when (edit.type) {
                    "key", "delete" -> null
                    else -> requireNotNull(valueLine(edit.name, edit.type, edit.data)) { "Invalid transaction value type" }
                }
            }
            WineRegistryFile(file).use { hive ->
                journal.prepare(nativeStage(hive.openHandle(), batch))
                nativeSave(hive.openHandle(), true)
            }
        }

        // Adapt heterogeneous catalog data to typed JNI arguments.
        private fun valueLine(name: String, kind: String?, data: Any?): String? = when {
            kind == "dword" -> {
                val value = if (data is Number) data.toLong() else data.toString().trim { it <= ' ' }.toLong()
                formatValue(name, kind, null, null, value)
            }
            kind == "binary" && data is ByteArray -> formatValue(name, kind, null, data, 0)
            kind == "multi_sz" && data is List<*> -> multiValue(name, Array(data.size) { data[it].toString() })
            else -> formatValue(name, kind, data.toString(), null, 0)
        }

        @JvmStatic @Throws(IOException::class)
        private external fun nativeStage(handle: Long, edits: Array<String?>): Array<String?>

        @JvmStatic @Throws(IOException::class)
        private external fun nativeOpen(path: ByteArray, allowMissing: Boolean): Long

        @JvmStatic private external fun nativeClose(handle: Long)

        @JvmStatic @Throws(IOException::class)
        private external fun nativeSave(handle: Long, claimed: Boolean)

        @JvmStatic private external fun nativeGet(handle: Long, key: String, name: String?): String?
        @JvmStatic private external fun nativePut(handle: Long, key: String, name: String?, line: String?, create: Boolean): Boolean
        @JvmStatic private external fun nativeKey(handle: Long, key: String, op: Int): Boolean
        @JvmStatic private external fun formatValue(name: String, kind: String?, data: String?, binary: ByteArray?, number: Long): String?
        @JvmStatic private external fun multiValue(name: String, values: Array<String>): String?
        @JvmStatic external fun stringOf(line: String?): String?
        @JvmStatic external fun dwordOf(line: String?): Long
    }
}
