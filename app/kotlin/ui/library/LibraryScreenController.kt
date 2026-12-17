package com.winlator.cmod.ui.library

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Environment
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.PreferenceManager
import com.winlator.cmod.MainActivity
import com.winlator.cmod.R
import com.winlator.cmod.XServerDisplayActivity
import com.winlator.cmod.container.ContainerManager
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.core.AppDefaults
import com.winlator.cmod.core.ExeIconExtractor
import com.winlator.cmod.core.FileUtils
import com.winlator.cmod.core.NativeWindows
import com.winlator.cmod.core.ScreenTasks
import com.winlator.cmod.steamgrid.ArtworkRepository
import com.winlator.cmod.ui.ThemedAlertHost
import com.winlator.cmod.ui.UiStrings
import com.winlator.cmod.ui.shortcut.ShortcutSettingsComposeDialog
import com.winlator.cmod.ui.toast.WinToast
import java.io.File
import java.io.IOException
import kotlin.math.roundToInt

class LibraryScreenController(private val activity: AppCompatActivity) {
    private class LibrarySnapshot(
        val shortcuts: List<Shortcut>,
        val environmentLabels: Map<String, String>,
    )

    private val preferences = PreferenceManager.getDefaultSharedPreferences(activity)
    private val tasks = ScreenTasks(activity)
    private var snapshot = LibrarySnapshot(emptyList(), emptyMap())
    private var loadGeneration = 0
    private var defaultIcon: Bitmap? = null
    private val artworkRequests = mutableSetOf<String>()
    private val offlineArtTried = mutableSetOf<String>()
    private var shortcutForImagePick: Shortcut? = null
    private var imagePickerLauncher: Runnable? = null

    val libraryController = LibraryComposeHost.createController(activity, initialGridView())
    val callbacks: LibraryCallbacks = object : LibraryCallbacks {
        override fun onOpen(shortcutPath: String) {
            val shortcut = findShortcut(shortcutPath) ?: return
            (activity as? MainActivity)?.openGameDetail(shortcut.file.path, shortcut)
        }

        override fun onRun(shortcutPath: String) {
            findShortcut(shortcutPath)?.let(::runFromShortcut)
        }

        override fun onPreviewSelected(shortcutPath: String) {
            libraryController.setSelectedShortcutPath(shortcutPath)
        }

        override fun onGridViewChanged(gridView: Boolean) {
            preferences.edit().putBoolean(GRID_VIEW, gridView).apply()
            libraryController.setGridView(gridView)
        }

        override fun onAction(shortcutPath: String, action: String) {
            findShortcut(shortcutPath)?.let { handleShortcutAction(it, action) }
        }

        override fun onArtworkNeeded(shortcutPath: String, kind: String) {
            findShortcut(shortcutPath)?.let(::requestArtwork)
        }

        override fun onSearchQueryChanged(query: String) {
            libraryController.setSearchQuery(query)
        }

        override fun onOpenFileManager() {
            (activity as? MainActivity)?.navigateToMainDestination(R.id.main_menu_file_manager)
        }
    }

    private fun initialGridView(): Boolean {
        if (preferences.getBoolean("enhanced_library_migrated", false)) {
            return preferences.getBoolean(GRID_VIEW, false)
        }
        preferences.edit().putBoolean(GRID_VIEW, false).putBoolean("enhanced_library_migrated", true).apply()
        return false
    }

    fun setImagePickerLauncher(launcher: Runnable?) {
        imagePickerLauncher = launcher
    }

    fun onImagePicked(uri: Uri?) {
        val shortcut = shortcutForImagePick ?: return
        shortcutForImagePick = null
        if (uri == null) return
        ArtworkRepository.runLocal {
            val aspect = ArtworkRepository.imageAspect(activity, uri)
            postToUi {
                if (aspect <= 0f) toast("Could not read that image")
                else showUseAsDialog(shortcut, uri, aspect)
            }
        }
    }

    /** Reads a fresh container inventory and resolves the display data on the library worker. */
    fun loadShortcutsList() {
        if (!tasks.isActive()) return
        val generation = ++loadGeneration
        tasks.launch {
            val shortcuts = ContainerManager(activity).loadShortcuts().filter { it.file.name.isNotEmpty() }
            val fallback = defaultIcon ?: BitmapFactory.decodeResource(activity.resources, R.drawable.icon_wine)
                .also { defaultIcon = it }
            for (shortcut in shortcuts) {
                if (shortcut.icon == null) shortcut.icon = fallback
            }
            val loaded = LibrarySnapshot(shortcuts, LibraryEnvironmentLabels.resolve(activity, shortcuts))
            val items = buildLibraryItems(loaded)
            postToUi {
                if (generation == loadGeneration) {
                    snapshot = loaded
                    libraryController.setItems(items)
                }
            }
        }
    }

