package com.winlator.cmod.steamgrid

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Environment
import android.util.Log
import androidx.preference.PreferenceManager
import com.google.gson.GsonBuilder
import com.google.gson.JsonParseException
import com.winlator.cmod.container.ContainerManager
import com.winlator.cmod.core.ApplicationTasks
import com.winlator.cmod.core.Downloader
import com.winlator.cmod.core.ExeIconExtractor
import com.winlator.cmod.core.FileUtils
import com.winlator.cmod.core.NativeWindows
import com.winlator.cmod.core.RemoteSources
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory

object ArtworkRepository {
    private const val TAG = "ArtworkRepository"

    const val KIND_COVER = "cover"
    const val KIND_BANNER = "banner"
    const val KIND_ICON = "icon"
    const val EXTRA_SOURCE = "artworkSource"
    const val SOURCE_NONE = "none"
    const val PREF_AUTO_DOWNLOAD = "auto_download_artwork"
    const val PREF_ANIMATED_ARTWORK = "animated_artwork"

    private val coverDimensions = listOf("660x930", "600x900", "342x482")
    private val bannerDimensions = listOf("920x430", "460x215")
    private const val ICON_MAX_LONG_SIDE = 512
    private const val COVER_MAX_LONG_SIDE = 1400
    private const val BANNER_MAX_LONG_SIDE = 2000
    private const val MAX_DOWNLOAD_BYTES = 12 * 1024 * 1024
    private const val MAX_IMPORT_BYTES = 32 * 1024 * 1024
    private val missTtlMs = TimeUnit.DAYS.toMillis(7)
    private val transientCooldownMs = TimeUnit.MINUTES.toMillis(5)
    private val blockMs = TimeUnit.MINUTES.toMillis(10)
    private const val AUTO_MATCH_THRESHOLD = 0.6
    private const val EARLY_STOP_SCORE = 0.95
    private const val MAX_QUERIES = 5
    private const val CACHE_PREFS = "artwork_cache"

    private val networkArtwork = ApplicationTasks(2)
    private val localArtwork = ApplicationTasks(1)
    private val transientFailures = ConcurrentHashMap<String, Long>()
    private val apiLock = Any()

    @Volatile private var cachedApi: ApiEndpoint? = null
    @Volatile private var block: RequestBlock? = null

    private val http by lazy {
        Downloader.client().newBuilder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(40, TimeUnit.SECONDS)
            .build()
    }

    class Job {
        @JvmField var context: Context? = null
        @JvmField var name: String? = null
        @JvmField var windowsPath: String? = null
        @JvmField var baseName: String? = null
        @JvmField var source: String? = null
        @JvmField var coverFile: File? = null
        @JvmField var bannerFile: File? = null
        @JvmField var force = false
        @JvmField var replaceStale = false
    }

    class Result {
        @JvmField var resolved = false
        @JvmField var coverSaved = false
        @JvmField var bannerSaved = false
        @JvmField var authProblem = false
        @JvmField var coverEmpty = false
        @JvmField var bannerEmpty = false
        @JvmField var message = ""

        fun anySaved(): Boolean = coverSaved || bannerSaved
    }

    fun interface Listener {
        fun onFinished(result: Result)
    }

    private class ApiEndpoint(val requestedBase: String, val api: SteamGridDBApi)
    private class RequestBlock(val until: Long, val reason: String)
    private class Target(val sgdbId: Int = 0, val steamAppId: Long = 0)
    private class Match(val game: SteamGridSearchResponse.GameData, val score: Double)
    private class AuthException : IOException()
    private class RateLimitException : IOException()

    @JvmStatic
    fun dir(kind: String?): File {
        val subdirectory = when (kind) {
            KIND_COVER -> "covers"
            KIND_BANNER -> "banners"
            else -> "icons"
        }
        val directory = File(Environment.getExternalStorageDirectory(), "Winlator/$subdirectory")
        if (!directory.exists()) directory.mkdirs()
        val marker = File(directory, ".nomedia")
        if (!marker.exists()) {
            try {
                marker.createNewFile()
            } catch (_: IOException) {
                // Storage may be unavailable.
            }
        }
        return directory
    }

