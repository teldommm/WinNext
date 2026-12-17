package com.winlator.cmod.ui.shortcut

import com.winlator.cmod.contentdialog.DXVKConfig
import com.winlator.cmod.directaudio.DirectAudioDriver
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.winlator.cmod.ui.toast.WinToast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.winlator.cmod.R
import com.winlator.cmod.container.Container
import com.winlator.cmod.container.SaveProfiles
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.core.VulkanPacer
import com.winlator.cmod.core.DefaultVersion
import com.winlator.cmod.core.GPUInformation
import com.winlator.cmod.core.GpuTurbo
import com.winlator.cmod.core.DirectXInput
import com.winlator.cmod.core.GameThreadHints
import com.winlator.cmod.core.LaunchEnvironment
import com.winlator.cmod.core.RuntimeSelection
import com.winlator.cmod.contents.ContentsManager
import com.winlator.cmod.core.AudioOutputSettings
import com.winlator.cmod.core.StringUtils
import com.winlator.cmod.core.ShortcutCompanionProgram
import com.winlator.cmod.ui.settings.DxvkAsyncMode
import com.winlator.cmod.ui.settings.dxvkAsyncMode
import com.winlator.cmod.ui.settings.envPut
import com.winlator.cmod.ui.settings.envValue
import com.winlator.cmod.ui.settings.normalizeResolution
import com.winlator.cmod.ui.settings.readConfig
import com.winlator.cmod.ui.settings.writeConfig
import com.winlator.cmod.winhandler.WinHandler
import kotlinx.coroutines.launch

internal val shortcutComponentRowsV2 = listOf(
    "direct3d" to "Direct3D",
    "directsound" to "DirectSound",
    "directmusic" to "DirectMusic",
    "directshow" to "DirectShow",
    "directplay" to "DirectPlay",
    "xaudio" to "XAudio",
    "vcrun2010" to "Visual C++ 2010"
)

internal class ShortcutEditorState(private val context: Context, val shortcut: Shortcut, contents: ContentsManager) {
    val container: Container = shortcut.container
    private val wine = RuntimeSelection.wine(context, contents, container.wineVersion)
    val arm64 = wine.isArm64EC
    private val graphics = RuntimeSelection.graphics(arm64, container, shortcut)
    private val translators = RuntimeSelection.translators(arm64, container, shortcut)
    val containerEmulator64 = RuntimeSelection.translators(arm64, container, null).emulator64

    var name by mutableStateOf(com.winlator.cmod.steam.SteamGames.displayName(shortcut))
    var executablePath by mutableStateOf(shortcut.targetPath)
    val canChangeExecutable = shortcut.getExtra("steamAppId").toIntOrNull() == null
    var companionExecutable by mutableStateOf(shortcut.getExtra(ShortcutCompanionProgram.EXTRA_PATH))
        private set

