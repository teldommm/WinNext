package ui.library

import android.os.Environment
import androidx.activity.compose.BackHandler
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.resources.R
import container.Container
import container.ContainerManager
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ui.filemanager.GameFileBrowser
import ui.filemanager.GameShortcuts
import ui.filemanager.externalStorageRoots
import ui.filemanager.hasStorageAccess
import ui.filemanager.openStorageAccessSettings
import ui.shell.DetailHeader
import ui.theme.*
import ui.toast.WinToast
import ui.uiStr

internal enum class ImportSource { Automatic, Folder, File }

@Composable
internal fun AddGamesSheet(close: () -> Unit, open: (ImportSource) -> Unit) {
    ModalBottomSheet(
        onDismissRequest = close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        DialogSystemBarsPolicy()
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)
                .padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(uiStr(R.string.ui_add_games), style = MaterialTheme.typography.headlineMedium)
            PreferenceGroup {
                ImportOption(TablerIcons.Search, uiStr(R.string.ui_game_search)) { close(); open(ImportSource.Automatic) }
                PreferenceDivider()
                ImportOption(TablerIcons.Folder, uiStr(R.string.ui_game_folder)) { close(); open(ImportSource.Folder) }
                PreferenceDivider()
                ImportOption(TablerIcons.File, uiStr(R.string.ui_game_file)) { close(); open(ImportSource.File) }
            }
        }
    }
}

