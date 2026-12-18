package com.winlite.graphics

import android.content.Context
import android.util.Log
import com.winlite.components.ImageFs
import com.winlite.components.content.AdrenotoolsManager
import com.winlite.container.Shortcut
import com.winlite.graphics.gpu.GPUInformation
import com.winlite.platform.KeyValueSet
import com.winlite.runtime.EnvVars
import com.winlite.storage.FileUtils
import com.winlite.storage.TarCompressorUtils
import java.io.File
import java.io.IOException

internal class GuestGraphicsPreparation(
    private val context: Context,
    private val imageFs: ImageFs,
    private val graphicsConfig: HashMap<String, String>,
    private val wrapper: String,
    private val wrapperConfig: KeyValueSet,
    private val env: EnvVars
) {
    fun prepare(firstBoot: Boolean, useDri3: Boolean, lodBias: Float, shortcut: Shortcut?): Boolean {
        installRuntime(firstBoot)
        val driver = graphicsConfig["version"]
        val custom = AdrenotoolsManager.isCustomDriver(driver)
        val customVersion = if (custom && AdrenotoolsManager(context).setDriverById(env, imageFs, driver)) {
            GPUInformation.getVulkanVersion(driver, context)
        } else null
        val systemVersion = GPUInformation.getVulkanVersion("System", context)
        val configuration = graphicsConfig.entries.map { "${it.key}=${it.value}" }.toTypedArray()
        val preset = wrapperConfig.map { "${it[0]}=${it[1]}" }.toTypedArray()
        val result = nativeApplyEnvironment(
            env.toStringArray(), wrapper, preset, configuration, lodBias, useDri3,
            imageFs.shareDir.path, "${context.filesDir}/imagefs/${ImageFs.CACHE_PATH}",
            shortcut?.getExtra("sharpnessEffect", "None"),
            shortcut?.getExtra("sharpnessLevel"),
            shortcut?.getExtra("sharpnessDenoise"),
            GPUInformation.getVendorID(null, null), custom, customVersion, systemVersion
        )
        env.replaceEntries(result.copyOfRange(1, result.size))
        val fallback = result[0] == "1"
        if (fallback) Log.w(TAG, "Using system Vulkan because guest driver is unavailable: $driver")
        return fallback
    }

    private fun installRuntime(firstBoot: Boolean) {
        val root = imageFs.rootDir
        val marker = File(root, "usr/lib/.winlator-graphics-runtime-$WRAPPER_BUILD_ID-25b50a11-v2")

        val reinstall = firstBoot || !marker.isFile
        val wrapperInstalled = installArchive(reinstall, "graphics_driver/wrapper.tzst",
            "usr/share/vulkan/icd.d/wrapper_icd.aarch64.json", "usr/lib/libvulkan_wrapper.so",
            "usr/lib/libgsl_alloc_hook.so", "usr/lib/libadrenotools.so", "usr/lib/libmain_hook.so",
            "usr/lib/libfile_redirect_hook.so", "usr/lib/libhook_impl.so")
        val layersInstalled = installArchive(reinstall, "layers.tzst", "usr/lib/libVkLayer_khronos_validation.so")
        val extrasInstalled = installArchive(reinstall, "graphics_driver/extra_libs.tzst",
            "usr/share/vulkan/icd.d/freedreno_icd.aarch64.json",
            "usr/share/vulkan/implicit_layer.d/vkBasalt.json", "usr/share/vulkan/implicit_layer.d/libbcn_layer.json",
            "usr/lib/libvkbasalt.so", "usr/lib/libvulkan_freedreno.so", "usr/lib/libbcn_layer.so")

        if (!wrapperInstalled || !layersInstalled || !extrasInstalled) {
            marker.delete()
            throw IOException("Cannot install the guest graphics runtime")
        }
        if (reinstall && !FileUtils.writeString(marker,
                "wrapper=$WRAPPER_BUILD_ID;extra_libs=25b50a11;layers=9d57736d;opengl=split-v1")) {
            throw IOException("Cannot save graphics runtime installation status")
        }
    }

    private fun installArchive(reinstall: Boolean, asset: String, vararg requiredFiles: String): Boolean {
        val root = imageFs.rootDir
        fun installed() = requiredFiles.all {
            val file = File(root, it)
            file.isFile && file.length() > 0
        }
        if (!reinstall && installed()) return true
        Log.i(TAG, "Installing $asset")
        return TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, context, asset, root) && installed()
    }

    companion object {
        init { System.loadLibrary("winlite_core") }
        private const val TAG = "GraphicsDriverExtraction"
        private const val WRAPPER_BUILD_ID = "7ff8dffc"

        @JvmStatic
        private external fun nativeApplyEnvironment(
            environment: Array<String>, wrapper: String, wrapperConfig: Array<String>, graphicsConfig: Array<String>,
            lodBias: Float, useDri3: Boolean, shareDir: String, stateCachePath: String,
            sharpnessEffect: String?, sharpnessLevel: String?, sharpnessDenoise: String?, gpuVendorId: Int,
            customRequested: Boolean, customVersion: String?, systemVersion: String?,
        ): Array<String>
    }
}
