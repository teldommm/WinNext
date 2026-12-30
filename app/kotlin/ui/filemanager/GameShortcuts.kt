package ui.filemanager

import android.content.Context
import android.net.Uri
import android.os.Environment
import app.resources.R
import components.ImageFs
import container.Container
import container.NativeShortcut
import java.io.File
import java.io.IOException
import java.util.Locale
import runtime.guest.GuestProcesses
import steam.artwork.ArtworkRepository
import storage.FileUtils
import storage.NativeLibraryIndex
import storage.windows.ExeIconExtractor
import ui.uiStr

/** Shared by the library and File Manager. Call from a worker thread. */
internal object GameShortcuts {
    data class Result(val added: List<File>, val error: Exception?)

    fun add(
        context: Context, container: Container, files: List<File>, covers: Map<File, File> = emptyMap()
    ): Result {
        return GuestProcesses.withContainerEdits(container.id) {
            val dir = container.desktopDir.also { it.mkdirs() }
            val targets = hashSetOf<String>()
            NativeLibraryIndex.desktop(dir) { _, text ->
                if (text != null) {
                    val path = NativeShortcut.target(NativeShortcut.parse(text)[0])
                    if (path.startsWith('/')) targets.add(canonicalPath(File(path)))
                }
            }
            val prefix = wineHome(context, container) + "/.wine"
            val added = mutableListOf<File>()
            var error: Exception? = null
            for (file in files) {
                try {
                    if (!file.isFile || !file.canRead()) throw IOException(uiStr(R.string.ui_game_file_missing, file.name))
                    val target = canonicalPath(file)
                    if (target in targets) throw IOException(uiStr(R.string.ui_game_already_added, file.name))
                    if (!FileManagerController.ensureExternalStorageMapped(container, file)) {
                        throw IOException(uiStr(R.string.ui_no_free_drive_letter))
                    }
                    val base = displayName(file)
                    var name = base
                    var suffix = 2
                    while (File(dir, "$name.desktop").exists()) name = "$base (${suffix++})"
                    val shortcut = NativeShortcut.create(name, prefix, file.absolutePath, null, name, container.id, false)
                    if (!FileUtils.writeString(File(dir, "$name.desktop"), shortcut)) {
                        throw IOException(uiStr(R.string.ui_could_not_write_shortcut))
                    }
                    targets.add(target)
                    added.add(file)
                    // Artwork is optional and cannot undo a successful import.
                    runCatching { cacheIcon(context, file, container, name) }
                    // Use the final shortcut name including any duplicate-name suffix.
                    covers[file]?.let { cover ->
                        val saved = runCatching {
                            ArtworkRepository.importFromUri(context, Uri.fromFile(cover),
                                ArtworkRepository.userCoverFile(name), ArtworkRepository.coverMaxLongSide())
                        }.getOrDefault(false)
                        if (!saved && error == null) error = IOException(uiStr(R.string.ui_could_not_save_that_image))
                    }
                } catch (failure: Exception) {
                    if (error == null) error = failure
                }
            }
            Result(added, error)
        } ?: throw IOException(uiStr(R.string.ui_container_operation_busy))
    }

    fun wineHome(context: Context, container: Container): String {
        val imageFsPath = canonicalPath(File(context.filesDir, "imagefs"))
        val rootPath = canonicalPath(requireNotNull(container.rootDir))
        return if (rootPath.startsWith("$imageFsPath/")) {
            rootPath.substring(imageFsPath.length)
        } else {
            "/home/${ImageFs.USER}"
        }
    }

    private fun cacheIcon(context: Context, file: File, container: Container, displayName: String) {
        val iconDir = container.getIconsDir(64).also { it.mkdirs() }
        val iconDest = File(iconDir, "$displayName.png")
        val iconExtracted = ExeIconExtractor.extractIcon(file, iconDest)

        val userRoot = File(Environment.getExternalStorageDirectory(), "Winlator")
        val iconsDir = File(userRoot, "icons").also { it.mkdirs() }
        val userIcon = File(iconsDir, "$displayName.png")
        if (iconExtracted && !userIcon.exists()) {
            try {
                FileUtils.copy(iconDest, userIcon)
            } catch (_: Exception) {
                // The shortcut remains usable without the exported icon.
            }
        }

        val coversDir = File(userRoot, "covers").also { it.mkdirs() }
        // Clear previous artwork and cached misses for a game with the same name.
        File(coversDir, "$displayName.png").delete()
        File(coversDir, "$displayName.gen.png").delete()
        File(userRoot, "banners/$displayName.png").delete()
        ArtworkRepository.forget(context, displayName)
    }

    private val genericNames = listOf(
        "game", "launcher", "setup", "installer", "start", "run",
        "speed", "update", "patch", "loader", "client", "app", "main", "boot", "play",
        "application", "shipping", "x64", "x86", "win64", "win32", "binaries",
    )
    private val genericFolders = setOf("bin", "bin32", "bin64", "system", "release", "retail", "win64")
    private val releaseTags = Regex("""(?i)\b(v\d+|repack|setup|installer|portable|goty|edition)\b""")
    private val nonAlphanumeric = Regex("""[^\p{L}\p{M}\p{N} ]""")
    private val repeatedSpaces = Regex("""\s+""")

    fun displayName(file: File): String = smartDisplayName(file).ifBlank { file.nameWithoutExtension.ifBlank { "Game" } }

    private fun smartDisplayName(file: File): String {
        val filename = cleanGameName(file.name)
        val lowerName = filename.lowercase(Locale.ENGLISH)
        val generic = filename.length < 4 || "mod" in lowerName || "fix" in lowerName ||
            "crack" in lowerName || "patch" in lowerName ||
            genericNames.any { lowerName == it || lowerName.startsWith("$it ") }
        if (!generic) return filename

        val parent = file.parentFile ?: return filename
        val parentName = cleanGameName(parent.name)
        val grandparent = parent.parentFile
        return if (grandparent != null && parentName.lowercase(Locale.ENGLISH) in genericFolders) {
            cleanGameName(grandparent.name)
        } else {
            parentName
        }
    }

    private fun cleanGameName(filename: String): String {
        val dot = filename.lastIndexOf('.')
        val stem = if (dot > 0) filename.substring(0, dot) else filename
        return stem.replace('_', ' ').replace('.', ' ').replace('-', ' ')
            .replace(releaseTags, "")
            .replace(nonAlphanumeric, "")
            .replace(repeatedSpaces, " ")
            .trim()
    }
}
