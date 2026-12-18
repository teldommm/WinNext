package com.winlite.graphics.vulkan

import android.content.Context
import android.util.Log
import com.winlite.components.ImageFs
import com.winlite.container.Container
import com.winlite.container.Shortcut
import com.winlite.runtime.EnvVars
import com.winlite.runtime.x11.NativeX11View
import com.winlite.storage.FileUtils
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.regex.Pattern

object VulkanPacer {
    const val EXTRA_ENABLED = "vulkanPacer"
    private const val LEGACY_EXTRA_ENABLED = "winliteVulkanPacer"
    private const val ENABLE = "ENABLE_VULKAN_PACER"
    private const val STATE = "VULKAN_PACER_STATE"
    private const val IMPLICIT_PATH = "VK_ADD_IMPLICIT_LAYER_PATH"
    private const val LIBRARY = "libVkLayer_vulkan_pacer.so"
    private const val MANIFEST = "VulkanPacer.json"
    private const val DXVK_FRAME_RATE = "DXVK_FRAME_RATE"
    private const val DXVK_CONFIG = "DXVK_CONFIG"
    private val dxvkLimitPattern = Pattern.compile(
        """(?im)(^|;)\h*(?:dxgi|d3d9)\.maxFrameRate\h*=\h*(\d+)\h*(?=;|$)"""
    )

    @JvmStatic
    fun isEnabled(container: Container?, shortcut: Shortcut?): Boolean {
        val fallback = container?.getExtra(EXTRA_ENABLED, container.getExtra(LEGACY_EXTRA_ENABLED, "0")) ?: "0"
        return (shortcut?.getExtra(EXTRA_ENABLED, shortcut.getExtra(LEGACY_EXTRA_ENABLED, fallback)) ?: fallback) == "1"
    }

    @JvmStatic
    fun configure(
        context: Context,
        imageFs: ImageFs,
        container: Container?,
        shortcut: Shortcut?,
        view: NativeX11View,
        env: EnvVars,
    ) {
        env.remove(ENABLE)
        env.remove(STATE)
        val layerDir = File(imageFs.shareDir, "vulkan/implicit_layer.d")
        // Remove the previous manifest so only the renamed layer can be discovered.
        val oldManifest = File(layerDir, "WinLiteVulkanPacer.json")
        if (!oldManifest.exists() || oldManifest.delete()) {
            File(imageFs.libDir, "libVkLayer_winlite_vulkan_pacer.so").delete()
        }
        if (!isEnabled(container, shortcut)) return

        var state: File? = null
        try {
            installLayer(context, imageFs, layerDir)
            state = File.createTempFile("vulkan-pacer-", ".state", imageFs.tmpDir)

            // Transfer the DXVK cap to the same limiter as the sidebar cap.
            val rates = dxvkLimitPattern.matcher(env[DXVK_CONFIG])
            var dxvkLimit = positiveLimit(env[DXVK_FRAME_RATE])
            if (dxvkLimit == 0) {
                while (rates.find()) {
                    val rate = positiveLimit(rates.group(2).orEmpty())
                    if (rate > 0) dxvkLimit = if (dxvkLimit == 0) rate else minOf(dxvkLimit, rate)
                }
            }

            if (!view.enableVulkanPacer(state, dxvkLimit)) {
                throw IOException("Could not initialize the pacing state")
            }
            if (dxvkLimit > 0) {
                env.remove(DXVK_FRAME_RATE)
                val remaining = rates.replaceAll("$1")
                if (remaining.replace(";", "").trim { it <= ' ' }.isEmpty()) env.remove(DXVK_CONFIG)
                else env.put(DXVK_CONFIG, remaining)
            }

            val path = layerDir.absolutePath
            val current = env[IMPLICIT_PATH]
            if (path !in current.split(':')) {
                env.put(IMPLICIT_PATH, if (current.isEmpty()) path else "$current:$path")
            }
            env.put(STATE, state.absolutePath)
            env.put(ENABLE, "1")
        } catch (e: IOException) {
            state?.delete()
            Log.w("VulkanPacer", "Could not enable the Vulkan pacer", e)
        }
    }

    private fun installLayer(context: Context, imageFs: ImageFs, layerDir: File) {
        val source = File(context.applicationInfo.nativeLibraryDir, LIBRARY)
        val library = File(imageFs.libDir, LIBRARY)
        Files.createDirectories(library.toPath().parent)
        Files.createDirectories(layerDir.toPath())
        val staged = File.createTempFile("vulkan-pacer-", ".so", imageFs.libDir)
        try {
            Files.copy(source.toPath(), staged.toPath(), REPLACE_EXISTING)
            Files.move(staged.toPath(), library.toPath(), REPLACE_EXISTING, ATOMIC_MOVE)
        } finally {
            staged.delete()
        }

        // The manifest is enabled only for the guest launch that owns the state file.
        val manifest = """
            {
              "file_format_version": "1.1.2",
              "layer": {
                "name": "VK_LAYER_VULKAN_pacer",
                "type": "GLOBAL",
                "library_path": "../../../lib/libVkLayer_vulkan_pacer.so",
                "api_version": "1.3.0",
                "implementation_version": "1",
                "description": "Vulkan Pacer",
                "enable_environment": { "ENABLE_VULKAN_PACER": "1" },
                "disable_environment": { "DISABLE_VULKAN_PACER": "1" }
              }
            }
        """.trimIndent() + "\n"
        if (!FileUtils.writeString(File(layerDir, MANIFEST), manifest)) {
            throw IOException("Could not write the Vulkan layer manifest")
        }
    }

    private fun positiveLimit(value: String): Int =
        value.trim { it <= ' ' }.toIntOrNull()?.coerceIn(0, 1000) ?: 0
}