    @JvmStatic fun coverFile(baseName: String?): File = File(dir(KIND_COVER), "$baseName.png")
    @JvmStatic fun bannerFile(baseName: String?): File = File(dir(KIND_BANNER), "$baseName.png")
    @JvmStatic fun autoIconFile(baseName: String?): File = File(dir(KIND_ICON), "$baseName.png")
    @JvmStatic fun userIconFile(baseName: String?): File = File(dir(KIND_ICON), "$baseName.user.png")
    @JvmStatic fun userCoverFile(baseName: String?): File = File(dir(KIND_COVER), "$baseName.user.png")
    @JvmStatic fun userBannerFile(baseName: String?): File = File(dir(KIND_BANNER), "$baseName.user.png")
    @JvmStatic fun generatedCoverFile(baseName: String?): File = File(dir(KIND_COVER), "$baseName.gen.png")
    @JvmStatic fun isUsable(file: File?): Boolean = file != null && file.isFile && file.length() > 0

    @JvmStatic
    fun effectiveCover(baseName: String?): File? =
        userCoverFile(baseName).takeIf(::isUsable) ?: coverFile(baseName).takeIf(File::exists)

    @JvmStatic
    fun effectiveBanner(baseName: String?): File? =
        userBannerFile(baseName).takeIf(::isUsable) ?: bannerFile(baseName).takeIf(File::exists)

    @JvmStatic
    fun deleteArtwork(context: Context, baseName: String?) {
        coverFile(baseName).delete()
        userCoverFile(baseName).delete()
        generatedCoverFile(baseName).delete()
        bannerFile(baseName).delete()
        userBannerFile(baseName).delete()
        autoIconFile(baseName).delete()
        userIconFile(baseName).delete()
        forget(context, baseName)
    }

    /** Cloned shortcuts share artwork keyed by the shortcut filename. */
    @JvmStatic
    fun deleteArtworkIfUnused(context: Context, removedShortcut: File) {
        val app = context.applicationContext
        val baseName = FileUtils.getBasename(removedShortcut.path)
        networkArtwork.launch {
            try {
                val stillUsed = ContainerManager(app).loadShortcuts().any { other ->
                    other.file.path != removedShortcut.path && other.file.exists() &&
                        FileUtils.getBasename(other.file.path) == baseName
                }
                if (!stillUsed) deleteArtwork(app, baseName)
            } catch (error: Throwable) {
                Log.w(TAG, "Artwork cleanup failed: ${error.message}")
            }
        }
    }

    @JvmStatic
    fun runLocal(task: Runnable) {
        localArtwork.launch {
            try {
                task.run()
            } catch (error: Throwable) {
                Log.w(TAG, "Local artwork task failed", error)
            }
        }
    }

    /** Generates an offline placeholder from the first decodable icon. */
    @JvmStatic
    fun generateCover(baseName: String?, vararg iconCandidates: File?): Boolean {
        val destination = generatedCoverFile(baseName)
        if (isUsable(destination)) return false
        for (candidate in iconCandidates) {
            if (candidate == null || !isUsable(candidate)) continue
            val icon = decodeScaled(candidate, ICON_MAX_LONG_SIDE) ?: continue
            try {
                if (ExeIconExtractor.saveCoverFromIcon(icon, destination)) return true
            } finally {
                icon.recycle()
            }
        }
        return false
    }

    private fun decodeScaled(file: File, maxSide: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val options = BitmapFactory.Options().apply {
            inSampleSize = (maxOf(bounds.outWidth, bounds.outHeight) / maxSide).coerceAtLeast(1)
        }
        return BitmapFactory.decodeFile(file.path, options)
    }

    @JvmStatic
    fun isMotionEnabled(context: Context): Boolean = prefs(context).getBoolean(PREF_ANIMATED_ARTWORK, true)

    @JvmStatic
    fun isAutoDownloadEnabled(context: Context): Boolean = prefs(context).getBoolean(PREF_AUTO_DOWNLOAD, true)

    @JvmStatic
    fun isAutoAllowed(context: Context, shortcutFile: File?): Boolean {
        if (!isAutoDownloadEnabled(context)) return false
        if (shortcutFile == null || !shortcutFile.isFile) return true
        val marker = "$EXTRA_SOURCE=$SOURCE_NONE"
        return FileUtils.readLines(shortcutFile).none { it.trim() == marker }
    }

