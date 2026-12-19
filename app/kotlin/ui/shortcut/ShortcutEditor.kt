@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package ui.shortcut

import androidx.compose.ui.text.font.FontWeight
import androidx.activity.compose.BackHandler
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.resources.R
import components.content.ContentsManager
import container.Container
import container.ContainerManager
import container.SaveProfiles
import container.Shortcut
import container.ShortcutRelocation
import input.controls.InputControlsManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import platform.ApplicationTasks
import runtime.RuntimeSelection
import runtime.TranslatorPresets
import runtime.guest.GuestProcesses
import runtime.process.ShortcutCompanionProgram
import storage.saves.GameSaveManager
import storage.windows.NativeWindows
import ui.components.EditorCategoryLayout
import ui.components.editorCategoryLabel
import ui.components.loadEditorSoundFonts
import ui.filemanager.FileManagerController
import ui.filemanager.FilePickerDialog
import ui.library.HomeShortcuts
import ui.library.LibraryScreenController
import ui.session.XServerDisplayActivity
import ui.settings.DriverOption
import ui.settings.SettingsCatalog
import ui.settings.cachedWineRuntimeOptions
import ui.settings.initialSettingsCatalog
import ui.settings.installAdrenoDriver
import ui.settings.installRuntimeComponent
import ui.settings.loadSettingsCatalog
import ui.settings.loadWineRuntimeOptions
import ui.theme.CategoryNavEntry
import ui.theme.TablerIcons
import ui.toast.WinToast
import ui.uiStr
import java.io.File

private val saveProfileRenames = ApplicationTasks(1)

private data class ShortcutCategoryItem(val label: String, val icon: ImageVector)

