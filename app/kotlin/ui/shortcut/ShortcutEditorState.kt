package ui.shortcut

import ui.settings.launchKeys
import ui.settings.controlKeys
import ui.hud.HudView
import runtime.EnvVars
import runtime.LaunchOverrides
import ui.session.flag
import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.resources.R
import audio.AudioOutputSettings
import audio.direct.DirectAudioDriver
import components.content.ContentsManager
import ui.session.sidebar.videoOptions
import container.Container
import container.SaveProfiles
import container.Shortcut
import graphics.DXVKConfig
import graphics.GPUInformation
import graphics.GpuTurbo
import graphics.VulkanPacer
import input.xinput.DirectXInput
import platform.DefaultVersion
import platform.util.StringUtils
import runtime.LaunchEnvironment
import runtime.RuntimeSelection
import runtime.cpu.GameThreadHints
import runtime.process.ShortcutCompanionProgram
import steam.SteamGames
import ui.settings.envPut
import ui.settings.envValue
import ui.settings.normalizeResolution
import ui.settings.readConfig
import ui.settings.writeConfig
import ui.toast.WinToast

internal val shortcutComponentRows = listOf(
    "direct3d" to "Direct3D",
    "directsound" to "DirectSound",
    "directmusic" to "DirectMusic",
    "directshow" to "DirectShow",
    "directplay" to "DirectPlay",
    "xaudio" to "XAudio",
    "vcrun2010" to "Visual C++ 2010"
)

