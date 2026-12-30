package ui.filemanager

import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import storage.NativeFileIndex
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.Locale

data class FileEntryUiModel(
    val file: File,
    val isDirectory: Boolean,
    val isExecutable: Boolean,
    val sizeBytes: Long,
    val lastModified: Long,
    val iconCachePath: String?
) {
    val path: String get() = file.absolutePath
    val name: String = file.name
}

internal fun canonicalPath(file: File): String = try {
    file.canonicalPath
} catch (_: IOException) {
    file.absolutePath
}

internal fun insideDrive(dir: File, root: File): Boolean = try {
    dir.canonicalFile.toPath().startsWith(root.canonicalFile.toPath())
} catch (_: IOException) {
    false
}

internal fun externalStorageRoots(context: Context): List<File> {
    val roots = mutableListOf<File>()
    val primaryPath = canonicalPath(Environment.getExternalStorageDirectory())
    val checked = mutableSetOf(primaryPath)
    fun addVolume(dir: File?) {
        if (dir == null || dir.name == "emulated" || dir.name == "self") return
        try {
            val path = dir.canonicalPath
            if (path == "/storage/emulated" || path.startsWith("/storage/emulated/") ||
                path == "/storage/self" || path.startsWith("/storage/self/") || !checked.add(path)) return
            if (!dir.isDirectory || !dir.canRead()) return
            // Opening a stream checks access without listing a potentially large volume.
            Files.newDirectoryStream(dir.toPath()).use { roots.add(dir) }
        } catch (_: IOException) {
            // The volume may have been removed during discovery.
        } catch (_: SecurityException) {
            // Android can report a mounted volume without granting directory access.
        }
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val manager = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
        manager?.storageVolumes?.forEach { if (!it.isPrimary) addVolume(it.directory) }
    }
    for (appDir in context.getExternalFilesDirs(null).orEmpty().filterNotNull()) {
        addVolume(generateSequence(appDir) { it.parentFile }
            .firstOrNull { it.parentFile?.absolutePath == "/storage" })
    }
    for (entry in NativeFileIndex.entries(File("/storage")).orEmpty()) {
        addVolume(entry)
    }
    return roots.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
}

internal fun directoryCrumbs(directory: File, root: File): List<File> {
    val base = root.absoluteFile
    return generateSequence(directory.absoluteFile) { if (it == base) null else it.parentFile }
        .toList().asReversed().dropWhile { it != base }
}

// Both file browsers and the import preview use the same cache identity.
internal fun fileIconPaths(context: Context): (File, Long, Long) -> String {
    val directory = File(context.cacheDir, "file-manager-icons")
    return { file, size, modified ->
        val id = java.util.UUID.nameUUIDFromBytes(canonicalPath(file).toByteArray())
        File(directory, "$id-$size-$modified.png").path
    }
}

// A read failure is distinct from an empty directory or a filter with no matches.
internal fun readFileEntries(
    dir: File,
    hideDots: Boolean = false,
    foldersOnly: Boolean = false,
    extensions: List<String> = emptyList(),
    allowedRoot: File? = null,
    iconCachePath: ((File, Long, Long) -> String)? = null
): List<FileEntryUiModel>? {
    val root = allowedRoot?.let { canonicalPath(it) }
    val entries = mutableListOf<FileEntryUiModel>()
    val readable = NativeFileIndex.list(dir, hideDots, foldersOnly) { name, folder, size, modified ->
        val extension = if (folder) "" else name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (!folder && extensions.isNotEmpty() && extension !in extensions) return@list
        val file = File(dir, name)
        if (root != null) {
            val path = canonicalPath(file)
            if (path != root && !path.startsWith(root + File.separator)) return@list
        }
        val executable = extension == "exe" || extension == "msi" || extension == "bat"
        val cache = if (executable) iconCachePath?.invoke(file, size, modified) else null
        entries.add(FileEntryUiModel(file, folder, executable, size, modified, cache))
    }
    if (!readable) return null
    entries.sortWith(compareByDescending<FileEntryUiModel> { it.isDirectory }
        .thenByDescending { it.isExecutable }
        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    return entries
}
