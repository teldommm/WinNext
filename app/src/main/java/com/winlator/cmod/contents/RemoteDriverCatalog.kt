package com.winlator.cmod.contents

import android.content.Context
import android.net.Uri
import com.winlator.cmod.contentdialog.DriverRepo
import com.winlator.cmod.core.Downloader
import com.winlator.cmod.core.RemoteSources
import com.winlator.cmod.core.Sha256Util
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

object RemoteDriverCatalog {
    private const val LISTING_MAX_BYTES = 4 * 1024 * 1024
    private const val MAX_DRIVERS_PER_REPO = 150
    private const val PER_PAGE = 100
    private const val MAX_PAGES = 3
    private const val FRESH_MS = 2 * 60 * 1000L
    private val cacheLock = Any()
    private val zipSuffix = Regex("""\.zip$""", RegexOption.IGNORE_CASE)

    class Entry internal constructor(
        @JvmField val repository: String,
        @JvmField val name: String,
        @JvmField val url: String,
        @JvmField val sha256: String?,
        @JvmField val publishedAt: Long,
    )

    class RepoResult internal constructor(
        @JvmField val entries: List<Entry>,
        @JvmField val warning: String?,
    )

    @JvmStatic
    fun load(context: Context, errors: MutableList<String>): List<Entry> {
        val result = ArrayList<Entry>()
        for (repo in RemoteSources.driverRepos(context)) {
            if (repo.apiUrl.trim { it <= ' ' }.isEmpty()) continue
            try {
                val loaded = loadRepo(context, repo)
                result.addAll(loaded.entries)
                loaded.warning?.let { errors.add("${repo.name}: $it") }
            } catch (e: Downloader.DownloadException) {
                errors.add("${repo.name}: ${e.userMessage()}")
            }
        }
        return result
    }

    /** Fetch up to three release pages, falling back to the saved copy if a request fails. */
    @JvmStatic
    @Throws(Downloader.DownloadException::class)
    fun loadRepo(context: Context, repo: DriverRepo): RepoResult {
        val base = repo.apiUrl.trim { it <= ' ' }.toHttpUrlOrNull()
            ?: throw Downloader.DownloadException(Downloader.Reason.INVALID_URL, "Invalid address")

        val directory = File(context.cacheDir, "driver-repos")
        val entries = ArrayList<Entry>()
        var warning: String? = null
        for (page in 1..MAX_PAGES) {
            val loaded = try {
                fetchPage(directory, pageUrl(base, page))
            } catch (e: Downloader.DownloadException) {
                if (page == 1) throw e
                if (warning == null) warning = "${e.userMessage()} (older releases are missing)"
                break
            }
            if (warning == null) warning = loaded.warning
            parseReleases(repo, loaded.releases, entries, MAX_DRIVERS_PER_REPO)
            if (entries.size >= MAX_DRIVERS_PER_REPO || loaded.releases.length() < PER_PAGE) break
        }
        return RepoResult(entries.distinctBy(Entry::url).toMutableList(), warning)
    }

    private fun pageUrl(base: HttpUrl, page: Int): HttpUrl = base.newBuilder().apply {
        if (base.queryParameter("per_page") == null) setQueryParameter("per_page", PER_PAGE.toString())
        if (page > 1) setQueryParameter("page", page.toString())
    }.build()

    private class Page(val releases: JSONArray, val warning: String? = null)

    private fun fetchPage(directory: File, url: HttpUrl): Page {
        val key = Sha256Util.hex(url.toString().toByteArray())
        val bodyFile = File(directory, "$key.json")
        val etagFile = File(directory, "$key.etag")

        val (cached, etag) = synchronized(cacheLock) {
            val releases = readCachedArray(bodyFile)
            val age = System.currentTimeMillis() - bodyFile.lastModified()
            if (releases != null && age in 0 until FRESH_MS) return Page(releases)
            releases to if (releases == null) null else readText(etagFile)
        }

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", Downloader.USER_AGENT)
            .header("Accept", "application/vnd.github+json")
        if (!etag.isNullOrEmpty()) request.header("If-None-Match", etag)

        val failure = try {
            Downloader.client().newCall(request.build()).execute().use { response ->
                val code = response.code
                if (code == 304 && cached != null) {
                    bodyFile.setLastModified(System.currentTimeMillis())
                    return Page(cached)
                }
                if (!response.isSuccessful) throw httpError(code)
                val body = response.body
                    ?: throw Downloader.DownloadException(Downloader.Reason.BAD_RESPONSE, "The server sent an empty response")
                if (body.contentLength() > LISTING_MAX_BYTES) throw tooLarge()

                val text = readLimited(body.byteStream()).toString(Charsets.UTF_8)
                val releases = try {
                    JSONArray(text)
                } catch (_: JSONException) {
                    throw Downloader.DownloadException(Downloader.Reason.BAD_RESPONSE, apiMessage(text))
                }
                writeCache(directory, bodyFile, etagFile, text, response.header("ETag"))
                return Page(releases)
            }
        } catch (e: Downloader.DownloadException) {
            e
        } catch (e: IOException) {
            val detail = e.message?.take(80)
            val message = if (detail.isNullOrEmpty()) "Network error" else "Network error ($detail)"
            Downloader.DownloadException(Downloader.Reason.NETWORK, message, 0, e)
        }
        if (cached != null) return Page(cached, "${failure.userMessage()} (showing the saved list)")
        throw failure
    }

