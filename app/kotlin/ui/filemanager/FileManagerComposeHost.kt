package ui.filemanager

import ui.components.horizontalEdgeFade
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.text.rememberTextMeasurer


import ui.theme.RevealSection
import ui.theme.rowMotion
import ui.theme.rowDp
import androidx.compose.foundation.layout.Arrangement

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ui.theme.shortWindow
import app.resources.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import storage.windows.ExeIconExtractor
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.animation.Crossfade
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.ContentScale
import ui.theme.selectionFill
import ui.theme.selectionLabelColor
import storage.NativeFileIndex
import ui.shell.DetailHeader
import ui.formatBinarySize
import ui.library.LibraryImageCache
import ui.theme.DialogSystemBarsPolicy
import ui.theme.TablerIcons
import ui.theme.WinZMotion
import ui.theme.WinZProgressBar
import ui.theme.WinZShapes
import ui.theme.controlAccentColor
import ui.theme.destructiveListColor
import ui.theme.dividerColor
import ui.uiStr
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class DriveOptionUiModel(
    val id: String,
    val title: String,
    val subtitle: String,
    val selected: Boolean
)

data class FileManagerModel(
    val currentPath: String,
    val crumbs: List<File>,
    val entries: List<FileEntryUiModel>?,
    val driveTitle: String,
    val driveOptions: List<DriveOptionUiModel>,
    val storageUsedText: String,
    val storagePercent: Int,
    val pasteVisible: Boolean
)

interface FileManagerCallbacks {
    fun onUpDir()
    suspend fun externalDrives(): List<DriveOptionUiModel>
    fun onDriveOptionSelected(id: String)
    fun onOpenDirectory(path: String)
    fun onRunFile(path: String)
    fun onAddGame(path: String)
    fun onCopyFile(path: String)
    fun onCutFile(path: String)
    fun onRenameFile(path: String)
    fun onDeleteFile(path: String)
    fun onPasteClick()
}

// The File Manager screen. Hosted by MainShell through FileManagerRoute (FileManagerRoute.kt);
// the logic lives in FileManagerController.
@Composable
internal fun FileManagerScreen(model: FileManagerModel, callbacks: FileManagerCallbacks, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        DetailHeader(uiStr(R.string.ui_file_manager), onBack)

        BrowserDriveBar(model.driveTitle, model.crumbs.size > 1, callbacks::onUpDir,
            model.driveOptions, callbacks::onDriveOptionSelected, callbacks::externalDrives)
        DrivePath(model, callbacks)

        HorizontalDivider(color = dividerColor())

        Box(Modifier.weight(1f)) {
            AnimatedDirectoryList(
                DirectoryListing(model.currentPath, model.crumbs.firstOrNull(), model.entries),
                Modifier.fillMaxSize(), actions = callbacks
            ) { callbacks.onOpenDirectory(it.path) }

            PasteFab(
                visible = model.pasteVisible,
                onClick = callbacks::onPasteClick,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(start = 18.dp, top = 18.dp, end = 18.dp, bottom = 18.dp)
            )
        }
    }
}

@Composable
internal fun BrowserDriveBar(
    title: String, canGoUp: Boolean, onUp: () -> Unit,
    options: List<DriveOptionUiModel>, onSelect: (String) -> Unit,
    scanExternalDrives: (suspend () -> List<DriveOptionUiModel>)? = null
) {
    var driveSheetOpen by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 6.dp, end = 16.dp, top = 8.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        UpDirectoryButton(canGoUp, onUp)
        Surface(
            onClick = { driveSheetOpen = true },
            modifier = Modifier.weight(1f),
            shape = WinZShapes.Medium,
            color = MaterialTheme.colorScheme.surface
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = rowDp(12, 6)),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(TablerIcons.FolderOpen, null, tint = controlAccentColor())
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(TablerIcons.ChevronDown, uiStr(if (scanExternalDrives == null) R.string.ui_game_drive else R.string.ui_select_drive_or_scan_for_external_storage))
            }
        }
    }

    if (driveSheetOpen) {
        DriveSelectorSheet(
            scanExternalDrives = scanExternalDrives,
            options = options,
            onSelect = { id ->
                driveSheetOpen = false
                onSelect(id)
            },
            onDismiss = { driveSheetOpen = false }
        )
    }
}