    fun dispose() {
        tasks.cancel()
    }

    private fun postToUi(action: () -> Unit) {
        tasks.post { if (!activity.isFinishing) action() }
    }

    private fun findShortcut(path: String): Shortcut? = snapshot.shortcuts.firstOrNull { it.file.path == path }

    /** Refreshes image and launch metadata for the list already on screen. */
    private fun publishLibraryItems() {
        if (!tasks.isActive()) return
        val current = snapshot
        val generation = loadGeneration
        tasks.launch {
            val items = buildLibraryItems(current)
            postToUi {
                if (generation == loadGeneration && current === snapshot) libraryController.setItems(items)
            }
        }
    }

    private fun buildLibraryItems(loaded: LibrarySnapshot): List<LibraryItem> = loaded.shortcuts.map { shortcut ->
        val path = shortcut.file.path
        val baseName = FileUtils.getBasename(path)
        val userCover = ArtworkRepository.userCoverFile(baseName)
        val hasUserCover = ArtworkRepository.isUsable(userCover)
        val cover = if (hasUserCover) userCover else ArtworkRepository.coverFile(baseName)
        val coverPath = cover.takeIf(File::exists)?.path
        val generated = ArtworkRepository.generatedCoverFile(baseName)
        if (coverPath != null) generated.delete()
        val userIcon = ArtworkRepository.userIconFile(baseName)
        val iconPath = (userIcon.takeIf(File::exists) ?: ArtworkRepository.autoIconFile(baseName).takeIf(File::exists))?.path
        LibraryItem(
            id = path,
            shortcutPath = path,
            name = shortcut.name,
            containerName = loaded.environmentLabels[path] ?: shortcut.container.name,
            coverPath = coverPath,
            coverIsUser = hasUserCover,
            generatedCoverPath = if (coverPath == null && ArtworkRepository.isUsable(generated)) generated.path else null,
            bannerPath = ArtworkRepository.effectiveBanner(baseName)?.path,
            iconPath = iconPath,
            fallbackIcon = LibraryImageCache.load(iconPath) ?: shortcut.icon,
            favorite = shortcut.getExtra("favorite", "0") == "1",
            lastRunAt = shortcut.getExtra("lastRunAt", "0")?.toLongOrNull() ?: 0L,
        )
    }

    private fun newArtworkJob(shortcut: Shortcut, source: String?, force: Boolean, cover: File?, banner: File?) =
        ArtworkRepository.Job().apply {
            context = activity
            name = shortcut.name
            windowsPath = shortcut.targetPath
            baseName = shortcut.name
            this.source = source
            coverFile = cover
            bannerFile = banner
            this.force = force
            replaceStale = force
        }

    private fun toast(message: String) {
        WinToast.show(activity, message, Toast.LENGTH_SHORT)
    }

    private fun toastResource(id: Int, vararg args: Any?, duration: Int = Toast.LENGTH_SHORT) {
        WinToast.show(activity, UiStrings.get(id, *args), duration)
    }

    private fun requestArtwork(shortcut: Shortcut) {
        val baseName = shortcut.name
        val coverMissing = ArtworkRepository.effectiveCover(baseName) == null
        val bannerMissing = ArtworkRepository.effectiveBanner(baseName) == null
        if (!coverMissing && !bannerMissing) return

        val source = shortcut.getExtra(ArtworkRepository.EXTRA_SOURCE)
        val allowed = ArtworkRepository.isAutoDownloadEnabled(activity) && source != ArtworkRepository.SOURCE_NONE
        val cover = if (coverMissing && !ArtworkRepository.shouldSkip(activity, baseName, ArtworkRepository.KIND_COVER)) {
            ArtworkRepository.coverFile(baseName)
        } else null
        val banner = if (bannerMissing && !ArtworkRepository.shouldSkip(activity, baseName, ArtworkRepository.KIND_BANNER)) {
            ArtworkRepository.bannerFile(baseName)
        } else null

        if (!allowed || (cover == null && banner == null)) {
            if (coverMissing) ensureOfflineArt(shortcut)
            return
        }

        val path = shortcut.file.path
        if (!artworkRequests.add(path)) return
        val job = newArtworkJob(shortcut, source.takeIf(String::isNotEmpty), false, cover, banner)
        ArtworkRepository.enqueue(job) { result ->
            postToUi {
                artworkRequests.remove(path)
                if (result.anySaved()) publishLibraryItems()
                if (coverMissing && !result.coverSaved) ensureOfflineArt(shortcut)
                if (result.authProblem) warnApiKeyOnce()
            }
        }
    }

