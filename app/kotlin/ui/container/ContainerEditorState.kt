@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package ui.container

import androidx.preference.PreferenceManager
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import app.resources.R
import audio.AudioOutputSettings
import audio.direct.DirectAudioDriver
import components.content.ContentsManager
import container.Container
import container.ContainerManager
import ui.session.sidebar.containerOptions
import ui.session.sidebar.parseFpsLimit
import ui.session.sidebar.videoOptions
import graphics.DXVKConfig
import graphics.GPUInformation
import graphics.GpuTurbo
import graphics.VulkanPacer
import input.xinput.DirectXInput
import platform.DefaultVersion
import runtime.LaunchEnvironment
import runtime.RuntimeSelection
import runtime.TranslatorPresets
import runtime.cpu.GameThreadHints
import runtime.guest.WinHandler
import runtime.wine.WineThemeManager
import runtime.x11.SurfaceFormat
import ui.settings.DxvkAsyncMode
import ui.settings.dxvkAsyncMode
import ui.settings.normalizeLocaleValue
import ui.settings.readConfig
import ui.settings.writeConfig
import ui.uiStr
import java.util.Locale

internal val containerComponentRows = listOf(
    "direct3d" to "Direct3D",
    "directsound" to "DirectSound",
    "directmusic" to "DirectMusic",
    "directshow" to "DirectShow",
    "directplay" to "DirectPlay",
    "xaudio" to "XAudio",
    "vcrun2010" to uiStr(R.string.vcrun2010)
)

