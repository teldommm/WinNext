package ui.library

import android.os.Environment
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.resources.R
import java.io.File
import ui.components.scrollEdgeFade
import ui.filemanager.ExecutableArtwork
import ui.filemanager.FilePickerDialog
import ui.filemanager.GameShortcuts
import ui.shell.DetailHeader
import ui.theme.*
import ui.uiStr

@Composable
internal fun ImportResults(
    results: GameResults, folder: File?, scanning: Boolean, location: String,
    selected: MutableMap<File, Boolean>, covers: MutableMap<File, File>, failures: Map<File, String>,
    onBack: () -> Unit, add: () -> Unit
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    // Keep only paths during this review. Decoded bitmaps stay in the shared bounded cache.
    val iconPaths = remember { mutableMapOf<File, String>() }
    val base = remember(folder) { folder ?: Environment.getExternalStorageDirectory() }
    val count = selected.size
    val scroll = rememberLazyListState()
    val hasFiles = results.files.isNotEmpty()
    val listFade = rememberInitialListFade(hasFiles || !scanning)
    var expanded by remember { mutableStateOf(false) }
    val showOther = expanded || (results.games.isEmpty() && !scanning)
    LaunchedEffect(failures.toMap()) {
        if (results.other.any { it in failures }) expanded = true
    }
    val angle by animateFloatAsState(if (showOther) 90f else 0f, WinZMotion.standard(), label = "moreFiles")
    var showPath by remember { mutableStateOf<File?>(null) }

    fun LazyListScope.cards(files: List<File>) {
        items(files, key = { it.path }) { file ->
            val title = remember(file) { GameShortcuts.displayName(file) }
            val path = remember(file, folder) {
                if (file.startsWith(base)) file.relativeTo(base).path else file.path.removePrefix("/storage/")
            }
            val icon = remember(file) { iconPaths[file] }
            ImportCard(file, title, path, covers[file], file in selected, failures[file], rowMotion(),
                icon = icon, onCachePath = { iconPaths[file] = it },
                toggle = { checked -> if (checked) selected[file] = true else selected.remove(file) },
                details = { showPath = file },
                edit = {
                    FilePickerDialog.showImage(context, uiStr(R.string.ui_game_edit_cover, title), covers[file]?.parentFile) {
                        covers[file] = it
                    }
                }
            )
        }
    }

    Column(Modifier.fillMaxSize()) {
        DetailHeader(uiStr(R.string.ui_add_games), onBack)
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp)) {
            RevealSection(visible = scanning) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(uiStr(R.string.ui_game_scanning), style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.width(10.dp))
                    Crossfade(location, Modifier.weight(1f), WinZMotion.standard(), label = "scanLocation") {
                        Text(it, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                            maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                    }
                }
                WinZProgressBar(null, Modifier.fillMaxWidth().padding(top = 8.dp, bottom = rowDp(16, 8)))
            }
            RevealSection(visible = results.partial) {
                Text(uiStr(R.string.ui_game_scan_partial), Modifier.padding(bottom = 8.dp), color = colors.error)
            }
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(uiStr(R.string.ui_game_files), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                val label = if (hasFiles) uiStr(R.string.ui_game_found, count, results.files.size) else ""
                Crossfade(label, animationSpec = WinZMotion.standard(), label = "selectionCount") {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth().then(listFade).scrollEdgeFade(scroll), state = scroll,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(LibraryRowSpacing)) {
            if (!hasFiles && !scanning) item(key = "empty") {
                Box(rowMotion().fillParentMaxSize(), contentAlignment = Alignment.Center) {
                    Text(uiStr(R.string.ui_game_no_executables), color = colors.onSurfaceVariant)
                }
            }
            results.games.forEach { (directory, files) ->
                if (directory != null && files.size > 1 && directory.name.isNotBlank()) {
                    item(key = "group:${directory.path}") {
                        Text(directory.name, rowMotion().padding(vertical = 4.dp),
                            style = MaterialTheme.typography.titleSmall, color = colors.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                    }
                }
                cards(files)
            }
            if (results.other.isNotEmpty() && (!scanning || results.games.isNotEmpty())) {
                item(key = "other") {
                    Row(rowMotion().fillMaxWidth().clip(WinZShapes.Medium)
                        .clickable(enabled = results.games.isNotEmpty()) { expanded = !expanded }
                        .heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (results.games.isNotEmpty()) {
                            Icon(TablerIcons.ChevronRight, null, Modifier.size(20.dp).rotate(angle), tint = colors.onSurfaceVariant)
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(uiStr(R.string.ui_game_other_files, results.other.size),
                            color = colors.onSurfaceVariant, style = MaterialTheme.typography.titleSmall)
                    }
                }
                if (showOther) cards(results.other)
            }
        }
        RevealSection(visible = hasFiles) {
            HorizontalDivider(color = dividerColor())
            ThemedDialogButton(if (count == 0) uiStr(R.string.ui_import) else uiStr(R.string.ui_game_add_selected, count),
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = rowDp(12, 4)),
                DialogButtonTone.Accent, enabled = count > 0 && !scanning, onClick = add)
        }
    }
    showPath?.let { file ->
        ThemedDialog(onDismissRequest = { showPath = null }) {
            ThemedDialogTitle(uiStr(R.string.ui_path))
            SelectionContainer(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                Text(file.path, style = MaterialTheme.typography.bodyMedium)
            }
            ThemedDialogButton(uiStr(R.string.ui_close), Modifier.fillMaxWidth()) { showPath = null }
        }
    }
}

@Composable
private fun ImportCard(
    file: File, title: String, path: String, cover: File?, checked: Boolean, error: String?,
    modifier: Modifier, icon: String?, onCachePath: (String) -> Unit,
    toggle: (Boolean) -> Unit, details: () -> Unit, edit: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    Surface(modifier, shape = WinZShapes.Medium, color = colors.surface, border = preferenceEdge()) {
        Row(Modifier.fillMaxWidth().selectionFill(checked)
            .toggleable(checked, role = Role.Checkbox, onValueChange = toggle)
            .heightIn(min = LibraryRowHeight).padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(LibraryAvatarSize).clip(WinZShapes.Small)
                .background(colors.onSurface.copy(alpha = .07f)), contentAlignment = Alignment.Center) {
                ExecutableArtwork(file, Modifier.fillMaxSize(if (cover == null) .88f else 1f), icon, cover, onCachePath)
            }
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 16.sp),
                    color = selectionLabelColor(checked),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(path, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                    color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                RevealSection(visible = error != null) {
                    Text(error.orEmpty(), color = colors.error, style = MaterialTheme.typography.bodySmall)
                }
            }
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(TablerIcons.DotsVertical, uiStr(R.string.ui_actions_for, title),
                        Modifier.size(19.dp), tint = colors.onSurfaceVariant)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false },
                    shape = WinZShapes.Medium, containerColor = colors.surface) {
                    DropdownMenuItem(text = { Text(uiStr(R.string.ui_game_change_cover)) },
                        leadingIcon = { Icon(TablerIcons.Photo, null) }, onClick = { menu = false; edit() })
                    DropdownMenuItem(text = { Text(uiStr(R.string.ui_game_show_path)) },
                        leadingIcon = { Icon(TablerIcons.Folder, null) }, onClick = { menu = false; details() })
                }
            }
        }
    }
}
