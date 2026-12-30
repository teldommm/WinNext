package ui.library

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.function.BooleanSupplier
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import storage.NativeFileIndex

internal data class GameFolder(val directory: File, val executables: List<File>)
internal data class GameResults(val files: List<File>, val partial: Boolean) {
    fun without(imported: Set<File>) = copy(files = files.filterNot { it in imported })
}

internal fun mergeGameResults(previous: GameResults?, more: GameResults): GameResults {
    if (previous == null) return more
    return GameResults((previous.files + more.files).distinct(), previous.partial || more.partial)
}

internal fun scanLocations(folder: File?, primary: File, downloads: File?, removable: List<File>): List<File> {
    if (folder != null) return listOf(folder)
    return (removable + listOfNotNull(downloads, primary)).distinct()
}

private val libraries = setOf("games", "pc games", "pcgames", "common")
private val collections = libraries + setOf("download", "downloads", "steamapps")
private val subfolders = setOf(
    "bin", "bin32", "bin64", "binaries", "win32", "win64", "x86", "x64", "engine",
    "redist", "_commonredist", "support", "installers", "tools", "release", "retail",
    "_crack", "_original", "launcher", "system", "system32", "syswow64"
)

// Work from all paths before assigning groups. For example, Project/Binaries and
// Engine/Binaries can be siblings under a game that has no root executable.
internal fun groupGames(root: File, files: List<File>): List<GameFolder> {
    val chains = files.map { it.parentFile ?: root }.distinct().associateWith { dir ->
        generateSequence(dir) { it.parentFile }
            .takeWhile { it != root && it.name.lowercase() !in collections }.toList().asReversed()
    }
    val anchors = mutableSetOf<File>()
    for ((dir, chain) in chains) {
        // Game libraries may contain titles without a launcher at the top level.
        val title = chain.firstOrNull()
        if (title != null && title.parentFile?.name?.lowercase() in libraries) {
            anchors.add(title)
            continue
        }
        val binary = chain.indexOfFirst { it.name.lowercase() in subfolders }
        when {
            binary > 0 -> anchors.add(chain[binary - 1])
            binary < 0 && chain.isNotEmpty() -> anchors.add(dir)
        }
    }
    val roots = chains.mapValues { (dir, chain) -> chain.firstOrNull { it in anchors } ?: dir }
    return files.groupBy { roots.getValue(it.parentFile ?: root) }
        .map { (dir, paths) -> GameFolder(dir, sortExecutables(dir, paths)) }
}

private fun sortExecutables(dir: File, files: List<File>) = files.sortedWith(
    compareBy<File> {
        val name = it.nameWithoutExtension.lowercase()
        when {
            name.startsWith("unins") || name.startsWith("crash") || name.startsWith("vc_redist") ||
                name == "setup" || name == "dxsetup" -> 2
            name.equals(dir.name, ignoreCase = true) || name.endsWith("-shipping") -> 0
            else -> 1
        }
    }.thenBy { it.parentFile != dir }
        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.path }
)

// The caller runs this on Dispatchers.IO. A selected directory is one game, even
// when it contains multiple builds. Automatic scans keep each volume separate.
internal suspend fun searchGames(
    folder: File?,
    primary: File,
    downloads: File,
    removable: List<File>,
    scanning: suspend (File) -> Unit
): GameResults {
    val context = currentCoroutineContext()
    val cancel = BooleanSupplier { !context.isActive }
    val groups = mutableListOf<GameFolder>()
    var partial = false

    fun walk(dir: File, files: MutableList<File>) {
        context.ensureActive()
        try {
            if (!dir.canRead() || !NativeFileIndex.scanExecutables(dir, cancel) { files.add(it) }) partial = true
        } catch (_: IOException) {
            partial = true
        } catch (_: SecurityException) {
            partial = true
        }
        context.ensureActive()
    }

    if (folder != null) {
        scanning(folder)
        val files = mutableListOf<File>()
        walk(folder, files)
        if (files.isNotEmpty()) groups.add(GameFolder(folder, sortExecutables(folder, files)))
    } else {
        for (root in (removable + primary).distinct()) {
            val files = mutableListOf<File>()
            val entries = NativeFileIndex.entries(root)
            if (entries == null) {
                partial = true
                continue
            }
            // Scan Downloads first and exclude it from the remaining top-level entries.
            val first = entries.firstOrNull { it == downloads && it.isDirectory }
            if (first != null) {
                scanning(first)
                walk(first, files)
            }
            scanning(root)
            fun visit(entry: File) {
                context.ensureActive()
                if (Files.isSymbolicLink(entry.toPath())) return
                when {
                    entry.isDirectory -> walk(entry, files)
                    entry.extension.equals("exe", true) && entry.isFile -> files.add(entry)
                }
            }
            for (entry in entries) {
                if (entry == first) continue
                if (entry.name == "Android" && entry.isDirectory && !Files.isSymbolicLink(entry.toPath())) {
                    // Android protects app data and expansion files. Media is still searchable.
                    val children = NativeFileIndex.entries(entry)
                    if (children == null) partial = true
                    children?.filterNot { it.name == "data" || it.name == "obb" }?.forEach(::visit)
                } else visit(entry)
            }
            if (!root.canRead()) partial = true
            groups.addAll(groupGames(root, files))
        }
    }
    val ordered = groups.sortedBy { it.directory.name.lowercase() }.flatMap { it.executables }
    return GameResults(ordered.distinct(), partial)
}
