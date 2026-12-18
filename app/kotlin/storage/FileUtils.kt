package com.winlite.storage

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.system.ErrnoException
import android.system.Os
import android.util.Log
import com.winlite.platform.Callback
import com.winlite.platform.util.StringUtils
import com.winlite.storage.windows.NativeWindows
import java.io.File
import java.io.IOException
import java.net.URLDecoder
import java.nio.file.Files
import java.util.UUID

@Suppress("DEPRECATION", "UNUSED_PARAMETER")
object FileUtils {
    private const val TAG = "FileUtils"

    @JvmStatic
    fun read(context: Context, assetFile: String): ByteArray? = try {
        context.assets.open(assetFile).use(StreamUtils::copyToByteArray)
    } catch (_: IOException) {
        null
    }

    @JvmStatic
    fun read(file: File): ByteArray? = try {
        NativeFiles.load(NativeFiles.path(file))
    } catch (_: IOException) {
        null
    }

    @JvmStatic
    fun readString(context: Context, assetFile: String): String =
        read(context, assetFile)?.toString(Charsets.UTF_8).orEmpty()

    @JvmStatic
    fun readString(file: File): String = read(file)?.toString(Charsets.UTF_8).orEmpty()

    @JvmStatic
    fun readString(context: Context, uri: Uri): String? = try {
        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { reader ->
            buildString { reader.forEachLine { append(it) } }
        }
    } catch (_: IOException) {
        null
    }

    @JvmStatic
    fun write(file: File, data: ByteArray): Boolean = try {
        NativeFiles.store(NativeFiles.path(file), data, null)
        true
    } catch (_: IOException) {
        false
    }

    @JvmStatic
    fun writeString(file: File, data: String): Boolean = write(file, data.toByteArray())

    @JvmStatic
    fun symlink(target: File, link: File): Boolean = symlink(target.absolutePath, link.absolutePath)

    @JvmStatic
    fun symlink(target: String, link: String): Boolean = try {
        NativeFiles.linkTo(target.toByteArray(), NativeFiles.path(File(link)))
        true
    } catch (_: IOException) {
        false
    }

    @JvmStatic
    fun isSymlink(file: File): Boolean = Files.isSymbolicLink(file.toPath())

    private fun remove(file: File?, clear: Boolean): Boolean {
        if (file == null) return false
        return try {
            NativeFiles.remove(NativeFiles.path(file), clear)
            true
        } catch (_: IOException) {
            false
        }
    }

    @JvmStatic
    fun delete(file: File?): Boolean = remove(file, false)

    @JvmStatic
    fun clear(file: File?): Boolean = remove(file, true)

    @JvmStatic
    fun isEmpty(file: File?): Boolean = try {
        file == null || NativeFiles.empty(NativeFiles.path(file))
    } catch (_: IOException) {
        false
    }

    @JvmStatic
    fun copy(from: File, to: File): Boolean = copy(from, to, null)

    @JvmStatic
    fun copy(from: File, to: File, callback: Callback<File>?): Boolean =
        NativeFiles.copy(from, to, callback, 0)

    @JvmStatic
    fun copyWithMode(from: File, to: File, mode: Int): Boolean =
        NativeFiles.copy(from, to, null, mode)

    @JvmStatic
    fun copy(context: Context?, src: Any?, dst: File, callback: Callback<File>?): Boolean {
        if (src is File) return copy(src, dst, callback)
        if (src !is Uri) return false
        requireNotNull(context) { "Context required for URI" }
        try {
            val stream = context.contentResolver.openInputStream(src) ?: return false
            stream.use { NativeFiles.store(NativeFiles.path(dst), null, it) }
        } catch (_: IOException) {
            return false
        } catch (_: SecurityException) {
            return false
        }
        callback?.call(dst)
        return true
    }

    @JvmStatic
    fun copy(context: Context?, uri: Uri?, dest: File): Boolean = copy(context, uri, dest, null)

    @JvmStatic
    fun copy(context: Context, asset: String, dst: File): Boolean {
        val assets = context.assets
        return try {
            val children = assets.list(asset)
            if (!children.isNullOrEmpty()) {
                if (isSymlink(dst) || (!dst.isDirectory && !dst.mkdirs())) return false
                val prefix = StringUtils.addEndSlash(asset)
                children.all { copy(context, prefix + it, File(dst, it)) }
            } else {
                val target = if (dst.isDirectory) File(dst, getName(asset)) else dst
                assets.open(asset).use { NativeFiles.store(NativeFiles.path(target), null, it) }
                true
            }
        } catch (_: IOException) {
            false
        }
    }

