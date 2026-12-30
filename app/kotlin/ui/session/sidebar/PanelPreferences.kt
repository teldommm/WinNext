package ui.session.sidebar

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.preference.PreferenceManager
import app.resources.R
import ui.components.SidebarCard
import ui.components.SidebarDropdownField
import ui.components.SidebarGap
import ui.components.SidebarPanelTitle
import ui.components.SidebarSlider
import ui.components.SidebarToggleRow
import ui.uiStr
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
    var actionsTasksOnly by mutableStateOf(read("panelActionsTasksOnly") == 1)

    @Composable
    fun Controls() {
        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            SidebarPanelTitle(uiStr(R.string.ui_game_panel))

            SidebarCard {
                SidebarDropdownField(
                    caption = uiStr(R.string.ui_panel_position),
                    options = listOf(uiStr(R.string.ui_left), uiStr(R.string.ui_right)),
                    selectedIndex = if (left) 0 else 1,
                    onSelect = { index ->
                        left = index == 0
                        save("panelLeft", if (left) 1 else 0)
                    }
                )
            }
            SidebarGap()
            SidebarCard {
                SidebarSlider(
                    label = uiStr(R.string.ui_panel_opacity),
                    valueText = uiStr(R.string.ui_percent_value, opacity.roundToInt()),
                    value = opacity,
                    onValueChange = { opacity = it },
                    onValueChangeFinished = { save("panelOpacity", opacity.roundToInt()) },
                    valueRange = 65f..100f
                )
            }
            SidebarGap()
            SidebarToggleRow(
                label = uiStr(R.string.ui_edge_gesture),
                checked = edge,
                onCheckedChange = {
                    edge = it
                    save("panelEdge", if (it) 1 else 0)
                }
            )
            SidebarGap()
            SidebarToggleRow(
                label = uiStr(R.string.ui_remember_last_tab),
                checked = rememberTab,
                onCheckedChange = {
                    rememberTab = it
                    save("panelRememberTab", if (it) 1 else 0)
                }
            )
            SidebarGap()
            SidebarToggleRow(
                label = uiStr(R.string.ui_panel_actions_tasks_only),
                checked = actionsTasksOnly,
                onCheckedChange = {
                    actionsTasksOnly = it
                    save("panelActionsTasksOnly", if (it) 1 else 0)
                }
            )
        }
    }
}
