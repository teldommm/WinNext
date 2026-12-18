package com.winlite.ui.session

import android.content.Context
import com.winlite.R
import com.winlite.container.Container
import com.winlite.container.Shortcut
import com.winlite.graphics.XServerRendererView
import com.winlite.graphics.lsfg.LosslessScaling
import com.winlite.runtime.x11.NativeX11View
import com.winlite.ui.session.sidebar.GraphicsPanelCallbacks
import com.winlite.ui.session.sidebar.GraphicsPanelState
import com.winlite.ui.session.sidebar.GraphicsSidebarPanelHost
import com.winlite.ui.session.sidebar.IngameSidebarController
import com.winlite.ui.session.sidebar.LsfgPanelState
import com.winlite.ui.toast.WinToast

internal class SessionGraphicsSettings(
    private val context: Context,
    private val container: Container,
    private val shortcut: Shortcut?
) {
    private var upscalerEnabled = false
    private var baseFilter = 0
    private var upscalerMode = 2
    private var sharpnessPercent = 50
    private var postEffect = 0
    private var effectStrengthPercent = 65
    private lateinit var lsfg: LsfgPanelState

    fun initializeRenderer(renderer: NativeX11View) {
        val filter = configuredFilter()
        upscalerEnabled = isUpscalerMode(filter)
        val configuredBaseFilter = if (upscalerEnabled) readInt("graphicsBaseFilter", 0) else filter
        baseFilter = if (configuredBaseFilter == 1) 1 else 0
        val rememberedUpscaler = readInt("graphicsUpscalerMode", 2)
        upscalerMode = when {
            upscalerEnabled -> filter
            isUpscalerMode(rememberedUpscaler) -> rememberedUpscaler
            else -> 2
        }
        sharpnessPercent = readPercent("graphicsSharpness", 50)
        postEffect = readInt("graphicsPostFXMode", 0)
        effectStrengthPercent = readPercent("graphicsEffectStrength", 65)
        applyGraphicsOptions(renderer)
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
        lsfg = settings
        renderer.setOnLsfgRejected {
            settings.enabled = false
            saveLsfg(settings, qualitySelected = false)
            WinToast.show(context, R.string.ui_lsfg_unavailable)
        }
        applyLsfg(renderer, settings)
    }

    fun attachSidebar(sidebar: IngameSidebarController?, renderer: XServerRendererView?) {
        if (sidebar == null) return
        val nativeRenderer = renderer as NativeX11View?
        val initialFpsLimit = loadFpsLimit()
        nativeRenderer?.setFpsLimit(initialFpsLimit)

        val settings = lsfg
        val state = GraphicsPanelState(
            initialFpsLimit, upscalerEnabled, upscalerMode, sharpnessPercent,
            postEffect, effectStrengthPercent, settings
        )
        val callbacks = object : GraphicsPanelCallbacks {
            override fun onFpsLimitChanged(fps: Int) {
                val limit = fps.coerceIn(0, 1000)
                putExtra("nativeFpsLimiterEnabled", null)
                saveSetting("nativeFpsLimit", limit)
                nativeRenderer?.setFpsLimit(limit)
            }

            override fun onUpscalerToggled(enabled: Boolean) {
                upscalerEnabled = enabled
                applyGraphicsOptions(nativeRenderer)
                saveFilter()
            }

            override fun onUpscalerModeChanged(mode: Int) {
                upscalerMode = mode
                applyGraphicsOptions(nativeRenderer)
                saveFilter()
            }

            override fun onSharpnessChanged(percent: Int) {
                sharpnessPercent = percent
                applyGraphicsOptions(nativeRenderer)
            }

            override fun onSharpnessCommitted(percent: Int) {
                sharpnessPercent = percent
                saveSetting("graphicsSharpness", percent)
            }

            override fun onPostEffectChanged(effect: Int) {
                postEffect = effect
                applyGraphicsOptions(nativeRenderer)
                saveSetting("graphicsPostFXMode", effect)
            }

            override fun onEffectStrengthChanged(percent: Int) {
                effectStrengthPercent = percent
                applyGraphicsOptions(nativeRenderer)
            }

            override fun onEffectStrengthCommitted(percent: Int) {
                effectStrengthPercent = percent
                saveSetting("graphicsEffectStrength", percent)
            }

            override fun onLsfgChanged(qualitySelected: Boolean) {
                nativeRenderer?.let { applyLsfg(it, settings) }
                saveLsfg(settings, qualitySelected)
            }
        }
        GraphicsSidebarPanelHost.attach(sidebar, R.id.LLSubGraphics, state, callbacks)
    }

    fun isConfiguredUpscalerEnabled(): Boolean = isUpscalerMode(configuredFilter())

    fun readExtra(key: String): String =
        shortcut?.getExtra(key)?.takeIf(String::isNotEmpty) ?: container.getExtra(key)

    private fun configuredFilter(): Int =
        readInt("graphicsFilterMode", shortcut?.getRendererFilterMode() ?: container.rendererFilterMode)

    private fun isUpscalerMode(mode: Int): Boolean = mode in 2..4

    private fun readInt(key: String, fallback: Int): Int = readExtra(key).toIntOrNull() ?: fallback

    private fun readPercent(key: String, fallback: Int): Int {
        val value = readExtra(key).toFloatOrNull() ?: return fallback
        return if (value.isFinite()) Math.round(value.coerceIn(0f, 100f)) else fallback
    }

    private fun applyGraphicsOptions(renderer: NativeX11View?) {
        renderer?.setGraphicsOptions(activeFilter(), sharpnessPercent / 100f, postEffect, effectStrengthPercent / 100f)
    }

    private fun activeFilter(): Int = if (upscalerEnabled) upscalerMode else baseFilter

    private fun saveFilter() {
        putExtra("graphicsFilterMode", activeFilter().toString())
        putExtra("graphicsUpscalerMode", upscalerMode.toString())
        putExtra("graphicsBaseFilter", baseFilter.toString())
        saveData()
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

    private fun saveLsfg(settings: LsfgPanelState, qualitySelected: Boolean) {
        putExtra("lsfgEnabled", if (settings.enabled) "1" else "0")
        putExtra("lsfgMultiplier", settings.multiplier.toString())
        putExtra("lsfgTargetRate", settings.targetRate.toString())
        putExtra("lsfgCustomTargetFps", settings.targetFps.toString())
        if (qualitySelected) putExtra("lsfgFlowScale", settings.flowScale.toString())
        saveData()
    }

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
        putExtra(key, value.toString())
        saveData()
    }

    private fun putExtra(key: String, value: String?) {
        if (shortcut != null) shortcut.putExtra(key, value) else container.putExtra(key, value)
    }

    private fun saveData() {
        if (shortcut != null) {
            if (!shortcut.saveSessionData()) WinToast.show(context, R.string.ui_shortcut_save_failed)
        } else if (!container.saveSessionData()) WinToast.show(context, R.string.ui_container_save_failed)
    }

    private companion object {
        val FPS_PRESETS = intArrayOf(0, 30, 60, 90, 120)
    }
}
