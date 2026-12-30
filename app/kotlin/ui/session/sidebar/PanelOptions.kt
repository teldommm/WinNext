package ui.session.sidebar

internal object PanelOptions {
    private val defaults = mapOf(
        "panelLeft" to 1, "panelOpacity" to 85,
        "panelEdge" to 0, "panelRememberTab" to 1,
        "panelActionsTasksOnly" to 0
    )
    val keys = defaults.keys

    fun resolve(key: String, raw: String?): Int {
        val fallback = defaults.getValue(key)
        return if (key == "panelOpacity") raw?.toIntOrNull()?.coerceIn(65, 100) ?: fallback
        else raw?.takeIf { it == "0" || it == "1" }?.toInt() ?: fallback
    }
}