    @JvmStatic
    fun shouldSkip(context: Context, baseName: String?, kind: String?): Boolean {
        val now = System.currentTimeMillis()
        if (activeBlock(now) != null) return true
        val failedAt = transientFailures["$kind:$baseName"]
        if (failedAt != null && now - failedAt < transientCooldownMs) return true
        val missAt = cachePrefs(context).getLong("miss:$kind:$baseName", 0L)
        return missAt != 0L && now - missAt < missTtlMs
    }

    @JvmStatic
    fun forget(context: Context, baseName: String?) {
        cachePrefs(context).edit()
            .remove("id:$baseName")
            .remove("miss:$KIND_COVER:$baseName")
            .remove("miss:$KIND_BANNER:$baseName")
            .apply()
        transientFailures.remove("$KIND_COVER:$baseName")
        transientFailures.remove("$KIND_BANNER:$baseName")
    }

    private fun prefs(context: Context): SharedPreferences =
        PreferenceManager.getDefaultSharedPreferences(context.applicationContext)

    private fun cachePrefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(CACHE_PREFS, Context.MODE_PRIVATE)

    private fun activeBlock(now: Long): RequestBlock? = block?.takeIf { it.until > now }

    private fun blockRequests(reason: String) {
        block = RequestBlock(System.currentTimeMillis() + blockMs, reason)
    }

    @JvmStatic
    fun clearBlock() {
        block = null
    }

    @JvmStatic
    fun enqueue(job: Job, listener: Listener?) {
        networkArtwork.launch {
            val result = try {
                run(job)
            } catch (error: Throwable) {
                Log.e(TAG, "Artwork job failed: ${error.message}", error)
                Result().apply { message = "Artwork download failed" }
            }
            listener?.onFinished(result)
        }
    }

    @JvmStatic
    fun enqueueDirect(url: String?, dest: File, maxLongSide: Int, listener: Listener?) {
        networkArtwork.launch {
            val result = Result()
            try {
                result.coverSaved = downloadTo(url, dest, maxLongSide)
            } catch (error: Throwable) {
                Log.w(TAG, "Direct download failed: ${error.message}")
            }
            if (!result.coverSaved) result.message = "Could not download that image"
            listener?.onFinished(result)
        }
    }

    @JvmStatic
    fun importFromUri(context: Context, uri: Uri?, dest: File, maxLongSide: Int): Boolean {
        if (uri == null) return false
        return try {
            val data = context.applicationContext.contentResolver.openInputStream(uri)?.use {
                readLimited(it, MAX_IMPORT_BYTES)
            }
            data != null && saveBytes(data, dest, maxLongSide)
        } catch (error: Throwable) {
            Log.w(TAG, "Import from gallery failed: ${error.message}")
            false
        }
    }

    @JvmStatic
    fun imageAspect(context: Context, uri: Uri?): Float {
        if (uri == null) return 0f
        return try {
            context.applicationContext.contentResolver.openInputStream(uri)?.use { input ->
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeStream(input, null, bounds)
                if (bounds.outWidth > 0 && bounds.outHeight > 0) bounds.outWidth.toFloat() / bounds.outHeight else 0f
            } ?: 0f
        } catch (_: Throwable) {
            0f
        }
    }

    @JvmStatic fun iconMaxLongSide(): Int = ICON_MAX_LONG_SIDE
    @JvmStatic fun coverMaxLongSide(): Int = COVER_MAX_LONG_SIDE
    @JvmStatic fun bannerMaxLongSide(): Int = BANNER_MAX_LONG_SIDE

    private val sgdbLink = Regex("""(?i)steamgriddb\.com/game/(\d+)""")
    private val steamLink = Regex("""(?i)store\.steampowered\.com/app/(\d+)""")
    private val steamSource = Regex("""(?i)^steam:\s*(\d+)$""")
    private val sgdbSource = Regex("""(?i)^(?:sgdb:\s*)?(\d+)$""")

    @JvmStatic
    fun parseUserInput(raw: String?): String? {
        val text = raw?.trim()?.takeIf(String::isNotEmpty) ?: return null
        sgdbLink.find(text)?.let { return "sgdb:${it.groupValues[1]}" }
        steamLink.find(text)?.let { return "steam:${it.groupValues[1]}" }
        steamSource.find(text)?.let { return "steam:${it.groupValues[1]}" }
        sgdbSource.find(text)?.let { return "sgdb:${it.groupValues[1]}" }
        if (text.startsWith("http://", ignoreCase = true) || text.startsWith("https://", ignoreCase = true)) {
            return "url:$text"
        }
        return "query:$text"
    }