    private fun warnApiKeyOnce() {
        if (apiKeyWarningShown) return
        apiKeyWarningShown = true
        toastResource(R.string.ui_sgdb_rejected_key, duration = Toast.LENGTH_LONG)
    }

    private fun ensureOfflineArt(shortcut: Shortcut) {
        if (!offlineArtTried.add(shortcut.file.path)) return
        val baseName = shortcut.name
        val autoIcon = ArtworkRepository.autoIconFile(baseName)
        val userIcon = ArtworkRepository.userIconFile(baseName)
        val containerIcon = shortcut.iconFile
        ArtworkRepository.runLocal {
            val exe = if (!userIcon.exists() && !autoIcon.exists()) resolveExeFile(shortcut) else null
            val iconChanged = exe != null && ExeIconExtractor.extractIcon(exe, autoIcon)
            val generated = ArtworkRepository.generateCover(baseName, userIcon, autoIcon, containerIcon)
            if (iconChanged || generated) postToUi(::publishLibraryItems)
        }
    }

    private fun regenerateOfflineCover(shortcut: Shortcut) {
        ArtworkRepository.generatedCoverFile(shortcut.name).delete()
        offlineArtTried.remove(shortcut.file.path)
        if (ArtworkRepository.effectiveCover(shortcut.name) == null) ensureOfflineArt(shortcut)
    }

    private fun showArtworkMenu(shortcut: Shortcut) {
        val baseName = shortcut.name
        val hasDownloaded = ArtworkRepository.coverFile(baseName).exists() || ArtworkRepository.bannerFile(baseName).exists()
        val hasMyImages = ArtworkRepository.isUsable(ArtworkRepository.userIconFile(baseName)) ||
            ArtworkRepository.isUsable(ArtworkRepository.userCoverFile(baseName)) ||
            ArtworkRepository.isUsable(ArtworkRepository.userBannerFile(baseName))

        val items = buildList {
            add(ThemedAlertHost.ActionItem("Search SteamGridDB...", { promptArtworkSource(shortcut) }))
            add(ThemedAlertHost.ActionItem("Re-download automatically", { redownloadArtwork(shortcut) }))
            add(ThemedAlertHost.ActionItem("Choose image from gallery...", { pickImage(shortcut) }))
            if (hasMyImages) add(ThemedAlertHost.ActionItem("Reset my images", { resetMyImages(shortcut) }))
            if (hasDownloaded) {
                add(ThemedAlertHost.ActionItem("Remove cover & banner", { confirmRemoveArtwork(shortcut) }, destructive = true))
            }
        }
        ThemedAlertHost.actions(activity, "Artwork", items)
    }

    private fun pickImage(shortcut: Shortcut) {
        val launch = imagePickerLauncher ?: return
        shortcutForImagePick = shortcut
        launch.run()
    }

    private fun promptArtworkSource(shortcut: Shortcut) {
        val current = shortcut.getExtra(ArtworkRepository.EXTRA_SOURCE)
        ThemedAlertHost.searchPrompt(
            activity,
            "SteamGridDB source",
            "Game name, steamgriddb.com game link or ID, steam:APPID, or a direct image URL (used as your cover).",
            ArtworkRepository.sourceToInput(current, shortcut.name) ?: shortcut.name,
            "Search",
        ) { value -> applyArtworkSource(shortcut, value) }
    }

