package com.winlite.platform

import com.winlite.graphics.gpu.GPUInformation

object DefaultVersion {
    const val BOX64 = "0.4.4"
    const val WOWBOX64 = "0.4.4"
    const val BOX64EC = "0.4.5exp"
    const val FEXCORE = "2610"

    // Every FEXCore build shipped in assets/fexcore, default first.
    @JvmField val FEXCORE_BUNDLED = arrayOf(FEXCORE, "2610-unix")

    const val WRAPPER = "System"
    const val WRAPPER_ADRENO = "turnip26.2-v2"
    @JvmField val DXVK = if ("Mali" in GPUInformation.getRenderer(null, null)) "1.10.3" else "2.3.1"
    const val D8VK = "1.0"
    const val VKD3D = "None"
}