    @JvmStatic
    fun sourceToInput(source: String?, fallbackName: String?): String? = when {
        source.isNullOrEmpty() -> fallbackName
        source.startsWith("query:") -> source.removePrefix("query:")
        source.startsWith("sgdb:") -> "https://www.steamgriddb.com/game/${source.removePrefix("sgdb:")}"
        source.startsWith("steam:") -> source
        else -> fallbackName
    }

    private fun run(job: Job): Result {
        val result = Result()
        val context = requireNotNull(job.context).applicationContext
        val currentBlock = activeBlock(System.currentTimeMillis())
        if (!job.force && currentBlock != null) {
            result.message = currentBlock.reason
            return result
        }

        val auth = "Bearer ${RemoteSources.steamGridApiKey(context)}"
        try {
            val target = resolve(context, auth, job)
            val cover = job.coverFile
            val banner = job.bannerFile
            if (target == null) {
                result.message = "No matching game found on SteamGridDB"
                if (cover != null) markMiss(context, KIND_COVER, job.baseName)
                if (banner != null) markMiss(context, KIND_BANNER, job.baseName)
                return result
            }
            result.resolved = true
            if (cover != null) result.coverSaved = fetchKind(context, auth, target, KIND_COVER, cover, job, result)
            if (banner != null) result.bannerSaved = fetchKind(context, auth, target, KIND_BANNER, banner, job, result)
            if (!result.anySaved()) {
                result.message = "SteamGridDB has no artwork for this game"
            } else if (job.replaceStale) {
                if (result.coverEmpty) cover?.delete()
                if (result.bannerEmpty) banner?.delete()
            }
        } catch (_: AuthException) {
            val reason = "SteamGridDB rejected the API key"
            blockRequests(reason)
            result.authProblem = true
            result.message = "$reason - check it in Settings"
        } catch (_: RateLimitException) {
            val reason = "SteamGridDB rate limit reached, try again later"
            blockRequests(reason)
            result.message = reason
        } catch (error: IOException) {
            Log.w(TAG, "Network error: ${error.message}")
            markTransient(job)
            result.message = "Network error - check your connection"
        } catch (error: RuntimeException) {
            Log.w(TAG, "Artwork lookup failed", error)
            markTransient(job)
            result.message = if (error is JsonParseException) "Unexpected response from SteamGridDB"
            else "Artwork lookup failed (${error.javaClass.simpleName})"
        }
        return result
    }

    private fun markTransient(job: Job) {
        val now = System.currentTimeMillis()
        if (job.coverFile != null) transientFailures["$KIND_COVER:${job.baseName}"] = now
        if (job.bannerFile != null) transientFailures["$KIND_BANNER:${job.baseName}"] = now
    }

    private fun resolve(context: Context, auth: String, job: Job): Target? {
        val source = job.source
        if (source != null && source.startsWith("sgdb:")) {
            return source.removePrefix("sgdb:").trim().toIntOrNull()?.takeIf { it > 0 }?.let { Target(sgdbId = it) }
        }
        if (source != null && source.startsWith("steam:")) {
            return source.removePrefix("steam:").trim().toLongOrNull()?.takeIf { it > 0 }?.let { Target(steamAppId = it) }
        }

        val queries: List<String>
        val automatic: Boolean
        if (source != null && source.startsWith("query:")) {
            queries = listOf(source.removePrefix("query:").trim())
            automatic = false
        } else {
            val cached = cachePrefs(context).getInt("id:${job.baseName}", 0)
            if (cached > 0 && !job.force) return Target(sgdbId = cached)
            queries = try {
                buildQueries(job.name, job.windowsPath)
            } catch (error: RuntimeException) {
                Log.w(TAG, "buildQueries failed, using the plain name", error)
                listOf(job.name?.trim().orEmpty())
            }
            automatic = true
        }

        var best: Match? = null
        for (query in queries) {
            if (query.isEmpty()) continue
            val match = search(context, auth, query) ?: continue
            if (best == null || match.score > best.score) best = match
            if (best.score >= EARLY_STOP_SCORE) break
        }
        if (best == null || (automatic && best.score < AUTO_MATCH_THRESHOLD)) return null
        if (automatic) cachePrefs(context).edit().putInt("id:${job.baseName}", best.game.id).apply()
        return Target(sgdbId = best.game.id)
    }

