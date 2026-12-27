package ui.inputcontrols

import ui.theme.rowMotion
import ui.theme.rowDp
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.resources.R
import ui.theme.TablerIcons
import ui.theme.panelEdge
import ui.theme.WinZShapes
import ui.uiStr

internal fun LazyListScope.controllerItems(
    controllers: List<InputControllerItem>,
    callbacks: InputControlsCallbacks
) {
    if (controllers.isEmpty()) {
        item(key = "no-controllers") {
            Box(rowMotion(fadeIn = false)) { EmptyControllers() }
        }
    } else {
        items(controllers, key = { controller -> "controller-${controller.index}-${controller.name}" }) { controller ->
            Box(rowMotion(fadeIn = false)) { ControllerCard(controller, callbacks) }
        }
    }
}

@Composable
private fun EmptyControllers() {
    Surface(
        modifier = Modifier.fillMaxWidth(), shape = WinZShapes.Large,
        color = MaterialTheme.colorScheme.surface,
        border = panelEdge()
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(TablerIcons.DeviceGamepad, null, modifier = Modifier.size(30.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(10.dp))
            Text(uiStr(R.string.ui_no_controllers_connected), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ControllerCard(controller: InputControllerItem, callbacks: InputControlsCallbacks) {
    Surface(
        onClick = { if (!controller.blocked) callbacks.onOpenController(controller.index) },
        modifier = Modifier.fillMaxWidth(), shape = WinZShapes.Large,
        color = MaterialTheme.colorScheme.surface,
        border = panelEdge()
    ) {
        Row(modifier = Modifier.padding(start = 14.dp, top = rowDp(10, 4), bottom = rowDp(10, 4), end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(modifier = Modifier.size(42.dp), shape = WinZShapes.Large, color = MaterialTheme.colorScheme.surfaceVariant) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(TablerIcons.DeviceGamepad, null, tint = if (controller.connected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f)) {
                Text(controller.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(uiStr(if (controller.connected) R.string.ui_controller_connected else R.string.ui_controller_disconnected,
                    uiStr(R.string.ui_bindings_2, controller.bindings)), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = { callbacks.onToggleControllerBlocked(controller.index) }) {
                Text(uiStr(if (controller.blocked) R.string.ui_allow_controller else R.string.ui_block_controller), color = MaterialTheme.colorScheme.onSurface)
            }
            if (controller.bindings > 0) IconButton(onClick = { callbacks.onRemoveController(controller.index) }) { Icon(TablerIcons.Trash, uiStr(R.string.ui_remove_controller), tint = MaterialTheme.colorScheme.error) }
            if (!controller.blocked) Icon(TablerIcons.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(8.dp))
        }
    }
}
