package ui.library

import android.os.Environment
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.resources.R
import java.io.File
import ui.components.scrollEdgeFade
import ui.filemanager.ExecutableArtwork
import ui.filemanager.GameShortcuts
import ui.shell.DetailHeader
import ui.theme.*
import ui.uiStr

@Composable
internal fun ImportResults(
    results: GameResults, folder: File?, manual: Boolean, scanning: Boolean, location: String,
    selected: MutableMap<File, Boolean>, failures: Map<File, String>,
    onBack: () -> Unit, add: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    // Keep only paths during this review. Decoded bitmaps stay in the shared bounded cache.
    val iconPaths = remember { mutableMapOf<File, String>() }
    val base = remember(folder) { folder ?: Environment.getExternalStorageDirectory() }
    val count = selected.size
    val scroll = rememberLazyListState()
    val hasFiles = results.files.isNotEmpty()
    var showAll by remember { mutableStateOf(false) }
    val groups = remember(results, showAll, selected.keys.toSet()) {
        results.visibleGroups(showAll, selected.keys)
    }
    val visibleCount = remember(groups) { groups.sumOf { it.executables.size } }
    val listFade = rememberInitialListFade(visibleCount > 0 || !scanning)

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
                if (visibleCount > 0) LibraryCount(uiStr(R.string.ui_game_found, count, visibleCount))
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth().then(listFade).scrollEdgeFade(scroll), state = scroll,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)) {
            if (visibleCount == 0 && !scanning) item(key = "empty") {
                Box(rowMotion().fillParentMaxSize(), contentAlignment = Alignment.Center) {
                    Text(uiStr(if (hasFiles) R.string.ui_game_no_matches else R.string.ui_game_no_executables),
                        color = colors.onSurfaceVariant)
                }
            }
            groups.forEach { group ->
                val files = group.executables
                itemsIndexed(files, key = { _, file -> file.path }) { index, file ->
                    val title = remember(file) { GameShortcuts.displayName(file) }
                    val path = remember(file, base, group.directory, index) {
                        when {
                            index > 0 && file.startsWith(group.directory) -> file.relativeTo(group.directory).path
                            file.startsWith(base) -> file.relativeTo(base).path
                            else -> file.path.removePrefix("/storage/")
                        }
                    }
                    val icon = remember(file) { iconPaths[file] }
                    ImportCard(title, path, file, icon, file in selected, failures[file],
                        first = index == 0, last = index == files.lastIndex, modifier = rowMotion(),
                        onCachePath = { iconPaths[file] = it },
                        toggle = { checked -> if (checked) selected[file] = true else selected.remove(file) })
                }
            }
        }
        RevealSection(visible = hasFiles) {
            HorizontalDivider(color = dividerColor())
            if (!manual) {
                PreferenceToggle(uiStr(R.string.ui_show_all_files), showAll) { showAll = it }
            }
            ThemedDialogButton(if (count == 0) uiStr(R.string.ui_import) else uiStr(R.string.ui_game_add_selected, count),
                Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(
                    top = if (manual) rowDp(12, 4) else 0.dp, bottom = rowDp(12, 4)),
                DialogButtonTone.Accent, enabled = count > 0 && !scanning, onClick = add)
        }
    }
}

@Composable
private fun ImportCard(
    title: String, path: String, file: File, icon: String?, checked: Boolean, error: String?,
    first: Boolean, last: Boolean, modifier: Modifier, onCachePath: (String) -> Unit, toggle: (Boolean) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    // Keep individual lazy rows, with a continuous surface for each installation.
    val top = if (first) 14.dp else 0.dp
    val bottom = if (last) 14.dp else 0.dp
    val shape = RoundedCornerShape(top, top, bottom, bottom)
    Column(modifier.padding(bottom = if (last) LibraryRowSpacing else 0.dp)
        .fillMaxWidth().clip(shape).background(colors.surface)) {
        Row(Modifier.fillMaxWidth().selectionFill(checked, shape)
            .toggleable(checked, role = Role.Checkbox, onValueChange = toggle)
            .heightIn(min = LibraryRowHeight).padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(LibraryAvatarSize).clip(WinZShapes.Small)
                .background(colors.onSurface.copy(alpha = .07f)), contentAlignment = Alignment.Center) {
                ExecutableArtwork(file, Modifier.fillMaxSize(.88f), icon, onCachePath)
            }
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 16.sp),
                    color = selectionLabelColor(checked), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(path, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                    color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                RevealSection(visible = error != null) {
                    Text(error.orEmpty(), color = colors.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (!last) HorizontalDivider(Modifier.padding(start = LibraryAvatarSize + 27.dp, end = 14.dp),
            thickness = .5.dp, color = dividerColor())
    }
}
