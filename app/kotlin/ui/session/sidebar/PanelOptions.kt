package ui.session.sidebar

internal object PanelOptions {
    private val defaults = mapOf(
        "panelLeft" to 1, "panelOpacity" to 96, "panelStats" to 1,
        "panelEdge" to 0, "panelRememberTab" to 1
    )
    val keys = defaults.keys

    fun resolve(key: String, raw: String?): Int {
        val fallback = defaults.getValue(key)
        return if (key == "panelOpacity") raw?.toIntOrNull()?.coerceIn(65, 100) ?: fallback
        else raw?.takeIf { it == "0" || it == "1" }?.toInt() ?: fallback
    }
}
