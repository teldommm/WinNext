package com.winlite.ui.inputcontrols

import com.winlite.ui.uiStr
import androidx.compose.foundation.BorderStroke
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
import com.winlite.ui.theme.WinZSectionTitle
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
import com.winlite.R
import com.winlite.ui.theme.WinZShapes
import com.winlite.ui.theme.hairlineColor
import com.winlite.ui.theme.TablerIcons

internal fun LazyListScope.controllerItems(
    controllers: List<InputControllerItem>,
    callbacks: InputControlsCallbacks
) {
    item {
        WinZSectionTitle(
            uiStr(R.string.ui_external_controllers),
            Modifier.padding(start = 3.dp, top = 4.dp, bottom = 2.dp)
        )
    }
    if (controllers.isEmpty()) {
        item(key = "no-controllers") {
            Box(Modifier.animateItem(fadeInSpec = null)) { EmptyControllers() }
        }
    } else {
        items(controllers, key = { controller -> "controller-${controller.index}-${controller.name}" }) { controller ->
            Box(Modifier.animateItem(fadeInSpec = null)) { ControllerCard(controller, callbacks) }
        }
    }
}

@Composable
private fun EmptyControllers() {
    Surface(
        modifier = Modifier.fillMaxWidth(), shape = WinZShapes.Medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, hairlineColor())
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
        modifier = Modifier.fillMaxWidth(), shape = WinZShapes.Medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, hairlineColor())
    ) {
        Row(modifier = Modifier.padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(modifier = Modifier.size(42.dp), shape = WinZShapes.Medium, color = MaterialTheme.colorScheme.surfaceVariant) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(TablerIcons.DeviceGamepad, null, tint = if (controller.connected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error)
                }
            }
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f)) {
                Text(controller.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(uiStr(R.string.ui_bindings_2, controller.bindings), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = { callbacks.onToggleControllerBlocked(controller.index) }) {
                Text(uiStr(if (controller.blocked) R.string.ui_allow_controller else R.string.ui_block_controller))
            }
            if (controller.bindings > 0) IconButton(onClick = { callbacks.onRemoveController(controller.index) }) { Icon(TablerIcons.Trash, uiStr(R.string.ui_remove_controller)) }
            Icon(TablerIcons.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(8.dp))
        }
    }
}
