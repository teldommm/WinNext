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
import ui.toast.WinToast

internal class SessionGraphicsSettings(
    private val context: Context,
    private val container: Container,
    private val shortcut: Shortcut?
) {
    private lateinit var state: GraphicsPanelState
    private var previousLsfg = emptyMap<String, String>()

    fun initializeRenderer(renderer: NativeX11View) {
        renderer.setPerfHintEnabled(shortcut?.isPerfHintEnabled() ?: container.isPerfHintEnabled())

        val targetRate = readExtra("lsfgTargetRate")
        val customTargetFps = readExtra("lsfgCustomTargetFps")
        val settings = LsfgPanelState(
            enabled = readExtra("lsfgEnabled") == "1",
            initialTargetRate = if (targetRate == "-1") -1 else parsePositiveOrZero(targetRate),
            multiplier = parsePositiveOrZero(readExtra("lsfgMultiplier")),
            flowScale = parsePositiveOrZero(readExtra("lsfgFlowScale")),
            savedTargetFps = if (customTargetFps.isEmpty()) {
                LsfgPanelState.DEFAULT_TARGET_FPS
            } else {
                parsePositiveOrZero(customTargetFps)
            }
        )
        state = GraphicsPanelState(
            loadFpsLimit().coerceIn(0, 1000), configuredFilter(), readPercent("graphicsSharpness", 50),
            readInt("graphicsPostFXMode", 0), readPercent("graphicsEffectStrength", 65), settings
        )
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
                shortcut.saveGameOptions(context, "nativeFpsLimit" to limit.toString(),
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

    private fun readInt(key: String, fallback: Int): Int = readExtra(key).toIntOrNull() ?: fallback

    private fun readPercent(key: String, fallback: Int): Int {
        val value = readExtra(key).toFloatOrNull() ?: return fallback
        return if (value.isFinite()) Math.round(value.coerceIn(0f, 100f)) else fallback
    }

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

    private fun LsfgPanelState.options() = mapOf(
        "lsfgEnabled" to if (enabled) "1" else "0",
        "lsfgMultiplier" to multiplier.toString(),
        "lsfgTargetRate" to targetRate.toString(),
        "lsfgCustomTargetFps" to targetFps.toString(),
        "lsfgFlowScale" to flowScale.toString()
    )

    private fun loadFpsLimit(): Int {
        val limit = shortcut?.getExtra("nativeFpsLimit").orEmpty()
        val preset = shortcut?.getExtra("graphicsFpsPreset").orEmpty()
        val enabled = shortcut?.getExtra("nativeFpsLimiterEnabled").orEmpty()
        if (limit.isNotEmpty() || preset.isNotEmpty() || enabled.isNotEmpty()) {
            return parseFpsLimit(limit, preset, enabled)
        }
        return parseFpsLimit(
            container.getExtra("nativeFpsLimit"),
            container.getExtra("graphicsFpsPreset"),
            container.getExtra("nativeFpsLimiterEnabled")
        )
    }

    private fun parseFpsLimit(limit: String, preset: String, enabled: String): Int {
        if (enabled == "0") return 0
        if (limit.isNotEmpty()) return parsePositiveOrZero(limit)
        return FPS_PRESETS.getOrElse(parsePositiveOrZero(preset)) { 0 }
    }

    private fun parsePositiveOrZero(value: String): Int =
        value.trim { it <= ' ' }.toIntOrNull()?.coerceAtLeast(0) ?: 0

    private fun saveSetting(key: String, value: Int) {
        shortcut.saveGameOptions(context, key to value.toString())
    }

    private companion object {
        val FPS_PRESETS = intArrayOf(0, 30, 60, 90, 120)
    }
}
