package com.winlite.graphics.gpu

import android.content.Context
import android.os.Build
import com.winlite.components.content.AdrenotoolsManager
import com.winlite.platform.AppUtils
import java.io.File
import java.util.Locale
import java.util.regex.Pattern

object GPUInformation {
    init {
        System.loadLibrary("winlite_platform")
    }

    private class Device(val version: String, val vendor: Int, val renderer: String, val extensions: Array<String>)

    private val unknown = Device("Unknown", 0, "Unknown", emptyArray())
    private val devices = HashMap<String, Device>()
    private val separator = Pattern.compile("\u0000")

    @JvmStatic
    fun invalidateDriver(id: String?) {
        synchronized(AdrenotoolsManager::class.java) {
            devices.remove(id)
        }
    }

    // Serialize probes with driver publication and removal. Never retain a Context.
    private fun device(name: String?, context: Context?): Device {
        val id = name ?: "System"
        val driverContext = if (id == "System") {
            null
        } else {
            if (id.isEmpty()) return unknown
            context ?: return unknown
        }
        synchronized(AdrenotoolsManager::class.java) {
            devices[id]?.let { return it }
            val paths = if (driverContext != null) {
                val manager = AdrenotoolsManager(driverContext)
                val library = manager.getLibraryName(id)
                if (library.isEmpty()) return unknown
                val directory = manager.getDriverPath(id)
                val temp = File(directory, "temp")
                if (!temp.isDirectory && !temp.mkdir() && !temp.isDirectory) return unknown
                val hooks = AppUtils.getNativeLibDir(driverContext)
                if (hooks.isNullOrEmpty()) return unknown
                "$hooks\u0000$directory\u0000$library".toByteArray()
            } else {
                null
            }
            val data = probe(paths, Build.VERSION.SDK_INT <= 32) ?: return unknown
            // Completion flag followed by NUL-separated version, vendor, renderer and extensions.
            val fields = separator.split(String(data, 1, data.size - 1, Charsets.UTF_8))
            val value = Device(fields[0], fields[1].toLong().toInt(), fields[2], fields.copyOfRange(3, fields.size))
            if (data[0] == '1'.code.toByte()) devices[id] = value
            return value
        }
    }

    @JvmStatic
    fun isAdrenoGPU(context: Context?): Boolean =
        getRenderer(null, context).lowercase(Locale.ROOT).contains("adreno")

    @JvmStatic
    fun isDriverSupported(name: String?, context: Context?): Boolean {
        if (name != null && name != "System" && !isAdrenoGPU(context)) return false
        return !getRenderer(name, context).lowercase(Locale.ROOT).contains("unknown")
    }

    @JvmStatic fun getVulkanVersion(name: String?, context: Context?): String = device(name, context).version
    @JvmStatic fun getVendorID(name: String?, context: Context?): Int = device(name, context).vendor
    @JvmStatic fun getRenderer(name: String?, context: Context?): String = device(name, context).renderer
    @JvmStatic fun enumerateExtensions(name: String?, context: Context?): Array<String> =
        device(name, context).extensions.clone()

    @JvmStatic private external fun probe(paths: ByteArray?, negotiate: Boolean): ByteArray?
}
