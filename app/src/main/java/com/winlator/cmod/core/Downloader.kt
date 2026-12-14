package com.winlator.cmod.core

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Shared HTTP client with bounded in-memory fetches and verified streaming downloads. */
object Downloader {
    enum class Reason {
        INVALID_URL, NETWORK, HTTP, BAD_RESPONSE, TOO_LARGE, SIZE_MISMATCH, HASH_MISMATCH, CANCELED, IO,
    }

    class DownloadException(
        @JvmField val reason: Reason,
        message: String,
        @JvmField val httpCode: Int,
        cause: Throwable?,
    ) : IOException(message, cause) {
        constructor(reason: Reason, message: String) : this(reason, message, 0, null)

        /** Short text meant for a toast or status line. */
        fun userMessage(): String = message!!
    }

    fun interface Progress {
        /** 0..100, or -1 when the total size is unknown. Called from the downloading thread. */
        fun onProgress(percent: Int)
    }

    class Part(@JvmField val url: String?, @JvmField val size: Long)

    class Options {
        internal var expectedSize = 0L
        internal var sha256: String? = null
        internal var progress: Progress? = null
        internal var cancel: AtomicBoolean? = null

        fun expectedSize(size: Long): Options = apply { expectedSize = maxOf(0L, size) }

        fun sha256(hex: String?): Options = apply {
            sha256 = hex?.trim { it <= ' ' }?.takeIf { it.isNotEmpty() }?.lowercase(Locale.ROOT)
        }

        fun progress(progress: Progress?): Options = apply { this.progress = progress }

        fun cancel(cancel: AtomicBoolean?): Options = apply { this.cancel = cancel }
    }

    class Fetch private constructor(internal val maxBytes: Int) {
        internal val headers = LinkedHashMap<String, String>()
        internal var connectMs = 0
        internal var readMs = 0
        internal var callMs = 0

        fun header(name: String, value: String): Fetch = apply { headers[name] = value }

        /** 0 keeps the shared client's value for that timeout. */
        fun timeouts(connectMs: Int, readMs: Int, callMs: Int): Fetch = apply {
            this.connectMs = maxOf(0, connectMs)
            this.readMs = maxOf(0, readMs)
            this.callMs = maxOf(0, callMs)
        }

        companion object {
            @JvmStatic fun limit(maxBytes: Int): Fetch = Fetch(maxBytes)
        }
    }

    // No overall call timeout so big archives can finish.
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    const val USER_AGENT = "Mozilla/5.0 (Linux; Android) AppleWebKit/537.36 WinLite/1.0"

    @JvmStatic
    fun client(): OkHttpClient = client

    @JvmStatic
    @Throws(DownloadException::class)
    fun fetchText(url: String?, maxBytes: Int): String = fetchText(url, Fetch.limit(maxBytes))

    @JvmStatic
    @Throws(DownloadException::class)
    fun fetchText(url: String?, fetch: Fetch): String = fetchBytes(url, fetch).toString(Charsets.UTF_8)

    @JvmStatic
    @Throws(DownloadException::class)
    fun fetchBytes(url: String?, fetch: Fetch): ByteArray {
        val request = buildRequest(url, fetch.headers)
        val http = if (fetch.connectMs > 0 || fetch.readMs > 0 || fetch.callMs > 0) {
            client.newBuilder().apply {
                if (fetch.connectMs > 0) connectTimeout(fetch.connectMs.toLong(), TimeUnit.MILLISECONDS)
                if (fetch.readMs > 0) readTimeout(fetch.readMs.toLong(), TimeUnit.MILLISECONDS)
                if (fetch.callMs > 0) callTimeout(fetch.callMs.toLong(), TimeUnit.MILLISECONDS)
            }.build()
        } else {
            client
        }
        try {
            http.newCall(request).execute().use { response ->
                checkStatus(response)
                val body = response.body ?: throw DownloadException(Reason.BAD_RESPONSE, "The server sent an empty response")
                if (body.contentLength() > fetch.maxBytes) {
                    throw DownloadException(Reason.TOO_LARGE, "The response is too large")
                }
                return readLimited(body.byteStream(), fetch.maxBytes)
            }
        } catch (e: DownloadException) {
            throw e
        } catch (e: IOException) {
            throw network(e)
        }
    }

