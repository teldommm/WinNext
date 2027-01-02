package ui.dialogs

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import platform.ApplicationTasks
import steam.artwork.ArtworkRepository
import steam.artwork.ArtworkPublication
import storage.network.Downloader
import storage.network.RemoteSources
import java.io.File
import java.net.URLEncoder
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS

/** Optional shared launch artwork, independent of the lifetime of a particular overlay. */
internal object LaunchBannerCache {
    private const val TAG = "LaunchBannerCache"
    private const val MAX_PAGE_BYTES = 8 * 1024 * 1024
    private const val MAX_IMAGE_BYTES = 16 * 1024 * 1024
    private const val MAX_ACTIVE = 2
    private const val REQUEST_BUDGET_MS = 45_000L
    private val gameIdPattern = Regex("""game\.php\?id=(\d+)""", RegexOption.IGNORE_CASE)
    private val artworkCategories = listOf("fanart", "screenshot", "screenshots")
    private val tasks = ApplicationTasks(MAX_ACTIVE)

    private data class Query(val search: String, val cdn: String)
    private class Work(val query: Query, val result: CompletableDeferred<Boolean>)
    internal class Request(
        val result: Deferred<Boolean>, val destination: File, val userBanner: File, val shortcut: File?,
    )

    // One writer per destination. In a name collision, don't subscribe to another title's result.
    // Saturation drops optional lookups rather than building up an unbounded queue.
    private val inFlight = HashMap<String, Work>()

    @Synchronized
    fun request(context: Context, title: String, destination: File, userBanner: File, shortcut: File?): Request? {
        val app = context.applicationContext
        if (title.isEmpty() || !ArtworkRepository.isAutoAllowed(app, shortcut) ||
            !Files.notExists(destination.toPath(), NOFOLLOW_LINKS) || ArtworkRepository.isUsable(userBanner)) return null
        val target = try {
            // Android shared storage may be reached through symlinked aliases; native
            // no-replace rename requires real directory components, not a dereferenced leaf.
            File(destination.absoluteFile.parentFile?.canonicalFile ?: return null, destination.name)
        } catch (_: Exception) {
            return null
        }
        val key = target.path
        val query = Query(RemoteSources.gamesDbSearchUrl(app, URLEncoder.encode(title, "UTF-8")),
            RemoteSources.gamesDbCdn(app))
        val existing = inFlight[key]
        if (existing != null) {
            return if (existing.query == query) Request(existing.result, destination, userBanner, shortcut) else null
        }
        if (inFlight.size >= MAX_ACTIVE) return null
        val work = Work(query, CompletableDeferred())
        inFlight[key] = work
        val deadline = SystemClock.elapsedRealtime() + REQUEST_BUDGET_MS
        // The task captures application context and files only, not the Activity or its observers.
        val shortcutWasPresent = shortcut?.isFile == true
        tasks.launch {
            var saved = false
            try {
                val allowed = {
                    SystemClock.elapsedRealtime() < deadline &&
                        (!shortcutWasPresent || shortcut?.isFile == true) &&
                        ArtworkRepository.isAutoAllowed(app, shortcut) &&
                        Files.notExists(destination.toPath(), NOFOLLOW_LINKS) && !ArtworkRepository.isUsable(userBanner)
                }
                if (allowed()) {
                    val gameId = findGameId(query, deadline)
                    if (gameId > 0) saved = downloadArtwork(query, gameId, target, deadline, allowed)
                }
            } catch (error: Exception) {
                Log.d(TAG, "TheGamesDB fallback failed: ${error.message}")
            } finally {
                // A concurrent library download may have filled the same automatic cache.
                saved = saved || runCatching { ArtworkRepository.isUsable(destination) }.getOrDefault(false)
                synchronized(this) { inFlight.remove(key) }
                work.result.complete(saved)
            }
        }
        return Request(work.result, destination, userBanner, shortcut)
    }

    private fun fetchOptions(maxBytes: Int, deadline: Long, readMs: Int): Downloader.Fetch? {
        val remaining = (deadline - SystemClock.elapsedRealtime()).coerceAtMost(readMs.toLong())
        if (remaining <= 0L) return null
        return Downloader.Fetch.limit(maxBytes).timeouts(minOf(6000, remaining.toInt()),
            remaining.toInt(), remaining.toInt())
    }

    private fun findGameId(query: Query, deadline: Long): Int {
        val options = fetchOptions(MAX_PAGE_BYTES, deadline, 8000)
            ?.header("Accept", "text/html,application/xhtml+xml") ?: return -1
        val html = Downloader.fetchText(query.search, options)
        return gameIdPattern.find(html)?.groupValues?.get(1)?.toIntOrNull() ?: -1
    }

    private fun downloadArtwork(query: Query, gameId: Int, destination: File, deadline: Long,
                                allowed: () -> Boolean): Boolean {
        for (category in artworkCategories) {
            for (index in 1..3) {
                if (!allowed()) return false
                val options = fetchOptions(MAX_IMAGE_BYTES, deadline, 10000) ?: return false
                val url = query.cdn + "$category/$gameId-$index.jpg"
                if (downloadImageAsPng(url, destination, options, allowed)) return true
            }
        }
        return false
    }

    private fun downloadImageAsPng(url: String, destination: File, options: Downloader.Fetch,
                                   allowed: () -> Boolean): Boolean {
        val data = try {
            Downloader.fetchBytes(url, options)
        } catch (_: Exception) {
            return false
        }
        if (!allowed()) return false
        val bitmap = try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || bounds.outWidth < bounds.outHeight) return false
            val maxSide = ArtworkRepository.bannerMaxLongSide()
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2
            val decode = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeByteArray(data, 0, data.size, decode) ?: return false
        } catch (_: Exception) {
            return false
        }
        try {
            if (!allowed()) return false
            val directory = destination.absoluteFile.parentFile ?: return false
            Files.createDirectories(directory.toPath())
            val temporary = Files.createTempFile(directory.toPath(), "launch-banner-", ".png")
            try {
                val saved = Files.newOutputStream(temporary).use {
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
                if (!saved || Files.size(temporary) == 0L || !allowed()) return false
                // Publish without ever replacing another writer's result, even if an empty
                // destination appeared during the download. General artwork tools own repair.
                // A storage error is terminal: another image URL cannot fix this location.
                return ArtworkPublication.publishFallback(temporary, destination, allowed)
            } finally {
                Files.deleteIfExists(temporary)
            }
        } finally {
            bitmap.recycle()
        }
    }
}
