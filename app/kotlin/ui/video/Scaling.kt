package ui.video

/** Renderer IDs 0 and 1 are samplers. IDs 2 through 5 select spatial upscalers. */
internal data class Scaling(val enabled: Boolean, val base: Int, val mode: Int) {
    val filter get() = if (enabled) mode else base
    val selectedIndex get() = if (enabled) upscalers.indexOfFirst { it.first == mode } else base
    fun select(index: Int) = if (enabled) copy(mode = upscalers[index].first) else copy(base = index)
    fun options() = mapOf("rendererFilterMode" to filter.toString(),
        "graphicsBaseFilter" to base.toString(), "graphicsUpscalerMode" to mode.toString())

    companion object {
        private val upscalers = listOf(2 to "SGSR", 4 to "SGSR HQ", 3 to "FSR", 5 to "LSR")
        val names = upscalers.map { it.second }

        fun read(filter: Int, extra: (String) -> String, parent: Scaling? = null): Scaling {
            val active = filter.takeIf { it in 0..5 } ?: parent?.filter ?: 0
            val base = active.takeIf { it in 0..1 }
                ?: extra("graphicsBaseFilter").toIntOrNull()?.takeIf { it in 0..1 } ?: parent?.base ?: 0
            val mode = active.takeIf { it in 2..5 }
                ?: extra("graphicsUpscalerMode").toIntOrNull()?.takeIf { it in 2..5 } ?: parent?.mode ?: 2
            return Scaling(active >= 2, base, mode)
        }
    }
}
