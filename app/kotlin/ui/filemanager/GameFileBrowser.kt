package ui.filemanager

import android.os.Environment
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.*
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
        val options = remember(state, root) {
            state.roots.map { DriveOptionUiModel(it.dir.path, it.label, it.dir.path, it == root) }
        }
        BrowserDriveBar(root.label, up, state::up, options, onSelect = { id ->
            state.roots.firstOrNull { it.dir.path == id }?.let(state::openRoot)
        })
        val crumbs = remember(dir, root) { directoryCrumbs(dir, root.dir) }
        DirectoryPath(crumbs, dir.absolutePath, Modifier.fillMaxWidth().padding(horizontal = 16.dp), state::open)
        HorizontalDivider(color = dividerColor())

        // Transition between loaded lists, keeping the previous directory visible during IO.
        var listing by remember(state, foldersOnly) { mutableStateOf<DirectoryListing?>(null) }
        LaunchedEffect(dir, root, foldersOnly) {
            val entries = withContext(Dispatchers.IO) {
                readFileEntries(dir, hideDots = true, foldersOnly = foldersOnly,
                    extensions = listOf("exe"), allowedRoot = root.dir)
            }
            listing = DirectoryListing(dir.absolutePath, root.dir, entries)
        }
        val shown = listing
        val ready = shown != null && shown.path == dir.absolutePath && shown.root == root.dir
        val list = Modifier.fillMaxWidth().weight(1f)
        if (shown == null) LoadingBody(list)
        else AnimatedDirectoryList(
            shown, list, selected = if (foldersOnly) null else selected.keys,
            emptyMessage = if (foldersOnly) R.string.ui_game_no_folders else R.string.ui_game_no_executables
        ) { entry ->
            if (active && ready && entry.file.parentFile == dir) {
                if (entry.isDirectory) state.open(entry.file)
                else if (selected.remove(entry.file) == null) selected[entry.file] = true
            }
        }
        ThemedDialogButton(
            if (foldersOnly) uiStr(R.string.ui_game_scan_folder) else uiStr(R.string.ui_game_review, selected.size),
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = rowDp(12, 4)),
            DialogButtonTone.Accent, enabled = if (foldersOnly) ready && shown?.entries != null else selected.isNotEmpty()
        ) {
            if (foldersOnly) scan(dir) else review(selected.keys.sortedBy { it.path })
        }
    }
}
