package com.winlator.cmod.core

import android.content.Context
import android.util.Log
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.contents.AdrenotoolsManager
import com.winlator.cmod.xenvironment.ImageFs
import java.io.File

internal class GuestGraphicsPreparation(
    private val context: Context,
    private val imageFs: ImageFs,
    private val graphicsConfig: HashMap<String, String>,
    private val wrapper: String,
    private val wrapperConfig: KeyValueSet,
    private val env: EnvVars
) {
    fun prepare(firstBoot: Boolean, useDri3: Boolean, lodBias: Float, shortcut: Shortcut?): Boolean {
        applyEnvironment(useDri3, lodBias, shortcut)
        installRuntime(firstBoot)
        return configureVulkan()
    }

    private fun applyEnvironment(useDri3: Boolean, lodBias: Float, shortcut: Shortcut?) {
        val configuration = graphicsConfig.entries.map { "${it.key}=${it.value}" }.toTypedArray()
        val preset = wrapperConfig.map { "${it[0]}=${it[1]}" }.toTypedArray()
        val result = nativeApplyEnvironment(
            env.toStringArray(), wrapper, preset, configuration, lodBias, useDri3,
            imageFs.shareDir.path, "${context.filesDir}/imagefs/${ImageFs.CACHE_PATH}",
            shortcut?.getExtra("sharpnessEffect", "None"),
            shortcut?.getExtra("sharpnessLevel"),
            shortcut?.getExtra("sharpnessDenoise"),
            GPUInformation.getVendorID(null, null)
        )
        env.replaceEntries(result)
    }

    private fun installRuntime(firstBoot: Boolean) {
        val root = imageFs.rootDir
        val marker = File(root, "usr/lib/.winlator-graphics-runtime-$WRAPPER_BUILD_ID-25b50a11-v2")
        File(root, "usr/lib/.winlator-graphics-wrapper-variant").delete()
        val reinstall = firstBoot || !marker.isFile
        val wrapperInstalled = installArchive(reinstall, "graphics_driver/wrapper_wl.tzst",
            "usr/share/vulkan/icd.d/wrapper_icd.aarch64.json", "usr/lib/libvulkan_wrapper.so",
            "usr/lib/libgsl_alloc_hook.so", "usr/lib/libadrenotools.so", "usr/lib/libmain_hook.so",
            "usr/lib/libfile_redirect_hook.so", "usr/lib/libhook_impl.so")
        val layersInstalled = installArchive(reinstall, "layers.tzst", "usr/lib/libVkLayer_khronos_validation.so")
        val extrasInstalled = installArchive(reinstall, "graphics_driver/extra_libs.tzst",
            "usr/share/vulkan/icd.d/freedreno_icd.aarch64.json",
            "usr/share/vulkan/implicit_layer.d/vkBasalt.json", "usr/share/vulkan/implicit_layer.d/libbcn_layer.json",
            "usr/lib/libvkbasalt.so", "usr/lib/libvulkan_freedreno.so", "usr/lib/libbcn_layer.so")

        if (wrapperInstalled && layersInstalled && extrasInstalled) {
            if (reinstall) {
                FileUtils.writeString(marker,
                    "wrapper=$WRAPPER_BUILD_ID;extra_libs=25b50a11;layers=9d57736d;opengl=split-v1")
            }
        } else {
            marker.delete()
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

    private fun configureVulkan(): Boolean {
        val driver = graphicsConfig["version"]
        var patch: String? = null
        var fallback = false
        if (AdrenotoolsManager.isCustomDriver(driver)) {
            val drivers = AdrenotoolsManager(context)
            if (drivers.ensureDriverLibrary(driver).isNotEmpty()) {
                patch = vulkanPatch(GPUInformation.getVulkanVersion(driver, context))
            }
            if (patch == null || !drivers.setDriverById(env, imageFs, driver)) {
                Log.w(TAG, "Using system Vulkan because guest driver is unavailable: $driver")
                LaunchEnvironment.clearDriverEnvironment(env)
                fallback = true
                patch = null
            }
        }
        patch = patch ?: vulkanPatch(GPUInformation.getVulkanVersion("System", context))
        env.put("WRAPPER_VK_VERSION", "${graphicsConfig["vulkanVersion"]}.${patch ?: "0"}")
        env.put("WRAPPER_EXTENSION_BLACKLIST", graphicsConfig["blacklistedExtensions"])
        return fallback
    }

    companion object {
        init { System.loadLibrary("winlite_core") }
        private const val TAG = "GraphicsDriverExtraction"
        private const val WRAPPER_BUILD_ID = "7ff8dffc"

        @JvmStatic
        fun vulkanPatch(version: String?): String? = nativeVulkanPatch(version)

        @JvmStatic
        private external fun nativeVulkanPatch(version: String?): String?

        @JvmStatic
        private external fun nativeApplyEnvironment(
            environment: Array<String>, wrapper: String, wrapperConfig: Array<String>, graphicsConfig: Array<String>,
            lodBias: Float, useDri3: Boolean, shareDir: String, stateCachePath: String,
            sharpnessEffect: String?, sharpnessLevel: String?, sharpnessDenoise: String?, gpuVendorId: Int
        ): Array<String>
    }
}
