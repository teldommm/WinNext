package com.winlite.ui.dialogs

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Environment
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.View
import androidx.activity.ComponentActivity
import com.winlite.R
import com.winlite.container.ContainerManager
import com.winlite.platform.ScreenTasks
import com.winlite.steam.artwork.ArtworkRepository
import com.winlite.storage.FileUtils
import com.winlite.storage.network.Downloader
import com.winlite.storage.network.RemoteSources
import com.winlite.ui.PreloaderOverlayHost
import com.winlite.ui.PreloaderOverlayState
import com.winlite.ui.library.LibraryImageCache
import java.io.File
import java.net.URLEncoder
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.function.BooleanSupplier

@Suppress("DEPRECATION")
class PreloaderDialog(private val activity: ComponentActivity) {
    private var state = PreloaderOverlayState()
    @Volatile private var overlay: View? = null
    private var artworkTasks: ScreenTasks? = null
    private var shownAtMillis = 0L

    @Synchronized
    fun show(textResId: Int) {
        if (activity.isFinishing || activity.isDestroyed || isShowing()) return
        close()

        state.message = activity.getString(textResId)
        state.launchMode = textResId == R.string.starting_up
        if (state.launchMode) configureLaunchScreen() else state.title = ""

        overlay = PreloaderOverlayHost.show(activity, state)
        shownAtMillis = SystemClock.uptimeMillis()
    }

    private fun configureLaunchScreen() {
        val intent = activity.intent
        val shortcutPath = intent?.getStringExtra("shortcut_path")?.takeIf(String::isNotEmpty)
        val shortcut = shortcutPath?.let(::File)
        val baseName = shortcutPath?.let { FileUtils.getBasename(it).takeIf(String::isNotEmpty) }
        val title = intent?.getStringExtra("shortcut_name")?.takeIf(String::isNotEmpty)
            ?: baseName
            ?: resolveContainerName(intent?.getIntExtra("container_id", 0) ?: 0)
            ?: activity.getString(R.string.app_name)
        state.title = title

        val artworkRoot = File(Environment.getExternalStorageDirectory(), "Winlator")
        val banner = baseName?.let { File(File(artworkRoot, "banners"), "$it.png") }
        val userBanner = baseName?.let(ArtworkRepository::userBannerFile)
        val selectedBanner = listOfNotNull(userBanner, banner).firstOrNull(::isUsableImage)
        val artwork = selectedBanner ?: baseName?.let {
            ArtworkRepository.userCoverFile(it).takeIf(::isUsableImage)
                ?: File(File(artworkRoot, "covers"), "$it.png")
        }
        state.motion = ArtworkRepository.isMotionEnabled(activity)
        state.artwork = artwork?.takeIf(::isUsableImage)?.let(::cachedOrDecodeArtwork)

        if (selectedBanner == null && banner != null && ArtworkRepository.isAutoAllowed(activity, shortcut)) {
            requestTheGamesDbBanner(title, banner)
        }
    }

    private fun resolveContainerName(containerId: Int): String? {
        if (containerId <= 0) return null
        return try {
            ContainerManager(activity).getContainerById(containerId)?.name?.takeIf(String::isNotEmpty)
        } catch (_: Exception) {
            null
        }
    }

    private fun isUsableImage(file: File): Boolean = file.isFile && file.length() > 0

    private fun requestTheGamesDbBanner(title: String, destination: File) {
        if (title.isEmpty() || isUsableImage(destination) || artworkTasks != null) return
        val request = ScreenTasks(activity)
        artworkTasks = request
        request.launchCancellable { cancelled ->
            val saved = try {
                val gameId = findTheGamesDbGameId(title)
                gameId > 0 && downloadHorizontalArtwork(gameId, destination, cancelled)
            } catch (error: Exception) {
                Log.d(TAG, "TheGamesDB fallback failed: ${error.message}")
                false
            }
            request.post { finishArtworkRequest(request, saved, destination) }
        }
    }

    @Synchronized
    private fun finishArtworkRequest(request: ScreenTasks, saved: Boolean, destination: File) {
        if (artworkTasks !== request) return
        artworkTasks = null
        if (saved && isShowing() && isUsableImage(destination)) {
            decodeArtwork(destination)?.let {
                state.motion = ArtworkRepository.isMotionEnabled(activity)
                state.artwork = it
            }
        }
        request.cancel()
    }

