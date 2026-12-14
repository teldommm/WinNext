package com.winlator.cmod.xserver

/** Pixel order shared by the X server, guest swapchain, and container settings. */
enum class SurfaceFormat(
    @JvmField val id: String,
    @JvmField val label: String,
    @JvmField val halFormat: Int,
) {
    RGBA("rgba8", "RGBA", 1),
    BGRA("bgra8", "BGRA", 5);

    companion object {
        @JvmField val DEFAULT = RGBA

        @JvmStatic
        fun fromId(id: String?): SurfaceFormat =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: DEFAULT

        @JvmStatic
        fun fromLabel(label: String?): SurfaceFormat =
            entries.firstOrNull { it.label.equals(label, ignoreCase = true) } ?: DEFAULT
    }
}
