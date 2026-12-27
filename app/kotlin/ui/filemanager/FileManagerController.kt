package ui.filemanager

import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import ui.uiStr
import android.content.Intent
import android.os.Environment
import android.os.StatFs
import android.text.format.Formatter
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.resources.R
import components.ImageFs
import container.Container
import container.ContainerManager
import container.NativeShortcut
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt
import platform.ScreenTasks
import runtime.guest.GuestProcesses
import runtime.wine.WineUtils
import steam.artwork.ArtworkRepository
import storage.FileTransfer
import storage.FileUtils
import storage.windows.ExeIconExtractor
import ui.ThemedAlertHost
import ui.ThemedProgressHost
import ui.formatBinarySize
import ui.session.XServerDisplayActivity
import ui.toast.WinToast

class FileManagerController(
    private val activity: AppCompatActivity,
) {
    internal var model by mutableStateOf<FileManagerModel?>(null)
        private set

    private class ClipboardEntry(val file: File, val move: Boolean)

    private lateinit var containerManager: ContainerManager
    private lateinit var currentDir: File
    private lateinit var currentDriveRoot: File
    private var discoveredExternalStorageRoots: List<File>? = null
    private var clipboard: ClipboardEntry? = null
    private var tasks: ScreenTasks? = null
    private var progressOverlay: View? = null

    fun setActive(active: Boolean) {
        if (active) {
            if (tasks == null) tasks = ScreenTasks(activity)
        } else {
            tasks?.cancel()
            tasks = null
            dismissProgressDialog()
        }
    }

    // Publish a complete snapshot on the UI thread. Leaving the route cancels
    // the caller before a late directory scan can overwrite a newer selection.
    suspend fun refresh(directory: File?) {
        val previous = if (::currentDir.isInitialized) currentDir else null
        val previousRoot = if (::currentDriveRoot.isInitialized) currentDriveRoot else null
        val roots = discoveredExternalStorageRoots
        val canPaste = clipboard != null
        val manager = withContext(Dispatchers.IO) { ContainerManager(activity) }
        val (dir, root, snapshot) = withContext(Dispatchers.IO) {
            val requested = directory?.takeIf(File::isDirectory)
            val dir = requested ?: previous?.takeIf(File::isDirectory) ?: downloadsOrPrimary()
            val root = if (requested == null && dir == previous && previousRoot != null) previousRoot
                else inferDriveRoot(dir)
            Triple(dir, root, buildModel(dir, root, manager, roots, canPaste))
        }
        containerManager = manager
        currentDir = dir
        currentDriveRoot = root
        model = snapshot
    }

    fun createCallbacks(): FileManagerCallbacks = object : FileManagerCallbacks {
        override fun onUpDir() = navigateUp()
        override fun onDriveOptionSelected(id: String) = handleDriveOptionSelected(id)
        override fun onOpenDirectory(path: String) = loadDirectory(File(path))

        override fun onRunFile(path: String) {
            selectContainer { runFileDirectly(File(path), it) }
        }

        override fun onAddGame(path: String) {
            selectContainer { createShortcutDirectly(File(path), it) }
        }

        override fun onCopyFile(path: String) = copyToClipboard(File(path), move = false)
        override fun onCutFile(path: String) = copyToClipboard(File(path), move = true)
        override fun onRenameFile(path: String) = renameFile(File(path))
        override fun onDeleteFile(path: String) = confirmDelete(File(path))
        override fun onPasteClick() = startPasteOperation()
    }

    private fun pushState() {
        if (tasks != null) model = buildModel(currentDir, currentDriveRoot, containerManager,
            discoveredExternalStorageRoots, clipboard != null)
    }

    private fun buildModel(
        currentDir: File,
        currentDriveRoot: File,
        containerManager: ContainerManager,
        roots: List<File>?,
        canPaste: Boolean
    ): FileManagerModel {
        val path = currentDir.absolutePath
        val normalized = canonicalPath(currentDriveRoot)
        val owner = if (normalized.endsWith(WINE_DRIVE_C)) containerManager.containers.firstOrNull {
            canonicalPath(File(it.rootDir, ".wine/drive_c")) == normalized
        } else null
        val primary = canonicalPath(Environment.getExternalStorageDirectory())
        val driveTitle = when {
            owner != null -> uiStr(R.string.ui_drive_c_owner, owner.name)
            isWithin(normalized, primary) -> uiStr(R.string.ui_drive_d)
            normalized.startsWith("/storage/") && !normalized.startsWith("/storage/emulated") ->
                uiStr(R.string.ui_external_storage)
            else -> uiStr(R.string.ui_drive_z)
        }

        var storageUsedText = ""
        var storagePercent = 0
        if (currentDriveRoot.exists()) {
            try {
                val stat = StatFs(currentDriveRoot.absolutePath)
                val total = stat.totalBytes
                val used = (total - stat.availableBytes).coerceAtLeast(0)
                storagePercent = if (total > 0) ((used * 100f) / total).roundToInt().coerceAtMost(100) else 0
                val usedText = Formatter.formatShortFileSize(activity, used)
                val totalText = Formatter.formatShortFileSize(activity, total)
                storageUsedText = uiStr(R.string.steam_transfer_progress, usedText, totalText)
            } catch (_: Exception) {
                // Storage can disappear while the drive is selected.
            }
        }

        val entries = if (insideDrive(currentDir, currentDriveRoot)) readFileEntries(currentDir, iconCachePath = ::fileIconCachePath) else null
        val crumbs = directoryCrumbs(currentDir, currentDriveRoot)
        return FileManagerModel(
            path, crumbs, entries, driveTitle, buildDriveOptions(owner?.name, currentDriveRoot, roots),
            storageUsedText, storagePercent, canPaste && entries != null,
        )
    }

    private fun buildDriveOptions(owner: String?, currentDriveRoot: File, roots: List<File>?): List<DriveOptionUiModel> = buildList {
        val primary = Environment.getExternalStorageDirectory()
        add(DriveOptionUiModel("D", uiStr(R.string.ui_drive_d), uiStr(R.string.steam_ui_downloads), samePath(currentDriveRoot, primary)))
        add(DriveOptionUiModel("C", uiStr(R.string.ui_drive_c_label), owner ?: uiStr(R.string.ui_wine_system), owner != null))
        add(DriveOptionUiModel("Z", uiStr(R.string.ui_drive_z), uiStr(R.string.ui_rootfs), samePath(currentDriveRoot, imageFsDir)))
        roots?.forEach { external ->
            add(DriveOptionUiModel(external.absolutePath, uiStr(R.string.ui_external_storage), external.name, samePath(currentDriveRoot, external)))
        }
        val scanHint = if (roots == null) uiStr(R.string.ui_find_sd_card_or_usb_storage) else uiStr(R.string.ui_scan_again)
        add(DriveOptionUiModel(DRIVE_OPTION_SCAN_ID, uiStr(R.string.ui_add_external_storage), scanHint, false))
    }

    private fun handleDriveOptionSelected(id: String) {
        when (id) {
            "D" -> openDrive(downloadsOrPrimary(), Environment.getExternalStorageDirectory())
            "C" -> handleDriveCSelection()
            "Z" -> {
                val root = imageFsDir
                if (root.exists()) openDrive(root, root) else toast(R.string.ui_rootfs_not_found)
            }
            DRIVE_OPTION_SCAN_ID -> {
                val roots = externalStorageRoots(activity)
                discoveredExternalStorageRoots = roots
                pushState()
                if (roots.isEmpty()) toast(R.string.ui_no_external_storage_found)
            }
            else -> File(id).let { openDrive(it, it) }
        }
    }

    private val imageFsDir: File get() = File(activity.filesDir, "imagefs")

    private fun openDrive(directory: File, driveRoot: File) {
        if (!insideDrive(directory, driveRoot) || !directory.isDirectory || !directory.canRead()) {
            toast(R.string.ui_storage_is_not_accessible)
            return
        }
        currentDriveRoot = driveRoot
        currentDir = directory
        pushState()
    }

    private fun inferDriveRoot(directory: File): File {
        val path = canonicalPath(directory)
        val primary = Environment.getExternalStorageDirectory()
        if (isWithin(path, canonicalPath(primary))) return primary

        val driveCIndex = path.indexOf(WINE_DRIVE_C)
        if (driveCIndex >= 0) return File(path.substring(0, driveCIndex + WINE_DRIVE_C.length))

        val volume = removableVolume(path)
        if (volume != null && volume.exists()) return volume

        val root = imageFsDir
        return if (isWithin(path, canonicalPath(root))) root else directory
    }

    private fun handleDriveCSelection() {
        val containers = containerManager.containers
        if (containers.isEmpty()) {
            ThemedAlertHost.info(activity, uiStr(R.string.ui_no_containers_title), uiStr(R.string.ui_you_need_to_create_a_container_first))
            return
        }
        chooseContainer(containers, uiStr(R.string.ui_select_container_drive_c), ::navigateToContainerDriveC)
    }

    private fun navigateToContainerDriveC(container: Container) {
        val driveC = File(container.rootDir, ".wine/drive_c")
        if (driveC.isDirectory && File(driveC, "windows").exists()) {
            openDrive(driveC, driveC)
            toast(R.string.ui_opened_c_drive, container.name)
        } else {
            ThemedAlertHost.info(
                activity, uiStr(R.string.ui_drive_c_not_initialized),
                uiStr(R.string.ui_missing_wine_drive, container.name),
            )
        }
    }

    private fun navigateUp() {
        val parent = currentDir.parentFile
        if (!samePath(currentDir, currentDriveRoot) && parent != null && parent.canRead() &&
            isWithin(canonicalPath(parent), canonicalPath(currentDriveRoot))
        ) {
            loadDirectory(parent)
        } else {
            toast(R.string.ui_drive_root_reached)
        }
    }

    private fun loadDirectory(dir: File) {
        if (!insideDrive(dir, currentDriveRoot) || !dir.isDirectory || !dir.canRead()) {
            toast(R.string.ui_folder_is_not_accessible)
            return
        }
        currentDir = dir
        pushState()
    }

    private fun selectContainer(action: (Container) -> Unit) {
        val containers = containerManager.containers
        if (containers.isEmpty()) {
            toast(R.string.ui_create_a_container_first)
            return
        }
        chooseContainer(containers, uiStr(R.string.ui_select_container), action)
    }

    private fun chooseContainer(containers: List<Container>, title: String, action: (Container) -> Unit) {
        if (containers.size == 1) {
            action(containers.single())
        } else {
            val items = containers.map { container ->
                ThemedAlertHost.ActionItem(container.name, { action(container) })
            }
            ThemedAlertHost.actions(activity, title, items)
        }
    }

    private fun getContainerWineHome(container: Container): String {
        val imageFsPath = canonicalPath(imageFsDir)
        val rootPath = canonicalPath(requireNotNull(container.rootDir))
        return if (isWithin(rootPath, imageFsPath)) {
            rootPath.substring(imageFsPath.length)
        } else {
            "/home/${ImageFs.USER}"
        }
    }

    private fun containerIdsFor(vararg files: File): IntArray {
        val home = File(imageFsDir, "home").absoluteFile.toPath().normalize()
        val userPrefix = "${ImageFs.USER}-"
        return files.asSequence().flatMap { file ->
            sequenceOf(file.absoluteFile.toPath().normalize(), File(canonicalPath(file)).toPath())
        }.mapNotNull { path ->
            if (!path.startsWith(home) || path == home) return@mapNotNull null
            home.relativize(path).getName(0).toString().takeIf { it.startsWith(userPrefix) }
                ?.removePrefix(userPrefix)?.toIntOrNull()?.takeIf { it > 0 }
        }.distinct().toList().toIntArray()
    }

    private fun runFileDirectly(file: File, container: Container) {
        var acquired = false
        try {
            if (!GuestProcesses.acquireContainerEdit(container.id)) {
                toast(R.string.ui_container_operation_busy)
                return
            }
            acquired = true
            if (!ensureExternalStorageMapped(container, file)) {
                WinToast.show(activity, uiStr(R.string.ui_no_free_drive_letter), Toast.LENGTH_LONG)
                return
            }

            val tempShortcut = File(activity.cacheDir, "temp_run-${container.id}.desktop")
            val winePrefix = getContainerWineHome(container) + "/.wine"
            val shortcut = NativeShortcut.create(file.name, winePrefix, file.absolutePath, null, null, container.id, false)
            if (!FileUtils.writeString(tempShortcut, shortcut)) throw IOException(uiStr(R.string.ui_could_not_write_shortcut))

            val intent = Intent(activity, XServerDisplayActivity::class.java).apply {
                putExtra("container_id", container.id)
                putExtra("shortcut_path", tempShortcut.absolutePath)
            }
            activity.startActivity(intent)
        } catch (error: Exception) {
            WinToast.show(activity, uiStr(R.string.ui_error_launching, error.message), Toast.LENGTH_LONG)
            error.printStackTrace()
        } finally {
            if (acquired) GuestProcesses.releaseContainerEdit(container.id)
        }
    }

    private fun createShortcutDirectly(file: File, container: Container) {
        var acquired = false
        try {
            if (!GuestProcesses.acquireContainerEdit(container.id)) {
                toast(R.string.ui_container_operation_busy)
                return
            }
            acquired = true
            if (!ensureExternalStorageMapped(container, file)) {
                WinToast.show(activity, uiStr(R.string.ui_no_free_drive_letter), Toast.LENGTH_LONG)
                return
            }

            val displayName = smartDisplayName(file)
            val winePrefix = getContainerWineHome(container) + "/.wine"
            val shortcutsDir = container.desktopDir.also { it.mkdirs() }
            val desktopFile = File(shortcutsDir, "$displayName.desktop")
            if (desktopFile.exists()) throw IOException(uiStr(R.string.ui_a_shortcut_with_this_name_already_exists))
            val shortcut = NativeShortcut.create(
                displayName, winePrefix, file.absolutePath, null, displayName, container.id, false,
            )
            if (!FileUtils.writeString(desktopFile, shortcut)) throw IOException(uiStr(R.string.ui_could_not_write_shortcut))
            toast(R.string.ui_game_added_to_library)

            val iconDir = container.getIconsDir(64).also { it.mkdirs() }
            val iconDest = File(iconDir, "$displayName.png")
            val iconExtracted = ExeIconExtractor.extractIcon(file, iconDest)

            val userRoot = File(Environment.getExternalStorageDirectory(), "Winlator")
            val iconsDir = File(userRoot, "icons").also { it.mkdirs() }
            val userIcon = File(iconsDir, "$displayName.png")
            if (iconExtracted && !userIcon.exists()) {
                try {
                    FileUtils.copy(iconDest, userIcon)
                } catch (_: Exception) {
                    // The shortcut remains usable without the exported icon.
                }
            }

            val coversDir = File(userRoot, "covers").also { it.mkdirs() }
            // Clear previous artwork and cached misses for a game with the same name.
            File(coversDir, "$displayName.png").delete()
            File(coversDir, "$displayName.gen.png").delete()
            File(userRoot, "banners/$displayName.png").delete()
            ArtworkRepository.forget(activity, displayName)
        } catch (error: Exception) {
            WinToast.show(activity, error.message ?: uiStr(R.string.ui_shortcut_save_failed), Toast.LENGTH_LONG)
        } finally {
            if (acquired) GuestProcesses.releaseContainerEdit(container.id)
        }
    }

    private fun copyToClipboard(file: File, move: Boolean) {
        clipboard = ClipboardEntry(file, move)
        pushState()
        toast(if (move) R.string.ui_cut_file else R.string.ui_copied_file, file.name)
    }

    private fun startPasteOperation() {
        val entry = clipboard
        if (entry == null || !entry.file.exists()) {
            toast(R.string.ui_nothing_to_paste)
            return
        }

        val directory = currentDir
        val destination = File(directory, entry.file.name)
        if (destination.exists()) {
            val options = listOf(
                ThemedAlertHost.Option(uiStr(R.string.ui_replace), { executePaste(entry, destination, replace = true) }, true),
                ThemedAlertHost.Option(uiStr(R.string.ui_rename), {
                    executePaste(entry, uniqueDestination(directory, entry.file.name), replace = false)
                }),
            )
            ThemedAlertHost.choice(
                activity, uiStr(R.string.ui_file_conflict), uiStr(R.string.ui_the_destination_already_exists, destination.name), options, uiStr(R.string.cancel),
            )
        } else {
            executePaste(entry, destination, replace = false)
        }
    }

    private fun uniqueDestination(dir: File, name: String): File {
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val extension = if (dot > 0) name.substring(dot) else ""
        var destination = File(dir, name)
        var counter = 1
        while (destination.exists()) {
            destination = File(dir, "$base ($counter)$extension")
            counter++
        }
        return destination
    }

    private fun executePaste(entry: ClipboardEntry, destination: File, replace: Boolean) {
        val activeTasks = tasks ?: return
        if (!activeTasks.isActive() || progressOverlay != null) return

        val cancelledByUser = AtomicBoolean()
        val title = if (entry.move) uiStr(R.string.ui_moving) else uiStr(R.string.ui_copying)
        val overlay = ThemedProgressHost.show(activity, title) { cancelledByUser.set(true) }
        progressOverlay = overlay
        activeTasks.launchCancellable { cancelled ->
            var completed = false
            var failure: String? = null
            try {
                val ids = containerIdsFor(entry.file, destination)
                completed = GuestProcesses.withContainerEdits(*ids) {
                    FileTransfer.paste(
                        entry.file, destination, entry.move, replace,
                        { cancelledByUser.get() || cancelled.asBoolean },
                        { current, total ->
                            val percent = if (total > 0) ((current * 100) / total).toInt() else 0
                            val locale = Locale.getDefault()
                            val status = uiStr(R.string.steam_transfer_progress, formatBinarySize(current, locale), formatBinarySize(total, locale))
                            activeTasks.post {
                                if (progressOverlay === overlay) ThemedProgressHost.update(overlay, percent, status)
                            }
                        },
                    )
                } ?: throw IOException(uiStr(R.string.ui_container_operation_busy))
            } catch (error: IOException) {
                failure = error.message ?: error.toString()
            } catch (error: RuntimeException) {
                failure = error.message ?: error.toString()
            }

            activeTasks.post {
                dismissProgressDialog()
                if (failure != null) {
                    WinToast.show(activity, failure, Toast.LENGTH_LONG)
                } else {
                    toast(if (completed) R.string.ui_success else R.string.ui_cancelled)
                }
                if (completed && entry.move && clipboard === entry) clipboard = null
                loadDirectory(currentDir)
            }
        }
    }

    private fun dismissProgressDialog() {
        ThemedProgressHost.dismiss(progressOverlay)
        progressOverlay = null
    }

    private fun renameFile(file: File) {
        ThemedAlertHost.prompt(activity, uiStr(R.string.ui_rename), file.name, uiStr(R.string.ok)) { newName ->
            val name = newName?.trim().orEmpty()
            if (name.isEmpty() || name == file.name) return@prompt
            if ('/' in name) {
                toast(R.string.ui_name_cant_contain_slash)
                return@prompt
            }
            val destination = File(file.parentFile, name)
            when {
                destination.exists() -> WinToast.show(activity, uiStr(R.string.ui_name_already_exists, name), Toast.LENGTH_SHORT)
                GuestProcesses.withContainerEdits(*containerIdsFor(file, destination)) {
                    file.renameTo(destination)
                } == true -> {
                    loadDirectory(currentDir)
                    toast(R.string.ui_renamed_to_plain, name)
                }
                else -> toast(R.string.ui_rename_failed)
            }
        }
    }

    private fun confirmDelete(file: File) {
        ThemedAlertHost.confirm(
            activity, uiStr(R.string.ui_delete), uiStr(R.string.ui_are_you_sure_you_want_to_delete, file.name), uiStr(R.string.ui_delete),
            {
                val deleted = GuestProcesses.withContainerEdits(*containerIdsFor(file)) { FileUtils.delete(file) }
                loadDirectory(currentDir)
                if (deleted == null) {
                    toast(R.string.ui_container_operation_busy)
                } else if (deleted) {
                    toast(R.string.ui_deleted_file, file.name)
                } else {
                    WinToast.show(activity, uiStr(R.string.ui_couldnt_delete_file, file.name), Toast.LENGTH_LONG)
                }
            },
            destructive = true,
        )
    }

    private fun toast(id: Int, vararg args: Any?) {
        WinToast.show(activity, uiStr(id, *args), Toast.LENGTH_SHORT)
    }

    private fun fileIconCachePath(file: File, size: Long, modified: Long): String {
        val cacheDir = File(activity.cacheDir, "file-manager-icons").also { it.mkdirs() }
        val pathHash = Integer.toHexString(canonicalPath(file).hashCode())
        return File(cacheDir, "$pathHash-$size-$modified.png").absolutePath
    }

    companion object {
        private const val WINE_DRIVE_C = "/.wine/drive_c"
        private val genericNames = listOf(
            "game", "launcher", "setup", "installer", "start", "run",
            "speed", "update", "patch", "loader", "client", "app", "main", "boot", "play",
            "application", "shipping", "x64", "x86", "win64", "win32", "binaries",
        )
        private val genericFolders = setOf("bin", "bin32", "bin64", "system", "release", "retail", "win64")
        private val releaseTags = Regex("""(?i)\b(v\d+|repack|setup|installer|portable|goty|edition)\b""")
        private val nonAlphanumeric = Regex("[^a-zA-Z0-9 ]")
        private val repeatedSpaces = Regex("""\s+""")

        @JvmStatic
        fun ensureExternalStorageMapped(container: Container, file: File?): Boolean {
            if (file == null) return true
            val filePath = canonicalPath(file)
            val volume = removableVolume(filePath)?.takeIf(File::isDirectory) ?: return true
            val volumePath = canonicalPath(volume)
            val legacyRoot = canonicalPath(File("/mnt/media_rw", volume.name))
            val used = mutableSetOf<String>()

            for ((rawLetter, path) in container.drivesIterator()) {
                val letter = driveLetter(rawLetter)
                used.add(letter)
                val mappedPath = if (path.isEmpty()) "" else canonicalPath(File(path))
                if (mappedPath.isNotEmpty() && isWithin(filePath, mappedPath)) {
                    if (!WineUtils.createDosdevicesSymlinks(container)) throw IOException(uiStr(R.string.ui_could_not_configure_wine_drives))
                    return true
                }
                if (isWithin(mappedPath, legacyRoot)) {
                    return setDriveMapping(container, letter, volumePath)
                }
            }

            val letter = ('E'..'Y').firstOrNull { it.toString() !in used } ?: return false
            return setDriveMapping(container, letter.toString(), volumePath)
        }

        private fun driveLetter(raw: String): String = raw.replace(":", "").trim().uppercase(Locale.ENGLISH)

        private fun setDriveMapping(container: Container, letter: String, path: String): Boolean {
            val previous = container.drives
            container.drives = buildString {
                for ((rawLetter, existingPath) in container.drivesIterator()) {
                    val existingLetter = driveLetter(rawLetter)
                    if (existingLetter != letter) append(existingLetter).append(':').append(existingPath)
                }
                append(letter).append(':').append(path)
            }
            if (!container.saveData()) {
                container.drives = previous
                throw IOException(uiStr(R.string.ui_could_not_save_the_container_drive_mapping))
            }
            if (!WineUtils.createDosdevicesSymlinks(container)) {
                container.drives = previous
                if (!container.saveData()) throw IOException(uiStr(R.string.ui_could_not_restore_the_previous_drive_configuration))
                throw IOException(uiStr(R.string.ui_could_not_configure_wine_drives))
            }
            return true
        }

        private fun samePath(first: File, second: File): Boolean = canonicalPath(first) == canonicalPath(second)

        private fun isWithin(path: String, root: String): Boolean = path == root || path.startsWith(root + File.separator)

        private fun removableVolume(path: String): File? {
            if (!path.startsWith("/storage/")) return null
            val volume = path.removePrefix("/storage/").substringBefore('/')
            return if (volume.isEmpty() || volume == "emulated" || volume == "self") null else File("/storage", volume)
        }

        private fun downloadsOrPrimary(): File =
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                .takeIf(File::exists) ?: Environment.getExternalStorageDirectory()

        private fun smartDisplayName(file: File): String {
            val filename = cleanGameName(file.name)
            val lowerName = filename.lowercase(Locale.ENGLISH)
            val generic = filename.length < 4 || "mod" in lowerName || "fix" in lowerName ||
                "crack" in lowerName || "patch" in lowerName ||
                genericNames.any { lowerName == it || lowerName.startsWith("$it ") }
            if (!generic) return filename

            val parent = file.parentFile ?: return filename
            val parentName = cleanGameName(parent.name)
            val grandparent = parent.parentFile
            return if (grandparent != null && parentName.lowercase(Locale.ENGLISH) in genericFolders) {
                cleanGameName(grandparent.name)
            } else {
                parentName
            }
        }

        private fun cleanGameName(filename: String): String {
            val dot = filename.lastIndexOf('.')
            val stem = if (dot > 0) filename.substring(0, dot) else filename
            return stem.replace('_', ' ').replace('.', ' ').replace('-', ' ')
                .replace(releaseTags, "")
                .replace(nonAlphanumeric, "")
                .replace(repeatedSpaces, " ")
                .trim()
        }
    }
}