    private fun findTheGamesDbGameId(title: String): Int {
        val encoded = URLEncoder.encode(title, "UTF-8")
        val options = Downloader.Fetch.limit(MAX_PAGE_BYTES)
            .header("Accept", "text/html,application/xhtml+xml").timeouts(6000, 8000, 0)
        val html = Downloader.fetchText(RemoteSources.gamesDbSearchUrl(activity, encoded), options)
        return gameIdPattern.find(html)?.groupValues?.get(1)?.toIntOrNull() ?: -1
    }

    private fun downloadHorizontalArtwork(gameId: Int, destination: File, cancelled: BooleanSupplier): Boolean {
        for (category in artworkCategories) {
            for (index in 1..3) {
                if (cancelled.asBoolean) return false
                val url = RemoteSources.gamesDbCdn(activity) + "$category/$gameId-$index.jpg"
                if (downloadImageAsPng(url, destination, cancelled)) {
                    Log.d(TAG, "TheGamesDB $category saved for game $gameId")
                    return true
                }
            }
        }
        return false
    }

    private fun downloadImageAsPng(url: String, destination: File, cancelled: BooleanSupplier): Boolean {
        try {
            val data = Downloader.fetchBytes(url, Downloader.Fetch.limit(MAX_IMAGE_BYTES).timeouts(6000, 10000, 0))
            if (cancelled.asBoolean) return false
            val bitmap = BitmapFactory.decodeByteArray(data, 0, data.size) ?: return false
            try {
                if (bitmap.width <= 0 || bitmap.height <= 0 || bitmap.width < bitmap.height) return false
                val directory = destination.absoluteFile.parentFile ?: return false
                Files.createDirectories(directory.toPath())
                val temporary = Files.createTempFile(directory.toPath(), "launch-banner-", ".png")
                try {
                    val saved = Files.newOutputStream(temporary).use {
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                    }
                    if (!saved || cancelled.asBoolean) return false
                    Files.move(
                        temporary, destination.toPath(),
                        StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE,
                    )
                    return true
                } finally {
                    Files.deleteIfExists(temporary)
                }
            } finally {
                bitmap.recycle()
            }
        } catch (_: Exception) {
            return false
        }
    }

    private fun cachedOrDecodeArtwork(file: File): Bitmap? =
        LibraryImageCache.peek(LibraryImageCache.keyFor(file.absolutePath)) ?: decodeArtwork(file)

    private fun decodeArtwork(file: File): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val metrics = activity.resources.displayMetrics
            val width = metrics.widthPixels.coerceAtLeast(1)
            val height = metrics.heightPixels.coerceAtLeast(1)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= width && bounds.outHeight / (sample * 2) >= height) {
                sample *= 2
            }
            val options = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeFile(file.absolutePath, options)
        } catch (_: Throwable) {
            null
        }
    }

    fun showOnUiThread(textResId: Int) {
        if (!activity.isFinishing && !activity.isDestroyed) activity.runOnUiThread { show(textResId) }
    }

    @Synchronized
    fun close() {
        val view = overlay
        overlay = null
        artworkTasks?.cancel()
        artworkTasks = null
        // A fading view keeps its own state and artwork until the host removes it.
        state = PreloaderOverlayState()
        if (view == null) return

        if (Looper.myLooper() == Looper.getMainLooper()) PreloaderOverlayHost.dismiss(view)
        else activity.runOnUiThread { PreloaderOverlayHost.dismiss(view) }
    }

    fun closeOnUiThread() {
        activity.runOnUiThread { closeAfterLaunchDelay() }
    }

    @Synchronized
    private fun closeAfterLaunchDelay() {
        val view = overlay
        val remaining = MIN_LAUNCH_MILLIS - (SystemClock.uptimeMillis() - shownAtMillis)
        if (state.launchMode && view != null && remaining > 0) {
            view.postDelayed({ closeIfCurrent(view) }, remaining)
        } else {
            close()
        }
    }

    @Synchronized
    private fun closeIfCurrent(view: View) {
        if (overlay === view) close()
    }

    fun isShowing(): Boolean = overlay?.parent != null

    private companion object {
        const val TAG = "PreloaderDialog"
        const val MAX_PAGE_BYTES = 8 * 1024 * 1024
        const val MAX_IMAGE_BYTES = 16 * 1024 * 1024
        const val MIN_LAUNCH_MILLIS = 1800L
        val gameIdPattern = Regex("""game\.php\?id=(\d+)""", RegexOption.IGNORE_CASE)
        val artworkCategories = listOf("fanart", "screenshot", "screenshots")
    }
}