@Composable
private fun ImportOption(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 48.dp)
            .padding(horizontal = 14.dp, vertical = rowDp(12, 7)),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        PreferenceIcon(icon)
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Icon(TablerIcons.ChevronRight, null, Modifier.size(17.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private class Scan(val folder: File?)

@Composable
internal fun GameImportRoute(
    source: ImportSource, artwork: List<String>, active: Boolean, onBack: () -> Unit, onAdded: () -> Unit
) {
    val activity = LocalContext.current.findActivity() as AppCompatActivity
    var access by remember { mutableStateOf(hasStorageAccess()) }
    LifecycleResumeEffect(Unit) {
        access = hasStorageAccess()
        onPauseOrDispose { }
    }
    var browser by remember { mutableStateOf(source.takeUnless { it == ImportSource.Automatic }) }
    var scan by remember { mutableStateOf(if (browser == null) Scan(null) else null) }
    var results by remember { mutableStateOf<GameResults?>(null) }
    val selected = remember { mutableStateMapOf<File, Boolean>() }
    val covers = remember { mutableStateMapOf<File, File>() }
    val scroll = rememberLazyListState()
    var pending by remember { mutableStateOf<List<File>>(emptyList()) }

    fun back() {
        when {
            pending.isNotEmpty() -> Unit
            results != null && browser != null -> browser = null
            results != null && scan != null -> scan = null
            else -> onBack()
        }
    }
    BackHandler(enabled = active) { back() }
    val browsing = browser
    val request = scan
    when {
        !access -> Column(Modifier.fillMaxSize()) {
            DetailHeader(uiStr(R.string.ui_add_games), onBack)
            Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(uiStr(R.string.ui_storage_access_required))
                ThemedDialogButton(uiStr(R.string.ui_grant_access), Modifier.fillMaxWidth(), DialogButtonTone.Accent) {
                    openStorageAccessSettings(activity)
                }
            }
        }
        browsing != null -> GameFileBrowser(
            foldersOnly = browsing == ImportSource.Folder,
            active = active, onBack = ::back,
            scan = { folder -> browser = null; scan = Scan(folder) },
            review = { files ->
                browser = null
                results = mergeGameResults(results, GameResults(files, false))
                files.forEach { selected[it] = true }
            }
        )
        request != null -> key(request) {
            ScanGames(request.folder, artwork, active, ::back) { found ->
                val previous = results
                val merged = mergeGameResults(previous, found)
                if (previous != null) {
                    // A second search can land inside a long list, including a folder already scanned.
                    val first = found.files.firstOrNull()
                    if (first != null) scroll.requestScrollToItem(merged.files.indexOf(first) + 1)
                    else WinToast.show(activity, if (found.partial) R.string.ui_game_scan_partial else R.string.ui_game_no_executables)
                }
                results = merged
                scan = null
            }
        }
        else -> ImportResults(
            checkNotNull(results), selected, covers, scroll, onBack, manual = source == ImportSource.File,
            browse = { browser = ImportSource.Folder },
            add = { pending = selected.keys.sortedBy { it.path } }
        )
    }

    if (pending.isNotEmpty()) {
        ImportSelection(activity, pending, covers.toMap(), dismiss = { pending = emptyList() }) { added ->
            if (added.isNotEmpty()) {
                onAdded()
                val imported = added.toHashSet()
                for (file in imported) { selected.remove(file); covers.remove(file) }
                if (selected.isEmpty()) onBack()
                else results = results?.without(imported)
            }
            pending = emptyList()
        }
    }
}

@Composable
private fun ScanGames(
    folder: File?, artwork: List<String>, active: Boolean, cancel: () -> Unit, done: (GameResults) -> Unit
) {
    val context = LocalContext.current
    var steps by remember { mutableStateOf<List<String>>(emptyList()) }
    var current by remember { mutableIntStateOf(0) }
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        val found = try {
            withContext(Dispatchers.IO) {
                val primary = Environment.getExternalStorageDirectory()
                val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                val volumes = if (folder == null) externalStorageRoots(context) else emptyList()
                val roots = scanLocations(folder, primary, downloads.takeIf { it.isDirectory }, volumes)
                val labels = roots.map { root ->
                    when (root) {
                        primary -> uiStr(R.string.ui_internal_storage)
                        downloads -> uiStr(R.string.steam_ui_downloads)
                        folder -> root.name
                        else -> uiStr(R.string.ui_external_storage_named, root.name)
                    }
                }
                withContext(Dispatchers.Main) { steps = labels }
                searchGames(folder, primary, downloads, volumes) { root ->
                    withContext(Dispatchers.Main) { current = roots.indexOf(root).coerceAtLeast(0) }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            GameResults(emptyList(), partial = true)
        }
        done(found)
    }
    ScanProgress(artwork, steps, current, cancel)
}

@Composable
private fun ImportSelection(
    activity: AppCompatActivity,
    files: List<File>,
    covers: Map<File, File>,
    dismiss: () -> Unit,
    done: (List<File>) -> Unit
) {
    var choices by remember { mutableStateOf<List<Container>>(emptyList()) }
    var chosen by remember { mutableStateOf<Container?>(null) }
    LaunchedEffect(files, chosen) {
        try {
            val container = chosen ?: withContext(Dispatchers.IO) { ContainerManager(activity).containers }.let {
                when (it.size) {
                    0 -> {
                        WinToast.show(activity, R.string.ui_create_a_container_first)
                        dismiss()
                        return@LaunchedEffect
                    }
                    1 -> it.single()
                    else -> {
                        choices = it
                        return@LaunchedEffect
                    }
                }
            }
            val result = withContext(Dispatchers.IO) { GameShortcuts.add(activity, container, files, covers) }
            val message = buildList {
                when (result.added.size) {
                    0 -> Unit
                    1 -> add(uiStr(R.string.ui_game_added_to_library))
                    else -> add(uiStr(R.string.ui_game_added_count, result.added.size))
                }
                result.error?.let { add(it.message ?: uiStr(R.string.ui_shortcut_save_failed)) }
            }
            WinToast.show(activity, message.joinToString("\n"))
            done(result.added)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            WinToast.show(activity, error.message ?: uiStr(R.string.ui_shortcut_save_failed))
            dismiss()
        }
    }
    if (choices.isNotEmpty() && chosen == null) {
        ThemedDialog(onDismissRequest = dismiss) {
            ThemedDialogTitle(uiStr(R.string.ui_select_container))
            LazyColumn(Modifier.weight(1f, fill = false)) {
                items(choices, key = { it.id }) { container ->
                    PreferenceValue(container.name, indicator = TablerIcons.ChevronRight) { chosen = container }
                }
            }
            ThemedDialogButton(uiStr(R.string.cancel), Modifier.fillMaxWidth(), onClick = dismiss)
        }
    } else {
        ThemedDialog(onDismissRequest = {}) {
            Text(uiStr(R.string.ui_game_importing))
            WinZProgressBar(null, Modifier.fillMaxWidth().padding(top = 12.dp))
        }
    }
}
