package ui.library

import android.content.Intent
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.resources.R
import container.Shortcut
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import steam.artwork.ArtworkRepository
import storage.FileUtils
import ui.ThemedAlertHost
import ui.session.XServerDisplayActivity
import ui.shortcut.ShortcutSettingsComposeDialog
import ui.theme.findActivity
import ui.toast.WinToast

// A move changes the shortcut in the existing entry, without replaying navigation.
private val gameStatsCache = java.util.concurrent.ConcurrentHashMap<String, GameStats>()

@Composable
fun GameDetailRoute(
    shortcut: Shortcut,
    onMoved: (Shortcut) -> Unit,
    onClose: () -> Unit,
    onLibraryChanged: () -> Unit
) {
    val activity = LocalContext.current.findActivity() as AppCompatActivity
    val shortcutPath = shortcut.file.path
    val baseName = remember(shortcut) { FileUtils.getBasename(shortcut.file.path) }

    // Bumped whenever the screen comes back to the front (after a game, after the launcher's
    // "add to home screen" prompt): the stats and the home-screen state are read again.
    var refreshTick by remember { mutableIntStateOf(0) }
    var pinTick by remember { mutableIntStateOf(0) }
    // The first resume is the screen opening: the effects below already load for it.
    val firstResume = remember { booleanArrayOf(true) }
    LifecycleResumeEffect(shortcutPath) {
        if (firstResume[0]) firstResume[0] = false else refreshTick++
        onPauseOrDispose { }
    }
    // Playtime / plays / last launch and the stored folder size first (cheap); the folder is only
    // measured again when the stored size is missing or out of date.
    // The last numbers of this game seen in the process are the starting value: the chips show them
    // from the first frame and what is read again only replaces them (no dash -> number change).
    val stats by produceState(gameStatsCache[shortcutPath] ?: GameStats(), shortcut, refreshTick) {
        val basic = withContext(Dispatchers.IO) { GameStatsLoader.load(activity, shortcut) }
        val cached = withContext(Dispatchers.IO) { GameStatsLoader.cachedSize(activity, shortcut) }
        value = basic.copy(sizeText = cached?.text ?: value.sizeText)
        gameStatsCache[shortcutPath] = value
        if (cached == null || !cached.fresh) {
            value = value.copy(sizeText = withContext(Dispatchers.IO) { GameStatsLoader.sizeText(activity, shortcut) })
            gameStatsCache[shortcutPath] = value
        }
    }
    val homePinned by produceState(false, shortcut, refreshTick, pinTick) {
        value = withContext(Dispatchers.IO) { HomeShortcuts.isPinned(activity, shortcut) }
    }
    val bannerPath = remember(shortcut) { ArtworkRepository.effectiveBanner(baseName)?.path }
    val userCoverPath = remember(shortcut) {
        ArtworkRepository.userCoverFile(baseName).takeIf { ArtworkRepository.isUsable(it) }?.path
    }
    val coverPath = remember(shortcut) { ArtworkRepository.effectiveCover(baseName)?.path }
    val generatedCoverPath = remember(shortcut) {
        ArtworkRepository.generatedCoverFile(baseName).takeIf { ArtworkRepository.isUsable(it) }?.path
    }
    val showOfflineIcon = bannerPath == null && coverPath == null && generatedCoverPath != null
    val offlineIconPaths = remember(shortcut, showOfflineIcon) {
        if (showOfflineIcon) {
            listOfNotNull(
                ArtworkRepository.userIconFile(baseName),
                ArtworkRepository.autoIconFile(baseName),
                shortcut.iconFile
            ).filter { ArtworkRepository.isUsable(it) }.map { it.path }
        } else emptyList()
    }
    val offlineIcon by produceState(
        LibraryImageCache.peek(LibraryImageCache.keyFor(offlineIconPaths.firstOrNull())),
        shortcut, offlineIconPaths
    ) {
        if (showOfflineIcon) {
            value = withContext(Dispatchers.IO) {
                offlineIconPaths.firstNotNullOfOrNull { LibraryImageCache.load(it) } ?: shortcut.icon
            }
        }
    }
    // Same label as the Library tile ("Proton 9.0 arm64ec"), which the Library has
    // normally already resolved — so the subtitle is final from the first frame. Refreshed in the
    // background in case the container's runtime changed since.
    val subtitle by produceState(
        LibraryEnvironmentLabels.cached(shortcut.file.path) ?: shortcut.container.name,
        shortcut
    ) {
        value = withContext(Dispatchers.IO) { LibraryEnvironmentLabels.resolveOne(activity, shortcut) }
    }

    val callbacks = remember(shortcut) {
        object : GameDetailCallbacks {
            override fun onBack() = onClose()

            override fun onPlay() {
                val intent = Intent(activity, XServerDisplayActivity::class.java)
                intent.putExtra("container_id", shortcut.container.id)
                intent.putExtra("shortcut_path", shortcut.file.path)
                intent.putExtra("shortcut_name", shortcut.name)
                activity.startActivity(intent)
            }

            override fun onConfigure() {
                ShortcutSettingsComposeDialog.show(activity, shortcut, Runnable { onLibraryChanged() }, onMoved)
            }

            override fun onArguments() {
                activity.startActivity(
                    Intent(activity, XServerDisplayActivity::class.java).putExtra("container_id", shortcut.container.id)
                )
            }

            override fun onSaves() {
                GameSavesComposeDialog.show(activity, shortcut)
            }

            override fun onFavorite(favorite: Boolean): Boolean {
                val saved = shortcut.saveOptions("favorite" to if (favorite) "1" else "0")
                if (saved) onLibraryChanged()
                else WinToast.show(activity, R.string.ui_shortcut_save_failed)
                return saved
            }

            // Same clean-up as the Library tile's Remove: the shortcut file and its .lnk/.bat, the
            // artwork nobody else uses, the home-screen icon. Asked with the standard confirm dialog.
            override fun onRemove() {
                ThemedAlertHost.confirm(
                    activity,
                    activity.getString(R.string.ui_remove_shortcut_title),
                    activity.getString(R.string.ui_remove_shortcut_message),
                    activity.getString(R.string.remove),
                    {
                        if (shortcut.deleteFromLibrary()) {
                            ArtworkRepository.deleteArtworkIfUnused(activity, shortcut.file)
                            HomeShortcuts.unpin(activity, shortcut)
                            onLibraryChanged()
                            onClose()
                            WinToast.show(activity, activity.getString(R.string.ui_shortcut_removed), Toast.LENGTH_SHORT)
                            SaveProfileCleanup.offerDelete(activity, shortcut)
                        } else {
                            WinToast.show(activity, activity.getString(R.string.ui_shortcut_remove_failed), Toast.LENGTH_LONG)
                        }
                    },
                    true
                )
            }

            override fun onPinHome() {
                when (HomeShortcuts.pin(activity, shortcut)) {
                    HomeShortcuts.PinResult.Unsupported ->
                        WinToast.show(activity, activity.getString(R.string.ui_pin_unsupported), Toast.LENGTH_LONG)
                    HomeShortcuts.PinResult.Restored -> {
                        WinToast.show(activity, activity.getString(R.string.ui_pin_restored), Toast.LENGTH_SHORT)
                        pinTick++
                    }
                    // The launcher shows its own prompt; the state is read again when we come back.
                    HomeShortcuts.PinResult.Requested -> pinTick++
                }
            }

            override fun onUnpinHome() {
                ThemedAlertHost.confirm(
                    activity,
                    activity.getString(R.string.ui_unpin_title),
                    activity.getString(R.string.ui_unpin_message),
                    activity.getString(R.string.remove),
                    {
                        if (HomeShortcuts.unpin(activity, shortcut)) {
                            WinToast.show(activity, activity.getString(R.string.ui_unpin_done), Toast.LENGTH_SHORT)
                        } else {
                            WinToast.show(activity, activity.getString(R.string.ui_unpin_not_pinned), Toast.LENGTH_SHORT)
                        }
                        pinTick++
                    },
                    true
                )
            }
        }
    }

    val motionEnabled = rememberArtworkMotionEnabled()
    CompositionLocalProvider(LocalArtworkMotion provides motionEnabled) {
        GameDetailScreen(
            shortcut.name,
            subtitle,
            bannerPath,
            coverPath ?: generatedCoverPath,
            userCoverPath != null,
            showOfflineIcon,
            offlineIcon,
            shortcut.icon,
            "1" == shortcut.getExtra("favorite", "0"),
            stats,
            homePinned,
            callbacks
        )
    }
}