internal class ContainerEditorState(
    context: Context,
    manager: ContainerManager,
    contents: ContentsManager,
    val editing: Container?
) {
    private val defaults = if (editing == null) PreferenceManager.getDefaultSharedPreferences(context) else null
    private val defaultGl = defaults?.getString("new_container_gl", null)
    private val preferredDriver = if (GPUInformation.isDriverSupported(DefaultVersion.WRAPPER_ADRENO, context)) {
        DefaultVersion.WRAPPER_ADRENO
    } else DefaultVersion.WRAPPER

    var runtime by mutableStateOf(editing?.wineVersion.orEmpty())
    var name by mutableStateOf(editing?.name ?: "Container-${manager.nextContainerId}")
    var screen by mutableStateOf(editing?.screenSize ?: defaults?.getString("new_container_screen", null) ?: Container.defaultScreenSizeFor(context))
    var audio by mutableStateOf(editing?.audioDriver ?: Container.DEFAULT_AUDIO_DRIVER)
    var audioOptions by mutableStateOf(mapOf(
        AudioOutputSettings.API to editing?.getExtra(AudioOutputSettings.API, "").orEmpty(),
        AudioOutputSettings.BUFFER to (editing?.getExtra(AudioOutputSettings.BUFFER, "") ?: ""),
        AudioOutputSettings.LATENCY to (editing?.getExtra(AudioOutputSettings.LATENCY, "") ?: "")
    ))
    var directAudioMic by mutableStateOf(DirectAudioDriver.isMicEnabled(editing?.getExtra(DirectAudioDriver.EXTRA_MIC, "0")))
    val video = containerVideo(editing)

    fun applyVideoChanges(target: Container) {
        val previous = containerVideo(target).containerOptions()
        for ((key, value) in video.containerOptions()) {
            // The outgoing active ID can be the only record of a base filter or SGSR mode.
            if (previous[key] == value && key != "graphicsBaseFilter" && key != "graphicsUpscalerMode") continue
            target.putExtra(key, value)
            if (key == "nativeFpsLimit") {
                target.putExtra("nativeFpsLimiterEnabled", null)
                target.putExtra("graphicsFpsPreset", null)
            }
        }
    }

    var locale by mutableStateOf(
        editing?.lcAll.orEmpty().ifBlank {
            if (editing == null) {
                val system = Locale.getDefault()
                normalizeLocaleValue("${system.language}_${system.country}")
            } else ""
        }
    )
    var soundFont by mutableStateOf(editing?.midiSoundFont.orEmpty())
    var displayMode by mutableStateOf(editing?.displayMode ?: Container.DISPLAY_MODE_ASPECT_FIT)
    var desktopTheme by mutableStateOf(if (editing?.desktopTheme.orEmpty().startsWith("LIGHT", true)) "Light" else "Dark")
    var desktopBackground by mutableStateOf(if (editing?.desktopTheme.orEmpty().contains(",COLOR,", true)) "Solid Color" else "Image")
    var wallpaperStamp by mutableStateOf(
        WineThemeManager.getUserWallpaperFile(context).takeIf { it.isFile }?.lastModified() ?: 0L
    )
    var drives by mutableStateOf(editing?.drives ?: Container.DEFAULT_DRIVES)

    var rendererPresentMode by mutableStateOf(editing?.rendererPresentMode ?: "fifo")
    var rendererSwapRB by mutableStateOf(editing?.rendererSwapRB ?: false)
    var rendererDriver by mutableStateOf(editing?.rendererDriverId ?: "system")
    var surfaceFormat by mutableStateOf(editing?.getSurfaceFormat() ?: SurfaceFormat.DEFAULT)
    var surfaceUbwc by mutableStateOf(editing?.isSurfaceUbwc() ?: false)
    var perfHint by mutableStateOf(editing?.isPerfHintEnabled() ?: false)
    var vulkanPacer by mutableStateOf(VulkanPacer.isEnabled(editing, null))

    var graphicsDriver by mutableStateOf(
        editing?.graphicsDriver ?: defaultGl ?: if (preferredDriver == DefaultVersion.WRAPPER_ADRENO) {
            "freedreno"
        } else Container.DEFAULT_GRAPHICS_DRIVER
    )
    var graphicsConfig by mutableStateOf(
        (editing?.graphicsDriverConfig ?: Container.DEFAULT_GRAPHICSDRIVERCONFIG).let { original ->
            if (readConfig(original, "version", ';').isBlank()) writeConfig(original, "version", preferredDriver, ';') else original
        }
    )
    var driverVersion by mutableStateOf(readConfig(graphicsConfig, "version", ';').ifBlank { preferredDriver })
    var blacklistedExtensions by mutableStateOf(readConfig(graphicsConfig, "blacklistedExtensions", ';'))
    var vulkanVersion by mutableStateOf(readConfig(graphicsConfig, "vulkanVersion", ';').ifBlank { "1.3" })
    var maxMemory by mutableStateOf(readConfig(graphicsConfig, "maxDeviceMemory", ';').ifBlank { "0" })
    var memoryBudgetMode by mutableStateOf(readConfig(graphicsConfig, "memoryBudgetMode", ';').ifBlank { "off" })
    var driverPresentMode by mutableStateOf(readConfig(graphicsConfig, "presentMode", ';').ifBlank { "mailbox" })
    var disablePresentWait by mutableStateOf(readConfig(graphicsConfig, "disablePresentWait", ';') == "1")
    var resourceType by mutableStateOf(readConfig(graphicsConfig, "resourceType", ';').ifBlank { "auto" })
    var bcn by mutableStateOf(readConfig(graphicsConfig, "bcnEmulation", ';').ifBlank { "auto" })
    var bcnType by mutableStateOf(readConfig(graphicsConfig, "bcnEmulationType", ';').ifBlank { "compute" })
    var bcnCache by mutableStateOf(readConfig(graphicsConfig, "bcnEmulationCache", ';') == "1")

    var wrapper by mutableStateOf(editing?.dxWrapper ?: defaults?.getString("new_container_dx", null) ?: Container.DEFAULT_DXWRAPPER)
    var wrapperConfig by mutableStateOf(editing?.dxWrapperConfig ?: Container.DEFAULT_DXWRAPPERCONFIG)
    var dxvkVersion by mutableStateOf(readConfig(wrapperConfig, "version", ',').ifBlank { DefaultVersion.DXVK })
    var vkd3dVersion by mutableStateOf(readConfig(wrapperConfig, "vkd3dVersion", ',').ifBlank { DefaultVersion.VKD3D })
    var vkd3dLevel by mutableStateOf(DXVKConfig.vkd3dFeatureLevel(readConfig(wrapperConfig, "vkd3dLevel", ',')))
    var frameRate by mutableStateOf(readConfig(wrapperConfig, "framerate", ',').ifBlank { "0" })
    var maxFrameLatency by mutableStateOf(readConfig(wrapperConfig, "maxFrameLatency", ',') == "1")
    var async by mutableStateOf(readConfig(wrapperConfig, "async", ',') == "1")
    var asyncCache by mutableStateOf(readConfig(wrapperConfig, "asyncCache", ',') == "1")
    var ddrawWrapper by mutableStateOf(readConfig(wrapperConfig, "ddrawrapper", ',').ifBlank { "none" })

    private val translators = editing?.let {
        val wine = RuntimeSelection.wine(context, contents, it.wineVersion)
        RuntimeSelection.translators(wine.isArm64EC, it, null)
    }
    var emulator by mutableStateOf(translators?.emulator32 ?: "FEXCore")
    var emulator64 by mutableStateOf(translators?.emulator64 ?: Container.DEFAULT_EMULATOR)
    var fexVersion by mutableStateOf(translators?.fexVersion ?: DefaultVersion.FEXCORE)
    var boxVersion by mutableStateOf(translators?.boxVersion ?: DefaultVersion.BOX64)
    var fexPreset by mutableStateOf(translators?.fexPreset ?: defaults?.getString("fexcore_preset", null) ?: TranslatorPresets.INTERMEDIATE)
    var forceSsbs by mutableStateOf(editing?.isForceSsbs ?: true)
    var boxPreset by mutableStateOf(translators?.boxPreset ?: defaults?.getString("box64_preset", null) ?: TranslatorPresets.COMPATIBILITY)

    var exclusive by mutableStateOf(editing?.isExclusiveXInput ?: true)
    var directXInput by mutableStateOf(editing?.let { DirectXInput.isEnabled(it, null) } ?: false)
    var xinput by mutableStateOf(editing?.let { (it.inputType and WinHandler.FLAG_INPUT_TYPE_XINPUT.toInt()) != 0 } ?: true)
    var dinput by mutableStateOf(editing?.let { (it.inputType and WinHandler.FLAG_INPUT_TYPE_DINPUT.toInt()) != 0 } ?: false)
    var syncCpu by mutableStateOf(editing?.isSyncCpuTopology ?: false)
    // Off by default; stored in the container's extra data ("1" = on).
    var threadPlacement by mutableStateOf(editing?.getExtra("threadPlacement", "0") == "1")
    var threadHints by mutableStateOf(editing?.getExtra(GameThreadHints.EXTRA_ENABLED, "0") == "1")
    var gpuTurbo by mutableStateOf(editing?.getExtra(GpuTurbo.EXTRA_ENABLED, "0") == "1")

    private val cpuCount = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
    val cpu64 = mutableStateListOf<Boolean>().apply {
        val set = editing?.getCPUList(true)?.split(',')?.map(String::trim)?.filter(String::isNotEmpty)?.toSet()
        repeat(cpuCount) { add(set == null || set.isEmpty() || it.toString() in set) }
    }
    val cpu32 = mutableStateListOf<Boolean>().apply {
        val set = editing?.getCPUListWoW64(true)?.split(',')?.map(String::trim)?.filter(String::isNotEmpty)?.toSet()
        repeat(cpuCount) { add(set == null || set.isEmpty() || it.toString() in set) }
    }

    var startup by mutableIntStateOf(editing?.startupSelection?.toInt() ?: Container.STARTUP_SELECTION_ESSENTIAL.toInt())
    var openGlDefaultInitialized by mutableStateOf(defaultGl != null || editing?.getExtra("openGlDefaultInitialized", "0") == "1")
    var envVars by mutableStateOf(
        editing?.let { LaunchEnvironment.configured(it, null).toString() } ?: Container.DEFAULT_ENV_VARS
    )
    val components = mutableStateMapOf<String, Int>().apply {
        putAll(parseContainerComponents(editing?.winComponents ?: Container.DEFAULT_WINCOMPONENTS))
    }

    fun graphics(key: String, value: String) {
        graphicsConfig = writeConfig(graphicsConfig, key, value, ';')
        if (key == "blacklistedExtensions") blacklistedExtensions = value
    }

    fun wrapperValue(key: String, value: String) {
        wrapperConfig = writeConfig(wrapperConfig, key, value, ',')
    }

    fun selectDxvkVersion(version: String) {
        dxvkVersion = version
        wrapperValue("version", version)
        when (dxvkAsyncMode(version)) {
            DxvkAsyncMode.NONE -> {
                async = false
                asyncCache = false
                wrapperValue("async", "0")
                wrapperValue("asyncCache", "0")
            }
            DxvkAsyncMode.ASYNC -> {
                async = true
                asyncCache = false
                wrapperValue("async", "1")
                wrapperValue("asyncCache", "0")
            }
            DxvkAsyncMode.GPL_ASYNC -> {
                async = true
                asyncCache = true
                wrapperValue("async", "1")
                wrapperValue("asyncCache", "1")
            }
        }
    }

    fun fingerprint(): String = listOf(
        name, screen, audio, audioOptions, directAudioMic, video.containerOptions(), locale, soundFont,
        displayMode, desktopTheme, desktopBackground, wallpaperStamp, drives,
        rendererPresentMode, rendererSwapRB, rendererDriver, video.filter, surfaceFormat, surfaceUbwc, perfHint, vulkanPacer,
        graphicsDriver, graphicsConfig,
        wrapper, wrapperConfig, emulator, fexVersion, boxVersion, fexPreset, forceSsbs, boxPreset,
        exclusive, xinput, dinput, directXInput,
        syncCpu, threadPlacement, threadHints, gpuTurbo, startup, openGlDefaultInitialized, envVars,
        cpu64.joinToString(), cpu32.joinToString(), components.entries.sortedBy { it.key }.joinToString()
    ).joinToString("|")
}

