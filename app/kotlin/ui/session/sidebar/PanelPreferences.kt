package ui.session.sidebar

import app.resources.R
import ui.uiStr
import androidx.preference.PreferenceManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import ui.components.SidebarPanelTitle
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import ui.components.sidebarFieldShape
import ui.settings.SettingMappedChoice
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
        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            SidebarPanelTitle(uiStr(R.string.ui_game_panel))
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Box(Modifier.clip(sidebarFieldShape())) {
                    SettingMappedChoice(uiStr(R.string.ui_panel_position), if (left) "1" else "0", mapOf(
                        "1" to uiStr(R.string.ui_left), "0" to uiStr(R.string.ui_right)
                    )) { position ->
                        val newLeft = position == "1"
                        if (left != newLeft) {
                            left = newLeft
                            save("panelLeft", if (left) 1 else 0)
                        }
                    }
                }
                PreferencePercent(uiStr(R.string.ui_panel_opacity), opacity, 65f..100f, { opacity = it },
                    { save("panelOpacity", opacity.roundToInt()) })
                Box(Modifier.clip(sidebarFieldShape())) {
                    PreferenceToggle(uiStr(R.string.ui_edge_gesture), edge) { edge = it; save("panelEdge", if (it) 1 else 0) }
                }
                Box(Modifier.clip(sidebarFieldShape())) {
                    PreferenceToggle(uiStr(R.string.ui_remember_last_tab), rememberTab) { rememberTab = it; save("panelRememberTab", if (it) 1 else 0) }
                }
            }
        }
    }
}
