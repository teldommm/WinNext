package ui.settings

import androidx.compose.ui.text.font.FontWeight
import ui.theme.rowMotion
import ui.theme.rowDp
import ui.theme.WinZTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.resources.R
import ui.theme.TablerIcons
import ui.theme.ThemedDialog
import ui.theme.ThemedDialogActionRow
import ui.theme.ThemedDialogTitle
import ui.theme.accentCheckboxColors
import ui.theme.controlAccentColor
import ui.theme.hairlineColor
import ui.uiStr

@Composable
internal fun WineDebugChannelsRow(
    selectedValue: String,
    options: List<String>,
    onSave: (String) -> Unit
) {
    var dialogOpen by remember { mutableStateOf(false) }
    val selectedChannels = remember(selectedValue) {
        selectedValue.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    }
    val summary = when {
        selectedChannels.isEmpty() -> uiStr(R.string.ui_no_channels_selected)
        selectedChannels.size <= 3 -> selectedChannels.joinToString(", ")
        else -> selectedChannels.take(3).joinToString(", ") + uiStr(R.string.ui, selectedChannels.size - 3)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { dialogOpen = true }
            .padding(horizontal = 15.dp, vertical = rowDp(12, 6)),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(uiStr(R.string.ui_wine_debug_channels), style = MaterialTheme.typography.bodyLarge)
            Text(
                summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(TablerIcons.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }

    if (dialogOpen) {
        WineDebugChannelsDialog(
            selectedValue = selectedValue,
            options = options,
            onDismiss = { dialogOpen = false },
            onApply = {
                dialogOpen = false
                onSave(it)
            }
        )
    }
}

@Composable
private fun WineDebugChannelsDialog(
    selectedValue: String,
    options: List<String>,
    onDismiss: () -> Unit,
    onApply: (String) -> Unit
) {
    val selectedAtOpen = remember(selectedValue) {
        selectedValue.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    }
    val allOptions = remember(options, selectedValue) { (selectedAtOpen + options).distinct() }
    var selected by remember(selectedValue) { mutableStateOf(selectedAtOpen.toSet()) }
    var query by remember { mutableStateOf("") }
    val filtered = remember(allOptions, query) {
        if (query.isBlank()) allOptions else allOptions.filter { it.contains(query.trim(), ignoreCase = true) }
    }

    ThemedDialog(onDismissRequest = onDismiss) {
        ThemedDialogTitle(uiStr(R.string.ui_wine_debug_channels))
        val accent = controlAccentColor()
        Column(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            WinZTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text(uiStr(R.string.ui_search_channels)) },
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search)
            )
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 420.dp)) {
                items(filtered, key = { it }) { channel ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(rowMotion())
                            .clickable {
                                selected = selected.toMutableSet().apply {
                                    if (!add(channel)) remove(channel)
                                }
                            }
                            .padding(vertical = rowDp(3, 1)),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = channel in selected,
                            onCheckedChange = { checked ->
                                selected = selected.toMutableSet().apply {
                                    if (checked) add(channel) else remove(channel)
                                }
                            },
                            colors = accentCheckboxColors()
                        )
                        Text(channel, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        ThemedDialogActionRow { button ->
            OutlinedButton(
                modifier = button,
                onClick = onDismiss,
                colors = ButtonDefaults.outlinedButtonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onSurface),
                border = BorderStroke(1.dp, hairlineColor())
            ) { Text(uiStr(R.string.cancel)) }
            Button(
                modifier = button,
                onClick = { onApply(allOptions.filter { it in selected }.joinToString(",")) },
                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = MaterialTheme.colorScheme.onPrimary)
            ) { Text(uiStr(R.string.ui_apply), fontWeight = FontWeight.SemiBold) }
        }
    }
}