    fun selectCompanion(path: String) {
        companionExecutable = path
        extra(ShortcutCompanionProgram.EXTRA_PATH, path.ifEmpty { null })
    }
    var saveProfileMode by mutableStateOf(SaveProfiles.getMode(shortcut))
    var screen by mutableStateOf(normalizeResolution(shortcut.getExtra("screenSize", null) ?: container.screenSize))
    var perfHint by mutableStateOf(shortcut.isPerfHintEnabled())
        private set
    var vulkanPacer by mutableStateOf(VulkanPacer.isEnabled(container, shortcut))
    var presentMode by mutableStateOf(shortcut.getRendererPresentMode())
    var rendererSwapRB by mutableStateOf(shortcut.getRendererSwapRB())
    var rendererDriver by mutableStateOf(shortcut.getRendererDriverId())
    var filterMode by mutableIntStateOf(shortcut.getRendererFilterMode())
    var surfaceFormat by mutableStateOf(shortcut.getSurfaceFormat())
    var surfaceUbwc by mutableStateOf(shortcut.isSurfaceUbwc())
    var graphicsDriver by mutableStateOf(StringUtils.parseIdentifier(graphics.driver))
    private val defaultDriverVersion = runCatching {
        if (GPUInformation.isDriverSupported(DefaultVersion.WRAPPER_ADRENO, context)) DefaultVersion.WRAPPER_ADRENO else DefaultVersion.WRAPPER
    }.getOrDefault(DefaultVersion.WRAPPER)
    var graphicsConfig by mutableStateOf(
        graphics.driverConfig.let { raw ->
            if (readConfig(raw, "version", ';').isBlank()) writeConfig(raw, "version", defaultDriverVersion, ';') else raw
        }
    )
    var driverVersion by mutableStateOf(readConfig(graphicsConfig, "version", ';').ifBlank { defaultDriverVersion })
    var vulkanVersion by mutableStateOf(readConfig(graphicsConfig, "vulkanVersion", ';').ifBlank { "1.3" })
    var maxMemory by mutableStateOf(readConfig(graphicsConfig, "maxDeviceMemory", ';').ifBlank { "0" })
    var memoryBudgetMode by mutableStateOf(readConfig(graphicsConfig, "memoryBudgetMode", ';').ifBlank { "off" })
    var graphicsPresentMode by mutableStateOf(readConfig(graphicsConfig, "presentMode", ';').ifBlank { "mailbox" })
    var disablePresentWait by mutableStateOf(readConfig(graphicsConfig, "disablePresentWait", ';') == "1")
    var resourceType by mutableStateOf(readConfig(graphicsConfig, "resourceType", ';').ifBlank { "auto" })
    var bcn by mutableStateOf(readConfig(graphicsConfig, "bcnEmulation", ';').ifBlank { "auto" })
    var bcnType by mutableStateOf(readConfig(graphicsConfig, "bcnEmulationType", ';').ifBlank { "compute" })
    var bcnCache by mutableStateOf(readConfig(graphicsConfig, "bcnEmulationCache", ';') == "1")
    var blacklistedExtensions by mutableStateOf(readConfig(graphicsConfig, "blacklistedExtensions", ';'))

    var audio by mutableStateOf(shortcut.getExtra("audioDriver", null) ?: container.audioDriver)
    var audioOptions by mutableStateOf(mapOf(
        AudioOutputSettings.API to shortcut.getExtra(AudioOutputSettings.API),
        AudioOutputSettings.BUFFER to shortcut.getExtra(AudioOutputSettings.BUFFER),
        AudioOutputSettings.LATENCY to shortcut.getExtra(AudioOutputSettings.LATENCY)
    ))
    var directAudioMic by mutableStateOf(DirectAudioDriver.isMicEnabled(
        shortcut.getExtra(DirectAudioDriver.EXTRA_MIC, container.getExtra(DirectAudioDriver.EXTRA_MIC, "0"))))
    var wrapper by mutableStateOf(StringUtils.parseIdentifier(graphics.wrapper))
    var wrapperConfig by mutableStateOf(graphics.wrapperConfig)
    var dxvkVersion by mutableStateOf(readConfig(wrapperConfig, "version", ',').ifBlank { DefaultVersion.DXVK })
    var vkd3dVersion by mutableStateOf(readConfig(wrapperConfig, "vkd3dVersion", ',').ifBlank { DefaultVersion.VKD3D })
    var vkd3dLevel by mutableStateOf(DXVKConfig.vkd3dFeatureLevel(readConfig(wrapperConfig, "vkd3dLevel", ',')))
    var frameRate by mutableStateOf(readConfig(wrapperConfig, "framerate", ',').ifBlank { "0" })
    var maxFrameLatency by mutableStateOf(readConfig(wrapperConfig, "maxFrameLatency", ',') == "1")
    var async by mutableStateOf(readConfig(wrapperConfig, "async", ',') == "1")
    var asyncCache by mutableStateOf(readConfig(wrapperConfig, "asyncCache", ',') == "1")
    var ddrawWrapper by mutableStateOf(readConfig(wrapperConfig, "ddrawrapper", ',').ifBlank { "wined3d" })
    var csmt by mutableStateOf(readConfig(wrapperConfig, "csmt", ',') != "0")
    var strictShaderMath by mutableStateOf(readConfig(wrapperConfig, "strict_shader_math", ',') == "1")
    var offscreenMode by mutableStateOf(readConfig(wrapperConfig, "OffscreenRenderingMode", ',').ifBlank { "fbo" })
    var wineRenderer by mutableStateOf(readConfig(wrapperConfig, "renderer", ',').ifBlank { "vulkan" })
    var videoMemory by mutableStateOf(readConfig(wrapperConfig, "videoMemorySize", ',').ifBlank { "2048" })

