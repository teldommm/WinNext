package com.winlite.graphics.drivers

import android.content.Context
import com.winlite.container.Container
import com.winlite.graphics.gpu.GPUInformation
import com.winlite.platform.DefaultVersion
import com.winlite.runtime.guest.GuestProcesses
import org.json.JSONException
import org.json.JSONObject

internal object OpenGLDriverDefaults {
    private const val INITIALIZED = "openGlDefaultInitialized"
    private const val VERSION = "version="

    @JvmStatic
    fun initialize(context: Context, data: JSONObject?): Boolean {
        if (data == null) return false
        val extra = data.optJSONObject("extraData") ?: JSONObject()
        if (extra.optString(INITIALIZED, "0") == "1") return false

        return try {
            val config = data.optString("graphicsDriverConfig", Container.DEFAULT_GRAPHICSDRIVERCONFIG)
            val version = resolveDriverVersion(context, config)
            data.put("graphicsDriver", driverFor(version))
            data.put("graphicsDriverConfig", withVersion(config, version))
            extra.put(INITIALIZED, "1")
            data.put("extraData", extra)
            true
        } catch (_: JSONException) {
            false
        }
    }

    fun initialize(context: Context, container: Container): Boolean =
        GuestProcesses.withContainerEdits(container.id) {
            if (container.getExtra(INITIALIZED, "0") == "1") return@withContainerEdits true

            val oldDriver = container.graphicsDriver
            val oldConfig = container.graphicsDriverConfig
            val oldMarker = container.getExtra(INITIALIZED, null)
            val version = resolveDriverVersion(context, oldConfig)
            container.graphicsDriver = driverFor(version)
            container.graphicsDriverConfig = withVersion(oldConfig, version)
            container.putExtra(INITIALIZED, "1")
            if (container.saveData()) return@withContainerEdits true

            container.graphicsDriver = oldDriver
            container.graphicsDriverConfig = oldConfig
            container.putExtra(INITIALIZED, oldMarker)
            false
        } ?: false

    fun isTurnipDriver(version: String): Boolean {
        val normalized = version.lowercase()
        return normalized.contains("turnip") || normalized.startsWith("tu-")
    }

    private fun driverFor(version: String): String =
        if (isTurnipDriver(version)) "freedreno" else Container.DEFAULT_GRAPHICS_DRIVER

    private fun resolveDriverVersion(context: Context, config: String): String {
        val configured = config.split(';').firstOrNull { it.startsWith(VERSION) }
            ?.removePrefix(VERSION).orEmpty()
        val candidate = if (isTurnipDriver(configured)) configured else DefaultVersion.WRAPPER_ADRENO
        return if (runCatching { GPUInformation.isDriverSupported(candidate, context) }.getOrDefault(false)) {
            candidate
        } else {
            DefaultVersion.WRAPPER
        }
    }

    private fun withVersion(config: String, version: String): String = buildString {
        var replaced = false
        for (entry in config.split(';')) {
            if (isNotEmpty()) append(';')
            if (entry.startsWith(VERSION)) {
                append(VERSION).append(version)
                replaced = true
            } else {
                append(entry)
            }
        }
        if (!replaced) {
            if (isNotEmpty() && last() != ';') append(';')
            append(VERSION).append(version)
        }
    }
}
