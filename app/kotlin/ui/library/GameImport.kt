package ui.library

import android.os.Environment
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.resources.R
import container.Container
import container.ContainerManager
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ui.filemanager.FilePickerDialog
import ui.filemanager.GameShortcuts
import ui.filemanager.externalStorageRoots
import ui.filemanager.hasStorageAccess
import ui.filemanager.openStorageAccessSettings
import ui.theme.*
import ui.toast.WinToast
import ui.uiStr

private class SearchRequest(val folder: File?)

// A picker has its own overlay. Open the next dialog only after a successful pick.
@Composable
internal fun GameImportHost(activity: AppCompatActivity, controller: LibraryScreenController) {
    var menu by controller.addGamesMenu
    var search by remember { mutableStateOf<SearchRequest?>(null) }
    var pending by remember { mutableStateOf<List<File>>(emptyList()) }
    val selected = remember { mutableStateMapOf<File, Boolean>() }

    if (menu) {
        AddGamesSheet(
            close = { menu = false },
            automatic = { search = SearchRequest(null) },
            folder = {
                FilePickerDialog.showFolder(activity, uiStr(R.string.ui_game_folder), null) {
                    search = SearchRequest(it)
                }
            },
            file = { FilePickerDialog.showGameFile(activity) { pending = listOf(it) } }
        )
    }

    search?.let { request ->
        SearchDialog(activity, request, selected, visible = pending.isEmpty(), close = {
            search = null
            selected.clear()
        }) { pending = selected.keys.sortedBy { it.path } }
    }

    if (pending.isNotEmpty()) {
        ImportSelection(activity, pending, dismiss = { pending = emptyList() }) { added ->
            if (added.isNotEmpty()) {
                controller.libraryController.closeSearch()
                controller.loadShortcutsList()
            }
            // Keep the search and any failed choices available for a retry.
            for (file in added) selected.remove(file)
            if (selected.isEmpty()) search = null
            pending = emptyList()
        }
    }
}

@Composable
private fun AddGamesSheet(close: () -> Unit, automatic: () -> Unit, folder: () -> Unit, file: () -> Unit) {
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
                ImportOption(TablerIcons.Search, uiStr(R.string.ui_game_search)) { close(); automatic() }
                PreferenceDivider()
                ImportOption(TablerIcons.Folder, uiStr(R.string.ui_game_folder)) { close(); folder() }
                PreferenceDivider()
                ImportOption(TablerIcons.File, uiStr(R.string.ui_game_file)) { close(); file() }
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
private fun SearchDialog(
    activity: AppCompatActivity,
    request: SearchRequest,
    selected: MutableMap<File, Boolean>,
    visible: Boolean,
    close: () -> Unit,
    add: () -> Unit
) {
    val folder = request.folder
    var access by remember { mutableStateOf(hasStorageAccess()) }
    LifecycleResumeEffect(Unit) {
        access = hasStorageAccess()
        onPauseOrDispose { }
    }
    var location by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<GameResults?>(null) }
    val collapsed = remember { mutableStateMapOf<File, Boolean>() }
    val scroll = rememberLazyListState()
    LaunchedEffect(request, access) {
        if (!access || results != null) return@LaunchedEffect
        results = try {
            withContext(Dispatchers.IO) {
                val primary = Environment.getExternalStorageDirectory()
                val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                val volumes = if (folder == null) externalStorageRoots(activity) else emptyList()
                searchGames(folder, primary, downloads, volumes) { root ->
                    withContext(Dispatchers.Main) {
                        location = when (root) {
                            folder -> root.name
                            primary -> uiStr(R.string.ui_internal_storage)
                            downloads -> uiStr(R.string.steam_ui_downloads)
                            else -> uiStr(R.string.ui_external_storage_named, root.name)
                        }
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            GameResults(emptyList(), partial = true)
        }
    }
    if (!visible) return
    ThemedDialog(onDismissRequest = close, modifier = Modifier.heightIn(max = 620.dp)) {
        ThemedDialogTitle(uiStr(if (folder == null) R.string.ui_game_search else R.string.ui_game_folder))
        val found = results
        when {
            !access -> Text(uiStr(R.string.ui_storage_access_required))
            found == null -> {
                Text(uiStr(R.string.ui_game_scanning), style = MaterialTheme.typography.bodyLarge)
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 10.dp), color = controlAccentColor())
                Text(location, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else -> {
                if (found.partial) Text(uiStr(R.string.ui_game_scan_partial), style = MaterialTheme.typography.bodyMedium)
                if (found.groups.isEmpty() && !found.partial) Text(uiStr(R.string.ui_game_no_executables))
                LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), state = scroll) {
                    for (group in found.groups) {
                        val dir = group.directory
                        val folded = collapsed[dir] == true
                        item(key = dir.path) {
                            Row(
                                Modifier.fillMaxWidth().clickable { collapsed[dir] = !folded }
                                    .padding(vertical = rowDp(10, 6)),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                PreferenceIcon(TablerIcons.Folder)
                                Column(Modifier.weight(1f)) {
                                    Text(dir.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                    Text(dir.path, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text(group.executables.size.toString(), style = MaterialTheme.typography.labelMedium)
                                Icon(if (folded) TablerIcons.ChevronRight else TablerIcons.ChevronDown, null, Modifier.size(18.dp))
                            }
                        }
                        if (!folded) items(group.executables, key = { it.path }) { exe ->
                            val checked = exe in selected
                            Row(
                                Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox) {
                                    if (it) selected[exe] = true else selected.remove(exe)
                                }.heightIn(min = 48.dp).padding(start = 12.dp, end = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Checkbox(checked, onCheckedChange = null,
                                    colors = CheckboxDefaults.colors(checkedColor = controlAccentColor()))
                                Text(exe.relativeTo(dir).path, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(rowDp(12, 6)))
        val canPick = !found?.groups.isNullOrEmpty()
        ThemedDialogActionRow(single = access && !canPick) { button ->
            ThemedDialogButton(uiStr(R.string.cancel), button, onClick = close)
            if (!access) {
                ThemedDialogButton(uiStr(R.string.ui_grant_access), button, DialogButtonTone.Accent) {
                    openStorageAccessSettings(activity)
                }
            } else if (canPick) {
                ThemedDialogButton(uiStr(R.string.ui_game_add_selected, selected.size), button,
                    DialogButtonTone.Accent, enabled = selected.isNotEmpty(), onClick = add)
            }
        }
    }
}

@Composable
private fun ImportSelection(
    activity: AppCompatActivity,
    files: List<File>,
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
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 12.dp), color = controlAccentColor())
        }
    }
}