private fun containerVideo(container: Container?) = videoOptions(
    container?.rendererFilterMode ?: 0,
    parseFpsLimit(container?.getExtra("nativeFpsLimit").orEmpty(),
        container?.getExtra("graphicsFpsPreset").orEmpty(), container?.getExtra("nativeFpsLimiterEnabled").orEmpty())
) { container?.getExtra(it).orEmpty() }

private fun parseContainerComponents(raw: String): Map<String, Int> {
    val result = mutableMapOf<String, Int>()
    raw.split(',').forEach { token ->
        val split = token.indexOf('=')
        if (split > 0) result[token.substring(0, split)] = token.substring(split + 1).toIntOrNull()?.coerceIn(0, 1) ?: 0
    }
    containerComponentRows.forEach { (key, _) -> result.putIfAbsent(key, 0) }
    return result
}

internal fun serializeContainerComponents(values: Map<String, Int>): String = containerComponentRows.joinToString(",") { (key, _) ->
    "$key=${values[key] ?: 0}"
}

internal fun containerDesktopThemeValue(theme: String, background: String, wallpaperStamp: Long): String {
    val themeId = if (theme.equals("Light", true)) WineThemeManager.Theme.LIGHT else WineThemeManager.Theme.DARK
    val backgroundId = if (background.equals("Solid Color", true)) WineThemeManager.BackgroundType.COLOR else WineThemeManager.BackgroundType.IMAGE
    return if (backgroundId == WineThemeManager.BackgroundType.IMAGE)
        "$themeId,$backgroundId,#0277bd,$wallpaperStamp"
    else
        "$themeId,$backgroundId,#0277bd"
}
