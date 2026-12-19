package ui.session.sidebar

import android.content.Context
import androidx.compose.runtime.*
import androidx.preference.PreferenceManager
import container.Shortcut
import ui.session.saveGameOptions
import ui.settings.SettingChoice
import ui.theme.PreferencePercent
import ui.theme.PreferenceToggle
import kotlin.math.roundToInt

internal class PanelPreferences(private val context: Context, private val game: Shortcut? = null, private val defaults: Boolean = false) {
    private val prefs = PreferenceManager.getDefaultSharedPreferences(context)
    private fun read(key: String, fallback: Int) = game?.getExtra(key)?.toIntOrNull() ?: prefs.getInt(key, fallback)
    private fun save(key: String, fallback: Int, value: Int) {
        if (defaults) prefs.edit().putInt(key, value).apply()
        else game.saveGameOptions(context, key to value.takeUnless { it == prefs.getInt(key, fallback) }?.toString())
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
                save("panelLeft", 0, if (left) 1 else 0)
            }
        }
        PreferencePercent("Panel opacity", opacity, 65f..100f, { opacity = it },
            { save("panelOpacity", 96, opacity.roundToInt()) })
        PreferenceToggle("Show quick stats", stats) { stats = it; save("panelStats", 1, if (it) 1 else 0) }
        PreferenceToggle("Edge gesture", edge) { edge = it; save("panelEdge", 0, if (it) 1 else 0) }
        PreferenceToggle("Remember last tab", rememberTab) { rememberTab = it; save("panelRememberTab", 1, if (it) 1 else 0) }
    }
}