    var emulator by mutableStateOf(translators.emulator32)
    var emulator64 by mutableStateOf(translators.emulator64)
    var fexVersion by mutableStateOf(translators.fexVersion)
    var boxVersion by mutableStateOf(translators.boxVersion)
    var fexPreset by mutableStateOf(translators.fexPreset)
    var forceSsbs by mutableStateOf(
        when (shortcut.getExtra("forceSsbs")) {
            "1" -> true
            "0" -> false
            else -> container.isForceSsbs
        }
    )
    var boxPreset by mutableStateOf(translators.boxPreset)

    var controlsProfile by mutableStateOf(shortcut.getExtra("controlsProfile", null) ?: "0")
    var displayMode by mutableIntStateOf(shortcut.getDisplayMode())

    fun selectDisplayMode(mode: Int) {
        displayMode = mode
        shortcut.setDisplayMode(mode)
        save()
    }

    private var inputType by mutableIntStateOf(shortcut.getExtra("inputType").toIntOrNull() ?: container.inputType)
    var exclusive by mutableStateOf(shortcut.getExtra("exclusiveXInput").let { if (it.isBlank()) container.isExclusiveXInput else it == "1" })
    var xinput by mutableStateOf((inputType and WinHandler.FLAG_INPUT_TYPE_XINPUT.toInt()) != 0)
    var directXInput by mutableStateOf(DirectXInput.isEnabled(container, shortcut))
    var dinput by mutableStateOf((inputType and WinHandler.FLAG_INPUT_TYPE_DINPUT.toInt()) != 0)
    var relativeMouse by mutableStateOf(shortcut.getExtra("enableRelativeMouse", "0") == "1")
    // Touch Mode: 0 Trackpad, 1 Touchscreen, 2 Off. Stored in the existing keys so old shortcuts
    // (and older app versions) read the same thing: "disableMouse" = 1 means Off, otherwise
    // "simTouchScreen" = 1 means Touchscreen. Off leaves simTouchScreen alone.
    var touchMode by mutableIntStateOf(
        when {
            shortcut.getExtra("disableMouse", "0") == "1" -> 2
            shortcut.getExtra("simTouchScreen", "0") == "1" -> 1
            else -> 0
        }
    )
    // On by default; stored only when turned off, like the other mouse toggles.
    var tapToClick by mutableStateOf(shortcut.getExtra("tapToClick", "1") != "0")
    var hideCursor by mutableStateOf(shortcut.getExtra("hideCursor", "0") == "1")
    var syncCpu by mutableStateOf(shortcut.getExtra("syncCpuTopology", if (container.isSyncCpuTopology) "1" else "0") == "1")
    // Follows the container until the shortcut saves its own choice.
    var threadPlacement by mutableStateOf(shortcut.getExtra("threadPlacement", container.getExtra("threadPlacement", "0")) == "1")
    var threadHints by mutableStateOf(shortcut.getExtra(GameThreadHints.EXTRA_ENABLED,
        container.getExtra(GameThreadHints.EXTRA_ENABLED, "0")) == "1")
    var gpuTurbo by mutableStateOf(shortcut.getExtra(GpuTurbo.EXTRA_ENABLED,
        container.getExtra(GpuTurbo.EXTRA_ENABLED, "0")) == "1")
    val cpu = mutableStateListOf<Boolean>().apply {
        val count = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        val selected = (shortcut.getExtra("cpuList", null) ?: container.getCPUList(true).orEmpty()).split(',').map(String::trim).toSet()
        addAll(List(count) { it.toString() in selected })
    }

