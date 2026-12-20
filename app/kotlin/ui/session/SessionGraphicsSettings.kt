package ui.session

import android.content.Context
import app.resources.R
import container.Container
import container.Shortcut
import graphics.LosslessScaling
import runtime.x11.NativeX11View
import ui.session.sidebar.GraphicsPanelCallbacks
import ui.session.sidebar.GraphicsPanelState
import ui.session.sidebar.GraphicsSidebarPanelHost
import ui.session.sidebar.IngameSidebarController
import ui.session.sidebar.LsfgPanelState
import ui.session.sidebar.containerOptions
import ui.session.sidebar.options
import runtime.LaunchOverrides
import ui.session.sidebar.parseFpsLimit
import ui.session.sidebar.videoOptions
import ui.toast.WinToast

internal class SessionGraphicsSettings(
    private val context: Context,
    private val container: Container,
    private val shortcut: Shortcut?
) {
    private fun parentVideo(): GraphicsPanelState {
        val fps = parseFpsLimit(container.getExtra("nativeFpsLimit"), container.getExtra("graphicsFpsPreset"),
            container.getExtra("nativeFpsLimiterEnabled"))
        return videoOptions(container.rendererFilterMode, fps, readExtra = container::getExtra)
    }


    private lateinit var state: GraphicsPanelState
    private var previousLsfg = emptyMap<String, String>()

    fun initializeRenderer(renderer: NativeX11View) {
        renderer.setPerfHintEnabled(shortcut?.isPerfHintEnabled() ?: container.isPerfHintEnabled())

        state = videoOptions(configuredFilter(), loadFpsLimit(), parentVideo().scaling, ::readExtra)
        val settings = state.lsfg
        renderer.setFpsLimit(state.fpsLimit)
        applyGraphicsOptions(renderer)
        renderer.setOnLsfgRejected {
            state.lsfg.enabled = false
            previousLsfg = state.lsfg.options()
            WinToast.show(context, R.string.ui_lsfg_unavailable)
        }
        applyLsfg(renderer, settings)
    }

    fun attachSidebar(sidebar: IngameSidebarController?, renderer: NativeX11View) {
        if (sidebar == null) return
        val settings = state.lsfg
        previousLsfg = settings.options()
        fun commit(success: Boolean) {
            if (success) return
            val parent = parentVideo()
            state = videoOptions(configuredFilter(), loadFpsLimit(), parent.scaling, ::readExtra)
            renderer.setFpsLimit(state.fpsLimit)
            applyGraphicsOptions(renderer)
            applyLsfg(renderer, state.lsfg)
            attachSidebar(sidebar, renderer)
        }
        val callbacks = object : GraphicsPanelCallbacks {
            override fun onFpsLimitChanged(fps: Int) {
                val limit = fps.coerceIn(0, 1000)
                val saved = save(mapOf("nativeFpsLimit" to limit.toString(),
                    "graphicsFpsPreset" to null, "nativeFpsLimiterEnabled" to null))
                if (saved) renderer.setFpsLimit(limit) else commit(false)
            }

            override fun onFilterChanged() {
                applyGraphicsOptions(renderer)
                commit(save(state.scaling.options()))
            }

            override fun onSharpnessChanged() = applyGraphicsOptions(renderer)

            override fun onSharpnessCommitted(percent: Int) = commit(saveSetting("graphicsSharpness", percent))

            override fun onPostEffectChanged(effect: Int) {
                applyGraphicsOptions(renderer)
                commit(saveSetting("graphicsPostFXMode", effect))
            }

            override fun onEffectStrengthChanged() = applyGraphicsOptions(renderer)

            override fun onEffectStrengthCommitted(percent: Int) = commit(saveSetting("graphicsEffectStrength", percent))

            override fun onLsfgChanged() {
                applyLsfg(renderer, settings)
                val current = settings.options()
                val changes = current.filter { (key, value) -> previousLsfg[key] != value }
                if (changes.isNotEmpty() && !save(changes)) return commit(false)
                previousLsfg = current
            }
        }
        GraphicsSidebarPanelHost.attach(sidebar, R.id.LLSubGraphics, state, callbacks)
    }

    fun isConfiguredUpscalerEnabled(): Boolean = isUpscalerMode(configuredFilter())

    fun readExtra(key: String): String =
        shortcut?.getExtra(key)?.takeIf(String::isNotEmpty) ?: container.getExtra(key)

    private fun configuredFilter(): Int =
        (shortcut?.getRendererFilterMode() ?: container.rendererFilterMode).takeIf { it in 0..4 } ?: 0

    private fun isUpscalerMode(mode: Int): Boolean = mode in 2..4

    private fun applyGraphicsOptions(renderer: NativeX11View) {
        renderer.setGraphicsOptions(state.filter, state.sharpnessPercent / 100f,
            state.postEffect, state.effectStrengthPercent / 100f)
    }

    private fun applyLsfg(renderer: NativeX11View, settings: LsfgPanelState) {
        val cache = if (settings.enabled) {
            LosslessScaling.resolveCacheFile(context, preferFp16 = true).also {
                if (it == null) {
                    settings.enabled = false
                    WinToast.show(context, R.string.ui_lsfg_import_required)
                }
            }
        } else {
            null
        }
        renderer.setLsfgSettings(cache?.absolutePath, settings.multiplier, settings.targetRate, settings.flowScale)
    }

    private fun loadFpsLimit(): Int {
        val limit = shortcut?.getExtra("nativeFpsLimit").orEmpty()
        val preset = shortcut?.getExtra("graphicsFpsPreset").orEmpty()
        val enabled = shortcut?.getExtra("nativeFpsLimiterEnabled").orEmpty()
        if (limit.isNotEmpty() || preset.isNotEmpty() || enabled.isNotEmpty()) {
            return parseFpsLimit(limit, preset, enabled)
        }
        return parentVideo().fpsLimit
    }

    private fun saveSetting(key: String, value: Int) = save(mapOf(key to value.toString()))

    fun saveDisplayMode(mode: Int) = saveSetting("displayMode", mode)

    private fun save(values: Map<String, String?>): Boolean {
        if (shortcut != null) {
            val parent = parentVideo()
            val inherited = parent.containerOptions() + parent.scaling.options() +
                ("displayMode" to container.displayMode.toString())
            val changes = values.map { (key, value) -> key to LaunchOverrides.difference(value, inherited[key]) }
            return shortcut.saveGameOptions(context, *changes.toTypedArray())
        }
        // The running session owns the container. Restore the in-memory values on failure.
        fun read(key: String) = when (key) {
            "rendererFilterMode" -> container.rendererFilterMode.toString()
            "displayMode" -> container.displayMode.toString()
            else -> container.getExtra(key, null)
        }
        fun write(key: String, value: String?) {
            when (key) {
                "rendererFilterMode" -> container.rendererFilterMode = requireNotNull(value).toInt()
                "displayMode" -> container.displayMode = requireNotNull(value).toInt()
                else -> container.putExtra(key, value)
            }
        }
        val before = values.keys.associateWith(::read)
        values.forEach { (key, value) -> write(key, value) }
        if (!container.saveSessionData()) {
            before.forEach { (key, value) -> write(key, value) }
            WinToast.show(context, R.string.ui_container_save_failed)
            return false
        }
        return true
    }
}
