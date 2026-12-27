package graphics

import app.resources.R
import ui.uiStr
import android.content.Context
import android.util.Log
import components.ImageFs
import components.content.AdrenotoolsManager
import container.Shortcut
import platform.KeyValueSet
import runtime.EnvVars
import storage.FileUtils
import storage.TarCompressorUtils
import java.io.File
import java.io.IOException
import java.nio.file.Files

internal class GuestGraphicsPreparation(
    private val context: Context,
    private val imageFs: ImageFs,
    private val graphicsConfig: HashMap<String, String>,
    private val wrapper: String,
    private val wrapperConfig: KeyValueSet,
    private val env: EnvVars
) {
    fun prepare(useDri3: Boolean, lodBias: Float, shortcut: Shortcut?): Boolean {
        installRuntime()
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

    private fun installRuntime() = synchronized(GuestGraphicsPreparation::class.java) {
        installArchive("wrapper", GraphicsVersions.WRAPPER, "graphics_driver/wrapper.tzst",
            "usr/share/vulkan/icd.d/wrapper_icd.aarch64.json", "usr/lib/libvulkan_wrapper.so",
            "usr/lib/libgsl_alloc_hook.so", "usr/lib/libadrenotools.so", "usr/lib/libmain_hook.so",
            "usr/lib/libfile_redirect_hook.so", "usr/lib/libhook_impl.so")
        installArchive("layers", GraphicsVersions.LAYERS, "layers.tzst",
            "usr/lib/libVkLayer_khronos_validation.so")
        installArchive("extra_libs", GraphicsVersions.EXTRA_LIBS, "graphics_driver/extra_libs.tzst",
            "usr/share/vulkan/icd.d/freedreno_icd.aarch64.json",
            "usr/share/vulkan/implicit_layer.d/vkBasalt.json", "usr/share/vulkan/implicit_layer.d/libbcn_layer.json",
            "usr/lib/libvkbasalt.so", "usr/lib/libvulkan_freedreno.so", "usr/lib/libbcn_layer.so")
    }

    private fun installArchive(name: String, revision: String, asset: String, vararg requiredFiles: String) {
        val root = imageFs.rootDir
        val marker = File(root, "usr/lib/.winlite-graphics-$name")
        fun installed() = requiredFiles.all {
            val file = File(root, it)
            file.isFile && file.length() > 0
        }
        if (marker.isFile && FileUtils.readString(marker) == revision && installed()) return
        // Never keep a success marker for an interrupted or failed replacement.
        Files.deleteIfExists(marker.toPath())
        Log.i(TAG, "Installing $asset")
        if (!TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, context, asset, root) || !installed()) {
            throw IOException(uiStr(R.string.ui_cannot_install, asset))
        }
        if (!FileUtils.writeString(marker, revision)) {
            throw IOException("Cannot save graphics runtime installation status: $asset")
        }
    }

    companion object {
        init { System.loadLibrary("guest_runtime") }
        private const val TAG = "GraphicsDriverExtraction"

        @JvmStatic
        private external fun nativeApplyEnvironment(
            environment: Array<String>, wrapper: String, wrapperConfig: Array<String>, graphicsConfig: Array<String>,
            lodBias: Float, useDri3: Boolean, shareDir: String, stateCachePath: String,
            sharpnessEffect: String?, sharpnessLevel: String?, sharpnessDenoise: String?, gpuVendorId: Int,
            customRequested: Boolean, customVersion: String?, systemVersion: String?,
        ): Array<String>
    }
}