    private fun applyArtworkSource(shortcut: Shortcut, raw: String) {
        val source = ArtworkRepository.parseUserInput(raw)
        if (source == null) {
            redownloadArtwork(shortcut)
            return
        }

        val baseName = shortcut.name
        if (source.startsWith("url:")) {
            toast("Downloading cover...")
            ArtworkRepository.enqueueDirect(
                source.removePrefix("url:"), ArtworkRepository.userCoverFile(baseName), ArtworkRepository.coverMaxLongSide(),
            ) { result ->
                postToUi {
                    if (result.coverSaved) {
                        publishLibraryItems()
                        toast("Cover updated")
                    } else toast(result.message)
                }
            }
            return
        }

        toast("Searching SteamGridDB...")
        val job = newArtworkJob(shortcut, source, true, ArtworkRepository.coverFile(baseName), ArtworkRepository.bannerFile(baseName))
        ArtworkRepository.enqueue(job) { result ->
            postToUi {
                if (result.anySaved()) {
                    shortcut.putExtra(ArtworkRepository.EXTRA_SOURCE, source)
                    if (!shortcut.saveData()) toastResource(R.string.ui_shortcut_save_failed)
                }
                finishExplicitArtwork(shortcut, result)
            }
        }
    }

    private fun redownloadArtwork(shortcut: Shortcut) {
        val baseName = shortcut.name
        toast("Downloading artwork...")
        ArtworkRepository.forget(activity, baseName)
        val job = newArtworkJob(shortcut, null, true, ArtworkRepository.coverFile(baseName), ArtworkRepository.bannerFile(baseName))
        ArtworkRepository.enqueue(job) { result ->
            postToUi {
                shortcut.putExtra(ArtworkRepository.EXTRA_SOURCE, null)
                if (!shortcut.saveData()) toastResource(R.string.ui_shortcut_save_failed)
                finishExplicitArtwork(shortcut, result)
            }
        }
    }

    private fun finishExplicitArtwork(shortcut: Shortcut, result: ArtworkRepository.Result) {
        if (result.anySaved()) {
            if (result.coverSaved) ArtworkRepository.userCoverFile(shortcut.name).delete()
            if (result.bannerSaved) ArtworkRepository.userBannerFile(shortcut.name).delete()
            loadShortcutsList()
            toast("Artwork updated")
        } else {
            if (result.authProblem) warnApiKeyOnce()
            toast(result.message)
        }
    }

    private fun confirmRemoveArtwork(shortcut: Shortcut) {
        ThemedAlertHost.confirm(
            activity,
            "Remove artwork?",
            "The downloaded cover and banner will be deleted and won't be downloaded again for this game. " +
                "Images you chose yourself stay. \"Re-download automatically\" brings the downloaded ones back.",
            "Remove",
            {
                shortcut.putExtra(ArtworkRepository.EXTRA_SOURCE, ArtworkRepository.SOURCE_NONE)
                if (shortcut.saveData()) {
                    ArtworkRepository.coverFile(shortcut.name).delete()
                    ArtworkRepository.bannerFile(shortcut.name).delete()
                    loadShortcutsList()
                    toast("Artwork removed")
                } else toastResource(R.string.ui_shortcut_save_failed)
            },
            destructive = true,
        )
    }

    private fun resetMyImages(shortcut: Shortcut) {
        ArtworkRepository.userIconFile(shortcut.name).delete()
        ArtworkRepository.userCoverFile(shortcut.name).delete()
        ArtworkRepository.userBannerFile(shortcut.name).delete()
        loadShortcutsList()
        regenerateOfflineCover(shortcut)
        toast("Your images reset")
    }

    private fun showUseAsDialog(shortcut: Shortcut, uri: Uri, aspect: Float) {
        val wide = aspect >= 1.3f
        val portrait = aspect < 0.9f
        ThemedAlertHost.multiChoice(
            activity,
            "Use this image as",
            listOf(
                "Cover (tiles and posters)",
                "Background (wide, behind the game's page)",
                "Icon (small avatar, home-screen shortcut)",
            ),
            "Apply",
            { positions ->
                if (positions.isNotEmpty()) importPickedImage(shortcut, uri, 0 in positions, 1 in positions, 2 in positions)
            },
            listOf(portrait, wide, !wide && !portrait),
        )
    }

