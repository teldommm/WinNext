package ui.session.sidebar

import ui.video.VideoInputFocus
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.dp
import app.resources.R
import ui.components.LocalIngameSidebar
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
    Column(
        Modifier.fillMaxSize().padding(horizontal = 5.dp, vertical = 4.dp)
            .clip(shape)
            // Blank areas must also consume touches above the game.
            .pointerInput(Unit) { }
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
        PanelFooter(controller.paused, actions)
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
            Column(
                Modifier.fillMaxWidth()
                    .bottomFade(scroll, sidebarPanelColor())
                    .verticalScroll(scroll)
                    .padding(top = 6.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) { content() }
        }
    ) { children, constraints ->
        val page = if (active) children.single().measure(constraints) else null
        layout(constraints.maxWidth, constraints.maxHeight) { page?.place(0, 0) }
    }
}

// Draw only the bottom strip, outside the scrolling content and above the footer.
private fun Modifier.bottomFade(scroll: ScrollState, color: Color) = drawWithCache {
    val height = 16.dp.toPx().coerceAtMost(size.height)
    val top = size.height - height
    val gradient = Brush.verticalGradient(
        colors = listOf(color.copy(alpha = 0f), color.copy(alpha = 1f)),
        startY = top,
        endY = size.height
    )
    onDrawWithContent {
        drawContent()
        if (height > 0f && scroll.canScrollForward) {
            val remaining = scroll.maxValue - scroll.value
            drawRect(
                brush = gradient,
                topLeft = Offset(0f, top),
                size = Size(size.width, height),
                alpha = (remaining / height).coerceIn(0f, 1f)
            )
        }
    }
}
