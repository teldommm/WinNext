package ui.shortcut

import ui.theme.keepInViewWhen
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.ui.platform.LocalDensity

import ui.theme.rowDp
import ui.theme.WinZTextField
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.resources.R
import container.Container
import kotlinx.coroutines.delay
import ui.filemanager.FilePickerDialog
import ui.settings.SettingsCard
import ui.settings.SettingsDivider
import ui.theme.AppearOnAdd
import ui.theme.RevealSection
import ui.theme.TablerIcons
import ui.theme.WinZShapes
import ui.theme.controlAccentColor
import ui.uiStr

private data class ShortcutDriveEntry(
    val letter: String,
    val path: String
)

private val shortcutDriveLetters = ('D'..'Z').map { it.toString() }

@Composable
internal fun DriveLettersEditor(
    initialDrives: String,
    subtitle: String = uiStr(R.string.ui_changes_apply_to_this_container),
    onChanged: (String) -> Unit
) {
    val context = LocalContext.current
    val entries = remember {
        mutableStateListOf<ShortcutDriveEntry>().apply {
            Container.drivesIterator(initialDrives).forEach { drive ->
                val letter = drive.getOrNull(0).orEmpty().uppercase()
                val path = drive.getOrNull(1).orEmpty()
                if (letter in shortcutDriveLetters) add(ShortcutDriveEntry(letter, path))
            }
        }
    }
    var committedDrives by remember { mutableStateOf(initialDrives) }

    // Picks the folder a drive letter points at, starting where its path field points now. The
    // picked folder's real path goes straight into the field.
    val browseDrive: (Int) -> Unit = { index ->
        FilePickerDialog.showFolder(
            context,
            uiStr(R.string.ui_select_folder),
            FilePickerDialog.nearestDir(entries.getOrNull(index)?.path)
        ) { dir ->
            if (index in entries.indices) entries[index] = entries[index].copy(path = dir.absolutePath)
        }
    }

    val serialized = entries
        .filter { it.path.trim().isNotEmpty() }
        .joinToString("") { "${it.letter}:${it.path.trim()}" }

    LaunchedEffect(serialized) {
        delay(180)
        if (serialized != committedDrives) {
            committedDrives = serialized
            onChanged(serialized)
        }
    }

    SettingsCard {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(uiStr(R.string.ui_drive_letters), style = MaterialTheme.typography.bodyLarge)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            val nextLetter = shortcutDriveLetters.firstOrNull { candidate -> entries.none { it.letter == candidate } }
            IconButton(
                onClick = { if (nextLetter != null) entries.add(ShortcutDriveEntry(nextLetter, "")) },
                enabled = nextLetter != null
            ) {
                Icon(TablerIcons.Plus, uiStr(R.string.ui_add_drive))
            }
        }

        RevealSection(visible = entries.isEmpty()) {
            Text(
                uiStr(R.string.ui_no_custom_drives),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = rowDp(12, 6)),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        // Rows past the count seen last time are the ones just added: they unfold in.
        val knownRows = remember { intArrayOf(entries.size) }
        SideEffect { knownRows[0] = entries.size }
        run {
            entries.forEachIndexed { index, entry ->
                AppearOnAdd(isNew = index >= knownRows[0]) {
                SettingsDivider()
                ShortcutDriveLetterRow(
                    entry = entry,
                    availableLetters = shortcutDriveLetters.filter { letter ->
                        letter == entry.letter || entries.none { it.letter == letter }
                    },
                    onLetter = { letter -> entries[index] = entry.copy(letter = letter) },
                    onPath = { path -> entries[index] = entry.copy(path = path) },
                    onBrowse = { browseDrive(index) },
                    onRemove = { entries.removeAt(index) }
                )
                }
            }
        }
    }
}

@Composable
private fun ShortcutDriveLetterRow(
    entry: ShortcutDriveEntry,
    availableLetters: List<String>,
    onLetter: (String) -> Unit,
    onPath: (String) -> Unit,
    onBrowse: () -> Unit,
    onRemove: () -> Unit
) {
    var letterMenuOpen by remember(entry.letter) { mutableStateOf(false) }

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val compact = maxWidth < 420.dp
        val inset = if (compact) 6.dp else 10.dp
        val gap = if (compact) 2.dp else 7.dp
        val letterWidth = (if (compact) 52.dp else 72.dp) + 24.dp * (scale - 1f)
        // Keep both 48dp touch targets and a usable editable path, even in split screen.
        val actionSize = 48.dp
        val controls = inset * 2 + letterWidth + gap * 3 + actionSize * 2
        val stack = maxWidth - controls < 116.dp * scale
        val pathField: @Composable (Modifier) -> Unit = { fieldModifier ->
            WinZTextField(
                value = entry.path,
                onValueChange = onPath,
                modifier = fieldModifier,
                label = { Text(uiStr(R.string.ui_path)) },
                placeholder = { Text(uiStr(R.string.ui_drive_path_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                textStyle = if (compact && !stack) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyLarge
            )
        }
        Column {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = inset, vertical = rowDp(8, 4)),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(gap)
            ) {
                Box {
                    Surface(
                        onClick = { letterMenuOpen = true },
                        modifier = Modifier.width(letterWidth).heightIn(min = 48.dp),
                        shape = WinZShapes.Small,
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = if (compact) 6.dp else 12.dp, vertical = rowDp(15, 8)),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(uiStr(R.string.ui_drive_letter, entry.letter), fontWeight = FontWeight.SemiBold)
                            Icon(TablerIcons.ChevronDown, null, Modifier.size(if (compact) 16.dp else 24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    DropdownMenu(
                        expanded = letterMenuOpen,
                        onDismissRequest = { letterMenuOpen = false },
                        shape = WinZShapes.Medium,
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        val accent = controlAccentColor()
                        availableLetters.forEach { letter ->
                            val isSelected = letter == entry.letter
                            DropdownMenuItem(
                                modifier = Modifier.keepInViewWhen(isSelected),
                                text = {
                                    Text(
                                        uiStr(R.string.ui_drive_letter, letter),
                                        color = if (isSelected) accent else MaterialTheme.colorScheme.onSurface,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                                    )
                                },
                                trailingIcon = { if (isSelected) Icon(TablerIcons.Check, null, tint = accent) },
                                onClick = {
                                    onLetter(letter)
                                    letterMenuOpen = false
                                }
                            )
                        }
                    }
                }

                if (stack) Spacer(Modifier.weight(1f)) else pathField(Modifier.weight(1f))
                IconButton(onClick = onBrowse, modifier = Modifier.size(actionSize)) {
                    Icon(TablerIcons.FolderOpen, uiStr(R.string.ui_choose_folder), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = onRemove, modifier = Modifier.size(actionSize)) {
                    Icon(TablerIcons.Trash, uiStr(R.string.ui_remove_drive), tint = MaterialTheme.colorScheme.error)
                }
            }
            if (stack) pathField(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp))
        }
    }
}