    private fun search(context: Context, auth: String, query: String): Match? {
        val response = api(context).searchGame(auth, query).execute()
        checkHttp(response.code())
        if (!response.isSuccessful) return null
        return response.body()?.data?.asSequence()?.filterNotNull()?.filter { it.id > 0 }
            ?.map { Match(it, similarity(query, it.name)) }
            ?.maxByOrNull { it.score }
    }

    private fun fetchKind(
        context: Context,
        auth: String,
        target: Target,
        kind: String,
        dest: File,
        job: Job,
        result: Result,
    ): Boolean {
        val cover = kind == KIND_COVER
        val rank = if (cover) coverDimensions else bannerDimensions
        val dimensions = rank.joinToString(",")
        val service = api(context)
        val request = if (target.steamAppId > 0) {
            service.getGridsBySteamAppId(auth, target.steamAppId, null, dimensions, "static")
        } else {
            service.getGridsByGameId(auth, target.sgdbId, null, dimensions, "static")
        }
        val response = request.execute()
        checkHttp(response.code())
        val ranked = if (response.isSuccessful) {
            response.body()?.data.orEmpty().filterNotNull().filter { !it.url.isNullOrEmpty() }.sortedWith(
                compareBy<SteamGridGridsResponse.Grid> { !it.style.equals("alternate", ignoreCase = true) }
                    .thenBy { dimensionRank(it, rank) },
            )
        } else {
            emptyList()
        }

        if (ranked.isEmpty()) {
            markMiss(context, kind, job.baseName)
            if (cover) result.coverEmpty = true else result.bannerEmpty = true
            return false
        }

        val maxSide = if (cover) COVER_MAX_LONG_SIDE else BANNER_MAX_LONG_SIDE
        val key = "$kind:${job.baseName}"
        for (grid in ranked.take(3)) {
            if (downloadTo(grid.url, dest, maxSide)) {
                cachePrefs(context).edit().remove("miss:$key").apply()
                transientFailures.remove(key)
                return true
            }
        }
        transientFailures[key] = System.currentTimeMillis()
        return false
    }

    private fun dimensionRank(grid: SteamGridGridsResponse.Grid, rank: List<String>): Int {
        val index = rank.indexOf("${grid.width}x${grid.height}")
        return if (index >= 0) index else rank.size
    }

    private fun markMiss(context: Context, kind: String, baseName: String?) {
        cachePrefs(context).edit().putLong("miss:$kind:$baseName", System.currentTimeMillis()).apply()
    }

    private fun checkHttp(code: Int) {
        when (code) {
            401, 403 -> throw AuthException()
            429 -> throw RateLimitException()
        }
    }

    private fun api(context: Context): SteamGridDBApi {
        val base = RemoteSources.steamGridBase(context)
        cachedApi?.takeIf { it.requestedBase == base }?.let { return it.api }

        return synchronized(apiLock) {
            val current = cachedApi
            if (current != null && current.requestedBase == base) {
                current.api
            } else {
                val gson = GsonBuilder()
                    .registerTypeAdapter(SteamGridGridsResponse::class.java, SteamGridGridsResponseDeserializer())
                    .create()
                val builder = Retrofit.Builder().client(http).addConverterFactory(GsonConverterFactory.create(gson))
                val retrofit = try {
                    builder.baseUrl(base).build()
                } catch (_: IllegalArgumentException) {
                    builder.baseUrl(RemoteSources.DEFAULT_STEAMGRID).build()
                }
                val service = retrofit.create(SteamGridDBApi::class.java)
                cachedApi = ApiEndpoint(base, service)
                service
            }
        }
    }

    private fun downloadTo(url: String?, dest: File, maxLongSide: Int): Boolean = try {
        val fetch = Downloader.Fetch.limit(MAX_DOWNLOAD_BYTES).timeouts(10_000, 20_000, 40_000)
        saveBytes(Downloader.fetchBytes(url, fetch), dest, maxLongSide)
    } catch (error: Exception) {
        Log.w(TAG, "Image download failed: ${error.message}")
        false
    }

