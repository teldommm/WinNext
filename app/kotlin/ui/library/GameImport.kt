package ui.library

import android.os.Environment
import androidx.activity.compose.BackHandler
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var leaving by remember { mutableStateOf(false) }
    fun choose(source: ImportSource) {
        if (leaving) return
        leaving = true
        scope.launch {
            try {
                if (!ThemeManager.reducedMotion) sheet.hide()
                close()
                open(source)
            } finally {
                leaving = false
            }
        }
    }
    ModalBottomSheet(
        onDismissRequest = { if (!leaving) close() },
        sheetState = sheet,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        DialogSystemBarsPolicy()
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)
                .padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(uiStr(R.string.ui_add_games), style = MaterialTheme.typography.headlineMedium)
            PreferenceGroup {
                ImportOption(TablerIcons.Search, uiStr(R.string.ui_game_search)) { choose(ImportSource.Automatic) }
                PreferenceDivider()
                ImportOption(TablerIcons.Folder, uiStr(R.string.ui_game_folder)) { choose(ImportSource.Folder) }
                PreferenceDivider()
                ImportOption(TablerIcons.File, uiStr(R.string.ui_game_file)) { choose(ImportSource.File) }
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

@Composable
internal fun GameStorageAccess(onBack: () -> Unit, content: @Composable () -> Unit) {
    val context = LocalContext.current
    var access by remember { mutableStateOf(hasStorageAccess()) }
    LifecycleResumeEffect(Unit) {
        access = hasStorageAccess()
        onPauseOrDispose { }
    }
    val granted = rememberInitialListFade(access)
    if (access) {
        Box(Modifier.fillMaxSize().then(granted)) { content() }
    } else {
        Column(Modifier.fillMaxSize()) {
            DetailHeader(uiStr(R.string.ui_add_games), onBack)
            Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(uiStr(R.string.ui_storage_access_required))
                ThemedDialogButton(uiStr(R.string.ui_grant_access), Modifier.fillMaxWidth(), DialogButtonTone.Accent) {
                    openStorageAccessSettings(context)
                }
            }
        }
    }
}

@Composable
internal fun GamePickerRoute(
    foldersOnly: Boolean, active: Boolean, onBack: () -> Unit, scan: (File) -> Unit, onAdded: () -> Unit
) {
    val activity = LocalContext.current.findActivity() as AppCompatActivity
    var pending by remember { mutableStateOf<File?>(null) }
    GameFileBrowser(foldersOnly, active && pending == null, onBack) { file ->
        if (active && pending == null) {
            if (foldersOnly) scan(file) else pending = file
        }
    }
    pending?.let { file ->
        ImportSelection(activity, listOf(file), dismiss = { pending = null }) { result ->
            pending = null
            if (result.added.isNotEmpty()) onAdded()
        }
    }
}

@Composable
internal fun GameImportRoute(
    folder: File?, active: Boolean, onBack: () -> Unit, onAdded: (Boolean) -> Unit
) {
    val activity = LocalContext.current.findActivity() as AppCompatActivity
    val selected = remember { mutableStateMapOf<File, Boolean>() }
    var results by remember { mutableStateOf(GameResults(emptyList(), false)) }
    var scanning by remember { mutableStateOf(true) }
    var location by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<List<File>>(emptyList()) }

    LaunchedEffect(active) {
        if (!active || !scanning) return@LaunchedEffect
        try {
            withContext(Dispatchers.IO) {
                val primary = Environment.getExternalStorageDirectory()
                val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                val volumes = if (folder == null) externalStorageRoots(activity) else emptyList()
                searchGames(folder, primary, downloads, volumes,
                    scanning = { root ->
                        val label = when (root) {
                            primary -> uiStr(R.string.ui_internal_storage)
                            downloads -> uiStr(R.string.steam_ui_downloads)
                            folder -> root.name
                            else -> uiStr(R.string.ui_external_storage_named, root.name)
                        }
                        withContext(Dispatchers.Main) { location = label }
                    },
                    publish = { batch ->
                        val next = mergeGameResults(results, batch)
                        withContext(Dispatchers.Main) { results = next }
                    }
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            results = results.copy(partial = true)
        }
        if (results.partial) WinToast.show(activity, R.string.ui_game_scan_partial)
        scanning = false
    }

    ImportResults(results, folder, scanning, location, selected, onBack) {
        if (active && !scanning && pending.isEmpty()) pending = selected.keys.sortedBy { it.path }
    }
    if (pending.isNotEmpty()) {
        ImportSelection(activity, pending, dismiss = { pending = emptyList() }) { result ->
            if (result.added.isNotEmpty()) {
                val imported = result.added.toHashSet()
                for (file in imported) selected.remove(file)
                if (selected.isNotEmpty()) results = results.without(imported)
                onAdded(selected.isEmpty())
            }
            pending = emptyList()
        }
    }
}

@Composable
private fun ImportSelection(
    activity: AppCompatActivity,
    files: List<File>,
    dismiss: () -> Unit,
    done: (GameShortcuts.Result) -> Unit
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
            val result = withContext(Dispatchers.IO) { GameShortcuts.add(activity, container, files) }
            val message = buildList {
                when (result.added.size) {
                    0 -> Unit
                    1 -> add(uiStr(R.string.ui_game_added_to_library))
                    else -> add(uiStr(R.string.ui_game_added_count, result.added.size))
                }
                result.error?.let { add(it.message ?: uiStr(R.string.ui_shortcut_save_failed)) }
            }
            WinToast.show(activity, message.joinToString("\n"))
            done(result)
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
        // GameStorageAccess stacks this above the picker or results during the write.
        BackHandler { }
        val slow by produceState(false, files, chosen) {
            delay(300)
            value = true
        }
        Box(Modifier.fillMaxSize().pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) awaitPointerEvent().changes.forEach { it.consume() }
            }
        }) {
            if (slow) WinZProgressBar(null, Modifier.fillMaxWidth().align(Alignment.BottomCenter))
        }
    }
}
