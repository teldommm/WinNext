package com.winlite.graphics.dxvk

import com.winlite.container.Container
import com.winlite.platform.KeyValueSet

object DXVKConfig {
    init {
        System.loadLibrary("winlite_core")
    }

    fun vkd3dFeatureLevel(level: String): String = nativeVkd3dFeatureLevel(level)

    fun parseConfig(config: Any?): KeyValueSet =
        KeyValueSet(config?.toString().orEmpty().ifEmpty { Container.DEFAULT_DXWRAPPERCONFIG })

    /** Mip LOD bias for an aspect-fitted spatial upscale, clamped to the DXVK sampler range. */
    @JvmStatic
    fun autoLodBias(gameW: Int, gameH: Int, panelW: Int, panelH: Int): Float =
        nativeAutoLodBias(gameW, gameH, panelW, panelH)

    @JvmStatic private external fun nativeVkd3dFeatureLevel(level: String): String
    @JvmStatic private external fun nativeAutoLodBias(
        gameWidth: Int, gameHeight: Int, panelWidth: Int, panelHeight: Int
    ): Float
}
