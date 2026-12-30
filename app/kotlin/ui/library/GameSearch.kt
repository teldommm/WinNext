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
internal data class GameResults(
    val files: List<File>, val partial: Boolean, val directories: Map<File, File> = emptyMap()
) {
    fun without(imported: Set<File>) = copy(files = files.filterNot { it in imported }, directories = directories - imported)
    // Folder identity is the full path, never a display name. Loose files and explicit
    // picks stay independent, even when they happen to have the same parent.
    private val groups = files.groupBy { file ->
        val dir = directories[file]
        if (dir == null || dir.name.lowercase() in collections) file else dir
    }.values.map { paths ->
        val file = paths.first()
        GameFolder(directories[file] ?: file.parentFile ?: file, paths)
    }

    private val hidden = buildSet {
        for (group in groups) {
            val names = mutableSetOf<String>()
            val hasGame = group.executables.any { !isAuxiliary(it) && !isLauncher(it) }
            for (file in group.executables) {
                if (file !in directories) continue
                if (isAuxiliary(file) || (hasGame && isLauncher(file)) || !names.add(file.name.lowercase())) {
                    add(file)
                }
            }
        }
    }

    private fun filtered(selected: Set<File>) = groups.mapNotNull { group ->
        val rows = group.executables.filter { it !in hidden || it in selected }
        if (rows.isEmpty()) null else GameFolder(group.directory, rows)
    }

    private val defaultGroups = if (hidden.isEmpty()) groups else filtered(emptySet())

    // Explicit picks stay visible when the switch is turned off. Normal selection
    // changes reuse the filtered list instead of rebuilding it on every tap.
    fun visibleGroups(showAll: Boolean, selected: Set<File>): List<GameFolder> = when {
        showAll -> groups
        selected.none { it in hidden } -> defaultGroups
        else -> filtered(selected)
    }
}

internal fun mergeGameResults(previous: GameResults?, more: GameResults): GameResults {
    if (previous == null) return more
    return GameResults((previous.files + more.files).distinct(), previous.partial || more.partial, previous.directories + more.directories)
}

internal fun scanLocations(folder: File?, primary: File, downloads: File?, removable: List<File>): List<File> {
    if (folder != null) return listOf(folder)
    return (removable + listOfNotNull(downloads, primary)).distinct()
}

private val libraries = setOf("games", "pc games", "pcgames", "common", "torrents")
private val collections = libraries + setOf("download", "downloads", "steamapps")
private val subfolders = setOf(
    "bin", "bin32", "bin64", "binaries", "win32", "win64", "x86", "x64", "engine",
    "redist", "_commonredist", "support", "installers", "tools", "release", "retail",
    "_crack", "_original", "launcher", "system", "system32", "syswow64", "crashpad"
)

// Work from all paths before assigning groups. For example, Project/Binaries and
// Engine/Binaries can be siblings under a game that has no root executable.
internal fun groupGames(root: File, files: List<File>): List<GameFolder> {
    if (files.isEmpty()) return emptyList()
    if (root.parentFile?.name?.lowercase() in libraries && root.name.lowercase() !in collections) {
        return listOf(GameFolder(root, sortExecutables(root, files)))
    }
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
        // When the user scans an installation itself its root is excluded from chain.
        if (chain.isEmpty()) continue
        val binary = chain.indexOfFirst { it.name.lowercase() in subfolders }
        when {
            binary > 0 -> anchors.add(chain[binary - 1])
            binary < 0 -> anchors.add(dir)
        }
    }
    val roots = chains.mapValues { (dir, chain) ->
        when {
            chain.firstOrNull()?.parentFile == root && chain.first().name.lowercase() in subfolders &&
                root.name.lowercase() !in collections -> root
            else -> chain.firstOrNull { it in anchors } ?: dir
        }
    }
    return files.groupBy { roots.getValue(it.parentFile ?: root) }
        .map { (dir, paths) -> GameFolder(dir, sortExecutables(dir, paths)) }
}

internal fun isAuxiliary(file: File): Boolean {
    val name = file.nameWithoutExtension.lowercase()
    return name.startsWith("unins") || name.startsWith("vc_redist") ||
        name.startsWith("crashpad") || name.startsWith("crashreport") || name.startsWith("crashhandler") ||
        name.startsWith("unitycrashhandler") || name == "crs-handler" || name == "crs_handler" ||
        name == "crs-uploader" || name == "crs_uploader" ||
        name == "setup" || name == "dxsetup" || name.endsWith("voice editor")
}

private fun isLauncher(file: File) = file.nameWithoutExtension.equals("launcher", ignoreCase = true)

private val backupFolders = setOf("_original", "_crack", "backup", "backups")

private fun sortExecutables(dir: File, files: List<File>) = files.sortedWith(
    compareBy<File> {
        val name = it.nameWithoutExtension.lowercase()
        when {
            isAuxiliary(it) -> 4
            it.relativeTo(dir).toPath().any { part -> part.toString().lowercase() in backupFolders } -> 3
            isLauncher(it) -> 2
            name.equals(dir.name, ignoreCase = true) || name.endsWith("-shipping") -> 0
            else -> 1
        }
    }.thenBy { it.parentFile != dir }
        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.path }
)

internal fun gameBatch(root: File, files: List<File>, partial: Boolean): GameResults {
    val directories = linkedMapOf<File, File>()
    for (group in groupGames(root, files).sortedBy { it.directory.name.lowercase() }) {
        for (file in group.executables) directories[file] = group.directory
    }
    return GameResults(directories.keys.toList(), partial, directories)
}

// Publish each volume and Downloads separately. Never walk Downloads twice.
internal suspend fun searchGames(
    folder: File?, primary: File, downloads: File, removable: List<File>,
    scanning: suspend (File) -> Unit, publish: suspend (GameResults) -> Unit
) {
    val context = currentCoroutineContext()
    val cancel = BooleanSupplier { !context.isActive }
    val first = downloads.takeIf { folder == null && it.isDirectory && !Files.isSymbolicLink(it.toPath()) }
    for (root in scanLocations(folder, primary, first, removable)) {
        context.ensureActive()
        scanning(root)
        val files = mutableListOf<File>()
        var partial = false
        fun walk(dir: File) {
            context.ensureActive()
            try {
                if (!dir.canRead() || !NativeFileIndex.scanExecutables(dir, cancel) { files.add(it) }) partial = true
            } catch (_: IOException) {
                partial = true
            } catch (_: SecurityException) {
                partial = true
            }
        }
        fun visit(entry: File) {
            context.ensureActive()
            if (Files.isSymbolicLink(entry.toPath())) return
            when {
                entry.isDirectory -> walk(entry)
                entry.extension.equals("exe", true) && entry.isFile -> files.add(entry)
            }
        }
        if (folder != null || root == first) {
            walk(root)
        } else {
            val entries = NativeFileIndex.entries(root)
            if (entries == null) partial = true
            for (entry in entries.orEmpty()) {
                if (entry == first) continue
                if (entry.name == "Android" && entry.isDirectory && !Files.isSymbolicLink(entry.toPath())) {
                    val children = NativeFileIndex.entries(entry)
                    if (children == null) partial = true
                    children?.filterNot { it.name == "data" || it.name == "obb" }?.forEach(::visit)
                } else visit(entry)
            }
            if (!root.canRead()) partial = true
        }
        context.ensureActive()
        publish(gameBatch(root, files, partial))
    }
}
