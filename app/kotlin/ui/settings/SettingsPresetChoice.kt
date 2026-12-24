package ui.settings

import ui.theme.rowDp
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.resources.R
import ui.theme.DialogSystemBarsPolicy
import ui.theme.TablerIcons
import ui.theme.WinZShapes
import ui.theme.controlAccentColor
import ui.theme.destructiveListColor
import ui.theme.dividerColor
import ui.uiStr

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PresetChoiceRow(
    icon: ImageVector,
    title: String,
    choices: List<SettingChoice>,
    selectedId: String,
    kind: String,
    onSelected: (String) -> Unit,
    onAction: (String, String, String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    var actionsOpen by remember { mutableStateOf(false) }
    val selected = choices.firstOrNull { it.id == selectedId } ?: choices.firstOrNull()

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Surface(
            onClick = { expanded = true },
            modifier = Modifier.weight(1f),
            color = androidx.compose.ui.graphics.Color.Transparent
        ) {
            Row(
                Modifier.fillMaxWidth().padding(start = 14.dp, top = rowDp(11, 6), bottom = rowDp(11, 6)),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SettingsRowIcon(icon)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.bodyLarge)
                    Text(selected?.name.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(TablerIcons.ChevronDown, null, Modifier.size(17.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Box {
            IconButton(onClick = { actionsOpen = true }) {
                Icon(TablerIcons.DotsVertical, uiStr(R.string.ui_preset_actions), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            DropdownMenu(
                expanded = actionsOpen,
                onDismissRequest = { actionsOpen = false },
                shape = WinZShapes.Medium,
                containerColor = MaterialTheme.colorScheme.surface
            ) {
                DropdownMenuItem(
                    text = { Text(uiStr(R.string.ui_create_new)) },
                    leadingIcon = { Icon(TablerIcons.Plus, null) },
                    onClick = {
                        actionsOpen = false
                        onAction(kind, "", "add")
                    }
                )
                if (selectedId.isNotBlank()) {
                    DropdownMenuItem(
                        text = { Text(uiStr(R.string.ui_clone)) },
                        leadingIcon = { Icon(TablerIcons.Copy, null) },
                        onClick = {
                            actionsOpen = false
                            onAction(kind, selectedId, "duplicate")
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(uiStr(R.string.ui_edit)) },
                        leadingIcon = { Icon(TablerIcons.Pencil, null) },
                        onClick = {
                            actionsOpen = false
                            onAction(kind, selectedId, "edit")
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(uiStr(R.string.ui_delete), color = destructiveListColor()) },
                        leadingIcon = { Icon(TablerIcons.Trash, null, tint = destructiveListColor()) },
                        onClick = {
                            actionsOpen = false
                            onAction(kind, selectedId, "remove")
                        }
                    )
                }
            }
        }
    }

    if (expanded) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { expanded = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp
        ) {
            DialogSystemBarsPolicy()
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 20.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)
                )
                Text(
                    uiStr(R.string.ui_choose_an_option),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp).padding(bottom = 10.dp)
                )
                HorizontalDivider(color = dividerColor())
                Spacer(Modifier.size(12.dp))
                val accent = controlAccentColor()
                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp)) {
                    items(choices, key = { it.id }) { choice ->
                        val isSelected = choice.id == selectedId
                        Surface(
                            onClick = {
                                onSelected(choice.id)
                                expanded = false
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = WinZShapes.Small,
                            color = if (isSelected) accent.copy(alpha = 0.16f) else androidx.compose.ui.graphics.Color.Transparent
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = rowDp(13, 7)),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    choice.name,
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = if (isSelected) accent else MaterialTheme.colorScheme.onSurface,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                                )
                                if (isSelected) Icon(TablerIcons.Check, null, tint = accent)
                            }
                        }
                    }
                }
            }
        }
    }
}
