package com.winlator.cmod.contentdialog

import android.content.Context
import com.winlator.cmod.container.Container
import com.winlator.cmod.core.EnvVars
import com.winlator.cmod.core.KeyValueSet
import com.winlator.cmod.xenvironment.ImageFs
import java.util.Locale
import kotlin.math.ln

object DXVKConfig {
    val VKD3D_FEATURE_LEVELS = listOf(
        Container.DEFAULT_VKD3D_FEATURE_LEVEL, "12_0", "12_1", "12_2", "11_1", "11_0",
        "10_1", "10_0", "9_3", "9_2", "9_1",
    )
    val ANISOTROPY_VALUES = listOf("0", "2", "4", "8", "16")
    val ANISOTROPY_LABELS = listOf("Game default", "2x", "4x", "8x", "16x")
    val LOD_BIAS_VALUES = listOf("0", "auto", "-0.25", "-0.5", "-0.75", "-1.0")
    val LOD_BIAS_LABELS = listOf("Off", "Auto", "-0.25", "-0.5", "-0.75", "-1.0")
    private const val LOD_BIAS_MIN = -2f

    fun vkd3dFeatureLevel(level: String): String {
        val value = level.trim { it <= ' ' }
        return if (value in VKD3D_FEATURE_LEVELS) value else Container.DEFAULT_VKD3D_FEATURE_LEVEL
    }

    fun parseConfig(config: Any?): KeyValueSet =
        KeyValueSet(config?.toString()?.takeIf { it.isNotEmpty() } ?: Container.DEFAULT_DXWRAPPERCONFIG)

    /** Mip LOD bias for an aspect-fitted spatial upscale, clamped to the DXVK sampler range. */
    @JvmStatic
    fun autoLodBias(gameW: Int, gameH: Int, panelW: Int, panelH: Int): Float {
        if (gameW <= 0 || gameH <= 0 || panelW <= 0 || panelH <= 0) return 0f
        val scale = minOf(
            maxOf(panelW, panelH).toFloat() / maxOf(gameW, gameH),
            minOf(panelW, panelH).toFloat() / minOf(gameW, gameH),
        )
        return if (scale <= 1f) 0f else maxOf((-ln(scale.toDouble()) / ln(2.0)).toFloat(), LOD_BIAS_MIN)
    }

    private fun resolveLodBias(value: String, autoLodBias: Float): Float =
        if (value == "auto") autoLodBias else value.toFloatOrNull()?.coerceIn(LOD_BIAS_MIN, 0f) ?: 0f

    fun setEnvVars(context: Context, config: KeyValueSet, envVars: EnvVars, autoLodBias: Float) {
        val options = ArrayList<String>()
        val framerate = config.get("framerate")
        if (framerate.isNotEmpty() && framerate != "0") {
            options.add("dxgi.maxFrameRate = $framerate")
            options.add("d3d9.maxFrameRate = $framerate")
            envVars.put("DXVK_FRAME_RATE", framerate)
        }
        val maxFrameLatency = config.get("maxFrameLatency")
        if (maxFrameLatency.isNotEmpty() && maxFrameLatency != "0") {
            options.add("dxgi.maxFrameLatency = 1")
            options.add("d3d9.maxFrameLatency = 1")
        }

        val async = config.get("async")
        if (async.isNotEmpty() && async != "0") envVars.put("DXVK_ASYNC", "1")
        val asyncCache = config.get("asyncCache")
        if (asyncCache.isNotEmpty() && asyncCache != "0") envVars.put("DXVK_GPLASYNCCACHE", "1")

        val anisotropy = config.get("anisotropy").toIntOrNull()?.coerceIn(0, 16) ?: 0
        if (anisotropy > 0) {
            options.add("d3d9.samplerAnisotropy = $anisotropy")
            options.add("d3d11.samplerAnisotropy = $anisotropy")
        }
        val bias = resolveLodBias(config.get("lodBias"), autoLodBias)
        if (bias < 0f) {
            val value = String.format(Locale.US, "%.2f", bias)
            options.add("d3d9.samplerLodBias = $value")
            options.add("d3d11.samplerLodBias = $value")
        }

        if (options.isNotEmpty()) envVars.put("DXVK_CONFIG", options.joinToString("; "))
        val featureLevel = vkd3dFeatureLevel(config.get("vkd3dLevel"))
        if (featureLevel != Container.DEFAULT_VKD3D_FEATURE_LEVEL) {
            envVars.put("VKD3D_FEATURE_LEVEL", featureLevel)
        }
        envVars.put("DXVK_STATE_CACHE_PATH", "${context.filesDir}/imagefs/${ImageFs.CACHE_PATH}")
    }
}
