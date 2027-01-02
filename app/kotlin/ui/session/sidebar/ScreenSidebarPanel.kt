package ui.session.sidebar


import ui.video.displayModeLabels
import ui.components.SidebarDropdownCard
import ui.components.SidebarActionRow
import ui.components.SidebarGap
import ui.components.SidebarPanelTitle
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.resources.R
import ui.uiStr

// Java-friendly callback surface (plain interface, not a Kotlin function type) so
// XServerDisplayActivity.java can implement it with a normal anonymous class, the same
// way it already wires click listeners for every other sidebar item.
interface ScreenPanelCallbacks {
    fun onPipMode()
    fun onDisplayModeChanged(mode: Int)
    fun onMagnifier()
    fun onGamePanel()
}

class ScreenSidebarState {
    var displayMode by mutableIntStateOf(0)
}

// Registers the panel's content with the single sidebar composition (IngameSidebar.kt)
// under panelId (R.id.LLSubScreen). Called once from wireSidebarListeners().
object ScreenSidebarPanelHost {
    @JvmStatic
    fun attach(sidebar: IngameSidebarController, panelId: Int, state: ScreenSidebarState, callbacks: ScreenPanelCallbacks) {
        sidebar.setPanel(panelId) {
            ScreenSidebarPanel(state, callbacks, showGamePanelAction = sidebar.activeTab == panelId)
        }
    }
}

@Composable
private fun ScreenSidebarPanel(
    state: ScreenSidebarState,
    callbacks: ScreenPanelCallbacks,
    showGamePanelAction: Boolean
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        SidebarPanelTitle(uiStr(R.string.ui_screen))
        SidebarDropdownCard(
            caption = uiStr(R.string.ui_display_mode),
            options = displayModeLabels(),
            selectedIndex = state.displayMode,
            onSelect = callbacks::onDisplayModeChanged
        )
        SidebarGap()
        SidebarActionRow(label = uiStr(R.string.ui_picture_in_picture), onClick = callbacks::onPipMode)
        SidebarGap()
        SidebarActionRow(label = uiStr(R.string.ui_magnifier), onClick = callbacks::onMagnifier)
        // Hidden pages stay composed. Dispose this row's ripple before returning to Screen.
        if (showGamePanelAction) {
            SidebarGap()
            SidebarActionRow(label = uiStr(R.string.ui_game_panel), onClick = callbacks::onGamePanel)
        }
    }
}
