package ui.library

import android.graphics.Bitmap
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
internal fun ScanProgress(artwork: List<String>, steps: List<String>, current: Int, cancel: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val accent = controlAccentColor()
    val compact = shortWindow()
    Column(Modifier.fillMaxSize()) {
        DetailHeader(uiStr(R.string.ui_add_games), cancel) {
            TextButton(onClick = cancel) { Text(uiStr(R.string.cancel)) }
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(rowDp(20, 10), Alignment.CenterVertically)
        ) {
            if (!compact) {
                Box(Modifier.size(224.dp, 156.dp).background(Brush.radialGradient(
                    listOf(accent.copy(alpha = .24f), accent.copy(alpha = 0f))
                )), contentAlignment = Alignment.Center) {
                    ImportArtwork(artwork.getOrNull(1), TablerIcons.Folder,
                        Modifier.offset(x = (-52).dp).rotate(-10f).size(66.dp, 88.dp))
                    ImportArtwork(artwork.getOrNull(2), TablerIcons.DeviceDesktop,
                        Modifier.offset(x = 52.dp).rotate(10f).size(66.dp, 88.dp))
                    ImportArtwork(artwork.firstOrNull(), TablerIcons.DeviceGamepad2, Modifier.size(94.dp, 126.dp))
                }
            }
            Text(uiStr(R.string.ui_game_scanning), style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            if (steps.isEmpty()) WinZSpinner()
            else Column(Modifier.widthIn(max = 560.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                WinZProgressBar(null, Modifier.fillMaxWidth())
                PreferenceGroup {
                    steps.forEachIndexed { index, label ->
                        if (index > 0) PreferenceDivider()
                        val running = index == current
                        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = rowDp(12, 6)),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(32.dp).background(accent.copy(alpha = .10f), CircleShape),
                                contentAlignment = Alignment.Center) {
                                when {
                                    running -> WinZSpinner(18.dp)
                                    index < current -> Icon(TablerIcons.Check, null, Modifier.size(18.dp), tint = accent)
                                    else -> Text((index + 1).toString(), style = MaterialTheme.typography.labelLarge)
                                }
                            }
                            Text(label, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                                fontWeight = if (running) FontWeight.SemiBold else FontWeight.Normal)
                            val status = when {
                                running -> R.string.ui_game_checking
                                index < current -> R.string.ui_done
                                else -> R.string.ui_game_waiting
                            }
                            Text(uiStr(status), style = MaterialTheme.typography.labelMedium,
                                color = if (running) accent else colors.onSurfaceVariant)
                        }
                    }
                }
            }
            Text(uiStr(R.string.ui_game_scan_hint), style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
internal fun ImportResults(
    results: GameResults, selected: MutableMap<File, Boolean>, covers: MutableMap<File, File>,
    scroll: LazyListState, onBack: () -> Unit, manual: Boolean, browse: () -> Unit, add: () -> Unit
) {
    val context = LocalContext.current
    val files = results.files
    val count = selected.size
    val colors = MaterialTheme.colorScheme
    val compact = shortWindow()
    Column(Modifier.fillMaxSize()) {
        DetailHeader(uiStr(R.string.ui_add_games), onBack) {
            if (files.isNotEmpty()) {
                val all = count == files.size
                TextButton(onClick = {
                    if (all) selected.clear() else selected.putAll(files.associateWith { true })
                }) {
                    Text(uiStr(if (all) R.string.ui_game_clear_selection else R.string.ui_game_select_all))
                }
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = scroll,
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = rowDp(12, 6)),
            verticalArrangement = Arrangement.spacedBy(rowDp(10, 6))) {
            item {
                Column(Modifier.padding(bottom = rowDp(8, 2)), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val heading = when {
                            files.isEmpty() -> R.string.ui_game_no_executables
                            manual || results.partial -> R.string.ui_game_review_title
                            else -> R.string.ui_game_scan_complete
                        }
                        Text(uiStr(heading), Modifier.weight(1f, fill = false),
                            style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        if (heading == R.string.ui_game_scan_complete) {
                            Icon(TablerIcons.CircleCheck, null, Modifier.size(22.dp), tint = controlAccentColor())
                        }
                    }
                    if (results.partial) Text(uiStr(R.string.ui_game_scan_partial), color = colors.error)
                    if (files.isNotEmpty()) {
                        Text(uiStr(R.string.ui_game_found, files.size), style = MaterialTheme.typography.titleSmall)
                        Text(uiStr(R.string.ui_game_cover_hint), style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant)
                    }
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
        val button = uiStr(R.string.ui_game_add_selected, count)
        val choose = uiStr(R.string.ui_choose_folder)
        val footer = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = rowDp(10, 4))
        when {
            files.isEmpty() -> ThemedDialogButton(choose, footer, DialogButtonTone.Accent, onClick = browse)
            compact -> Row(footer, verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(onClick = browse) { Text(choose) }
                ThemedDialogButton(button, Modifier.weight(1f), DialogButtonTone.Accent, count > 0, add)
            }
            else -> Column(footer, horizontalAlignment = Alignment.CenterHorizontally) {
                Text(uiStr(R.string.ui_game_selected, count), Modifier.align(Alignment.Start).padding(bottom = 6.dp),
                    style = MaterialTheme.typography.labelLarge)
                ThemedDialogButton(button, Modifier.fillMaxWidth(), DialogButtonTone.Accent, count > 0, add)
                TextButton(onClick = browse) { Text(choose) }
            }
        }
    }
}

@Composable
private fun ImportCard(file: File, title: String, cover: File?, checked: Boolean,
                       toggle: (Boolean) -> Unit, edit: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val accent = controlAccentColor()
    Surface(shape = WinZShapes.Large, color = colors.surface,
        border = if (checked) BorderStroke(1.5.dp, accent) else panelEdge()) {
        Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox, onValueChange = toggle)
            .padding(horizontal = 12.dp, vertical = rowDp(12, 7)),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.clip(WinZShapes.Small).clickable(role = Role.Button, onClick = edit)) {
                ImportArtwork(cover?.path, TablerIcons.DeviceGamepad2,
                    Modifier.size(rowDp(54, 48), rowDp(72, 64)), file)
                Icon(TablerIcons.Pencil, uiStr(R.string.ui_game_edit_cover, title),
                    Modifier.align(Alignment.BottomEnd).padding(3.dp).size(20.dp)
                        .background(colors.surface, CircleShape).padding(4.dp), tint = colors.onSurface)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(file.path, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            }
            Box(Modifier.size(22.dp).then(if (checked) Modifier.background(accent, CircleShape)
                else Modifier.border(1.5.dp, colors.outline, CircleShape)), contentAlignment = Alignment.Center) {
                if (checked) Icon(TablerIcons.Check, null, Modifier.size(16.dp), tint = colors.onPrimary)
            }
        }
    }
}

private val previewDispatcher = Dispatchers.IO.limitedParallelism(2)

@Composable
private fun ImportArtwork(path: String?, fallback: ImageVector, modifier: Modifier, executable: File? = null) {
    val bitmap by produceState<Bitmap?>(null, path, executable) {
        value = withContext(previewDispatcher) {
            if (path != null) LibraryImageCache.load(path) else executable?.let(ExeIconExtractor::extractBitmap)
        }
    }
    val accent = controlAccentColor()
    Surface(modifier, shape = WinZShapes.Small, color = MaterialTheme.colorScheme.surfaceVariant, border = panelEdge()) {
        Box(Modifier.background(Brush.verticalGradient(listOf(accent.copy(alpha = .22f), accent.copy(alpha = .03f)))),
            contentAlignment = Alignment.Center) {
            val image = bitmap
            when {
                image == null -> Icon(fallback, null, Modifier.fillMaxWidth(.5f).aspectRatio(1f), tint = accent)
                path == null -> Image(image.asImageBitmap(), null, Modifier.fillMaxWidth(.7f).aspectRatio(1f))
                else -> Image(image.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
        }
    }
}