internal class ShortcutEditorState(
    private val context: Context,
    val shortcut: Shortcut,
    contents: ContentsManager,
    private val reload: (ShortcutEditorState) -> Unit
) {
    fun resetGameSettings() = resetOptions(gameSettingKeys.associateWith { null })

    fun resetOptions(options: Map<String, String?>) {
        if (installing.isNotEmpty() || !flushEnvironmentSave()) return
        val changes = options.filter { (key, value) ->
            key in gameSettingKeys && shortcut.getExtra(key, null) != value
        }
        if (changes.isNotEmpty() && saveOptions(changes)) reload(this)
    }

    fun saveOptions(options: Map<String, String?>): Boolean {
        val changes = options.toList()
        if (!shortcut.saveOptions(*changes.toTypedArray())) {
            reportSaveFailure()
            return false
        }
        return true
    }

    val container: Container = shortcut.container
    private val wine = RuntimeSelection.wine(context, contents, container.wineVersion)
    val arm64 = wine.isArm64EC
    private val graphics = RuntimeSelection.graphics(arm64, container, shortcut)
    private val translators = RuntimeSelection.translators(arm64, container, shortcut)

    var name by mutableStateOf(SteamGames.displayName(shortcut))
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
    private val inheritedVideo = videoOptions(container.rendererFilterMode, 0, readExtra = container::getExtra)
    val video = videoOptions(shortcut.getRendererFilterMode(), 0, inheritedVideo.scaling) { key ->
        shortcut.getExtra(key).ifEmpty { container.getExtra(key) }
    }

    fun saveScaling() = saveRenderer {
        video.scaling.options().forEach { (key, value) -> putExtra(key, value) }
    }

    fun saveSharpness(percent: Int) {
        video.sharpnessPercent = percent
        saveRenderer {
            putExtra("graphicsSharpness", percent.toString())
        }
    }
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

    var displayMode by mutableIntStateOf(shortcut.getDisplayMode())

    fun selectDisplayMode(mode: Int) {
        displayMode = mode
        saveRenderer { setDisplayMode(mode) }
    }

    val inputKeys = controlKeys + setOf("exclusiveXInput", "inputType", DirectXInput.EXTRA_ENABLED)
    val parentOptions = launchKeys.associateWith { container.getExtra(it) }
    val launchOverrides = mutableStateMapOf<String, String>().apply {
        for (key in inputKeys + launchKeys + HudView.gameKeys) shortcut.getExtra(key, null)?.let { put(key, it) }
    }

    fun setLaunchOption(key: String, value: String?) {
        if (!saveOptions(mapOf(key to value))) return
        if (value == null) launchOverrides.remove(key) else launchOverrides[key] = value
    }

    fun resetInput() = resetFields(inputKeys)
    fun resetHudDetails() = resetFields(HudView.gameKeys)

    private fun resetFields(keys: Set<String>) {
        val changes = launchOverrides.keys.filter { it in keys }.associateWith { null }
        if (changes.isNotEmpty() && saveOptions(changes)) changes.keys.forEach { launchOverrides.remove(it) }
    }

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
    var dxvkHud by mutableStateOf(!envValue(envVars, "DXVK_HUD").isNullOrBlank())
    var renderingMode by mutableStateOf(renderingModeOf(envVars))
    val components = mutableStateMapOf<String, Int>().apply {
        putAll(parseShortcutComponents(LaunchOverrides.merge(container.winComponents, shortcut.getExtra("wincomponents", null), ',')))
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
    private val envSaveRunnable = Runnable {
        save()
    }

    fun flushEnvironmentSave(): Boolean {
        envSaveHandler.removeCallbacks(envSaveRunnable)
        return !shortcut.hasPendingSettings() || save()
    }

    fun extra(key: String, value: String?) {
        if (!saveOptions(mapOf(key to value))) reload(this)
    }

    private val inheritedGraphics by lazy {
        val base = container.graphicsDriverConfig
        if (readConfig(base, "version", ';').isBlank()) writeConfig(base, "version", defaultDriverVersion, ';') else base
    }

    fun graphics(key: String, value: String) {
        var local = shortcut.getExtra("graphicsDriverConfig")
        if (key == "version" && readConfig(graphicsConfig, key, ';') != value) {
            local = local.split(';').filterNot { it.substringBefore('=').trim() == "blacklistedExtensions" }
                .joinToString(";")
        }
        val edits = LaunchOverrides.editField(local, key, value, ';')
        graphicsConfig = LaunchOverrides.graphics(inheritedGraphics, edits)
        blacklistedExtensions = readConfig(graphicsConfig, "blacklistedExtensions", ';')
        extra("graphicsDriverConfig", edits)
    }

    fun replaceGraphicsConfig(value: String) {
        val local = LaunchOverrides.editGraphics(shortcut.getExtra("graphicsDriverConfig"), graphicsConfig, value)
        graphicsConfig = value
        extra("graphicsDriverConfig", local)
    }

    fun wrapperValue(key: String, value: String) {
        wrapperConfig = writeConfig(wrapperConfig, key, value, ',')
        extra("dxwrapperConfig", LaunchOverrides.editField(
            shortcut.getExtra("dxwrapperConfig"), key, value, ','))
    }

    fun selectDxvkVersion(version: String) {
        dxvkVersion = version
        wrapperValue("version", version)
    }

    fun setEnvironment(raw: String) {
        // Keep the dedicated toggles in sync when the same variables are edited in the
        // Environment tab (removing DXVK_HUD there used to leave the "DXVK HUD" switch on).
        dxvkHud = !envValue(raw, "DXVK_HUD").isNullOrBlank()
        renderingMode = renderingModeOf(raw)
        val local = LaunchOverrides.Environment(shortcut.getExtra("envVars", null), shortcut.getExtra("removedEnvVars", null))
        val edits = LaunchOverrides.editEnvironment(LaunchEnvironment.configured(container, null), local, EnvVars(envVars), EnvVars(raw))
        envVars = raw
        shortcut.putExtra("envVars", edits.values)
        shortcut.putExtra("removedEnvVars", edits.removed)
        envSaveHandler.removeCallbacks(envSaveRunnable)
        envSaveHandler.postDelayed(envSaveRunnable, 500)
    }

    fun selectGraphicsDriver(value: String) {
        graphicsDriver = value
        extra("graphicsDriver", value)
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

    fun saveRenderer(change: Shortcut.() -> Unit) {
        if (!shortcut.saveEdit(change)) {
            reportSaveFailure()
            reload(this)
        }
    }

    fun savePerfHint(enabled: Boolean) {
        perfHint = enabled
        saveRenderer { setPerfHintEnabled(enabled) }
    }

    fun saveCpu() {
        extra("cpuList", cpu.indices.filter { cpu[it] }.joinToString(","))
    }

    fun saveComponent(key: String) {
        extra("wincomponents", LaunchOverrides.editField(
            shortcut.getExtra("wincomponents"), key, (components[key] ?: 0).toString(), ','))
    }
}

private fun parseShortcutComponents(raw: String): Map<String, Int> {
    val result = mutableMapOf<String, Int>()
    raw.split(',').forEach { token ->
        val split = token.indexOf('=')
        if (split > 0) result[token.substring(0, split)] = token.substring(split + 1).toIntOrNull()?.coerceIn(0, 1) ?: 0
    }
    shortcutComponentRows.forEach { (key, _) -> result.putIfAbsent(key, 0) }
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
