package com.winlator.cmod.contentdialog

import com.winlator.cmod.container.Container
import com.winlator.cmod.core.KeyValueSet

object DXVKConfig {
    init {
        System.loadLibrary("winlite_core")
    }

    val VKD3D_FEATURE_LEVELS = listOf(
        Container.DEFAULT_VKD3D_FEATURE_LEVEL, "12_0", "12_1", "12_2", "11_1", "11_0",
        "10_1", "10_0", "9_3", "9_2", "9_1",
    )
    val ANISOTROPY_VALUES = listOf("0", "2", "4", "8", "16")
    val ANISOTROPY_LABELS = listOf("Game default", "2x", "4x", "8x", "16x")
    val LOD_BIAS_VALUES = listOf("0", "auto", "-0.25", "-0.5", "-0.75", "-1.0")
    val LOD_BIAS_LABELS = listOf("Off", "Auto", "-0.25", "-0.5", "-0.75", "-1.0")
    fun vkd3dFeatureLevel(level: String): String = nativeVkd3dFeatureLevel(level)

    fun parseConfig(config: Any?): KeyValueSet =
        KeyValueSet(nativeDxvkConfigOrDefault(config?.toString().orEmpty(), Container.DEFAULT_DXWRAPPERCONFIG))

    /** Mip LOD bias for an aspect-fitted spatial upscale, clamped to the DXVK sampler range. */
    @JvmStatic
    fun autoLodBias(gameW: Int, gameH: Int, panelW: Int, panelH: Int): Float =
        nativeAutoLodBias(gameW, gameH, panelW, panelH)

    @JvmStatic private external fun nativeVkd3dFeatureLevel(level: String): String
    @JvmStatic private external fun nativeDxvkConfigOrDefault(config: String, fallback: String): String
    @JvmStatic private external fun nativeAutoLodBias(
        gameWidth: Int, gameHeight: Int, panelWidth: Int, panelHeight: Int
    ): Float
}
