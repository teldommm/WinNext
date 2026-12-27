package ui.session.sidebar

import ui.uiStr
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.resources.R
import ui.theme.SlidingPillHost
import ui.theme.TablerIcons
import ui.theme.WinZMotion
import ui.theme.WinZShapes
import ui.theme.rememberSlidingPillState
import ui.theme.slidingPillTarget
import ui.theme.controlAccentColor
import ui.theme.destructiveListColor
import ui.theme.dividerColor
import ui.theme.fitSingleLineLabels

internal interface PanelActions {
    fun onSelect(itemId: Int)
    fun onPauseToggle()
    fun onExit()
    fun onClose()
    fun onSettings()
}

private class PanelTab(val id: Int, val label: String, val icon: ImageVector)

private val tabs = listOf(
    PanelTab(R.id.LLSubInput, uiStr(R.string.ui_cat_input), TablerIcons.DeviceGamepad2),
    PanelTab(R.id.LLSubGraphics, uiStr(R.string.ui_graphics), TablerIcons.AdjustmentsHorizontal),
    PanelTab(R.id.LLSubScreen, uiStr(R.string.ui_screen), TablerIcons.DeviceDesktop),
    PanelTab(R.id.LLSubFPS, uiStr(R.string.ui_hud), TablerIcons.Activity),
    PanelTab(R.id.LLSubTaskManager, uiStr(R.string.ui_tasks), TablerIcons.ListDetails)
)

@Composable
private fun barColor() = MaterialTheme.colorScheme.background.copy(alpha = .96f)

@Composable
internal fun PanelHeader(state: IngameSidebarController, actions: PanelActions) {
    val left = state.openFromLeft
    // Keep swipe-to-close available even when the drawer's edge gesture is off.
    Row(
        Modifier.fillMaxWidth().background(barColor()).pointerInput(actions, left) {
            var distance = 0f
            detectHorizontalDragGestures(
                onDragStart = { distance = 0f },
                onDragEnd = {
                    val towardEdge = if (left) -distance else distance
                    if (towardEdge > 40.dp.toPx()) actions.onClose()
                }
            ) { _, delta -> distance += delta }
        }.padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (state.configuring) {
            IconButton(onClick = actions::onSettings) {
                Icon(TablerIcons.ArrowLeft, uiStr(R.string.ui_back))
            }
            Text(uiStr(R.string.ui_game_panel), style = MaterialTheme.typography.titleMedium)
        } else {
            PanelTabs(state.selected, actions, Modifier.weight(1f))
        }
    }
}

@Composable
private fun PanelTabs(selected: Int, actions: PanelActions, modifier: Modifier) {
    val accent = controlAccentColor()
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    BoxWithConstraints(modifier) {
        val labels = fitSingleLineLabels(
            tabs.map { it.label }, MaterialTheme.typography.labelMedium,
            maxWidth - 16.dp, maxWidth, 18.dp
        )
        val weights = labels.cellWeights(maxWidth, 0.dp)
        val indicator = rememberSlidingPillState()
        SlidingPillHost(indicator, selected, accent, 2.dp, Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().selectableGroup()) {
                tabs.forEachIndexed { index, tab ->
                    val active = tab.id == selected
                    val tint = animateColorAsState(
                        if (active) accent else muted,
                        tween(WinZMotion.DurationSelectionTint), label = "panelTabTint"
                    ).value
                    Box(
                        Modifier.weight(weights[index]).height(64.dp)
                            .clip(WinZShapes.Medium)
                            .selectable(active, role = Role.Tab) { actions.onSelect(tab.id) },
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(tab.icon, null, Modifier.size(21.dp), tint = tint)
                            Spacer(Modifier.height(4.dp))
                            Text(tab.label, color = tint, style = labels.style, maxLines = 1, softWrap = false)
                        }
                        Spacer(
                            Modifier.align(Alignment.BottomCenter).size(26.dp, 3.dp)
                                .slidingPillTarget(indicator, tab.id)
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun PanelFooter(paused: Boolean, actions: PanelActions) {
    HorizontalDivider(color = dividerColor())
    Row(
        Modifier.fillMaxWidth().background(barColor()).padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        SessionButton(
            if (paused) TablerIcons.PlayerPlayFilled else TablerIcons.PlayerPause,
            if (paused) uiStr(R.string.ui_resume) else uiStr(R.string.ui_pause), controlAccentColor(), actions::onPauseToggle
        )
        SessionButton(TablerIcons.Logout, uiStr(R.string.exit), destructiveListColor(), actions::onExit)
    }
}

@Composable
private fun RowScope.SessionButton(icon: ImageVector, label: String, tint: Color, click: () -> Unit) {
    Row(
        Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(12.dp))
            .background(tint.copy(alpha = .13f)).clickable(role = Role.Button, onClick = click),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = tint)
        Text(label, Modifier.padding(start = 6.dp), color = tint,
            style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
