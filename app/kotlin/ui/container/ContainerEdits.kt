package ui.container

import android.util.Log
import android.widget.Toast
import app.resources.R
import audio.direct.DirectAudioDriver
import container.Container
import graphics.GpuTurbo
import graphics.VulkanPacer
import input.xinput.DirectXInput
import org.json.JSONObject
import runtime.LaunchEnvironment
import runtime.RuntimeSelection
import runtime.cpu.GameThreadHints
import runtime.guest.GuestProcesses
import runtime.guest.WinHandler
import storage.FileUtils
import ui.session.sidebar.containerOptions
import ui.settings.normalizeResolution
import ui.toast.WinToast

// Capture immutable values on the UI thread. The writer never reads Compose state.
internal class ContainerEdits(s: ContainerEditorState, arm64: Boolean) {
    val values = linkedMapOf<String, Any>()
    private val writes = linkedMapOf<String, Container.() -> Unit>()

    private fun <T : Any> field(key: String, value: T, write: Container.(T) -> Unit) {
        values[key] = value
        writes[key] = { write(value) }
    }

    private fun extra(key: String, value: String) = field("extra.$key", value) { putExtra(key, it) }
    private fun flag(key: String, enabled: Boolean) = extra(key, if (enabled) "1" else "0")

    init {
        field("name", s.name.trim()) { if (it.isNotBlank()) name = it }
        field("screen", s.screen) { screenSize = normalizeResolution(it) }
        field("environment", s.envVars) {
            setEnvVars(it)
            putExtra(LaunchEnvironment.AUTOMATIC_MESA_OVERRIDE, null)
        }
        field("drives", s.drives) { drives = it }
        field("cpu64", s.cpu64.indices.filter { s.cpu64[it] }.joinToString(",")) { cpuList = it }
        field("cpu32", s.cpu32.indices.filter { s.cpu32[it] }.joinToString(",")) { cpuListWoW64 = it }
        field("syncCpu", s.syncCpu) { isSyncCpuTopology = it }
        flag("threadPlacement", s.threadPlacement)
        flag(GameThreadHints.EXTRA_ENABLED, s.threadHints)
        flag(GpuTurbo.EXTRA_ENABLED, s.gpuTurbo)
        field("graphicsDriver", s.graphicsDriver) { graphicsDriver = it }
        field("graphicsConfig", s.graphicsConfig) { graphicsDriverConfig = it }
        field("present", s.rendererPresentMode) { setRendererPresentMode(it) }
        field("swap", s.rendererSwapRB) { rendererSwapRB = it }
        field("driver", s.rendererDriver) { setRendererDriverId(it) }
        field("format", s.surfaceFormat) { setSurfaceFormat(it) }
        field("ubwc", s.surfaceUbwc) { setSurfaceUbwc(it) }
        flag("perfHint", s.perfHint)
        flag(VulkanPacer.EXTRA_ENABLED, s.vulkanPacer)
        field("wrapper", s.wrapper) { dxWrapper = it }
        field("wrapperConfig", s.wrapperConfig) { setDXWrapperConfig(it) }
        field("audio", s.audio) { audioDriver = it }
        s.audioOptions.forEach { (key, value) -> if (value.isNotEmpty()) extra(key, value) }
        flag(DirectAudioDriver.EXTRA_MIC, s.directAudioMic)
        field("emulator", s.emulator) { emulator = RuntimeSelection.storedEmulator(arm64, it) }
        field("components", serializeContainerComponents(s.components)) { winComponents = it }
        field("display", s.displayMode) { displayMode = it }
        s.launchOptions.forEach(::extra)
        field("exclusive", s.exclusive) { isExclusiveXInput = it }
        flag(DirectXInput.EXTRA_ENABLED, s.directXInput)
        val mask = (if (s.xinput) WinHandler.FLAG_INPUT_TYPE_XINPUT.toInt() else 0) or
            (if (s.dinput) WinHandler.FLAG_INPUT_TYPE_DINPUT.toInt() else 0)
        field("input", mask) { inputType = it }
        field("startup", s.startup.toByte()) { startupSelection = it }
        field("boxVersion", s.boxVersion) { box64Version = it }
        field("boxPreset", s.boxPreset) { box64Preset = it }
        field("fexVersion", s.fexVersion) { fexCoreVersion = it }
        field("fexPreset", s.fexPreset) { fexCorePreset = it }
        field("ssbs", s.forceSsbs) { isForceSsbs = it }
        field("desktop", containerDesktopThemeValue(s.desktopTheme, s.desktopBackground, s.wallpaperStamp)) { desktopTheme = it }
        field("midi", s.soundFont) { midiSoundFont = it }
        field("locale", s.locale) { lcAll = it }
        extra(Container.EXTRA_EMULATOR64, s.emulator64)
        s.video.containerOptions().forEach(::extra)
        field("filter", s.video.filter) { rendererFilterMode = it }
    }

    fun applyTo(target: Container, previous: Map<String, Any>) {
        for (key in previous.keys - values.keys) {
            require(key.startsWith("extra."))
            target.putExtra(key.removePrefix("extra."), null)
        }
        for ((key, value) in values) {
            // The outgoing renderer ID may be the only stored record of the inactive filter.
            val keepFilter = previous["filter"] != values["filter"] &&
                (key == "extra.graphicsBaseFilter" || key == "extra.graphicsUpscalerMode")
            if (!keepFilter && previous[key] == value) continue
            if (key == "environment") {
                check(LaunchEnvironment.configured(target, null).toString() == previous[key]) {
                    "The environment changed in another editor"
                }
            }
            writes.getValue(key)(target)
            if (key == "extra.nativeFpsLimit") {
                target.putExtra("nativeFpsLimiterEnabled", null)
                target.putExtra("graphicsFpsPreset", null)
            }
        }
    }
}

internal class ContainerWriter(private val original: Container, initial: ContainerEdits) {
    private var closed = false
    private var saved = initial.values

    @Synchronized
    fun flush(edits: ContainerEdits, closing: Boolean = false) {
        if (closed) return
        closed = closing
        if (saved == edits.values) return
        val context = requireNotNull(original.manager).context
        if (!GuestProcesses.acquireContainerEdit(original.id)) {
            WinToast.show(context, R.string.ui_container_operation_busy)
            return
        }
        try {
            val current = Container(original.id, original.manager).apply {
                rootDir = original.rootDir
                loadData(JSONObject(FileUtils.readString(original.configFile)))
            }
            edits.applyTo(current, saved)
            check(current.saveSessionData())
            saved = edits.values
        } catch (error: Exception) {
            Log.w("ContainerEditor", "Could not save container ${original.id}", error)
            WinToast.show(context, R.string.ui_container_save_failed, Toast.LENGTH_LONG)
        } finally {
            GuestProcesses.releaseContainerEdit(original.id)
        }
    }
}
