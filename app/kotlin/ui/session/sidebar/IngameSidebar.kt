package ui.session.sidebar

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.dp
import app.resources.R
import ui.theme.ThemeManager
import ui.theme.ThemeType
import ui.theme.WinZOverlayTheme

class IngameSidebarController internal constructor(internal val preferences: PanelPreferences) {
    var selected by mutableIntStateOf(R.id.LLSubQuick)
    var paused by mutableStateOf(false)
    var capture by mutableStateOf(false)
    var visible by mutableStateOf(false)
    var configuring by mutableStateOf(false)
    internal var statsSource by mutableStateOf<(@Composable () -> Unit)?>(null)
    internal val panels = mutableStateMapOf<Int, @Composable (Boolean) -> Unit>()

    internal fun setPanel(panelId: Int, content: @Composable (Boolean) -> Unit) {
        panels[panelId] = content
    }
}

internal object IngameSidebarHost {
    fun attach(view: ComposeView, title: String, preferences: PanelPreferences, actions: PanelActions): IngameSidebarController {
        val controller = IngameSidebarController(preferences)
        view.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        view.setContent {
            WinZOverlayTheme { IngameSidebar(controller, title, actions) }
        }
        return controller
    }
}

@Composable
internal fun sidebarPanelColor(): Color =
    if (ThemeManager.currentTheme() == ThemeType.BLACK) MaterialTheme.colorScheme.background.copy(alpha = 0.9f)
    else MaterialTheme.colorScheme.surface

@Composable
private fun IngameSidebar(controller: IngameSidebarController, title: String, actions: PanelActions) {
    val shape = RoundedCornerShape(18.dp)
    val scrolls = remember { mutableMapOf<Int, ScrollState>() }
    val selected = if (controller.configuring) 0 else controller.selected
    val settings = controller.preferences
    Column(
        Modifier.fillMaxSize().padding(horizontal = 5.dp, vertical = 4.dp)
            .shadow(8.dp, shape).clip(shape)
            // Blank areas must also consume touches above the game.
            .pointerInput(Unit) { }
            .background(sidebarPanelColor().copy(alpha = settings.opacity / 100f))
            .padding(horizontal = 10.dp)
    ) {
        PanelHeader(controller, title, actions)
        key(selected) {
            Column(
                Modifier.fillMaxWidth().weight(1f)
                    .verticalScroll(scrolls.getOrPut(selected) { ScrollState(0) })
                    .padding(top = 6.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                when (selected) {
                    0 -> settings.Controls()
                    R.id.LLSubQuick -> {
                        if (settings.stats && controller.visible) controller.statsSource?.invoke()
                        controller.panels[R.id.LLSubInput]?.invoke(true)
                        controller.panels[R.id.LLSubGraphics]?.invoke(true)
                        controller.panels[R.id.LLSubScreen]?.invoke(true)
                        controller.panels[R.id.LLSubFPS]?.invoke(true)
                    }
                    R.id.LLSubGraphics -> {
                        controller.panels[R.id.LLSubScreen]?.invoke(false)
                        controller.panels[selected]?.invoke(false)
                    }
                    else -> controller.panels[selected]?.invoke(false)
                }
            }
        }
    }
}
