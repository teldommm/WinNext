package ui.filemanager

import ui.theme.preferenceEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.runtime.LaunchedEffect
import ui.theme.ThemeManager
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.resources.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import storage.windows.ExeIconExtractor
import ui.LandscapeScreenHeader
import ui.PortraitMainHeader
import ui.ShellChrome
import ui.formatBinarySize
import ui.library.LibraryImageCache
import ui.theme.DialogSystemBarsPolicy
import ui.theme.FadeInOnShow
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

// Icons the file manager shows for entries and for the drive header. The controller (Java) picks
// one by meaning; the actual graphic is resolved in painter() below, so Tabler vectors (all
// 24dp-grid, so sizes stay consistent) and the two app-specific drawables can be mixed.
enum class FileManagerIcon {
    FOLDER,            // directory row
    FILE,              // regular, non-executable file row
    WINE,              // executable row (until its own icon is extracted) + Drive C:
    INTERNAL_STORAGE,  // Drive D: and external volumes
    SYSTEM_DRIVE       // Drive Z:
}

@Composable
private fun FileManagerIcon.painter(): Painter = when (this) {
    FileManagerIcon.FOLDER -> rememberVectorPainter(TablerIcons.Folder)
    FileManagerIcon.FILE -> rememberVectorPainter(TablerIcons.FileDescription)
    FileManagerIcon.WINE -> painterResource(R.drawable.icon_wine)
    FileManagerIcon.INTERNAL_STORAGE -> rememberVectorPainter(TablerIcons.DeviceMobile)
    FileManagerIcon.SYSTEM_DRIVE -> rememberVectorPainter(TablerIcons.Database)
}

// One row in the file listing — a file or a folder in the current directory.
data class FileEntryUiModel(
    val path: String,
    val name: String,
    val isDirectory: Boolean,
    val isExecutable: Boolean,
    val sizeBytes: Long,
    val lastModified: Long,
    val icon: FileManagerIcon,
    // Absolute path to the cached extracted-icon PNG; only set for executables. FileIcon()
    // below extracts and decodes it lazily — only for rows Compose actually renders — so
    // opening a big folder doesn't kick off extraction for every .exe in it at once.
    val iconCachePath: String? = null
)

// One choice in the drive-selector sheet: Drive D:/C:/Z:, a discovered external volume, or the
// "Add External Storage" scan action (id == DRIVE_OPTION_SCAN_ID).
data class DriveOptionUiModel(
    val id: String,
    val title: String,
    val subtitle: String,
    val selected: Boolean
)

data class FileManagerModel(
    val currentPath: String,
    val crumbs: List<File>,
    val entries: List<FileEntryUiModel>,
    val readFailed: Boolean,
    val driveTitle: String,
    val driveIcon: FileManagerIcon,
    val driveOptions: List<DriveOptionUiModel>,
    val storageUsedText: String,
    val storagePercent: Int,
    val pasteVisible: Boolean
)