    var startup by mutableIntStateOf((shortcut.getExtra("startupSelection", null) ?: container.startupSelection.toString()).toIntOrNull()?.coerceIn(0, 2) ?: 0)
    var sharpnessEffect by mutableStateOf(shortcut.getExtra("sharpnessEffect", null) ?: "None")
    var sharpnessLevel by mutableStateOf(shortcut.getExtra("sharpnessLevel", null) ?: "100")
    var sharpnessDenoise by mutableStateOf(shortcut.getExtra("sharpnessDenoise", null) ?: "100")
    var lcAll by mutableStateOf(shortcut.getExtra("lc_all", null) ?: container.lcAll)
    var midiSoundFont by mutableStateOf(shortcut.getExtra("midiSoundFont", null) ?: container.midiSoundFont)
    var execArgs by mutableStateOf(shortcut.getExtra("execArgs"))
    var envVars by mutableStateOf(LaunchEnvironment.configured(container, shortcut).toString())
    var winlatorHudMode by mutableIntStateOf(
        (shortcut.getExtra("hudMode", null) ?: container.getExtra("hudMode", if (container.isShowFPS) "1" else "0"))?.toIntOrNull() ?: 0
    )
    var dxvkHud by mutableStateOf(!envValue(envVars, "DXVK_HUD").isNullOrBlank())
    var renderingMode by mutableStateOf(renderingModeOf(envVars))
    val components = mutableStateMapOf<String, Int>().apply {
        putAll(parseShortcutComponentsV2(shortcut.getExtra("wincomponents", null) ?: container.winComponents))
    }

    var revision by mutableIntStateOf(0)
    var installing by mutableStateOf<Set<String>>(emptySet())

    private fun save(): Boolean {
        if (shortcut.saveData()) return true
        reportSaveFailure()
        return false
    }

    fun reportSaveFailure() = WinToast.show(context, R.string.ui_shortcut_save_failed)

    // Environment edits arrive on every keystroke; writing the shortcut file each time is wasteful
    // (main-thread disk I/O), so it is written 500 ms after the last change. flushEnvironmentSave()
    // is called before anything that reads the file or moves it (launch, rename, container change).
    private val envSaveHandler = Handler(Looper.getMainLooper())
    private var envSavePending = false
    private val envSaveRunnable = Runnable {
        envSavePending = false
        save()
    }

    fun flushEnvironmentSave(): Boolean {
        envSaveHandler.removeCallbacks(envSaveRunnable)
        envSavePending = false
        return !shortcut.hasPendingSettings() || save()
    }

    fun extra(key: String, value: String?) {
        shortcut.putExtra(key, value)
        save()
    }

    fun graphics(key: String, value: String) {
        graphicsConfig = writeConfig(graphicsConfig, key, value, ';')
        shortcut.putExtra("graphicsDriverConfig", graphicsConfig)
        save()
    }

    /** Replaces the whole graphicsDriverConfig (several keys at once, saved once). */
    fun replaceGraphicsConfig(value: String) {
        graphicsConfig = value
        shortcut.putExtra("graphicsDriverConfig", graphicsConfig)
        save()
    }

    fun wrapperValue(key: String, value: String) {
        wrapperConfig = writeConfig(wrapperConfig, key, value, ',')
        shortcut.putExtra("dxwrapperConfig", wrapperConfig)
        save()
    }

    fun selectDxvkVersion(version: String) {
        dxvkVersion = version
        wrapperValue("version", version)
        when (dxvkAsyncMode(version)) {
            DxvkAsyncMode.NONE -> {
                async = false; asyncCache = false
                wrapperValue("async", "0"); wrapperValue("asyncCache", "0")
            }
            DxvkAsyncMode.ASYNC -> {
                async = true; asyncCache = false
                wrapperValue("async", "1"); wrapperValue("asyncCache", "0")
            }
            DxvkAsyncMode.GPL_ASYNC -> {
                async = true; asyncCache = true
                wrapperValue("async", "1"); wrapperValue("asyncCache", "1")
            }
        }
    }

    fun setEnvironment(raw: String) {
        // Keep the dedicated toggles in sync when the same variables are edited in the
        // Environment tab (removing DXVK_HUD there used to leave the "DXVK HUD" switch on).
        dxvkHud = !envValue(raw, "DXVK_HUD").isNullOrBlank()
        renderingMode = renderingModeOf(raw)
        envVars = raw
        // Stored even when empty: "no variables" is a valid choice and must not fall back to the
        // container's list (putExtra(null) used to bring the deleted variables back).
        shortcut.setOwnEnvVars(envVars)
        envSaveHandler.removeCallbacks(envSaveRunnable)
        envSavePending = true
        envSaveHandler.postDelayed(envSaveRunnable, 500)
    }

