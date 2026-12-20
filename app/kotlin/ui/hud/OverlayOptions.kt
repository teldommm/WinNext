package ui.hud

/** Shared persisted formats for the editor and the in-game overlay. */
internal object OverlayOptions {
    const val SCALE = "hud_scale"
    const val ALPHA = "hud_alpha_int"
    const val CLASSIC_SCALE = "classic_hud_scale"
    const val CLASSIC_ALPHA = "classic_hud_alpha_int"
    const val DEFAULT_ALPHA = 50
    private val defaults = mapOf(
        SCALE to "1.0", CLASSIC_SCALE to "1.0", ALPHA to DEFAULT_ALPHA.toString(),
        CLASSIC_ALPHA to DEFAULT_ALPHA.toString(), "hudMode" to "0"
    )
    val keys = defaults.keys

    fun resolve(key: String, local: String?, parent: String?): String {
        fun parse(raw: String?): String? = when (key) {
            SCALE, CLASSIC_SCALE -> raw?.toFloatOrNull()?.takeIf { it.isFinite() }?.coerceIn(0f, 2f)?.toString()
            ALPHA, CLASSIC_ALPHA -> raw?.toIntOrNull()?.coerceIn(0, 100)?.toString()
            "hudMode" -> raw?.takeIf { it == "0" || it == "1" || it == "2" }
            else -> error("Unknown HUD option $key")
        }
        return parse(local) ?: parse(parent) ?: defaults.getValue(key)
    }
}
