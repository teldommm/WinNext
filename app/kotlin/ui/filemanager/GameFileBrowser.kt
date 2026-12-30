package ui.filemanager

import androidx.appcompat.app.AppCompatActivity
import container.ContainerManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import kotlinx.coroutines.delay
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
    selected: MutableMap<File, Boolean>, review: (File?) -> Unit
) {
    val activity = LocalContext.current.findActivity() as AppCompatActivity
    val drives = remember(activity) { BrowserDrives(activity) }
    var manager by remember { mutableStateOf<ContainerManager?>(null) }
    var browser by remember { mutableStateOf<FilePickerState?>(null) }
    var owner by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(activity) {
        val primary = PickerRoot(uiStr(R.string.ui_drive_d), drives.primary)
        val (containers, initial) = withContext(Dispatchers.IO) {
            ContainerManager(activity) to FilePickerState(listOf(primary), drives.downloadsOrPrimary())
        }
        manager = containers
        browser = initial
    }
    Column(Modifier.fillMaxSize()) {
        DetailHeader(uiStr(if (foldersOnly) R.string.ui_game_folder else R.string.ui_game_file), onBack)
        val controls = rememberInitialListFade(browser != null)
        val state = browser
        if (state == null) {
            LoadingBody()
            return@Column
        }
        Column(Modifier.fillMaxSize().then(controls)) {
            val dir = state.dir
            val root = state.root
            val up = remember(dir, root) { state.canGoUp() }
            BackHandler(enabled = active && up) { state.up() }
            val options = remember(owner, root) { drives.options(owner, root.dir) }
            BrowserDriveBar(root.label, up, state::up, options, onSelect = { id ->
                if (active) drives.select(id, checkNotNull(manager)) { start, drive, container ->
                    val title = when (id) {
                        "D" -> uiStr(R.string.ui_drive_d)
                        "C" -> uiStr(R.string.ui_drive_c_owner, checkNotNull(container))
                        "Z" -> uiStr(R.string.ui_drive_z)
                        else -> uiStr(R.string.ui_external_storage_named, drive.name)
                    }
                    owner = container
                    browser = FilePickerState(listOf(PickerRoot(title, drive)), start)
                }
            }, scanExternalDrives = { drives.external(root.dir) })
            val crumbs = remember(dir, root) { directoryCrumbs(dir, root.dir) }
            DirectoryPath(crumbs, dir.absolutePath, Modifier.fillMaxWidth().padding(horizontal = 16.dp), state::open)

            // Transition between loaded lists, keeping the previous directory visible during IO.
            var listing by remember(foldersOnly) { mutableStateOf<DirectoryListing?>(null) }
            LaunchedEffect(dir, root, foldersOnly) {
                val entries = withContext(Dispatchers.IO) {
                    readFileEntries(dir, hideDots = true, foldersOnly = foldersOnly,
                        extensions = listOf("exe"), allowedRoot = root.dir,
                        iconCachePath = if (foldersOnly) null else fileIconPaths(activity))
                }
                listing = DirectoryListing(dir.absolutePath, root.dir, entries)
            }
            val shown = listing
            val ready = shown != null && shown.path == dir.absolutePath && shown.root == root.dir
            // A tap during IO belongs only to this path. Navigating away cancels it.
            var requested by remember(dir, root) { mutableStateOf(false) }
            LaunchedEffect(ready, active, requested) {
                if (requested && (!active || ready)) {
                    requested = false
                    if (active && shown?.entries != null && state.dir == dir && state.root == root) review(dir)
                }
            }
            val slow by produceState(false, dir, root, ready) {
                value = false
                if (!ready) {
                    delay(220)
                    value = true
                }
            }
            Box(Modifier.fillMaxWidth().height(4.dp)) {
                HorizontalDivider(color = dividerColor())
                androidx.compose.animation.AnimatedVisibility(visible = slow, enter = fadeIn(WinZMotion.enter()), exit = fadeOut(WinZMotion.exit())) {
                    WinZProgressBar(null)
                }
            }
            val fade = rememberInitialListFade(shown != null)
            val list = Modifier.fillMaxWidth().weight(1f)
            if (shown == null) LoadingBody(list)
            else AnimatedDirectoryList(
                shown, list.then(fade), folderCounts = foldersOnly, selected = if (foldersOnly) null else selected.keys,
                emptyMessage = if (foldersOnly) R.string.ui_game_no_folders else R.string.ui_game_no_executables
            ) { entry ->
                if (active && ready && entry.file.parentFile == dir) {
                    if (entry.isDirectory) state.open(entry.file)
                    else if (selected.remove(entry.file) == null) selected[entry.file] = true
                }
            }
            ThemedDialogButton(
                if (foldersOnly) uiStr(R.string.ui_game_scan_folder) else uiStr(R.string.ui_game_review, selected.size),
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = rowDp(12, 4)),
                DialogButtonTone.Accent, enabled = if (foldersOnly) !ready || shown?.entries != null else selected.isNotEmpty()
            ) {
                if (active) {
                    if (foldersOnly) requested = true else review(null)
                }
            }
        }
    }
}
