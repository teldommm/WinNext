package ui.session.sidebar

import androidx.preference.PreferenceManager
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import ui.components.sidebarFieldShape
import ui.settings.SettingChoice
import ui.theme.PreferencePercent
import ui.theme.PreferenceToggle
import kotlin.math.roundToInt

internal class PanelPreferences(context: Context) {
    private val store = PreferenceManager.getDefaultSharedPreferences(context)
    private fun read(key: String) = PanelOptions.resolve(key, store.getString(key, null))
    private fun save(key: String, value: Int) {
        store.edit().putString(key, value.toString()).apply()
    }

    var left by mutableStateOf(read("panelLeft") == 1)
    var opacity by mutableFloatStateOf(read("panelOpacity").toFloat())
    var edge by mutableStateOf(read("panelEdge") == 1)
    var rememberTab by mutableStateOf(read("panelRememberTab") == 1)

    @Composable
    fun Controls() {
        Box(Modifier.clip(sidebarFieldShape())) {
            SettingChoice("Panel position", if (left) "Left" else "Right", listOf("Left", "Right")) {
                if (left != (it == "Left")) {
                    left = it == "Left"
                    save("panelLeft", if (left) 1 else 0)
                }
            }
        }
        PreferencePercent("Panel opacity", opacity, 65f..100f, { opacity = it },
            { save("panelOpacity", opacity.roundToInt()) })
        Box(Modifier.clip(sidebarFieldShape())) {
            PreferenceToggle("Edge gesture", edge) { edge = it; save("panelEdge", if (it) 1 else 0) }
        }
        Box(Modifier.clip(sidebarFieldShape())) {
            PreferenceToggle("Remember last tab", rememberTab) { rememberTab = it; save("panelRememberTab", if (it) 1 else 0) }
        }
    }
}
