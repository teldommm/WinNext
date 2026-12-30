package ui.library

import android.graphics.Bitmap
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.resources.R
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import storage.windows.ExeIconExtractor
import ui.filemanager.FilePickerDialog
import ui.filemanager.GameShortcuts
import ui.shell.DetailHeader
import ui.theme.*
import ui.uiStr

@Composable
internal fun ScanProgress(steps: List<String>, current: Int, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        DetailHeader(uiStr(R.string.ui_add_games), onBack)
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Column(Modifier.widthIn(max = 480.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(uiStr(R.string.ui_game_scanning), style = MaterialTheme.typography.titleMedium)
                WinZProgressBar(null, Modifier.fillMaxWidth())
                steps.getOrNull(current)?.let { label ->
                    Text(label, style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
internal fun ImportResults(
    results: GameResults, selected: MutableMap<File, Boolean>, covers: MutableMap<File, File>,
    scroll: LazyListState, onBack: () -> Unit, browse: () -> Unit, add: () -> Unit
) {
    val context = LocalContext.current
    val files = results.files
    val count = selected.size
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize()) {
        DetailHeader(uiStr(R.string.ui_add_games), onBack)
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = scroll,
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = rowDp(12, 6)),
            verticalArrangement = Arrangement.spacedBy(rowDp(10, 6))) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(if (files.isEmpty()) uiStr(R.string.ui_game_no_executables)
                         else uiStr(R.string.ui_game_found, files.size),
                        style = MaterialTheme.typography.titleSmall, color = colors.onSurfaceVariant)
                    if (results.partial) Text(uiStr(R.string.ui_game_scan_partial), color = colors.error)
                }
            }
            items(files, key = { it.path }) { file ->
                val title = remember(file) { GameShortcuts.displayName(file) }
                ImportCard(file, title, covers[file], file in selected,
                    toggle = { checked -> if (checked) selected[file] = true else selected.remove(file) },
                    edit = {
                        FilePickerDialog.showImage(context, uiStr(R.string.ui_select_image), covers[file]?.parentFile) {
                            covers[file] = it
                        }
                    }
                )
            }
        }
        HorizontalDivider(color = dividerColor())
        Box(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = rowDp(10, 4))) {
            ThemedDialogActionRow(single = files.isEmpty()) { button ->
                ThemedDialogButton(uiStr(R.string.ui_choose_folder), button,
                    if (files.isEmpty()) DialogButtonTone.Accent else DialogButtonTone.Neutral, onClick = browse)
                if (files.isNotEmpty()) {
                    ThemedDialogButton(uiStr(R.string.ui_game_add_selected, count), button,
                        DialogButtonTone.Accent, enabled = count > 0, onClick = add)
                }
            }
        }
    }
}

@Composable
private fun ImportCard(file: File, title: String, cover: File?, checked: Boolean,
                       toggle: (Boolean) -> Unit, edit: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = WinZShapes.Large, color = colors.surface, border = panelEdge()) {
        Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox, onValueChange = toggle)
            .padding(horizontal = 12.dp, vertical = rowDp(12, 7)),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ImportArtwork(cover?.path, file, Modifier.size(rowDp(56, 48)).clip(WinZShapes.Small)
                .clickable(role = Role.Button, onClickLabel = uiStr(R.string.ui_game_edit_cover, title), onClick = edit))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(file.path, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            }
            Checkbox(checked, onCheckedChange = null,
                colors = CheckboxDefaults.colors(checkedColor = controlAccentColor()))
        }
    }
}

private val previewDispatcher = Dispatchers.IO.limitedParallelism(2)

@Composable
private fun ImportArtwork(path: String?, executable: File, modifier: Modifier) {
    val bitmap by produceState<Bitmap?>(null, path, executable) {
        value = withContext(previewDispatcher) {
            if (path != null) LibraryImageCache.load(path) else ExeIconExtractor.extractBitmap(executable)
        }
    }
    Box(modifier.background(MaterialTheme.colorScheme.onSurface.copy(alpha = .07f)),
        contentAlignment = Alignment.Center) {
        val image = bitmap
        when {
            image == null -> Icon(TablerIcons.DeviceGamepad2, null, Modifier.size(24.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant)
            path == null -> Image(image.asImageBitmap(), null, Modifier.fillMaxSize(.75f))
            else -> Image(image.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}