@Composable
internal fun UpDirectoryButton(enabled: Boolean, onUp: () -> Unit) {
    IconButton(onClick = onUp, enabled = enabled) {
        Icon(TablerIcons.ArrowLeft, uiStr(R.string.ui_up_directory), Modifier.rotate(90f))
    }
}

@Composable
internal fun DirectoryPath(crumbs: List<File>, path: String, modifier: Modifier, onOpen: (File) -> Unit) {
    val scroll = rememberScrollState()
    LaunchedEffect(path, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    Row(modifier.horizontalEdgeFade(scroll).horizontalScroll(scroll), verticalAlignment = Alignment.CenterVertically) {
        if (crumbs.isEmpty()) Text(path, style = MaterialTheme.typography.labelLarge)
        crumbs.forEachIndexed { index, dir ->
            val current = index == crumbs.lastIndex
            if (index > 0) Icon(TablerIcons.ChevronRight, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Box(
                Modifier.clip(WinZShapes.Small).clickable(enabled = !current) { onOpen(dir) }
                    .padding(horizontal = 8.dp, vertical = 12.dp)
            ) {
                if (index == 0) Icon(TablerIcons.FolderOpen, dir.path, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                else Text(dir.name, style = MaterialTheme.typography.labelLarge,
                    color = if (current) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
    }
}

@Composable
private fun DrivePath(model: FileManagerModel, callbacks: FileManagerCallbacks) {
    val accent = controlAccentColor()
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        DirectoryPath(model.crumbs, model.currentPath, Modifier.fillMaxWidth()) { callbacks.onOpenDirectory(it.path) }
        if (model.storageUsedText.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                WinZProgressBar(model.storagePercent / 100f, Modifier.weight(1f).height(4.dp))
                Text(uiStr(R.string.ui_percent_value, model.storagePercent), Modifier.padding(horizontal = 10.dp),
                    style = MaterialTheme.typography.labelMedium, color = accent)
                Text(model.storageUsedText, style = MaterialTheme.typography.bodySmall, maxLines = 1,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

// Switching volumes or changing a filter has no direction.
internal fun AnimatedContentTransitionScope<*>.directoryTransition(
    from: String, to: String, sameRoot: Boolean
): ContentTransform {
    val direction = when {
        !sameRoot || from == to -> 0
        to.startsWith(from.trimEnd('/') + "/") -> 1
        from.startsWith(to.trimEnd('/') + "/") -> -1
        else -> 0
    }
    val duration = WinZMotion.DurationPill
    val enter = fadeIn(WinZMotion.enter())
    val exit = fadeOut(WinZMotion.exit())
    val transition = if (direction == 0) enter togetherWith exit else {
        (enter + slideInHorizontally(WinZMotion.standard(duration)) { direction * it / 8 }) togetherWith
            (exit + slideOutHorizontally(WinZMotion.standard(duration)) { -direction * it / 8 })
    }
    return transition.using(SizeTransform(clip = true) { _, _ -> WinZMotion.standard(duration) })
}

internal data class DirectoryListing(val path: String, val root: File?, val entries: List<FileEntryUiModel>?)

@Composable
internal fun AnimatedDirectoryList(
    listing: DirectoryListing,
    modifier: Modifier,
    folderCounts: Boolean = false,
    actions: FileManagerCallbacks? = null,
    emptyMessage: Int = R.string.ui_this_folder_is_empty,
    selected: Set<File>? = null,
    onOpen: (FileEntryUiModel) -> Unit
) {
    AnimatedContent(
        targetState = listing,
        modifier = modifier,
        transitionSpec = { directoryTransition(initialState.path, targetState.path, initialState.root == targetState.root) },
        contentKey = { it.path },
        label = "folderListing"
    ) { shown ->
        FileBrowserList(shown.entries, Modifier.fillMaxSize(), actions, emptyMessage, selected,
            fullScreen = true, folderCounts = folderCounts, onOpen = onOpen)
    }
}

@Composable
internal fun FileBrowserList(
    entries: List<FileEntryUiModel>?,
    modifier: Modifier,
    actions: FileManagerCallbacks? = null,
    emptyMessage: Int = R.string.ui_this_folder_is_empty,
    selected: Set<File>? = null,
    fullScreen: Boolean = false,
    folderCounts: Boolean = false,
    onOpen: (FileEntryUiModel) -> Unit
) {
    if (entries.isNullOrEmpty()) {
        Box(modifier.heightIn(min = 160.dp), contentAlignment = Alignment.Center) {
            Text(
                uiStr(if (entries == null) R.string.ui_folder_is_not_accessible else emptyMessage),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }
    val inset = if (fullScreen) 14.dp else 4.dp
    LazyColumn(modifier, contentPadding = PaddingValues(bottom = if (actions == null) 0.dp else 92.dp)) {
        items(entries, key = { it.path }) { entry ->
            Column(rowMotion()) {
                FileRow(entry, actions, onOpen, selected?.let { !entry.isDirectory && entry.file in it },
                    Modifier.padding(horizontal = inset, vertical = rowDp(10, 4)), folderCounts)
                HorizontalDivider(Modifier.padding(start = inset + 44.dp, end = inset), thickness = .5.dp, color = dividerColor())
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileRow(
    entry: FileEntryUiModel,
    callbacks: FileManagerCallbacks?,
    onOpen: (FileEntryUiModel) -> Unit,
    checked: Boolean?,
    padding: Modifier,
    folderCounts: Boolean
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val interaction = if (checked != null && !entry.isDirectory) {
        Modifier.selectionFill(checked).toggleable(checked, role = Role.Checkbox) { onOpen(entry) }
    } else if (callbacks == null) Modifier.clickable { onOpen(entry) }
    else Modifier.combinedClickable(
        onClick = { if (entry.isDirectory) onOpen(entry) else menuExpanded = true },
        onLongClick = { menuExpanded = true }
    )
    Box(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().then(interaction).heightIn(min = 48.dp).then(padding),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(32.dp).background(MaterialTheme.colorScheme.onSurface.copy(alpha = .07f), WinZShapes.Small), contentAlignment = Alignment.Center) {
                FileIcon(entry, Modifier.size(if (entry.isExecutable) 24.dp else 19.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    entry.name,
                    color = if (checked == null) MaterialTheme.colorScheme.onSurface else selectionLabelColor(checked),
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis
                )
                Spacer(Modifier.height(2.dp))
                if (folderCounts && entry.isDirectory) FolderDetails(entry) else EntryDetails(entry)
            }
            if (entry.isDirectory && (folderCounts || checked != null)) {
                Icon(TablerIcons.ChevronRight, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (callbacks != null) IconButton(onClick = { menuExpanded = true }) {
                Icon(TablerIcons.DotsVertical, uiStr(R.string.ui_actions_for, entry.name), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        if (callbacks != null) DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false },
            modifier = Modifier.widthIn(min = 200.dp, max = 320.dp),
            shape = WinZShapes.Medium,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            if (entry.isExecutable) {
                DropdownMenuItem(
                    text = { Text(uiStr(R.string.ui_run_open)) },
                    leadingIcon = { Icon(TablerIcons.PlayerPlay, null) },
                    onClick = { menuExpanded = false; callbacks.onRunFile(entry.path) }
                )
                DropdownMenuItem(
                    text = { Text(uiStr(R.string.ui_add_this_game)) },
                    leadingIcon = { Icon(TablerIcons.Plus, null) },
                    onClick = { menuExpanded = false; callbacks.onAddGame(entry.path) }
                )
            }
            DropdownMenuItem(
                text = { Text(uiStr(R.string.ui_copy)) },
                leadingIcon = { Icon(TablerIcons.Copy, null) },
                onClick = { menuExpanded = false; callbacks.onCopyFile(entry.path) }
            )
            DropdownMenuItem(
                text = { Text(uiStr(R.string.ui_cut_move)) },
                leadingIcon = { Icon(TablerIcons.Cut, null) },
                onClick = { menuExpanded = false; callbacks.onCutFile(entry.path) }
            )
            DropdownMenuItem(
                text = { Text(uiStr(R.string.ui_rename)) },
                leadingIcon = { Icon(TablerIcons.Pencil, null) },
                onClick = { menuExpanded = false; callbacks.onRenameFile(entry.path) }
            )
            DropdownMenuItem(
                text = { Text(uiStr(R.string.ui_delete), color = destructiveListColor()) },
                leadingIcon = {
                    Icon(TablerIcons.Trash, null, tint = destructiveListColor())
                },
                onClick = { menuExpanded = false; callbacks.onDeleteFile(entry.path) }
            )
        }
    }
}

@Composable
private fun EntryDetails(entry: FileEntryUiModel) {
    val short = shortWindow()
    val locale = Locale.getDefault()
    val prefix = if (entry.isDirectory) uiStr(R.string.ui_folder) else formatBinarySize(entry.sizeBytes, locale)
    val style = MaterialTheme.typography.bodySmall
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val details = remember(entry.lastModified, prefix, locale, style, measurer, constraints.maxWidth, short) {
            fun fits(text: String) = measurer.measure(text, style = style, softWrap = false).size.width <= constraints.maxWidth
            fun date(pattern: String) = SimpleDateFormat(pattern, locale).format(Date(entry.lastModified))
            if (entry.lastModified <= 0) prefix else {
                val full = if (short) null else "$prefix  •  " + date("MMM d, yyyy  h:mm a")
                if (full != null && fits(full)) full else {
                    val compact = date("dd.MM.yyyy HH:mm")
                    val combined = "$prefix  •  $compact"
                    if (entry.isDirectory && !fits(combined)) compact else combined
                }
            }
        }
        Text(details, style = style, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
private val fileIconIo = Dispatchers.IO.limitedParallelism(1)

@Composable
private fun FolderDetails(entry: FileEntryUiModel) {
    // Only inspect visible folders, one level deep. A count of zero says nothing about deeper builds.
    val count by produceState<Int?>(null, entry.path, entry.lastModified) {
        value = withContext(folderCountIo) {
            NativeFileIndex.endingIn(entry.file, ".exe")?.count { !it.name.startsWith('.') && it.isFile }
        }
    }
    val total = count ?: 0
    Crossfade(total, animationSpec = WinZMotion.standard(), label = "folderFiles") { n ->
        Text(when (n) {
            0 -> uiStr(R.string.ui_folder)
            1 -> uiStr(R.string.ui_game_one_exe)
            else -> uiStr(R.string.ui_game_exe_count, n)
        }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private val folderCountIo = Dispatchers.IO.limitedParallelism(2)

@Composable
internal fun ExecutableArtwork(
    file: File, modifier: Modifier, cachePath: String? = null, cover: File? = null,
    onCachePath: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val known = cover?.path ?: cachePath
    val initial = remember(known) { LibraryImageCache.peek(LibraryImageCache.keyFor(known)) }
    val bitmap by produceState(initial, file, cachePath, cover) {
        val custom = cover?.let { withContext(Dispatchers.IO) { LibraryImageCache.load(it.path) } }
        if (custom != null) {
            value = custom
            return@produceState
        }
        val path = cachePath ?: withContext(fileIconIo) {
            fileIconPaths(context)(file, file.length(), file.lastModified())
        }.also(onCachePath)
        value = withContext(fileIconIo) {
            val cached = File(path)
            if (!cached.isFile) ExeIconExtractor.extractIcon(file, cached)
            LibraryImageCache.load(path)
        }
    }
    Crossfade(targetState = bitmap, modifier = modifier, animationSpec = WinZMotion.enter(WinZMotion.DurationS),
        label = "executableArtwork") { image ->
        if (image != null) {
            Image(image.asImageBitmap(), null, Modifier.fillMaxSize(),
                contentScale = if (cover == null) ContentScale.Fit else ContentScale.Crop)
        } else {
            Icon(painterResource(R.drawable.icon_wine), null, Modifier.fillMaxSize(),
                tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun FileIcon(entry: FileEntryUiModel, modifier: Modifier = Modifier) {
    if (entry.isExecutable && entry.iconCachePath != null) {
        ExecutableArtwork(entry.file, modifier, entry.iconCachePath)
        return
    }
    Icon(
        when {
            entry.isDirectory -> rememberVectorPainter(TablerIcons.Folder)
            entry.isExecutable -> painterResource(R.drawable.icon_wine)
            else -> rememberVectorPainter(TablerIcons.FileDescription)
        },
        null, modifier, tint = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DriveSelectorSheet(
    scanExternalDrives: (suspend () -> List<DriveOptionUiModel>)?,
    options: List<DriveOptionUiModel>,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var externalOptions by remember { mutableStateOf(emptyList<DriveOptionUiModel>()) }
    val scope = rememberCoroutineScope()
    var scanning by remember { mutableStateOf(false) }
    var hasScanned by remember { mutableStateOf(false) }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp
    ) {
        DialogSystemBarsPolicy()
        Column(
            Modifier
                .fillMaxWidth()
                // Many drives don't fit a landscape phone's height: scroll instead of clipping.
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp)
                .padding(bottom = 20.dp)
        ) {
            options.forEach { DriveRow(it, onSelect) }
            RevealSection(visible = externalOptions.isNotEmpty()) {
                externalOptions.forEach { DriveRow(it, onSelect) }
            }
            if (scanExternalDrives == null) return@Column
            val hint = when {
                scanning -> uiStr(R.string.loading)
                !hasScanned -> uiStr(R.string.ui_find_sd_card_or_usb_storage)
                externalOptions.isEmpty() -> uiStr(R.string.ui_no_external_storage_found) + " · " + uiStr(R.string.ui_scan_again)
                else -> uiStr(R.string.ui_scan_again)
            }
            Surface(
                onClick = {
                    if (!scanning) {
                        scanning = true
                        scope.launch {
                            try {
                                externalOptions = scanExternalDrives()
                                hasScanned = true
                            } finally {
                                scanning = false
                            }
                        }
                    }
                },
                enabled = !scanning,
                modifier = Modifier.fillMaxWidth(),
                shape = WinZShapes.Medium,
                color = Color.Transparent
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = rowDp(13, 7)),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(TablerIcons.Refresh, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Column(Modifier.weight(1f)) {
                        Text(
                            uiStr(R.string.ui_add_external_storage),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            color = controlAccentColor()
                        )
                        Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun DriveRow(option: DriveOptionUiModel, onSelect: (String) -> Unit) {
    val accent = controlAccentColor()
    Surface(
        onClick = { onSelect(option.id) },
        modifier = Modifier.fillMaxWidth(),
        shape = WinZShapes.Medium,
        color = Color.Transparent
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = rowDp(13, 7)),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    option.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (option.selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (option.selected) accent else MaterialTheme.colorScheme.onSurface
                )
                if (option.subtitle.isNotEmpty()) {
                    Text(
                        option.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (option.selected) Icon(TablerIcons.Check, null, tint = accent)
        }
    }
}

// The paste button pops in (and out) instead of appearing at once.
@Composable
private fun PasteFab(visible: Boolean, onClick: () -> Unit, modifier: Modifier) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(WinZMotion.enter()) + scaleIn(WinZMotion.enter(), initialScale = 0.7f),
        exit = fadeOut(WinZMotion.exit()) + scaleOut(WinZMotion.exit(), targetScale = 0.7f)
    ) {
        FloatingActionButton(
            onClick = onClick,
            containerColor = controlAccentColor(),
            contentColor = MaterialTheme.colorScheme.onPrimary
        ) {
            Icon(TablerIcons.Clipboard, uiStr(R.string.ui_paste))
        }
    }
}