    private fun httpError(code: Int): Downloader.DownloadException {
        val hint = when (code) {
            404 -> " (not found)"
            403, 429 -> " (access denied or rate limited)"
            else -> ""
        }
        return Downloader.DownloadException(Downloader.Reason.HTTP, "Server returned HTTP $code$hint", code, null)
    }

    private fun tooLarge() = Downloader.DownloadException(Downloader.Reason.TOO_LARGE, "The response is too large")

    private fun readLimited(input: InputStream): ByteArray {
        val output = ByteArrayOutputStream(16 * 1024)
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (output.size() + count > LISTING_MAX_BYTES) throw tooLarge()
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private fun readCachedArray(file: File): JSONArray? {
        val text = readText(file) ?: return null
        return try {
            JSONArray(text)
        } catch (_: JSONException) {
            file.delete()
            null
        }
    }

    private fun readText(file: File): String? {
        if (!file.isFile) return null
        return try {
            file.readText(Charsets.UTF_8).trim { it <= ' ' }
        } catch (_: IOException) {
            null
        }
    }

    private fun writeCache(directory: File, bodyFile: File, etagFile: File, text: String, etag: String?) {
        synchronized(cacheLock) {
            try {
                if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) return
                val temporary = Files.createTempFile(directory.toPath(), bodyFile.name, ".tmp")
                try {
                    Files.write(temporary, text.toByteArray())
                    // Discard the previous tag before publishing a different response body.
                    Files.deleteIfExists(etagFile.toPath())
                    Files.move(temporary, bodyFile.toPath(), REPLACE_EXISTING)
                    val clean = etag.orEmpty().trim { it <= ' ' }
                    if (clean.isNotEmpty()) etagFile.writeText(clean, Charsets.UTF_8)
                } finally {
                    Files.deleteIfExists(temporary)
                }
            } catch (_: IOException) {
                // A successful network response remains usable without the disk cache.
            }
        }
    }

    private fun apiMessage(text: String): String {
        try {
            val message = JSONObject(text).optString("message", "").trim { it <= ' ' }
            if (message.isNotEmpty()) return message.take(80)
        } catch (_: JSONException) {
        }
        return "unexpected response from the server"
    }

    private fun parseReleases(repo: DriverRepo, releases: JSONArray, entries: MutableList<Entry>, max: Int) {
        for (index in 0 until releases.length()) {
            if (entries.size >= max) break
            val release = releases.optJSONObject(index) ?: continue
            val assets = release.optJSONArray("assets") ?: continue
            val releaseName = release.optString("name", release.optString("tag_name", "")).trim { it <= ' ' }
            val publishedAt = parseTime(release.optString("published_at", release.optString("created_at", "")))
            val zipAssets = ArrayList<JSONObject>()
            for (assetIndex in 0 until assets.length()) {
                val asset = assets.optJSONObject(assetIndex) ?: continue
                val url = asset.optString("browser_download_url", "")
                val name = asset.optString("name", "")
                if (url.isNotEmpty() && name.lowercase(Locale.ENGLISH).endsWith(".zip")) zipAssets.add(asset)
            }

            for (asset in zipAssets) {
                if (entries.size >= max) break
                val url = asset.optString("browser_download_url", "")
                val label = zipSuffix.replaceFirst(asset.optString("name", ""), "").trim { it <= ' ' }
                val name = if (zipAssets.size > 1) label.ifEmpty { releaseName } else releaseName.ifEmpty { label }
                if (name.isNotEmpty()) entries.add(Entry(repo.name, name, url, digestOf(asset), publishedAt))
            }
        }
    }

    private fun parseTime(text: String): Long {
        if (text.isEmpty()) return 0L
        return try {
            val format = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT)
            format.timeZone = TimeZone.getTimeZone("UTC")
            format.parse(text)?.time ?: 0L
        } catch (_: ParseException) {
            0L
        }
    }

    private fun digestOf(asset: JSONObject): String? {
        val digest = asset.optString("digest", "").trim { it <= ' ' }.lowercase(Locale.ROOT)
        return if (digest.startsWith("sha256:") && digest.length == 71) digest.substring(7) else null
    }

    @JvmStatic
    @JvmOverloads
    @Throws(Downloader.DownloadException::class)
    fun installOrThrow(context: Context, url: String?, sha256: String?, progress: Downloader.Progress? = null): String {
        val archive = File(context.cacheDir, "winlite-driver-${System.nanoTime()}.zip")
        try {
            Downloader.downloadToFile(url, archive, Downloader.Options().sha256(sha256).progress(progress))
            return AdrenotoolsManager(context).installDriver(Uri.fromFile(archive))
        } finally {
            archive.delete()
        }
    }
}
