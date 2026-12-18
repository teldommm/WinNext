package com.winlite.storage.network

/** Bounded text downloads for profile indexes and profile files. */
object HttpUtils {
    private const val MAX_TEXT_BYTES = 2 * 1024 * 1024

    /** Call on an I/O dispatcher. Returns null when the download fails. */
    @JvmStatic
    fun download(url: String?): String? = try {
        Downloader.fetchText(url, MAX_TEXT_BYTES)
    } catch (_: Downloader.DownloadException) {
        null
    }
}