    fun selectGraphicsDriver(value: String) {
        graphicsDriver = value
        shortcut.putExtra("graphicsDriver", value)
        save()
    }

    fun updateDxvkHud(enabled: Boolean) {
        dxvkHud = enabled
        setEnvironment(envPut(envVars, "DXVK_HUD", if (enabled) "fps,devinfo,gpuload,version" else null))
    }

    fun applyRenderingMode(mode: String) {
        renderingMode = mode
        // Only swap the sysmem/gmem flag; other TU_DEBUG flags the user set (noconform, nolrz, ...)
        // used to be wiped whenever a rendering mode was picked.
        val otherFlags = envValue(envVars, "TU_DEBUG").orEmpty().split(',')
            .map(String::trim)
            .filter { it.isNotEmpty() && !it.equals("sysmem", true) && !it.equals("gmem", true) }
        val flags = when (mode) {
            "Sysmem" -> otherFlags + "sysmem"
            "Gmem" -> otherFlags + "gmem"
            else -> otherFlags
        }
        var next = envPut(envVars, "TU_DEBUG", flags.joinToString(",").ifEmpty { null })
        next = envPut(next, "TU_AUTOTUNE_ALGO", if (mode == "Autotuner Profiled") "profiled" else null)
        setEnvironment(next)
    }

    fun saveRenderer() {
        shortcut.setRendererPresentMode(presentMode)
        shortcut.setRendererSwapRB(rendererSwapRB)
        shortcut.setRendererDriverId(rendererDriver)
        shortcut.setRendererFilterMode(filterMode)
        shortcut.setSurfaceFormat(surfaceFormat)
        shortcut.setSurfaceUbwc(surfaceUbwc)
        save()
    }

    fun savePerfHint(enabled: Boolean) {
        perfHint = enabled
        shortcut.setPerfHintEnabled(enabled)
        save()
    }

    fun saveInput() {
        inputType = 0
        if (xinput) inputType = inputType or WinHandler.FLAG_INPUT_TYPE_XINPUT.toInt()
        if (dinput) inputType = inputType or WinHandler.FLAG_INPUT_TYPE_DINPUT.toInt()
        shortcut.putExtra("inputType", inputType.toString())
        shortcut.putExtra("exclusiveXInput", if (exclusive) "1" else "0")
        save()
    }

    fun saveCpu() {
        shortcut.putExtra("cpuList", cpu.indices.filter { cpu[it] }.joinToString(","))
        shortcut.putExtra("syncCpuTopology", if (syncCpu) "1" else "0")
        shortcut.putExtra("threadPlacement", if (threadPlacement) "1" else "0")
        save()
    }

    fun saveComponents() {
        shortcut.putExtra("wincomponents", shortcutComponentRowsV2.joinToString(",") { (key, _) -> "$key=${components[key] ?: 0}" })
        save()
    }
}

private fun parseShortcutComponentsV2(raw: String): Map<String, Int> {
    val result = mutableMapOf<String, Int>()
    raw.split(',').forEach { token ->
        val split = token.indexOf('=')
        if (split > 0) result[token.substring(0, split)] = token.substring(split + 1).toIntOrNull()?.coerceIn(0, 1) ?: 0
    }
    shortcutComponentRowsV2.forEach { (key, _) -> result.putIfAbsent(key, 0) }
    return result
}

private fun renderingModeOf(env: String): String {
    val tuDebug = envValue(env, "TU_DEBUG")?.split(',').orEmpty()
    return when {
        envValue(env, "TU_AUTOTUNE_ALGO").equals("profiled", true) -> "Autotuner Profiled"
        tuDebug.any { it.trim().equals("gmem", true) } -> "Gmem"
        tuDebug.any { it.trim().equals("sysmem", true) } -> "Sysmem"
        else -> "None"
    }
}