@Composable
internal fun ShortcutEditor(
    activity: AppCompatActivity,
    shortcut: Shortcut,
    onShortcutsChanged: () -> Unit,
    close: () -> Unit,
    onMoved: ((String) -> Unit)? = null
) {
    val context: android.content.Context = activity
    val dialogView = LocalView.current
    var loaded by remember(shortcut.file.path) { mutableStateOf<Pair<ContentsManager, ShortcutEditorState>?>(null) }
    fun createState(contents: ContentsManager): ShortcutEditorState =
        ShortcutEditorState(context, shortcut, contents) { previous ->
            loaded = contents to createState(contents).apply {
                name = previous.name
                executablePath = previous.executablePath
                revision = previous.revision + 1
            }
        }
    LaunchedEffect(shortcut.file.path) {
        loaded = withContext(Dispatchers.IO) {
            val contents = ContentsManager(context).apply { syncContents() }
            contents to createState(contents)
        }
    }
    if (loaded == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }
    val (contents, state) = loaded ?: return
    val scope = rememberCoroutineScope()
    DisposableEffect(state) {
        onDispose { state.flushEnvironmentSave() }
    }
    val containers by produceState(emptyList<Container>(), context) {
        value = withContext(Dispatchers.IO) { ContainerManager(context).containers.toList() }
    }

    val runtimeOptions by produceState(cachedWineRuntimeOptions()) {
        value = loadWineRuntimeOptions(context)
    }
    fun environmentLabel(container: Container): String {
        val runtime = runtimeOptions.firstOrNull { it.id == container.wineVersion }?.label
            ?: container.wineVersion
        return "${container.name} · $runtime"
    }

    val screenEntries = remember { context.resources.getStringArray(R.array.screen_size_entries).toList() }
    val graphicsEntries = remember { context.resources.getStringArray(R.array.graphics_driver_entries).toList() }
    val audioEntries = remember { context.resources.getStringArray(R.array.audio_driver_entries).toList() }
    val wrapperEntries = remember { context.resources.getStringArray(R.array.dxwrapper_entries).toList() }
    val localeEntries = remember { listOf("Default") + context.resources.getStringArray(R.array.some_lc_all).toList() }
    val soundFonts by produceState(emptyList<String>()) {
        value = withContext(Dispatchers.IO) { loadEditorSoundFonts(context) }
    }
    val fexPresets by produceState(emptyMap<String, String>()) {
        value = withContext(Dispatchers.IO) { TranslatorPresets.FEXCORE.list(context).associate { it.id to it.name } }
    }
    val boxPresets by produceState(emptyMap<String, String>()) {
        value = withContext(Dispatchers.IO) { TranslatorPresets.BOX64.list(context).associate { it.id to it.name } }
    }
    val profiles by produceState(mapOf("0" to uiStr(R.string.ui_none)), context) {
        value = withContext(Dispatchers.IO) {
            linkedMapOf("0" to uiStr(R.string.ui_none)).apply {
                InputControlsManager(context).getProfiles(true).forEach { put(it.id.toString(), it.name) }
            }
        }
    }
    // Starts from the cached/local catalog so rows don't pop in (see initialSettingsCatalog).
    val catalog by produceState<SettingsCatalog?>(null, state.arm64, state.revision, state.dxvkVersion, state.vkd3dVersion, state.driverVersion) {
        value = withContext(Dispatchers.IO) { initialSettingsCatalog(
            context, state.arm64, state.dxvkVersion, state.vkd3dVersion,
            state.fexVersion, state.boxVersion, state.driverVersion
        ) }
        value = loadSettingsCatalog(
            context, state.arm64, state.dxvkVersion, state.vkd3dVersion,
            state.fexVersion, state.boxVersion, state.driverVersion
        )
    }

    fun installRuntime(type: String, version: String, done: (String) -> Unit) {
        val key = "$type:$version"
        if (key in state.installing) return
        state.installing = state.installing + key
        scope.launch {
            val outcome = installRuntimeComponent(context, type, version)
            val installed = outcome.id
            if (installed == null) WinToast.show(context, outcome.failureText(uiStr(R.string.ui_unable_to_install, version)), Toast.LENGTH_SHORT, dialogView)
            else {
                withContext(Dispatchers.IO) { contents.syncContents() }
                done(installed)
                state.revision++
                WinToast.show(context, uiStr(R.string.ui_installed, version), Toast.LENGTH_SHORT, dialogView)
            }
            state.installing = state.installing - key
        }
    }

    fun installDriver(option: DriverOption) {
        val key = "driver:${option.remoteUrl ?: option.id}"
        if (key in state.installing) return
        state.installing = state.installing + key
        scope.launch {
            val outcome = installAdrenoDriver(context, option)
            val installed = outcome.id
            state.installing = state.installing - key
            if (installed == null) WinToast.show(context, outcome.failureText(uiStr(R.string.ui_unable_to_install, option.label)), Toast.LENGTH_SHORT, dialogView)
            else {
                state.driverVersion = installed
                state.graphics("version", installed)
                state.revision++
                WinToast.show(context, uiStr(R.string.ui_installed, option.label), Toast.LENGTH_SHORT, dialogView)
            }
        }
    }

    fun closeEditor() {
        if (!state.flushEnvironmentSave()) return
        val rename = renameShortcut(shortcut, state.name)
        if (rename is ShortcutRenameResult.Renamed) {
            // The save profile folder follows the shortcut's name (it is found by id, not by name).
            val newName = rename.newName
            val oldName = shortcut.name
            saveProfileRenames.launch {
                SaveProfiles.onShortcutRenamed(shortcut, newName)
                GameSaveManager.onShortcutRenamed(oldName, newName)
            }
        }
        onShortcutsChanged()
        close()
        when (rename) {
            is ShortcutRenameResult.Renamed ->
                WinToast.show(context, uiStr(R.string.ui_renamed_to, rename.newName), Toast.LENGTH_SHORT)
            ShortcutRenameResult.NameTaken ->
                WinToast.show(context, uiStr(R.string.ui_couldn_t_rename_that_name_is_already_used), Toast.LENGTH_LONG)
            ShortcutRenameResult.Failed ->
                WinToast.show(context, uiStr(R.string.ui_couldn_t_rename_the_shortcut), Toast.LENGTH_LONG)
            ShortcutRenameResult.Unchanged -> Unit
        }
    }

    BackHandler { closeEditor() }

    fun enterContainer() {
        if (!state.flushEnvironmentSave()) return
        activity.startActivity(Intent(activity, XServerDisplayActivity::class.java).putExtra("container_id", state.container.id))
    }

    fun changeExecutable(companion: Boolean) {
        val container = state.container
        val driveC = File(container.rootDir, ".wine/drive_c")
        val previous = state.companionExecutable.takeIf { companion && it.isNotEmpty() }
            ?.let { ShortcutCompanionProgram.resolveFile(driveC, it) }
        val startDir = previous?.parentFile ?: LibraryScreenController.resolveExeFile(shortcut)?.parentFile
        val pickerTitle = if (companion) R.string.ui_select_companion_executable else R.string.ui_select_game_executable
        FilePickerDialog.showExecutable(dialogView, uiStr(pickerTitle), startDir, driveC) { file ->
            if (!file.isFile || !file.canRead() || !file.extension.equals("exe", ignoreCase = true)) {
                WinToast.show(context, uiStr(pickerTitle), Toast.LENGTH_SHORT, dialogView)
                return@showExecutable
            }
            if (!GuestProcesses.acquireContainerEdit(container.id)) {
                WinToast.show(context, uiStr(R.string.ui_change_executable_busy), Toast.LENGTH_SHORT, dialogView)
                return@showExecutable
            }
            try {
                if (!state.flushEnvironmentSave()) return@showExecutable
                val path = runCatching {
                    val root = driveC.canonicalFile.toPath()
                    val target = file.canonicalFile.toPath()
                    if (target.startsWith(root)) "C:\\" + NativeWindows.dos(root.relativize(target).toString())
                    else file.absolutePath
                }.getOrNull()
                if (path == null || (companion && path.any { it in "\"<>|?*" || it.isISOControl() }) ||
                    !FileManagerController.ensureExternalStorageMapped(container, file)) {
                    WinToast.show(context, uiStr(R.string.ui_could_not_change_executable), Toast.LENGTH_LONG, dialogView)
                } else if (companion) {
                    state.selectCompanion(path)
                } else if (shortcut.setExecutablePath(path)) {
                    state.executablePath = path
                    onShortcutsChanged()
                } else {
                    WinToast.show(context, uiStr(R.string.ui_could_not_change_executable), Toast.LENGTH_LONG, dialogView)
                }
            } catch (error: java.io.IOException) {
                android.util.Log.w("ShortcutEditor", "Could not configure the executable drive", error)
                WinToast.show(context, uiStr(R.string.ui_could_not_change_executable), Toast.LENGTH_LONG, dialogView)
            } finally {
                GuestProcesses.releaseContainerEdit(container.id)
            }
        }
    }

    // Switches the game to another container (moves the shortcut; a copy is the Library's Clone).
    fun changeContainer(targetId: Int) {
        val target = containers.firstOrNull { it.id == targetId } ?: return
        if (target.id == state.container.id) return
        if (!state.flushEnvironmentSave()) return
        if (File(target.desktopDir, shortcut.file.name).exists()) {
            WinToast.show(context, uiStr(R.string.ui_already_has_a_shortcut_named, target.name, shortcut.name), Toast.LENGTH_LONG, dialogView)
            return
        }
        val wine = RuntimeSelection.wine(context, contents, target.wineVersion)
        val moved = shortcut.moveToContainer(target) { copy ->
            ShortcutRelocation.prepareMove(copy, target, wine)
        }
        if (moved == null) {
            WinToast.show(context, uiStr(R.string.ui_couldn_t_move_the_shortcut_to, target.name), Toast.LENGTH_LONG, dialogView)
            return
        }
        val relocated = Shortcut(target, moved)
        HomeShortcuts.onRelocated(context, relocated)
        onShortcutsChanged()
        close()
        WinToast.show(context, uiStr(R.string.ui_moved_to, target.name), Toast.LENGTH_SHORT)
        onMoved?.invoke(moved.path)
    }

    var category by remember { mutableStateOf("Launch") }
    val categories = listOf(
        ShortcutCategoryItem("Launch", TablerIcons.PlayerPlay),
        ShortcutCategoryItem("Overrides", TablerIcons.LayoutList),
        ShortcutCategoryItem("Graphics", TablerIcons.DeviceDesktop),
        ShortcutCategoryItem("Compatibility", TablerIcons.Adjustments),
        ShortcutCategoryItem("Audio", TablerIcons.Music),
        ShortcutCategoryItem("Input", TablerIcons.DeviceGamepad),
        ShortcutCategoryItem("Variables", TablerIcons.Terminal),
        ShortcutCategoryItem("Advanced", TablerIcons.Settings)
    )
    val landscape = LocalConfiguration.current.screenWidthDp > LocalConfiguration.current.screenHeightDp

    Scaffold(
        modifier = Modifier.fillMaxSize().imePadding(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(state.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold) },
                navigationIcon = { IconButton(onClick = ::closeEditor) { Icon(TablerIcons.ArrowLeft, uiStr(R.string.ui_back), tint = MaterialTheme.colorScheme.onBackground) } },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { padding ->
        EditorCategoryLayout(
            entries = categories.map {
                val label = if (it.label == "Overrides") "Overrides (${state.overrides.size})" else editorCategoryLabel(it.label)
                CategoryNavEntry(it.label, label, it.icon)
            },
            selected = category,
            onSelect = { category = it },
            landscape = landscape,
            title = uiStr(R.string.ui_shortcut_settings),
            padding = padding,
            landscapeBottomPadding = 16.dp,
            portraitBottomPadding = 18.dp
        ) { page ->
            key(state) {
                if (page == "Overrides") OverridesPage(state)
                else ShortcutCategory(
                    page, state, catalog, screenEntries, graphicsEntries, audioEntries,
                    wrapperEntries, localeEntries, soundFonts, fexPresets, boxPresets,
                    profiles, containers, ::environmentLabel, ::changeContainer, ::enterContainer, ::changeExecutable,
                    ::installRuntime, ::installDriver, context
                )
            }
        }
    }
}

private sealed class ShortcutRenameResult {
    object Unchanged : ShortcutRenameResult()
    object NameTaken : ShortcutRenameResult()
    object Failed : ShortcutRenameResult()
    class Renamed(val newName: String) : ShortcutRenameResult()
}

private fun renameShortcut(shortcut: Shortcut, requested: String): ShortcutRenameResult =
    GuestProcesses.withContainerEdits(shortcut.container.id) { renameWithinLease(shortcut, requested) }
        ?: ShortcutRenameResult.Failed

private fun renameWithinLease(shortcut: Shortcut, requested: String): ShortcutRenameResult {
    val clean = requested.trim().replace(Regex("[\\\\/:*?\"<>|]"), "_")
    if (clean.isBlank() || clean == shortcut.name) return ShortcutRenameResult.Unchanged

    val parent = shortcut.file.parentFile
    val oldName = shortcut.name
    val ext = shortcut.file.extension.takeIf { it.isNotBlank() } ?: "desktop"
    val target = File(parent, "$clean.$ext")
    if (target.exists()) return ShortcutRenameResult.NameTaken
    if (!shortcut.file.renameTo(target)) return ShortcutRenameResult.Failed
    shortcut.movePipelineCache(shortcut.container, target)

    val oldLink = File(parent, "$oldName.lnk")
    if (oldLink.isFile) {
        val newLink = File(parent, "$clean.lnk")
        if (!newLink.exists()) oldLink.renameTo(newLink)
    }
    return ShortcutRenameResult.Renamed(clean)
}