    @JvmStatic
    fun readLines(file: File): ArrayList<String> {
        val lines = ArrayList<String>()
        try {
            file.forEachLine { lines.add(it) }
        } catch (error: IOException) {
            error.printStackTrace()
        }
        return lines
    }

    @JvmStatic
    fun getName(path: String?): String = NativeWindows.pathPart(path, NativeWindows.NAME)

    @JvmStatic
    fun getBasename(path: String?): String = NativeWindows.pathPart(path, NativeWindows.STEM)

    @JvmStatic
    fun getDirname(path: String?): String = NativeWindows.pathPart(path, NativeWindows.DIRECTORY)

    @JvmStatic
    fun chmod(file: File, mode: Int) {
        try {
            Os.chmod(file.absolutePath, mode)
        } catch (_: ErrnoException) {
        }
    }

    @JvmStatic
    fun createTempFile(parent: File?, prefix: String?): File {
        var candidate: File
        do {
            val id = UUID.randomUUID().toString().replace("-", "")
            candidate = File(parent, "$prefix-$id.tmp")
        } while (candidate.exists())
        return candidate
    }

    @JvmStatic
    fun getFilePathFromUriUsingSAF(context: Context?, uri: Uri): String? {
        Log.d(TAG, "getFilePathFromUriUsingSAF called with URI: $uri")
        val uriPath = uri.path
        if (uri.scheme == "file" || (uri.scheme == null && uriPath?.startsWith('/') == true)) return uriPath

        val documentId = try {
            DocumentsContract.getTreeDocumentId(uri)
        } catch (error: IllegalArgumentException) {
            Log.e(TAG, "Invalid URI: $uri", error)
            return null
        }
        Log.d(TAG, "Document ID: $documentId")
        val parts = documentId.split(':', limit = 3)
        val type = parts[0]
        val path = URLDecoder.decode(parts.getOrElse(1) { "" }, "UTF-8")
        if (type.equals("primary", ignoreCase = true)) {
            return "${Environment.getExternalStorageDirectory()}/$path"
        }

        val volume = File("/storage", type)
        val location = if (path.isEmpty()) volume else File(volume, path)
        if (location.exists()) return location.path
        Log.w(TAG, "$location is not accessible, falling back to /mnt/media_rw")
        return "/mnt/media_rw/$type/$path"
    }

    @JvmStatic
    fun getFilePathFromUri(context: Context?, uri: Uri): String? {
        Log.d(TAG, "getFilePathFromUri called with URI: $uri")
        return getFilePathFromUriUsingSAF(context, uri).also { Log.d(TAG, "File path obtained: $it") }
    }

    @JvmStatic
    fun contentEquals(origin: File, target: File): Boolean = try {
        NativeFiles.equal(NativeFiles.path(origin), NativeFiles.path(target))
    } catch (_: IOException) {
        false
    }

    @JvmStatic
    fun getSize(context: Context, assetFile: String): Long = try {
        context.assets.open(assetFile).use { it.available().toLong() }
    } catch (_: IOException) {
        0L
    }

    @JvmStatic
    fun getInternalStorageSize(): Long {
        val stats = StatFs(Environment.getDataDirectory().path)
        return stats.blockCountLong * stats.blockSizeLong
    }

    @JvmStatic
    fun isDirectory(context: Context, assetFile: String): Boolean = try {
        !context.assets.list(assetFile).isNullOrEmpty()
    } catch (_: IOException) {
        false
    }

    @JvmStatic
    fun getFileSuffix(file: File): String = getFileSuffix(file.absolutePath)

    @JvmStatic
    fun getFileSuffix(path: String?): String = path?.substringAfterLast('.').orEmpty()

    @JvmStatic
    fun getFileFromUri(context: Context, uri: Uri): File? {
        Log.d(TAG, "getFileFromUri called with URI: $uri")
        val localFile = getFilePathFromUriUsingSAF(context, uri)?.let(::File)
        if (localFile?.exists() == true) return localFile

        try {
            val tempFile = File.createTempFile("restore_", ".tmp", context.cacheDir)
            if (copy(context, uri, tempFile)) return tempFile
            tempFile.delete()
        } catch (error: IOException) {
            Log.e(TAG, "Failed to open URI: $uri", error)
        }
        return null
    }

    @JvmStatic
    fun getUriFileName(context: Context, uri: Uri): String? {
        if (uri.scheme == "file") return uri.path?.let { File(it).name }

        return context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index >= 0) cursor.getString(index) else null
        }
    }

    @JvmStatic
    fun fileContainsAny(file: File, vararg markers: String): Boolean {
        val needles = Array(markers.size) { markers[it].toByteArray(Charsets.US_ASCII) }
        return try {
            NativeFiles.contains(NativeFiles.path(file), needles)
        } catch (_: IOException) {
            false
        }
    }
}
