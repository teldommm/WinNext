package com.winlator.cmod.core

import com.winlator.cmod.components.offline.WineRegistryFile
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.UncheckedIOException

/** One indexed snapshot and one atomic commit per editor lifetime. */
class WineRegistryEditor(file: File) : Closeable {
    private val registry = try {
        WineRegistryFile(file, allowMissing = true)
    } catch (error: IOException) {
        throw UncheckedIOException(error)
    }
    private var create = true
    private var closed = false

    fun setCreateKeyIfNotExist(enabled: Boolean) {
        create = enabled
    }

    @JvmOverloads
    fun getStringValue(key: String, name: String?, fallback: String? = null): String? =
        registry.get(key, name)?.let(WineRegistryFile::stringOf) ?: fallback

    fun setStringValue(key: String, name: String?, value: String?) {
        registry.set(key, name, "sz", value.orEmpty(), create)
    }

    @JvmOverloads
    fun getDwordValue(key: String, name: String?, fallback: Int? = null): Int? {
        val line = registry.get(key, name) ?: return fallback
        return WineRegistryFile.dwordOf(line).takeIf { it >= 0 }?.toInt() ?: fallback
    }

    fun setDwordValue(key: String, name: String?, value: Int) {
        registry.set(key, name, "dword", value, create)
    }

    fun setHexValue(key: String, name: String?, value: String?) {
        registry.set(key, name, "binary", value, create)
    }

    fun setHexValue(key: String, name: String?, bytes: ByteArray?) {
        registry.set(key, name, "binary", bytes, create)
    }

    fun removeValue(key: String, name: String?) {
        registry.put(key, name, null)
    }

    @JvmOverloads
    fun removeKey(key: String, tree: Boolean = false): Boolean = registry.removeKey(key, tree)

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        try {
            registry.save()
        } catch (error: IOException) {
            throw UncheckedIOException(error)
        } finally {
            registry.close()
        }
    }
}