    private fun readLimited(input: InputStream, limit: Int): ByteArray? {
        val output = ByteArrayOutputStream(64 * 1024)
        val buffer = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) return output.toByteArray()
            total += count
            if (total > limit) return null
            output.write(buffer, 0, count)
        }
    }

    private fun saveBytes(data: ByteArray, dest: File, maxLongSide: Int): Boolean {
        if (maxLongSide <= 0) return false
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false

        val target = dest.absoluteFile.toPath()
        val longSide = maxOf(bounds.outWidth, bounds.outHeight)
        return try {
            Files.createDirectories(target.parent)
            val temporary = Files.createTempFile(target.parent, ".winlite-artwork-", ".tmp")
            try {
                if (longSide <= maxLongSide) {
                    Files.write(temporary, data)
                } else if (!writeScaledPng(data, temporary, longSide, maxLongSide)) {
                    return false
                }
                Files.move(temporary, target, ATOMIC_MOVE, REPLACE_EXISTING)
                true
            } finally {
                Files.deleteIfExists(temporary)
            }
        } catch (error: Exception) {
            Log.w(TAG, "Saving image failed: ${error.message}")
            false
        }
    }

    private fun writeScaledPng(data: ByteArray, output: Path, longSide: Int, maxLongSide: Int): Boolean {
        val options = BitmapFactory.Options().apply {
            inSampleSize = (longSide / (maxLongSide * 2L)).toInt().coerceAtLeast(1)
        }
        val decoded = BitmapFactory.decodeByteArray(data, 0, data.size, options) ?: return false
        var scaled = decoded
        try {
            val scale = maxLongSide.toFloat() / maxOf(decoded.width, decoded.height)
            if (scale < 1f) {
                scaled = Bitmap.createScaledBitmap(
                    decoded,
                    (decoded.width * scale).roundToInt().coerceAtLeast(1),
                    (decoded.height * scale).roundToInt().coerceAtLeast(1),
                    true,
                )
            }
            return Files.newOutputStream(output).use { scaled.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } finally {
            if (scaled !== decoded) scaled.recycle()
            decoded.recycle()
        }
    }

    private val genericNames = setOf(
        "game", "games", "launcher", "setup", "installer", "start", "run", "update", "patch", "loader",
        "client", "app", "main", "boot", "play", "application", "shipping", "x64", "x86", "win64",
        "win32", "binaries", "bin", "bin32", "bin64", "system", "system32", "release", "retail",
        "common", "steamapps", "steam", "program files", "program files x86", "users", "storage",
        "sdcard", "emulated", "download", "downloads", "drive c", "windows", "data", "content",
        "engine", "exe", "wine", "z", "c", "d", "e", "f", "g",
    )
    private val stopTokens = setOf("the", "a", "an", "of", "and")
    private val bracketedNotes = Regex("""\[[^\]]*\]|\([^)]*\)""")
    private val dottedVersion = Regex("""(?i)\bv?\d+(?:\.\d+)+\b""")
    private val prefixedVersion = Regex("""(?i)\bv\d+\b""")
    private val releaseTags = Regex(
        """(?i)\b(repack|setup|installer|portable|goty|gog|fitgirl|dodi|codex|skidrow|win64|win32|x64|x86|shipping)\b""",
    )
    private val querySeparators = Regex("""[^\p{L}\p{N}' ]+""")
    private val tokenSeparators = Regex("""[^\p{L}\p{N}]+""")
    private val whitespace = Regex("""\s+""")
    private val camelBoundaries = listOf(
        Regex("""(?<=\p{Ll})(?=\p{Lu})"""),
        Regex("""(?<=\p{Lu})(?=\p{Lu}\p{Ll})"""),
        Regex("""(?<=\p{L})(?=\p{N})"""),
        Regex("""(?<=\p{N})(?=\p{L})"""),
    )
    private val numbersOnly = Regex("""^[\p{N} ]+$""")
    private val romanNumeral = Regex("[ivx]+")
    private val accentMarks = Regex("""\p{M}+""")
    private val pathSeparators = Regex("/+").toPattern()

    /** Search the shortcut name, up to four parent folders and the executable name in that order. */
    private fun buildQueries(name: String?, windowsPath: String?): List<String> {
        val queries = linkedMapOf<String, String>()
        fun addQuery(query: String) {
            val text = query.trim()
            if (text.length < 2 || isGeneric(text) || numbersOnly.matches(text)) return
            queries.putIfAbsent(text.lowercase(Locale.ROOT), text)
        }

        val cleanedName = cleanQuery(name)
        addQuery(cleanedName)
        addQuery(splitCamel(cleanedName))
        if (!windowsPath.isNullOrEmpty()) {
            val normalized = NativeWindows.unix(windowsPath.replace('"', ' ').trim())
            val parts = pathSeparators.split(normalized)
            var folders = 0
            for (index in parts.size - 2 downTo 0) {
                val cleaned = cleanQuery(parts[index])
                if (isGeneric(cleaned)) continue
                addQuery(cleaned)
                addQuery(splitCamel(cleaned))
                if (++folders == 4) break
            }
            val exe = parts.lastOrNull()?.trim().orEmpty()
            val dot = exe.lastIndexOf('.')
            val stem = if (dot > 0) exe.substring(0, dot) else exe
            addQuery(splitCamel(cleanQuery(stem)))
        }
        return queries.values.take(MAX_QUERIES)
    }

    private fun isGeneric(text: String): Boolean {
        val key = tokenSeparators.replace(text.lowercase(Locale.ROOT), " ").trim()
        return key.isEmpty() || key in genericNames
    }

    private fun cleanQuery(raw: String?): String {
        val name = raw.orEmpty()
            .replace(bracketedNotes, " ")
            .replace(dottedVersion, " ")
            .replace(prefixedVersion, " ")
            .replace('_', ' ').replace('-', ' ').replace('.', ' ')
            .replace(releaseTags, " ")
            .replace(querySeparators, " ")
        return name.replace(whitespace, " ").trim()
    }

    private fun splitCamel(text: String): String =
        camelBoundaries.fold(text) { name, boundary -> name.replace(boundary, " ") }.replace(whitespace, " ").trim()

    private fun similarity(query: String?, title: String?): Double {
        val queryTokens = tokens(query)
        val titleTokens = tokens(title)
        if (queryTokens.isEmpty() || titleTokens.isEmpty()) return 0.0
        val compactQuery = queryTokens.joinToString("")
        val compactTitle = titleTokens.joinToString("")
        if (compactQuery == compactTitle) return 1.0

        val shorter = minOf(compactQuery.length, compactTitle.length)
        val longer = maxOf(compactQuery.length, compactTitle.length)
        if (shorter >= 4 && (compactTitle in compactQuery || compactQuery in compactTitle)) {
            return 0.6 + 0.3 * shorter / longer
        }

        val querySet = queryTokens.toSet() - stopTokens
        val titleSet = titleTokens.toSet() - stopTokens
        if (querySet.isEmpty() || titleSet.isEmpty()) return 0.0
        return querySet.intersect(titleSet).size.toDouble() / querySet.union(titleSet).size
    }

    private fun tokens(text: String?): List<String> {
        val normalized = Normalizer.normalize(text.orEmpty(), Normalizer.Form.NFD)
            .replace(accentMarks, "")
            .lowercase(Locale.ROOT)
        val words = normalized.split(tokenSeparators).filter(String::isNotEmpty)
        return words.mapIndexed { index, token ->
            val lastWord = index == words.lastIndex && words.size >= 2
            romanToDigits(token, lastWord) ?: token
        }
    }

    // A single I, V or X is a sequel number only at the end of a multiword title.
    private fun romanToDigits(token: String, lastWord: Boolean): String? {
        if (token.length == 1) {
            if (!lastWord) return null
            return when (token[0]) {
                'i' -> "1"
                'v' -> "5"
                'x' -> "10"
                else -> null
            }
        }
        if (token.length > 4 || !romanNumeral.matches(token)) return null
        var total = 0
        var previous = 0
        for (index in token.indices.reversed()) {
            val value = when (token[index]) {
                'i' -> 1
                'v' -> 5
                else -> 10
            }
            total += if (value < previous) -value else value
            previous = maxOf(previous, value)
        }
        return total.takeIf { it in 2..20 }?.toString()
    }
}
