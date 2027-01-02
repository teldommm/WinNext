package ui.dialogs

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Environment
import android.os.Looper
import android.os.SystemClock
import android.view.View
import androidx.activity.ComponentActivity
import app.resources.R
import container.ContainerManager
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import steam.artwork.ArtworkRepository
import storage.FileUtils
import ui.PreloaderOverlayHost
import ui.PreloaderOverlayState
import ui.library.LibraryImageCache
import java.io.File

@Suppress("DEPRECATION")
class PreloaderDialog(private val activity: ComponentActivity) {
    private var state = PreloaderOverlayState()
    @Volatile private var overlay: View? = null
    private var artworkObserver: Job? = null
    private var shownAtMillis = 0L

    @Synchronized
    fun show(textResId: Int) {
        if (activity.isFinishing || activity.isDestroyed || isShowing()) return
        close()

        state.message = activity.getString(textResId)
        state.launchMode = textResId == R.string.starting_up
        val banner = if (state.launchMode) configureLaunchScreen() else {
            state.title = ""
            null
        }

        overlay = PreloaderOverlayHost.show(activity, state)
        shownAtMillis = SystemClock.uptimeMillis()
        if (banner != null) {
            val shownState = state
            // Closing the overlay cancels only its subscription, never the shared cache fill.
            artworkObserver = activity.lifecycleScope.launch {
                if (banner.result.await()) applyDownloadedBanner(shownState, banner)
            }
        }
    }

    private fun configureLaunchScreen(): LaunchBannerCache.Request? {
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

        return if (selectedBanner == null && banner != null && userBanner != null &&
            ArtworkRepository.isAutoAllowed(activity, shortcut)) {
            LaunchBannerCache.request(activity.applicationContext, title, banner, userBanner, shortcut)
        } else null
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

    @Synchronized
    private fun applyDownloadedBanner(shownState: PreloaderOverlayState, request: LaunchBannerCache.Request) {
        if (state !== shownState || !isShowing() || activity.isFinishing || activity.isDestroyed ||
            !ArtworkRepository.isAutoAllowed(activity, request.shortcut)) return
        val banner = request.userBanner.takeIf(::isUsableImage)
            ?: request.destination.takeIf(::isUsableImage) ?: return
        decodeArtwork(banner)?.let {
            shownState.motion = ArtworkRepository.isMotionEnabled(activity)
            shownState.artwork = it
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
        artworkObserver?.cancel()
        artworkObserver = null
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
        const val MIN_LAUNCH_MILLIS = 1800L
    }
}
