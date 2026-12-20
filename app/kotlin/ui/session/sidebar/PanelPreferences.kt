package ui.session.sidebar

import ui.hud.OverlayOptions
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
    private fun read(key: String) =
        OverlayOptions.resolve(key, game?.getExtra(key), container.getExtra(key)).toInt()

    private fun save(key: String, value: Int) =
        container.saveSessionOptions(context, game, key to value.toString())

    var left by mutableStateOf(read("panelLeft") == 1)
    var opacity by mutableFloatStateOf(read("panelOpacity").toFloat())
    var stats by mutableStateOf(read("panelStats") == 1)
    var edge by mutableStateOf(read("panelEdge") == 1)
    var rememberTab by mutableStateOf(read("panelRememberTab") == 1)

    @Composable
    fun Controls() {
        SettingChoice("Panel position", if (left) "Left" else "Right", listOf("Left", "Right")) {
            if (left != (it == "Left")) {
                if (save("panelLeft", if (it == "Left") 1 else 0)) left = it == "Left"
            }
        }
        PreferencePercent("Panel opacity", opacity, 65f..100f, { opacity = it },
            { if (!save("panelOpacity", opacity.roundToInt())) opacity = read("panelOpacity").toFloat() })
        PreferenceToggle("Show performance stats", stats) { if (save("panelStats", if (it) 1 else 0)) stats = it }
        PreferenceToggle("Edge gesture", edge) { if (save("panelEdge", if (it) 1 else 0)) edge = it }
        PreferenceToggle("Remember last tab", rememberTab) { if (save("panelRememberTab", if (it) 1 else 0)) rememberTab = it }
    }
}
