package ui.session.sidebar

import androidx.compose.ui.semantics.Role
import ui.theme.SelectionTab
import ui.theme.SelectionTabs
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.resources.R
import ui.theme.TablerIcons
import ui.theme.controlAccentColor
import ui.theme.destructiveColor

internal interface PanelActions {
    fun onSelect(itemId: Int)
    fun onPauseToggle()
    fun onExit()
    fun onClose()
    fun onKeyboard()
    fun onCapture()
    fun onSettings()
}

private val tabs = listOf(
    R.id.LLSubInput to "Input",
    R.id.LLSubGraphics to "Graphics", R.id.LLSubScreen to "Screen",
    R.id.LLSubFPS to "HUD", R.id.LLSubTaskManager to "Tasks"
)

@Composable
internal fun PanelHeader(state: IngameSidebarController, title: String, actions: PanelActions) {
    val colors = MaterialTheme.colorScheme
    val accent = controlAccentColor()
    // A close gesture on the header stays available even when game-edge gestures are disabled.
    val left = state.openFromLeft
    Row(Modifier.fillMaxWidth().pointerInput(actions, left) {
        var distance = 0f
        detectHorizontalDragGestures(
            onDragStart = { distance = 0f },
            onDragEnd = {
                val towardEdge = if (left) -distance else distance
                if (towardEdge > 40.dp.toPx()) actions.onClose()
            }
        ) { _, delta -> distance += delta }
    }, verticalAlignment = Alignment.CenterVertically) {
        Text(if (state.configuring) "Game panel" else title, Modifier.weight(1f).padding(start = 6.dp),
            style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (state.paused) Text("Paused", color = accent, style = MaterialTheme.typography.labelMedium)
        IconButton(onClick = actions::onSettings, modifier = Modifier.size(44.dp)) {
            Icon(if (state.configuring) TablerIcons.ArrowLeft else TablerIcons.Settings,
                if (state.configuring) "Back" else "Panel settings")
        }
        IconButton(onClick = actions::onClose, modifier = Modifier.size(44.dp)) {
            Icon(TablerIcons.X, "Close panel")
        }
    }
    if (state.configuring) return
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(13.dp)).background(accent)
            .clickable(role = Role.Button, onClick = actions::onKeyboard),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Keyboard, "Keyboard", Modifier.size(21.dp), tint = colors.onPrimary)
            Text("Keyboard", Modifier.padding(start = 6.dp), color = colors.onPrimary,
                style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Action(TablerIcons.Mouse, if (state.capture) "Release mouse" else "Capture mouse",
            if (state.capture) accent else colors.onSurface, actions::onCapture)
        Action(if (state.paused) TablerIcons.PlayerPlay else TablerIcons.PlayerPause,
            if (state.paused) "Resume" else "Pause", if (state.paused) accent else colors.onSurface, actions::onPauseToggle)
        Action(TablerIcons.Logout, "End game", destructiveColor(), actions::onExit)
    }
    if (state.selected != R.id.LLSubTaskManager && state.preferences.stats) {
        Box(Modifier.fillMaxWidth().height(30.dp), contentAlignment = Alignment.Center) {
            if (state.visible) state.statsSource?.invoke()
        }
    }
    SelectionTabs(tabs.map { (id, label) -> SelectionTab(id, label) }, state.selected,
        equalWidth = true, compact = true, onSelect = actions::onSelect)
}

@Composable
private fun Action(icon: ImageVector, label: String, tint: Color, click: () -> Unit) {
    IconButton(onClick = click, modifier = Modifier.size(44.dp)
        .background(tint.copy(alpha = .09f), RoundedCornerShape(13.dp))) {
        Icon(icon, label, Modifier.size(22.dp), tint = tint)
    }
}
