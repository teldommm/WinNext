package com.winlator.cmod.container

import com.winlator.cmod.core.RuntimeSelection

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Environment
import android.util.DisplayMetrics
import android.util.Log
import android.view.Display
import com.winlator.cmod.core.DefaultVersion
import com.winlator.cmod.core.GuestProcesses
import com.winlator.cmod.core.FileUtils
import com.winlator.cmod.core.KeyValueSet
import com.winlator.cmod.core.TranslatorPresets
import com.winlator.cmod.core.WineInfo
import com.winlator.cmod.core.WineThemeManager
import com.winlator.cmod.directaudio.DirectAudioDriver
import com.winlator.cmod.winhandler.WinHandler
import com.winlator.cmod.xenvironment.ImageFs
import com.winlator.cmod.xserver.SurfaceFormat
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException

class Container @JvmOverloads constructor(
    @JvmField val id: Int,
    val manager: ContainerManager? = null,
) {
    var name = "Container-$id"
    var screenSize = DEFAULT_SCREEN_SIZE
    private var environment = DEFAULT_ENV_VARS
    val envVars: String get() = environment
    var graphicsDriver = DEFAULT_GRAPHICS_DRIVER
    var graphicsDriverConfig = DEFAULT_GRAPHICSDRIVERCONFIG

    @get:JvmName("getDXWrapper")
    @set:JvmName("setDXWrapper")
    var dxWrapper = DEFAULT_DXWRAPPER

    private var wrapperConfig = ""

    @get:JvmName("getDXWrapperConfig")
    val dxWrapperConfig: String get() = wrapperConfig

    var winComponents = DEFAULT_WINCOMPONENTS
    var audioDriver = DEFAULT_AUDIO_DRIVER
    var drives = DEFAULT_DRIVES
    var wineVersion = WineInfo.MAIN_WINE_VERSION.identifier()
    var isShowFPS = false
    private var presentMode = "fifo"
    val rendererPresentMode: String get() = presentMode
    var rendererSwapRB = false
    private var driverId = "system"
    val rendererDriverId: String get() = driverId
    var rendererFilterMode = 0

    var displayMode = DISPLAY_MODE_ASPECT_FIT
        set(value) {
            field = if (value in DISPLAY_MODE_ASPECT_FIT..DISPLAY_MODE_INTEGER_SCALING) {
                value
            } else {
                DISPLAY_MODE_ASPECT_FIT
            }
        }

    var startupSelection = STARTUP_SELECTION_ESSENTIAL

    @get:JvmName("getCPUList")
    @set:JvmName("setCPUList")
    var cpuList: String? = null
        set(value) { field = value?.takeIf(String::isNotEmpty) }

    @get:JvmName("getCPUListWoW64")
    @set:JvmName("setCPUListWoW64")
    var cpuListWoW64: String? = null
        set(value) { field = value?.takeIf(String::isNotEmpty) }

    var isSyncCpuTopology = false
    var desktopTheme = WineThemeManager.DEFAULT_DESKTOP_THEME

    @get:JvmName("getFEXCoreVersion")
    @set:JvmName("setFEXCoreVersion")
    var fexCoreVersion: String? = null

    @get:JvmName("getFEXCorePreset")
    @set:JvmName("setFEXCorePreset")
    var fexCorePreset = TranslatorPresets.INTERMEDIATE

    // Always serialize Force SSBS so an explicit opt-out survives a reload.
    var isForceSsbs = true
    var box64Preset = TranslatorPresets.COMPATIBILITY
    var rootDir: File? = null
    private var extraData: JSONObject? = null
    private var savedConfiguration: JSONObject? = null
    private var loadedConfiguration: JSONObject? = null

    @get:JvmName("getMIDISoundFont")
    var midiSoundFont = ""
    var inputType = WinHandler.DEFAULT_INPUT_TYPE.toInt()

    @get:JvmName("getLC_ALL")
    @set:JvmName("setLC_ALL")
    var lcAll = ""

    var box64Version: String? = null
    var emulator: String? = null
    var isExclusiveXInput = true

    fun setEnvVars(value: String?) {
        environment = value.orEmpty()
    }

    fun setDXWrapperConfig(value: String?) {
        wrapperConfig = value.orEmpty()
    }

    fun setRendererPresentMode(value: String?) {
        presentMode = value ?: "fifo"
    }

    fun setRendererDriverId(value: String?) {
        driverId = value.orEmpty()
    }

    /** Pixel order of the X server buffers. */
    fun getSurfaceFormat(): SurfaceFormat = SurfaceFormat.fromId(getExtra("surfaceFormat", null))

    fun setSurfaceFormat(format: SurfaceFormat?) {
        putExtra("surfaceFormat", (format ?: SurfaceFormat.DEFAULT).id)
    }

    /** UBWC-compressed swapchain buffers for the proprietary Adreno driver. */
    fun isSurfaceUbwc(): Boolean = getExtra("surfaceUbwc") == "1"

    fun setSurfaceUbwc(enabled: Boolean) {
        putExtra("surfaceUbwc", if (enabled) "1" else "0")
    }

    fun isPerfHintEnabled(): Boolean = getExtra("perfHint") == "1"

    fun setPerfHintEnabled(enabled: Boolean) {
        putExtra("perfHint", if (enabled) "1" else "0")
    }

    fun isFullscreenStretched(): Boolean = displayMode == DISPLAY_MODE_FULLSCREEN

    fun getCPUList(allowFallback: Boolean): String? =
        cpuList ?: if (allowFallback) getFallbackCPUList() else null

    fun getCPUListWoW64(allowFallback: Boolean): String? =
        cpuListWoW64 ?: if (allowFallback) getFallbackCPUListWoW64() else null

    val cacheDir: File? get() = getManagedCacheDir(".cache")

    val wrapperPipelineCacheRoot: File? get() = getManagedCacheDir(".wrapper-pipeline-cache")

    val desktopPipelineCacheDir: File? get() = getWrapperPipelineCacheDir("desktop")

    // Used by shortcuts to resolve the per-title cache under the same container cache root.
    @JvmSynthetic
    @JvmName("getWrapperPipelineCacheDir")
    internal fun getWrapperPipelineCacheDir(key: String): File? =
        wrapperPipelineCacheRoot?.let { cacheChild(it, key) }

    private fun getManagedCacheDir(name: String): File? {
        val root = rootDir ?: return null
        if (FileUtils.isSymlink(root)) return null
        return try {
            cacheChild(root.canonicalFile, name)
        } catch (e: IOException) {
            Log.w(TAG, "Could not resolve cache directory for container $id", e)
            null
        }
    }

    /** Call off the main thread while holding the container's edit lease. */
    fun clearCaches(): Boolean {
        val cache = cacheDir
        val pipeline = wrapperPipelineCacheRoot
        val cacheCleared = cache != null && (!cache.exists() || FileUtils.clear(cache))
        val pipelineCleared = pipeline != null && (!pipeline.exists() || FileUtils.clear(pipeline))
        if (cacheCleared) {
            val previousTheme = getExtra("desktopTheme", null)
            putExtra("desktopTheme", null)
            if (!saveData()) {
                putExtra("desktopTheme", previousTheme)
                return false
            }
        }
        return cacheCleared && pipelineCleared
    }

    fun setExtraData(data: JSONObject?) {
        extraData = data
    }

    fun getExtra(name: String): String = getExtra(name, null).orEmpty()

    fun getExtra(name: String, fallback: String?): String? {
        val data = extraData ?: return fallback
        return try {
            if (data.has(name)) data.getString(name) else fallback
        } catch (_: JSONException) {
            fallback
        }
    }

    fun putExtra(name: String, value: Any?) {
        val data = extraData ?: JSONObject().also { extraData = it }
        try {
            if (value != null) data.put(name, value) else data.remove(name)
        } catch (_: JSONException) {
            // Keep the existing extra when its replacement cannot be serialized.
        }
    }

    val configFile: File get() = File(rootDir, ".container")

    val desktopDir: File get() = File(rootDir, ".wine/drive_c/users/${ImageFs.USER}/Desktop")

    val startMenuDir: File get() = File(rootDir, ".wine/drive_c/ProgramData/Microsoft/Windows/Start Menu")

    fun getIconsDir(size: Int): File = File(rootDir, ".local/share/icons/hicolor/${size}x$size/apps")

    fun drivesIterator(): Iterable<Array<String>> = drivesIterator(drives)

    internal fun configuration(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("screenSize", screenSize)
        put("envVars", envVars)
        put("cpuList", cpuList)
        put("cpuListWoW64", cpuListWoW64)
        if (isSyncCpuTopology) put("syncCpuTopology", true)
        put("graphicsDriver", graphicsDriver)
        put("graphicsDriverConfig", graphicsDriverConfig)
        put("rendererPresentMode", rendererPresentMode)
        if (rendererSwapRB) put("rendererSwapRB", true)
        if (rendererDriverId.isNotEmpty()) put("rendererDriverId", rendererDriverId)
        if (rendererFilterMode != 0) put("rendererFilterMode", rendererFilterMode)
        put("emulator", emulator)
        put("dxwrapper", dxWrapper)
        put("dxwrapperConfig", dxWrapperConfig)
        put("audioDriver", audioDriver)
        put("wincomponents", winComponents)
        put("drives", drives)
        put("showFPS", isShowFPS)
        put("fullscreenStretched", isFullscreenStretched())
        put("displayMode", displayMode)
        put("inputType", inputType)
        put("startupSelection", startupSelection.toInt())
        put("box64Version", box64Version)
        put("fexcorePreset", fexCorePreset)
        put("forceSsbs", isForceSsbs)
        put("fexcoreVersion", fexCoreVersion)
        put("box64Preset", box64Preset)
        put("desktopTheme", desktopTheme)
        put("extraData", extraData)
        put("midiSoundFont", midiSoundFont)
        put("lc_all", lcAll)
        put("exclusiveXInput", isExclusiveXInput)
        if (!WineInfo.isMainWineVersion(wineVersion)) put("wineVersion", wineVersion)
    }

    internal fun copyConfigurationTo(destination: Container) {
        destination.loadData(JSONObject(configuration().toString()), persisted = false)
    }

    fun saveData(): Boolean =
        GuestProcesses.withContainerEdits(id) { saveSessionData() } ?: false

    /** Writes which are already protected by the owning Wine session. */
    internal fun saveSessionData(): Boolean = synchronized(Container::class.java) {
        val root = rootDir ?: return false
        if (!root.isDirectory) return false
        try {
            val file = File(root, ".container")
            val desired = JSONObject(configuration().toString())
            val before = savedConfiguration
            val loaded = loadedConfiguration
            val latest = if (before != null && loaded != null && file.isFile) {
                val onDisk = JSONObject(FileUtils.readString(file))
                if (onDisk.optInt("id", id) != id) return false
                val desiredExtras = desired.optJSONObject("extraData") ?: JSONObject()
                val oldExtras = before.optJSONObject("extraData") ?: JSONObject()
                val diskExtras = onDisk.optJSONObject("extraData") ?: JSONObject()
                val loadedExtras = loaded.optJSONObject("extraData") ?: JSONObject()
                if (!mergeSettings(diskExtras, loadedExtras, oldExtras, desiredExtras)) return false
                if (!mergeSettings(onDisk, loaded, before, desired, "extraData")) return false
                if (diskExtras.length() > 0) onDisk.put("extraData", diskExtras) else onDisk.remove("extraData")
                onDisk
            } else {
                if (before != null && loaded != null) return false
                desired
            }
            if (!FileUtils.writeString(file, latest.toString())) {
                Log.w(TAG, "Cannot write configuration for container $id")
                return false
            }
            savedConfiguration = desired
            loadedConfiguration = latest
            true
        } catch (error: JSONException) {
            Log.w(TAG, "Cannot save configuration for container $id", error)
            false
        }
    }

    private fun mergeSettings(
        disk: JSONObject, loaded: JSONObject, before: JSONObject, desired: JSONObject, skip: String? = null,
    ): Boolean {
        for (key in (before.keys().asSequence() + desired.keys().asSequence()).toSet()) {
            if (key == skip) continue
            val value = desired.opt(key)
            if (before.opt(key) == value) continue
            val current = disk.opt(key)
            if (current != loaded.opt(key) && current != value) return false
            if (value == null) disk.remove(key) else disk.put(key, value)
        }
        return true
    }

    @Throws(JSONException::class)
    fun loadData(data: JSONObject, persisted: Boolean = true) {
        loadedConfiguration = if (persisted) JSONObject(data.toString()) else null
        wineVersion = WineInfo.MAIN_WINE_VERSION.identifier()
        wrapperConfig = ""
        checkObsoleteOrMissingProperties(data)
        val legacyDisplayMode = if (data.optBoolean("fullscreenStretched", false)) {
            DISPLAY_MODE_FULLSCREEN
        } else {
            DISPLAY_MODE_ASPECT_FIT
        }
        displayMode = data.optInt("displayMode", legacyDisplayMode)

        for (key in data.keys()) {
            when (key) {
                "name" -> name = data.getString(key)
                "screenSize" -> screenSize = data.getString(key)
                "envVars" -> setEnvVars(data.getString(key))
                "cpuList" -> cpuList = data.getString(key)
                "cpuListWoW64" -> cpuListWoW64 = data.getString(key)
                "syncCpuTopology" -> isSyncCpuTopology = data.getBoolean(key)
                "graphicsDriver" -> graphicsDriver = data.getString(key)
                "graphicsDriverConfig" -> graphicsDriverConfig = data.getString(key)
                "rendererPresentMode" -> setRendererPresentMode(data.getString(key))
                "rendererSwapRB" -> rendererSwapRB = data.getBoolean(key)
                "rendererDriverId" -> setRendererDriverId(data.getString(key))
                "rendererFilterMode" -> rendererFilterMode = data.getInt(key)
                "emulator" -> emulator = data.getString(key)
                "wincomponents" -> winComponents = data.getString(key)
                "dxwrapper" -> dxWrapper = data.getString(key)
                "dxwrapperConfig" -> setDXWrapperConfig(data.getString(key))
                "drives" -> drives = data.getString(key)
                "showFPS" -> isShowFPS = data.getBoolean(key)
                "inputType" -> inputType = data.getInt(key)
                "startupSelection" -> startupSelection = data.getInt(key).toByte()
                "extraData" -> setExtraData(data.getJSONObject(key))
                "wineVersion" -> wineVersion = data.getString(key)
                "box64Version" -> box64Version = data.getString(key)
                "fexcoreVersion" -> fexCoreVersion = data.getString(key)
                "fexcorePreset" -> fexCorePreset = data.getString(key)
                "forceSsbs" -> isForceSsbs = data.getBoolean(key)
                "box64Preset" -> box64Preset = data.getString(key)
                "audioDriver" -> audioDriver = data.getString(key)
                "desktopTheme" -> desktopTheme = data.getString(key)
                "midiSoundFont" -> midiSoundFont = data.getString(key)
                "lc_all" -> lcAll = data.getString(key)
                "exclusiveXInput" -> isExclusiveXInput = data.getBoolean(key)
            }
        }
        savedConfiguration = if (persisted) JSONObject(configuration().toString()) else null
    }

    companion object {
        private const val TAG = "Container"

        init {
            System.loadLibrary("winlite_core")
        }

        const val DEFAULT_ENV_VARS =
            "ZINK_DESCRIPTORS=lazy ZINK_DEBUG=compact MESA_SHADER_CACHE_DISABLE=false " +
            "MESA_SHADER_CACHE_MAX_SIZE=512MB WRAPPER_PIPELINE_CACHE=0 WRAPPER_PIPELINE_CACHE_MAX_SIZE=512MB " +
            "mesa_glthread=true WINEESYNC=1 TU_DEBUG=noconform VKD3D_SHADER_MODEL=6_6"
        const val DEFAULT_SCREEN_SIZE = "1280x720"
        const val DEFAULT_GRAPHICS_DRIVER = "wrapper"
        const val AUDIO_ALSA_OBOE = "alsa-oboe"
        const val AUDIO_PULSE_OBOE = "pulseaudio-oboe"
        const val DEFAULT_AUDIO_DRIVER = AUDIO_ALSA_OBOE
        const val DEFAULT_EMULATOR = "FEXCore"
        const val EXTRA_EMULATOR64 = "emulator64"
        const val EMULATOR64_BOX64EC = "Box64EC"
        const val DEFAULT_DXWRAPPER = "dxvk+vkd3d"
        const val DEFAULT_VKD3D_FEATURE_LEVEL = "Auto"
        const val DEFAULT_DDRAWRAPPER = "none"
        @JvmField val DEFAULT_DXWRAPPERCONFIG =
            "version=" + DefaultVersion.DXVK + ",framerate=0,maxFrameLatency=1,async=0,asyncCache=0" +
            ",vkd3dVersion=" + DefaultVersion.VKD3D + ",vkd3dLevel=" + DEFAULT_VKD3D_FEATURE_LEVEL +
            ",ddrawrapper=" + DEFAULT_DDRAWRAPPER + ",csmt=3,videoMemorySize=2048" +
            ",strict_shader_math=1,OffscreenRenderingMode=fbo,renderer=gl"
        const val DEFAULT_GRAPHICSDRIVERCONFIG =
            "vulkanVersion=1.3;version=;blacklistedExtensions=;maxDeviceMemory=0;memoryBudgetMode=off" +
            ";presentMode=mailbox;disablePresentWait=0;resourceType=auto;bcnEmulation=auto;bcnEmulationType=compute;bcnEmulationCache=0"
        const val DEFAULT_WINCOMPONENTS =
            "direct3d=1,directsound=0,directmusic=0,directshow=0,directplay=0,xaudio=0,vcrun2010=1"
        const val FALLBACK_WINCOMPONENTS =
            "direct3d=1,directsound=1,directmusic=1,directshow=1,directplay=1,xaudio=1,vcrun2010=1"

        @JvmField val DEFAULT_DRIVES = "F:${Environment.getExternalStorageDirectory().absolutePath}" +
            "D:${Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)}"

        const val STARTUP_SELECTION_NORMAL: Byte = 0
        const val STARTUP_SELECTION_ESSENTIAL: Byte = 1
        const val STARTUP_SELECTION_AGGRESSIVE: Byte = 2
        const val MAX_DRIVE_LETTERS: Byte = 26
        const val DISPLAY_MODE_ASPECT_FIT = 0
        const val DISPLAY_MODE_FULLSCREEN = 1
        const val DISPLAY_MODE_SOFT_STRETCH = 2
        const val DISPLAY_MODE_INTEGER_SCALING = 3

        /** Choose a guest resolution for a new container using the physical display aspect ratio. */
        @JvmStatic
        fun defaultScreenSizeFor(context: Context?): String {
            return try {
                val manager = context?.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
                val display = manager?.getDisplay(Display.DEFAULT_DISPLAY) ?: return DEFAULT_SCREEN_SIZE
                val metrics = DisplayMetrics()
                @Suppress("DEPRECATION")
                display.getRealMetrics(metrics)
                defaultScreenSizeForPanel(metrics.widthPixels, metrics.heightPixels)
            } catch (_: Throwable) {
                DEFAULT_SCREEN_SIZE
            }
        }

        @JvmStatic
        fun defaultScreenSizeForPanel(width: Int, height: Int): String {
            if (width <= 0 || height <= 0) return DEFAULT_SCREEN_SIZE
            val ratio = maxOf(width, height).toFloat() / minOf(width, height)
            return when {
                ratio < 1.467f -> "1280x960"
                ratio < 1.689f -> "1280x800"
                else -> DEFAULT_SCREEN_SIZE
            }
        }

        @JvmStatic
        fun resolveAudioDriver(audioDriver: String?): String = RuntimeSelection.normalizeAudioDriver(audioDriver)

        @JvmStatic
        fun drivesIterator(drives: String): Iterable<Array<String>> {
            val values = nativeParseDrives(drives)
            return List(values.size / 2) { index ->
                arrayOf(values[index * 2], values[index * 2 + 1])
            }
        }

        @JvmStatic private external fun nativeParseDrives(drives: String): Array<String>

        @JvmStatic
        fun checkObsoleteOrMissingProperties(data: JSONObject) {
            try {
                if (data.has("dxcomponents")) {
                    data.put("wincomponents", data.getString("dxcomponents"))
                    data.remove("dxcomponents")
                }
                if (data.optString("dxwrapper") == "original-wined3d") {
                    data.put("dxwrapper", DEFAULT_DXWRAPPER)
                }
                when (data.optString("graphicsDriver")) {
                    "turnip-zink", "turnip", "llvmpipe" -> data.put("graphicsDriver", DEFAULT_GRAPHICS_DRIVER)
                }

                val stored = KeyValueSet(data.getString("wincomponents"))
                val components = KeyValueSet(DEFAULT_WINCOMPONENTS).joinToString(",") { (name, defaultValue) ->
                    "$name=${stored.get(name, defaultValue)}"
                }
                data.put("wincomponents", components)
            } catch (_: JSONException) {
                // Optional settings can be absent, including in desktop shortcut extras.
            }
        }

        @JvmStatic
        fun getFallbackCPUList(): String =
            (0 until Runtime.getRuntime().availableProcessors()).joinToString(",")

        @JvmStatic
        fun getFallbackCPUListWoW64(): String {
            val count = Runtime.getRuntime().availableProcessors()
            return (count / 2 until count).joinToString(",")
        }

        private fun cacheChild(parent: File, name: String): File? {
            val child = File(parent, name)
            return child.takeUnless { FileUtils.isSymlink(it) || (it.exists() && !it.isDirectory) }
        }
    }
}
