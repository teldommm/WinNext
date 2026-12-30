package ui.filemanager

import android.os.Environment
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.resources.R
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ui.shell.DetailHeader
import ui.shell.LoadingBody
import ui.theme.*
import ui.uiStr

@Composable
internal fun GameFileBrowser(
    foldersOnly: Boolean, active: Boolean, onBack: () -> Unit,
    scan: (File) -> Unit, review: (List<File>) -> Unit
) {
    val context = LocalContext.current
    val selected = remember { mutableStateMapOf<File, Boolean>() }
    val browser by produceState<FilePickerState?>(null) {
        value = withContext(Dispatchers.IO) {
            val roots = storageRoots(context)
            val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            FilePickerState(roots, downloads.takeIf { it.isDirectory && it.canRead() } ?: roots.first().dir)
        }
    }
    Column(Modifier.fillMaxSize()) {
        DetailHeader(uiStr(if (foldersOnly) R.string.ui_game_folder else R.string.ui_game_file), onBack)
        val state = browser
        if (state == null) {
            LoadingBody()
            return@Column
        }
        val dir = state.dir
        val root = state.root
        val up = remember(dir, root) { state.canGoUp() }
        BackHandler(enabled = active && up) { state.up() }
        if (state.roots.size > 1) {
            SelectionTabs(state.roots.map { SelectionTab(it, it.label) }, root, onSelect = state::openRoot)
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            UpDirectoryButton(up, state::up)
            val crumbs = remember(dir, root) { directoryCrumbs(dir, root.dir) }
            DirectoryPath(crumbs, dir.absolutePath, Modifier.weight(1f), state::open)
        }
        HorizontalDivider(color = dividerColor())
        key(dir) {
            var loading by remember { mutableStateOf(true) }
            var entries by remember { mutableStateOf<List<FileEntryUiModel>?>(null) }
            LaunchedEffect(dir) {
                entries = withContext(Dispatchers.IO) {
                    readFileEntries(dir, hideDots = true, foldersOnly = foldersOnly,
                        extensions = listOf("exe"), allowedRoot = root.dir)
                }
                loading = false
            }
            val list = Modifier.fillMaxWidth().weight(1f)
            if (loading) LoadingBody(list)
            else FileBrowserList(
                entries, list.padding(horizontal = 10.dp), selected = if (foldersOnly) null else selected.keys,
                emptyMessage = if (foldersOnly) R.string.ui_game_no_folders else R.string.ui_game_no_executables
            ) { entry ->
                if (entry.isDirectory) state.open(entry.file)
                else if (selected.remove(entry.file) == null) selected[entry.file] = true
            }
            ThemedDialogButton(
                if (foldersOnly) uiStr(R.string.ui_game_scan_folder) else uiStr(R.string.ui_game_review, selected.size),
                Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = rowDp(12, 4)),
                DialogButtonTone.Accent, enabled = if (foldersOnly) entries != null else selected.isNotEmpty()
            ) {
                if (foldersOnly) scan(dir) else review(selected.keys.sortedBy { it.path })
            }
        }
    }
}
