package com.winlator.cmod.core

import android.content.Context
import android.util.Log
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.contentdialog.DXVKConfig
import com.winlator.cmod.contentdialog.WineD3DConfig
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
        if (wrapper.contains("dxvk")) {
            DXVKConfig.setEnvVars(context, wrapperConfig, env, lodBias)
            if (wrapperConfig.get("version") == "1.11.1-sarek") env.put("WRAPPER_NO_PATCH_OPCONSTCOMP", "1")
        } else {
            WineD3DConfig.setEnvVars(context, wrapperConfig, graphicsConfig, env)
        }
        if (!useDri3) {
            val flags = env.get("MESA_VK_WSI_DEBUG")
            if (flags.split(',').none { it.trim() == "sw" }) {
                env.put("MESA_VK_WSI_DEBUG", if (flags.isEmpty()) "sw" else "$flags,sw")
            }
        }
        env.put("VK_ICD_FILENAMES", "${imageFs.shareDir}/vulkan/icd.d/wrapper_icd.aarch64.json")
        installRuntime(firstBoot)

        val systemVulkan = configureVulkan()
        if (wrapperConfig.get("version") != "1.11.1-sarek") GpuSpoof.applyEnv(graphicsConfig, env)
        val maxMemory = graphicsConfig["maxDeviceMemory"]
        if ((maxMemory?.toIntOrNull() ?: 0) > 0) env.put("WRAPPER_VMEM_MAX_SIZE", maxMemory)

        env.put("WRAPPER_MEMORY_BUDGET_MODE", graphicsConfig["memoryBudgetMode"] ?: "off")
        env.put("MESA_VK_WSI_PRESENT_MODE", graphicsConfig["presentMode"])
        env.put("WRAPPER_RESOURCE_TYPE", graphicsConfig["resourceType"])
        env.put("WRAPPER_DISABLE_PRESENT_WAIT", graphicsConfig["disablePresentWait"])
        configureBcn()
        configureVkBasalt(shortcut)
        return systemVulkan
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
                AdrenotoolsManager.clearDriverEnvironment(env)
                fallback = true
                patch = null
            }
        }
        patch = patch ?: vulkanPatch(GPUInformation.getVulkanVersion("System", context))
        env.put("WRAPPER_VK_VERSION", "${graphicsConfig["vulkanVersion"]}.${patch ?: "0"}")
        env.put("WRAPPER_EXTENSION_BLACKLIST", graphicsConfig["blacklistedExtensions"])
        return fallback
    }

    private fun configureBcn() {
        val mode = graphicsConfig["bcnEmulation"]
        if ((mode == "auto" || mode == "full") && graphicsConfig["bcnEmulationType"] == "compute"
            && GPUInformation.getVendorID(null, null) != 0x5143) {
            env.put("ENABLE_BCN_COMPUTE", "1")
            env.put("BCN_COMPUTE_AUTO", if (mode == "auto") "1" else "0")
        }
        env.put("WRAPPER_EMULATE_BCN", when (mode) {
            "auto" -> "3"
            "full" -> "2"
            "none" -> "0"
            else -> "1"
        })
        env.put("WRAPPER_USE_BCN_CACHE", graphicsConfig["bcnEmulationCache"])
    }

    private fun configureVkBasalt(shortcut: Shortcut?) {
        val effect = shortcut?.getExtra("sharpnessEffect", "None") ?: return
        if (effect == "None") return
        val cas = (shortcut.getExtra("sharpnessLevel", "100").toDoubleOrNull() ?: 100.0) / 100
        val denoise = (shortcut.getExtra("sharpnessDenoise", "100").toDoubleOrNull() ?: 100.0) / 100
        env.put("ENABLE_VKBASALT", "1")
        env.put("VKBASALT_CONFIG", "effects=${effect.lowercase()};casSharpness=$cas;dlsDenoise=$denoise;enableOnLaunch=True")
    }

    companion object {
        private const val TAG = "GraphicsDriverExtraction"
        private const val WRAPPER_BUILD_ID = "7ff8dffc"
        private val PATCH = Regex("""\d+""")

        @JvmStatic
        fun vulkanPatch(version: String?): String? =
            version?.split('.')?.getOrNull(2)?.takeIf(PATCH::matches)
    }
}