    private fun importPickedImage(shortcut: Shortcut, uri: Uri, asCover: Boolean, asBackground: Boolean, asIcon: Boolean) {
        val baseName = shortcut.name
        ArtworkRepository.runLocal {
            val cover = asCover && ArtworkRepository.importFromUri(
                activity, uri, ArtworkRepository.userCoverFile(baseName), ArtworkRepository.coverMaxLongSide(),
            )
            val background = asBackground && ArtworkRepository.importFromUri(
                activity, uri, ArtworkRepository.userBannerFile(baseName), ArtworkRepository.bannerMaxLongSide(),
            )
            val icon = asIcon && ArtworkRepository.importFromUri(
                activity, uri, ArtworkRepository.userIconFile(baseName), ArtworkRepository.iconMaxLongSide(),
            )
            val pickedIcon = if (icon) BitmapFactory.decodeFile(ArtworkRepository.userIconFile(baseName).path) else null
            postToUi {
                if (!cover && !background && !icon) {
                    toast("Could not save that image")
                } else {
                    if (icon) {
                        if (pickedIcon != null) {
                            shortcut.icon = pickedIcon
                            refreshPinnedShortcutIcon(shortcut, pickedIcon)
                        }
                        loadShortcutsList()
                        regenerateOfflineCover(shortcut)
                    } else publishLibraryItems()
                    val updated = buildList {
                        if (cover) add("Cover")
                        if (background) add("Background")
                        if (icon) add("Icon")
                    }
                    toast("${updated.joinToString(" + ")} updated")
                }
            }
        }
    }

    private fun runFromShortcut(shortcut: Shortcut) {
        libraryController.setSelectedShortcutPath(shortcut.file.path)
        publishLibraryItems()
        val intent = Intent(activity, XServerDisplayActivity::class.java).apply {
            putExtra("container_id", shortcut.container.id)
            putExtra("shortcut_path", shortcut.file.path)
            putExtra("shortcut_name", shortcut.name)
        }
        activity.startActivity(intent)
    }

    private fun handleShortcutAction(shortcut: Shortcut, action: String) {
        when (action) {
            LibraryComposeHost.ACTION_FAVORITE -> {
                val favorite = shortcut.getExtra("favorite", "0") == "1"
                shortcut.putExtra("favorite", if (favorite) "0" else "1")
                if (shortcut.saveData()) loadShortcutsList()
                else toastResource(R.string.ui_shortcut_save_failed)
            }
            LibraryComposeHost.ACTION_SETTINGS -> ShortcutSettingsComposeDialog.show(activity, shortcut, ::loadShortcutsList)
            LibraryComposeHost.ACTION_ICON -> showArtworkMenu(shortcut)
            LibraryComposeHost.ACTION_REMOVE -> confirmRemoveShortcut(shortcut)
            LibraryComposeHost.ACTION_CLONE -> chooseCloneDestination(shortcut)
            LibraryComposeHost.ACTION_HOME -> {
                if (!shortcut.genUUID()) {
                    toastResource(R.string.ui_shortcut_save_failed)
                    return
                }
                if (HomeShortcuts.pin(activity, shortcut) == HomeShortcuts.PinResult.Unsupported) {
                    toastResource(R.string.ui_pin_unsupported, duration = Toast.LENGTH_LONG)
                }
            }
            LibraryComposeHost.ACTION_EXPORT -> exportShortcut(shortcut)
        }
    }

    private fun confirmRemoveShortcut(shortcut: Shortcut) {
        ThemedAlertHost.confirm(
            activity,
            "Remove shortcut?",
            "Do you want to remove this shortcut? The game files stay on your device.",
            "Remove",
            {
                if (shortcut.deleteFromLibrary()) {
                    ArtworkRepository.deleteArtworkIfUnused(activity, shortcut.file)
                    disableShortcutOnScreen(activity, shortcut)
                    loadShortcutsList()
                    toastResource(R.string.ui_shortcut_removed_2)
                    SaveProfileCleanup.offerDelete(activity, shortcut)
                } else toastResource(R.string.ui_shortcut_remove_failed, duration = Toast.LENGTH_LONG)
            },
            destructive = true,
        )
    }

    private fun chooseCloneDestination(shortcut: Shortcut) {
        val items = ContainerManager(activity).containers.map { container ->
            ThemedAlertHost.ActionItem(container.name, {
                if (shortcut.cloneToContainer(container)) {
                    toastResource(R.string.ui_cloned_successfully)
                    loadShortcutsList()
                } else {
                    toastResource(R.string.ui_couldnt_copy_shortcut_to, container.name, duration = Toast.LENGTH_LONG)
                }
            })
        }
        ThemedAlertHost.actions(activity, "Select Container", items)
    }