interface FileManagerCallbacks {
    fun onUpDir()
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

// Reserved DriveOptionUiModel id for the "Add External Storage / Scan again" row — it triggers a
// rescan rather than navigating anywhere, so the sheet is kept open after it's tapped.
const val DRIVE_OPTION_SCAN_ID = "scan"

// The File Manager screen. Hosted by MainShell through FileManagerRoute (FileManagerRoute.kt);
// the logic lives in FileManagerController.
@Composable
internal fun FileManagerScreen(model: FileManagerModel, callbacks: FileManagerCallbacks) {
    val configuration = LocalConfiguration.current
    val landscape = configuration.screenWidthDp > configuration.screenHeightDp
    var driveSheetOpen by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (landscape) {
            LandscapeScreenHeader(uiStr(R.string.ui_file_manager))
        } else {
            PortraitMainHeader(uiStr(R.string.ui_file_manager))
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 6.dp, end = 16.dp, top = 8.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = callbacks::onUpDir) {
                Icon(TablerIcons.ArrowLeft, uiStr(R.string.ui_up_directory), tint = MaterialTheme.colorScheme.onSurface)
            }
            Spacer(Modifier.width(4.dp))
            Surface(
                onClick = { driveSheetOpen = true },
                modifier = Modifier.fillMaxWidth(),
                shape = WinZShapes.Medium,
                color = MaterialTheme.colorScheme.surface,
                border = preferenceEdge()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(model.driveIcon.painter(), null, modifier = Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        model.driveTitle,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Icon(TablerIcons.ChevronDown, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        DrivePath(model, callbacks)

        HorizontalDivider(color = dividerColor())

        // In portrait MainShell's bottom nav floats over this tab; keep the paste button and the
        // last rows above it (File Manager used to be a detail screen in portrait, without the nav).
        val navClearance = if (landscape) 0.dp else ShellChrome.PortraitNavClearance
        Box(Modifier.weight(1f)) {
            // Entering another folder cross-fades the listing instead of swapping it. The key is the
            // path, so refreshes of the same folder (paste, delete, rename) update in place.
            AnimatedContent(
                targetState = model,
                modifier = Modifier.fillMaxSize(),
                transitionSpec = { fadeIn(WinZMotion.enter()) togetherWith fadeOut(WinZMotion.exit()) },
                contentKey = { it.currentPath },
                label = "folderListing"
            ) { shown ->
            if (shown.entries.isEmpty()) {
                FadeInOnShow {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(uiStr(if (shown.readFailed) R.string.ui_folder_is_not_accessible else R.string.ui_this_folder_is_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 92.dp + navClearance)
                ) {
                    items(shown.entries, key = { it.path }) { entry ->
                        // Rows slide into place when one is deleted, renamed or pasted.
                        Column(if (ThemeManager.reducedMotion) Modifier else Modifier.animateItem()) {
                            FileRow(entry = entry, callbacks = callbacks)
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 58.dp, end = 14.dp),
                                thickness = .5.dp,
                                color = dividerColor()
                            )
                        }
                    }
                }
            }
            }

            PasteFab(
                visible = model.pasteVisible,
                onClick = callbacks::onPasteClick,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(start = 18.dp, top = 18.dp, end = 18.dp, bottom = 18.dp + navClearance)
            )
        }
    }

    if (driveSheetOpen) {
        DriveSelectorSheet(
            options = model.driveOptions,
            onSelect = { id ->
                if (id != DRIVE_OPTION_SCAN_ID) driveSheetOpen = false
                callbacks.onDriveOptionSelected(id)
            },
            onDismiss = { driveSheetOpen = false }
        )
    }
}

@Composable
private fun DrivePath(model: FileManagerModel, callbacks: FileManagerCallbacks) {
    val scroll = rememberScrollState()
    LaunchedEffect(model.currentPath, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    val accent = controlAccentColor()
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(Modifier.horizontalScroll(scroll), verticalAlignment = Alignment.CenterVertically) {
            model.crumbs.forEachIndexed { index, dir ->
                val current = index == model.crumbs.lastIndex
                if (index > 0) Icon(TablerIcons.ChevronRight, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Box(
                    Modifier.clickable(enabled = !current) { callbacks.onOpenDirectory(dir.path) }
                        .padding(horizontal = 8.dp, vertical = 12.dp)
                ) {
                    if (index == 0) Icon(TablerIcons.FolderOpen, "Drive root", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    else Text(dir.name, style = MaterialTheme.typography.labelLarge,
                        color = if (current) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
            }
        }
        if (model.storageUsedText.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                WinZProgressBar(model.storagePercent / 100f, Modifier.weight(1f).height(4.dp))
                Text("${model.storagePercent}%", Modifier.padding(horizontal = 10.dp),
                    style = MaterialTheme.typography.labelMedium, color = accent)
                Text(model.storageUsedText, style = MaterialTheme.typography.bodySmall, maxLines = 1,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

// The file's action menu, anchored right on its row (same DropdownMenu/DropdownMenuItem
// technique as SettingChoice's audio-driver picker) rather than a full-screen dialog: tapping a
// file, or long-pressing any row, opens a small list right where it was tapped.
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileRow(entry: FileEntryUiModel, callbacks: FileManagerCallbacks) {
    var menuExpanded by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = {
                        if (entry.isDirectory) callbacks.onOpenDirectory(entry.path) else menuExpanded = true
                    },
                    onLongClick = { menuExpanded = true }
                )
                .padding(horizontal = 14.dp, vertical = if (ThemeManager.compact) 4.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(32.dp).background(MaterialTheme.colorScheme.onSurface.copy(alpha = .07f), WinZShapes.Small), contentAlignment = Alignment.Center) {
                FileIcon(entry, Modifier.size(if (entry.isExecutable) 24.dp else 19.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    entry.name,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    entryDetails(entry),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = { menuExpanded = true }) {
                Icon(TablerIcons.DotsVertical, "Actions for ${entry.name}", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        DropdownMenu(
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

// Mirrors FileManagerController's (formerly FileManagerFragment's) folderDetails()/fileDetails()/modifiedLabel() text
// formatting. Kept here rather than pushed from Java so it stays lazy: a folder's child count
// (directory entry count) is only read for rows Compose actually composes, matching the RecyclerView's
// original per-visible-item binding cost instead of paying it for the whole directory upfront.
@Composable
private fun entryDetails(entry: FileEntryUiModel): String {
    val dateText = remember(entry.lastModified) {
        if (entry.lastModified <= 0) "" else
            SimpleDateFormat("MMM d, yyyy  h:mm a", Locale.getDefault()).format(Date(entry.lastModified))
    }
    return if (entry.isDirectory) {
        "Folder" + (if (dateText.isEmpty()) "" else "  •  $dateText")
    } else {
        formatBinarySize(entry.sizeBytes, Locale.getDefault()) + (if (dateText.isEmpty()) "" else "  •  $dateText")
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
private val fileIconIo = Dispatchers.IO.limitedParallelism(1)

@Composable
private fun FileIcon(entry: FileEntryUiModel, modifier: Modifier = Modifier) {
    val cachePath = entry.iconCachePath
    if (entry.isExecutable && cachePath != null) {
        // Start from an already decoded icon (same cache as the Library) so rows that scroll back
        // into view, or a folder you return to, don't flash the generic file icon first.
        val iconKey = remember(cachePath) { LibraryImageCache.keyFor(cachePath) }
        val bitmap by produceState(LibraryImageCache.peek(iconKey), entry.path, cachePath) {
            value = withContext(fileIconIo) {
                val cacheFile = File(cachePath)
                if (!cacheFile.exists()) ExeIconExtractor.extractIcon(File(entry.path), cacheFile)
                LibraryImageCache.load(cacheFile.absolutePath)
            }
        }
        val loaded = bitmap
        if (loaded != null) {
            Image(loaded.asImageBitmap(), null, modifier = modifier)
            return
        }
    }
    Icon(
        entry.icon.painter(),
        null,
        modifier = modifier,
        tint = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DriveSelectorSheet(
    options: List<DriveOptionUiModel>,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp
    ) {
        DialogSystemBarsPolicy()
        val accent = controlAccentColor()
        Column(
            Modifier
                .fillMaxWidth()
                // Many drives don't fit a landscape phone's height: scroll instead of clipping.
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp)
                .padding(bottom = 20.dp)
        ) {
            options.forEach { option ->
                val isScan = option.id == DRIVE_OPTION_SCAN_ID
                Surface(
                    onClick = { onSelect(option.id) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = WinZShapes.Medium,
                    color = if (option.selected) accent.copy(alpha = 0.16f) else Color.Transparent
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isScan) {
                            Icon(
                                TablerIcons.Refresh,
                                null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(end = 12.dp)
                            )
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                option.title,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = if (option.selected) FontWeight.SemiBold else FontWeight.Medium,
                                color = when {
                                    option.selected -> accent
                                    isScan -> accent
                                    else -> MaterialTheme.colorScheme.onSurface
                                }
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
