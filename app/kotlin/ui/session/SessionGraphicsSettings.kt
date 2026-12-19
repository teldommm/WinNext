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
import ui.session.sidebar.options
import ui.session.sidebar.containerOptions
import ui.session.sidebar.parseFpsLimit
import ui.session.sidebar.videoOptions
import ui.toast.WinToast

internal class SessionGraphicsSettings(
    private val context: Context,
    private val container: Container,
    private val shortcut: Shortcut?
) {
    private val inherited by lazy {
        val fps = parseFpsLimit(container.getExtra("nativeFpsLimit"), container.getExtra("graphicsFpsPreset"),
            container.getExtra("nativeFpsLimiterEnabled"))
        videoOptions(container.rendererFilterMode, fps, container::getExtra).containerOptions() +
            ("rendererFilterMode" to container.rendererFilterMode.toString())
    }

    private lateinit var state: GraphicsPanelState
    private var previousLsfg = emptyMap<String, String>()

    fun initializeRenderer(renderer: NativeX11View) {
        renderer.setPerfHintEnabled(shortcut?.isPerfHintEnabled() ?: container.isPerfHintEnabled())

        state = videoOptions(configuredFilter(), loadFpsLimit(), ::readExtra)
        val settings = state.lsfg
        renderer.setFpsLimit(state.fpsLimit)
        applyGraphicsOptions(renderer)
        renderer.setOnLsfgRejected {
            settings.enabled = false
            previousLsfg = settings.options()
            WinToast.show(context, R.string.ui_lsfg_unavailable)
        }
        applyLsfg(renderer, settings)
    }

    fun attachSidebar(sidebar: IngameSidebarController?, renderer: NativeX11View) {
        if (sidebar == null) return
        val settings = state.lsfg
        previousLsfg = settings.options()
        val callbacks = object : GraphicsPanelCallbacks {
            override fun onFpsLimitChanged(fps: Int) {
                val limit = fps.coerceIn(0, 1000)
                shortcut.saveGameOptions(context, "nativeFpsLimit" to limit.toString().takeUnless { it == inherited["nativeFpsLimit"] },
                    "graphicsFpsPreset" to null,
                    "nativeFpsLimiterEnabled" to null)
                renderer.setFpsLimit(limit)
            }

            override fun onFilterChanged() {
                applyGraphicsOptions(renderer)
                saveSetting("rendererFilterMode", state.filter)
            }

            override fun onSharpnessChanged() = applyGraphicsOptions(renderer)

            override fun onSharpnessCommitted(percent: Int) = saveSetting("graphicsSharpness", percent)

            override fun onPostEffectChanged(effect: Int) {
                applyGraphicsOptions(renderer)
                saveSetting("graphicsPostFXMode", effect)
            }

            override fun onEffectStrengthChanged() = applyGraphicsOptions(renderer)

            override fun onEffectStrengthCommitted(percent: Int) = saveSetting("graphicsEffectStrength", percent)

            override fun onLsfgChanged() {
                applyLsfg(renderer, settings)
                val current = settings.options()
                val changes = current.filter { (key, value) -> previousLsfg[key] != value }
                    .mapValues { (key, value) -> value.takeUnless { it == inherited[key] } }
                if (changes.isNotEmpty()) shortcut.saveGameOptions(context, *changes.toList().toTypedArray())
                previousLsfg = current
            }
        }
        GraphicsSidebarPanelHost.attach(sidebar, R.id.LLSubGraphics, state, callbacks)
    }

    fun isConfiguredUpscalerEnabled(): Boolean = isUpscalerMode(configuredFilter())

    fun readExtra(key: String): String =
        shortcut?.getExtra(key)?.takeIf(String::isNotEmpty) ?: container.getExtra(key)

    private fun configuredFilter(): Int =
        (shortcut?.getRendererFilterMode() ?: container.rendererFilterMode).coerceIn(0, 4)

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
        return inherited.getValue("nativeFpsLimit").toInt()
    }

    private fun saveSetting(key: String, value: Int) {
        shortcut.saveGameOptions(context, key to value.toString().takeUnless { it == inherited[key] })
    }
}