    private fun readLimited(input: InputStream, maxBytes: Int): ByteArray {
        val output = ByteArrayOutputStream(minOf(maxBytes, 16 * 1024))
        val buffer = ByteArray(8192)
        while (true) {
            val read = input.read(buffer)
            if (read == -1) return output.toByteArray()
            if (output.size() + read > maxBytes) {
                throw DownloadException(Reason.TOO_LARGE, "The response is too large")
            }
            output.write(buffer, 0, read)
        }
    }

    @JvmStatic
    @Throws(DownloadException::class)
    fun downloadToFile(url: String?, dest: File, options: Options?) {
        downloadParts(listOf(Part(url, options?.expectedSize ?: 0L)), dest, options)
    }

    /** Makes the finished file visible only after all parts pass verification. */
    @JvmStatic
    @Throws(DownloadException::class)
    fun downloadParts(parts: List<Part>?, dest: File, options: Options?) {
        if (parts.isNullOrEmpty()) throw DownloadException(Reason.INVALID_URL, "Nothing to download")
        val opts = options ?: Options()
        val parent = dest.absoluteFile.parentFile
        if (parent == null || (!parent.isDirectory && !parent.mkdirs() && !parent.isDirectory)) {
            throw DownloadException(Reason.IO, "Unable to write to storage")
        }

        try {
            Transfer(parts, opts).use { transfer ->
                val sizes = LongArray(parts.size) { parts[it].size }
                when (transfer.save(NativeFiles.path(dest), sizes, opts.expectedSize, opts.sha256?.toByteArray())) {
                    0 -> opts.progress?.onProgress(100)
                    1 -> throw DownloadException(Reason.CANCELED, "Canceled")
                    2 -> throw DownloadException(Reason.SIZE_MISMATCH, "The downloaded file has the wrong size")
                    3 -> throw DownloadException(Reason.HASH_MISMATCH, "The file failed the SHA-256 integrity check")
                    else -> throw DownloadException(Reason.IO, "Unable to save the downloaded file")
                }
            }
        } catch (e: DownloadException) {
            throw e
        } catch (e: IOException) {
            throw network(e)
        }
    }

    // Native owns the output. This adapter owns at most one HTTP response across callbacks.
    private class Transfer(
        private val parts: List<Part>,
        private val options: Options,
    ) : AutoCloseable {
        private var response: Response? = null

        @Throws(IOException::class)
        external fun save(file: ByteArray, sizes: LongArray, total: Long, hash: ByteArray?): Int

        @Throws(IOException::class)
        private fun open(index: Int): InputStream {
            close()
            val opened = client.newCall(buildRequest(parts[index].url)).execute()
            response = opened
            checkStatus(opened)
            val body = opened.body ?: throw DownloadException(Reason.BAD_RESPONSE, "The server sent an empty response")
            return body.byteStream()
        }

        private fun length(): Long = response!!.body!!.contentLength()

        private fun canceled(): Boolean = options.cancel?.get() == true

        private fun progress(value: Int) {
            options.progress?.onProgress(value)
        }

        override fun close() {
            response?.close()
            response = null
        }

        companion object {
            init {
                System.loadLibrary("winlite_files")
            }
        }
    }

    private fun buildRequest(url: String?, headers: Map<String, String> = emptyMap()): Request {
        val parsed = url?.trim { it <= ' ' }?.toHttpUrlOrNull()
            ?: throw DownloadException(Reason.INVALID_URL, "Invalid address")
        val builder = Request.Builder().url(parsed).header("User-Agent", USER_AGENT)
        for ((key, value) in headers) builder.header(key, value)
        return builder.build()
    }

    private fun checkStatus(response: Response) {
        if (response.isSuccessful) return
        val code = response.code
        val hint = when (code) {
            404 -> " (not found)"
            403, 429 -> " (access denied or rate limited)"
            else -> ""
        }
        throw DownloadException(Reason.HTTP, "Server returned HTTP $code$hint", code, null)
    }

    private fun network(e: IOException): DownloadException {
        val detail = e.message
        val text = if (detail.isNullOrEmpty()) "Network error" else "Network error (${detail.take(80)})"
        return DownloadException(Reason.NETWORK, text, 0, e)
    }
}
