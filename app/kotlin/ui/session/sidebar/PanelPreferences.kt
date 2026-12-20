package ui.session.sidebar

import ui.session.saveSessionOptions
import android.content.Context
import androidx.compose.runtime.*
import container.Shortcut
import container.Container
import ui.settings.SettingChoice
import ui.theme.PreferencePercent
import ui.theme.PreferenceToggle
import kotlin.math.roundToInt

internal class PanelPreferences(
    private val context: Context,
    private val game: Shortcut? = null,
    private val container: Container
) {
    private fun read(key: String, fallback: Int) =
        game?.getExtra(key)?.toIntOrNull() ?: container.getExtra(key).toIntOrNull() ?: fallback

    private fun save(key: String, value: Int) {
        container.saveSessionOptions(context, game, key to value.toString())
    }

    var left by mutableStateOf(read("panelLeft", 0) == 1)
    var opacity by mutableFloatStateOf(read("panelOpacity", 96).coerceIn(65, 100).toFloat())
    var stats by mutableStateOf(read("panelStats", 1) == 1)
    var edge by mutableStateOf(read("panelEdge", 0) == 1)
    var rememberTab by mutableStateOf(read("panelRememberTab", 1) == 1)

    @Composable
    fun Controls() {
        SettingChoice("Panel position", if (left) "Left" else "Right", listOf("Left", "Right")) {
            if (left != (it == "Left")) {
                left = it == "Left"
                save("panelLeft", if (left) 1 else 0)
            }
        }
        PreferencePercent("Panel opacity", opacity, 65f..100f, { opacity = it },
            { save("panelOpacity", opacity.roundToInt()) })
        PreferenceToggle("Show performance stats", stats) { stats = it; save("panelStats", if (it) 1 else 0) }
        PreferenceToggle("Edge gesture", edge) { edge = it; save("panelEdge", if (it) 1 else 0) }
        PreferenceToggle("Remember last tab", rememberTab) { rememberTab = it; save("panelRememberTab", if (it) 1 else 0) }
    }
}
