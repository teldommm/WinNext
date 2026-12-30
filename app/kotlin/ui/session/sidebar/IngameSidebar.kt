package ui.session.sidebar

import ui.theme.shortWindow

import ui.components.scrollEdgeFade
import ui.video.VideoInputFocus
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.dp
import app.resources.R
import ui.components.LocalIngameSidebar
import ui.components.SidebarDimens
import ui.theme.ThemeManager
import ui.theme.ThemeType
import ui.theme.WinZOverlayTheme

class IngameSidebarController internal constructor(internal val preferences: PanelPreferences) {
    internal val videoInput = VideoInputFocus()
    var selected by mutableIntStateOf(R.id.LLSubFPS)
    var paused by mutableStateOf(false)
    var openFromLeft by mutableStateOf(preferences.left)
    var configuring by mutableStateOf(false)
    internal val activeTab: Int? get() = if (configuring) null else selected
    internal val panels = mutableStateMapOf<Int, @Composable () -> Unit>()

    internal fun setPanel(panelId: Int, content: @Composable () -> Unit) {
        panels[panelId] = content
    }
}

internal object IngameSidebarHost {
    fun attach(view: ComposeView, preferences: PanelPreferences, actions: PanelActions): IngameSidebarController {
        val controller = IngameSidebarController(preferences)
        view.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        view.setContent {
            WinZOverlayTheme {
                CompositionLocalProvider(LocalIngameSidebar provides true) {
                    IngameSidebar(controller, actions)
                }
            }
        }
        return controller
    }
}

@Composable
internal fun sidebarPanelColor(): Color =
    if (ThemeManager.currentTheme() == ThemeType.BLACK) MaterialTheme.colorScheme.background.copy(alpha = 0.9f)
    else MaterialTheme.colorScheme.surface

@Composable
private fun IngameSidebar(controller: IngameSidebarController, actions: PanelActions) {
    val shape = RoundedCornerShape(18.dp)
    val selected = controller.activeTab
    val settings = controller.preferences
    val left = controller.openFromLeft
    Column(
        Modifier.fillMaxSize().padding(horizontal = 5.dp, vertical = 4.dp)
            .clip(shape)
            // Child controls get first chance to consume drags, including sliders and page scrolling.
            .pointerInput(actions, left) {
                val threshold = 24.dp.toPx()
                var towardEdge = 0f
                detectHorizontalDragGestures(
                    onDragStart = { towardEdge = 0f },
                    onDragEnd = { if (towardEdge >= threshold) actions.onClose() }
                ) { _, delta -> towardEdge += if (left) -delta else delta }
            }
            .background(sidebarPanelColor().copy(alpha = settings.opacity / 100f))
    ) {
        PanelHeader(controller, actions)
        // Keep drafts composed, but only measure and place the current page.
        Box(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 10.dp)) {
            controller.panels.forEach { (id, panel) ->
                key(id) {
                    PanelPage(selected == id) { key(panel) { panel() } }
                }
            }
            PanelPage(controller.configuring) { settings.Controls() }
        }
        if (!settings.actionsTasksOnly || selected == R.id.LLSubTaskManager) {
            PanelFooter(controller.paused, actions)
        }
    }
}

@Composable
private fun PanelPage(active: Boolean, content: @Composable () -> Unit) {
    Layout(
        modifier = Modifier.fillMaxSize().then(
            if (active) Modifier else Modifier.clearAndSetSemantics { }
                .focusProperties { onEnter = { cancelFocusChange() } }.focusGroup()
        ),
        content = {
            val scroll = remember(active) { ScrollState(0) }
            val short = shortWindow()
            Column(
                Modifier.fillMaxWidth()
                    .padding(vertical = if (short) 4.dp else 0.dp)
                    .scrollEdgeFade(scroll, bottom = true, color = sidebarPanelColor(),
                        maxFadeHeight = if (short) 6.dp else 16.dp)
                    .verticalScroll(scroll)
                    .padding(top = if (short) 4.dp else 8.dp, bottom = if (short) 4.dp else 16.dp),
                verticalArrangement = Arrangement.spacedBy(SidebarDimens.CardGap)
            ) { content() }
        }
    ) { children, constraints ->
        val page = if (active) children.single().measure(constraints) else null
        layout(constraints.maxWidth, constraints.maxHeight) { page?.place(0, 0) }
    }
}
