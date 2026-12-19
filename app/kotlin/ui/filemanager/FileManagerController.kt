package ui.filemanager

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.text.format.Formatter
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import app.resources.R
import components.ImageFs
import container.Container
import container.ContainerManager
import container.NativeShortcut
import platform.ScreenTasks
import runtime.guest.GuestProcesses
import runtime.wine.WineUtils
import steam.artwork.ArtworkRepository
import storage.FileTransfer
import storage.FileUtils
import storage.NativeFileIndex
import storage.windows.ExeIconExtractor
import ui.ThemedAlertHost
import ui.ThemedProgressHost
import ui.UiStrings
import ui.formatBinarySize
import ui.session.XServerDisplayActivity
import ui.toast.WinToast
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.function.Consumer
import kotlin.math.roundToInt

class FileManagerController(
    private val activity: AppCompatActivity,
    private val modelSink: Consumer<FileManagerModel>,
) {
    private class ClipboardEntry(val file: File, val move: Boolean)

    private val containerManager = ContainerManager(activity)
    private var currentDir = downloadsOrPrimary()
    private var currentDriveRoot = inferDriveRoot(currentDir)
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

    fun refresh() {
        pendingOpenDir.getAndSet(null)?.takeIf(File::isDirectory)?.let { requested ->
            currentDriveRoot = inferDriveRoot(requested)
            currentDir = requested
        }
        pushState()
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
        if (tasks != null) modelSink.accept(buildModel())
    }

    private fun buildModel(): FileManagerModel {
        val path = currentDir.absolutePath
        val normalized = canonicalPath(currentDriveRoot)
        val owner = if (normalized.endsWith(WINE_DRIVE_C)) containerManager.containers.firstOrNull {
            canonicalPath(File(it.rootDir, ".wine/drive_c")) == normalized
        } else null
        val primary = canonicalPath(Environment.getExternalStorageDirectory())
        val (driveTitle, driveIcon) = when {
            owner != null -> "C: · ${owner.name}" to FileManagerIcon.WINE
            isWithin(normalized, primary) -> "Drive D:" to FileManagerIcon.INTERNAL_STORAGE
            normalized.startsWith("/storage/") && !normalized.startsWith("/storage/emulated") ->
                "External Storage" to FileManagerIcon.INTERNAL_STORAGE
            else -> "Drive Z:" to FileManagerIcon.SYSTEM_DRIVE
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
                storageUsedText = "$usedText / $totalText"
            } catch (_: Exception) {
                // Storage can disappear while the drive is selected.
            }
        }

        val entries = if (insideDrive(currentDir, currentDriveRoot)) buildEntries(currentDir) else null
        val crumbs = generateSequence(currentDir.absoluteFile) { dir ->
            if (dir == currentDriveRoot.absoluteFile) null else dir.parentFile
        }.toList().asReversed().dropWhile { it != currentDriveRoot.absoluteFile }
        return FileManagerModel(
            path, crumbs, entries.orEmpty(), entries == null, driveTitle, driveIcon, buildDriveOptions(owner?.name),
            storageUsedText, storagePercent, clipboard != null && entries != null,
        )
    }

    private fun buildEntries(dir: File): List<FileEntryUiModel>? {
        val entries = mutableListOf<FileEntryUiModel>()
        val readable = NativeFileIndex.list(dir, false, false) { name, isDirectory, size, modified ->
            val file = File(dir, name)
            val executable = !isDirectory && isExecutable(file)
            val icon = when {
                isDirectory -> FileManagerIcon.FOLDER
                executable -> FileManagerIcon.WINE
                else -> FileManagerIcon.FILE
            }
            val iconCachePath = if (executable) fileIconCachePath(file, size, modified) else null
            entries.add(FileEntryUiModel(file.absolutePath, name, isDirectory, executable, size, modified, icon, iconCachePath))
        }
        if (!readable) return null
        entries.sortWith(
            compareByDescending<FileEntryUiModel> { it.isDirectory }
                .thenByDescending { it.isExecutable }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name },
        )
        return entries
    }

    private fun buildDriveOptions(owner: String?): List<DriveOptionUiModel> = buildList {
        val primary = Environment.getExternalStorageDirectory()
        add(DriveOptionUiModel("D", "Drive D:", "Downloads", samePath(currentDriveRoot, primary)))
        add(DriveOptionUiModel("C", "Drive C:", owner ?: "Wine System", owner != null))
        add(DriveOptionUiModel("Z", "Drive Z:", "RootFS", samePath(currentDriveRoot, imageFsDir)))
        discoveredExternalStorageRoots?.forEach { external ->
            add(DriveOptionUiModel(external.absolutePath, "External Storage", external.name, samePath(currentDriveRoot, external)))
        }
        val scanHint = if (discoveredExternalStorageRoots == null) "Find SD card or USB storage" else "Scan again"
        add(DriveOptionUiModel(DRIVE_OPTION_SCAN_ID, "Add External Storage", scanHint, false))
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
                val roots = getExternalStorageRoots()
                discoveredExternalStorageRoots = roots
                pushState()
                if (roots.isEmpty()) toast(R.string.ui_no_external_storage_found)
            }
            else -> File(id).let { openDrive(it, it) }
        }
    }

    private val imageFsDir: File get() = File(activity.filesDir, "imagefs")

    private fun getExternalStorageRoots(): List<File> {
        val roots = linkedMapOf<String, File>()
        val primaryPath = canonicalPath(Environment.getExternalStorageDirectory())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val storageManager = activity.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
            storageManager?.storageVolumes?.forEach { volume ->
                val directory = volume.directory
                if (!volume.isPrimary && directory != null && directory.exists()) {
                    roots[canonicalPath(directory)] = directory
                }
            }
        }

        for (appDir in activity.getExternalFilesDirs(null).orEmpty().filterNotNull()) {
            val volume = generateSequence(appDir) { it.parentFile }
                .firstOrNull { it.parentFile?.absolutePath == "/storage" } ?: continue
            val path = canonicalPath(volume)
            if (path != primaryPath) roots[path] = volume
        }

        for (entry in NativeFileIndex.entries(File("/storage")).orEmpty()) {
            if (!entry.isDirectory || entry.name == "emulated" || entry.name == "self") continue
            val path = canonicalPath(entry)
            if (path != primaryPath) roots[path] = entry
        }

        return roots.values.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    }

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
            ThemedAlertHost.info(activity, "No Containers", "You need to create a container first to access Drive C:.")
            return
        }
        chooseContainer(containers, "Select Container Drive C:", ::navigateToContainerDriveC)
    }

    private fun navigateToContainerDriveC(container: Container) {
        val driveC = File(container.rootDir, ".wine/drive_c")
        if (driveC.isDirectory && File(driveC, "windows").exists()) {
            openDrive(driveC, driveC)
            toast(R.string.ui_opened_c_drive, container.name)
        } else {
            ThemedAlertHost.info(
                activity, "Drive C: Not Initialized",
                "The Wine system files (Drive C:) for '${container.name}' are missing.\n\n" +
                    "Please RUN this container once to generate the filesystem.",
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

    private fun insideDrive(dir: File, root: File): Boolean = try {
        dir.canonicalFile.toPath().startsWith(root.canonicalFile.toPath())
    } catch (_: java.io.IOException) {
        false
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
        chooseContainer(containers, "Select Container", action)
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
                WinToast.show(activity, UiStrings.get(R.string.ui_no_free_drive_letter), Toast.LENGTH_LONG)
                return
            }

            val tempShortcut = File(activity.cacheDir, "temp_run-${container.id}.desktop")
            val winePrefix = getContainerWineHome(container) + "/.wine"
            val shortcut = NativeShortcut.create(file.name, winePrefix, file.absolutePath, null, null, container.id, false)
            if (!FileUtils.writeString(tempShortcut, shortcut)) throw IOException("Could not write shortcut")

            val intent = Intent(activity, XServerDisplayActivity::class.java).apply {
                putExtra("container_id", container.id)
                putExtra("shortcut_path", tempShortcut.absolutePath)
            }
            activity.startActivity(intent)
        } catch (error: Exception) {
            WinToast.show(activity, UiStrings.get(R.string.ui_error_launching, error.message), Toast.LENGTH_LONG)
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
                WinToast.show(activity, UiStrings.get(R.string.ui_no_free_drive_letter), Toast.LENGTH_LONG)
                return
            }

            val displayName = smartDisplayName(file)
            val winePrefix = getContainerWineHome(container) + "/.wine"
            val shortcutsDir = container.desktopDir.also { it.mkdirs() }
            val desktopFile = File(shortcutsDir, "$displayName.desktop")
            if (desktopFile.exists()) throw IOException("A shortcut with this name already exists")
            val shortcut = NativeShortcut.create(
                displayName, winePrefix, file.absolutePath, null, displayName, container.id, false,
            )
            if (!FileUtils.writeString(desktopFile, shortcut)) throw IOException("Could not write shortcut")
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
            WinToast.show(activity, error.message ?: UiStrings.get(R.string.ui_shortcut_save_failed), Toast.LENGTH_LONG)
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
                ThemedAlertHost.Option("Replace", { executePaste(entry, destination, replace = true) }, true),
                ThemedAlertHost.Option("Rename", {
                    executePaste(entry, uniqueDestination(directory, entry.file.name), replace = false)
                }),
            )
            ThemedAlertHost.choice(
                activity, "File Conflict", "The destination \"${destination.name}\" already exists.", options, "Cancel",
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
        val title = if (entry.move) "Moving..." else "Copying..."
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
                            val status = "${formatBinarySize(current, locale)} / ${formatBinarySize(total, locale)}"
                            activeTasks.post {
                                if (progressOverlay === overlay) ThemedProgressHost.update(overlay, percent, status)
                            }
                        },
                    )
                } ?: throw IOException(UiStrings.get(R.string.ui_container_operation_busy))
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
        ThemedAlertHost.prompt(activity, "Rename", file.name, "OK") { newName ->
            val name = newName?.trim().orEmpty()
            if (name.isEmpty() || name == file.name) return@prompt
            if ('/' in name) {
                toast(R.string.ui_name_cant_contain_slash)
                return@prompt
            }
            val destination = File(file.parentFile, name)
            when {
                destination.exists() -> WinToast.show(activity, "\"$name\" already exists", Toast.LENGTH_SHORT)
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
            activity, "Delete", "Are you sure you want to delete ${file.name}?", "Delete",
            {
                val deleted = GuestProcesses.withContainerEdits(*containerIdsFor(file)) { FileUtils.delete(file) }
                loadDirectory(currentDir)
                if (deleted == null) {
                    toast(R.string.ui_container_operation_busy)
                } else if (deleted) {
                    toast(R.string.ui_deleted_file, file.name)
                } else {
                    WinToast.show(activity, UiStrings.get(R.string.ui_couldnt_delete_file, file.name), Toast.LENGTH_LONG)
                }
            },
            destructive = true,
        )
    }

    private fun toast(id: Int, vararg args: Any?) {
        WinToast.show(activity, UiStrings.get(id, *args), Toast.LENGTH_SHORT)
    }

    private fun fileIconCachePath(file: File, size: Long, modified: Long): String {
        val cacheDir = File(activity.cacheDir, "file-manager-icons").also { it.mkdirs() }
        val pathHash = Integer.toHexString(canonicalPath(file).hashCode())
        return File(cacheDir, "$pathHash-$size-$modified.png").absolutePath
    }

    companion object {
        private const val WINE_DRIVE_C = "/.wine/drive_c"
        private val pendingOpenDir = AtomicReference<File?>()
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
        fun requestOpen(dir: File?) {
            pendingOpenDir.set(dir)
        }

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
                    if (!WineUtils.createDosdevicesSymlinks(container)) throw IOException("Could not configure Wine drives")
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
                throw IOException("Could not save the container drive mapping")
            }
            if (!WineUtils.createDosdevicesSymlinks(container)) {
                container.drives = previous
                if (!container.saveData()) throw IOException("Could not restore the previous drive configuration")
                throw IOException("Could not configure Wine drives")
            }
            return true
        }

        private fun canonicalPath(file: File): String = try {
            file.canonicalPath
        } catch (_: IOException) {
            file.absolutePath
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

        private fun isExecutable(file: File): Boolean {
            val name = file.name.lowercase(Locale.ENGLISH)
            return name.endsWith(".exe") || name.endsWith(".msi") || name.endsWith(".bat")
        }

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