    private fun exportShortcut(shortcut: Shortcut) {
        val uri = preferences.getString("shortcuts_export_path_uri", null)
        val directory = if (uri == null) {
            File(AppDefaults.DEFAULT_SHORTCUT_EXPORT_PATH)
        } else {
            val path = FileUtils.getFilePathFromUri(activity, Uri.parse(uri))
            val folder = path?.let(::File)
            if (folder == null || (folder.exists() && !folder.canWrite())) {
                toastResource(R.string.ui_export_folder_not_writable, duration = Toast.LENGTH_LONG)
                return
            }
            folder
        }

        if (!directory.exists() && !directory.mkdirs() && !directory.isDirectory) {
            toastResource(R.string.ui_couldnt_create_export_folder, duration = Toast.LENGTH_LONG)
            return
        }
        val destination = File(directory, shortcut.file.name)
        val exported = try {
            shortcut.exportTo(destination, shortcut.container.id)
        } catch (_: IOException) {
            false
        }
        if (exported) toastResource(R.string.ui_exported_to, destination.absolutePath, duration = Toast.LENGTH_LONG)
        else toastResource(R.string.ui_couldnt_export_shortcut, duration = Toast.LENGTH_LONG)
    }

    private fun refreshPinnedShortcutIcon(shortcut: Shortcut, bitmap: Bitmap) {
        val uuid = shortcut.getExtra("uuid")
        if (uuid.isEmpty()) return
        val manager = activity.getSystemService(ShortcutManager::class.java) ?: return
        val maxSide = maxOf(manager.iconMaxWidth, manager.iconMaxHeight)
        val longSide = maxOf(bitmap.width, bitmap.height)
        val icon = if (maxSide > 0 && longSide > maxSide) {
            val scale = maxSide.toFloat() / longSide
            Bitmap.createScaledBitmap(
                bitmap, (bitmap.width * scale).roundToInt().coerceAtLeast(1),
                (bitmap.height * scale).roundToInt().coerceAtLeast(1), true,
            )
        } else bitmap
        updateShortcutOnScreen(shortcut.name, shortcut.name, shortcut.container.id, shortcut.file.path, Icon.createWithBitmap(icon), uuid)
    }

    fun updateShortcutOnScreen(shortLabel: String, longLabel: String, containerId: Int, shortcutPath: String, icon: Icon, uuid: String) {
        val manager = activity.getSystemService(ShortcutManager::class.java) ?: return
        try {
            if (manager.pinnedShortcuts.any { it.id == uuid }) {
                val info = HomeShortcuts.buildInfo(activity, shortLabel, longLabel, containerId, shortcutPath, icon, uuid)
                manager.updateShortcuts(listOf(info))
            }
        } catch (_: Exception) {
            // The launcher may reject updates to pinned shortcuts.
        }
    }

    companion object {
        const val IMPORT_SHORTCUT = 1005
        private const val GRID_VIEW = "shortcuts_grid_view"
        private var apiKeyWarningShown = false

        /** Used by the Library, shortcut editor, and game statistics. */
        @JvmStatic
        fun resolveExeFile(shortcut: Shortcut): File? {
            if (shortcut.path.isEmpty()) return null
            val (drive, relative) = NativeWindows.splitDrive(shortcut.targetPath.trim())
            if (drive.isEmpty()) return File(relative).takeIf { it.isAbsolute && it.exists() }

            for ((letter, path) in shortcut.container.drivesIterator()) {
                if (letter.replace(":", "").trim().equals(drive, ignoreCase = true)) {
                    File(path, relative).takeIf(File::exists)?.let { return it }
                }
            }

            return when (drive) {
                "c" -> shortcut.container.rootDir?.let { File(it, ".wine/drive_c/$relative") }?.takeIf(File::exists)
                "d" -> {
                    val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                    File(downloads, relative).takeIf(File::exists)
                        ?: File(Environment.getExternalStorageDirectory(), relative).takeIf(File::exists)
                }
                "z" -> File("/$relative").takeIf(File::exists)
                else -> null
            }
        }

        @JvmStatic
        fun disableShortcutOnScreen(context: Context, shortcut: Shortcut) {
            val manager = context.getSystemService(ShortcutManager::class.java) ?: return
            try {
                manager.disableShortcuts(listOf(shortcut.getExtra("uuid")), context.getString(R.string.shortcut_not_available))
            } catch (_: Exception) {
                // A missing or already removed shortcut has nothing to disable.
            }
        }
    }
}
