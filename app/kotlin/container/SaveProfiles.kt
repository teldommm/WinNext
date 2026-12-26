package container

import android.content.Context
import android.os.Environment
import android.util.Log
import components.ImageFs
import org.json.JSONObject
import storage.FileUtils
import storage.NativeFileIndex
import storage.windows.NativeWindows
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileTime
import java.util.Locale
import java.util.UUID

/**
 * Links a game's folders in Winlator/saves into the active Wine prefix.
 * Profiles are identified by their shortcut's ID in .profile.json. The shared profile uses _Common.
 * Local prefix folders stay in .save-profile-local while a profile is linked and are restored
 * before a launch with profiles disabled.
 */
object SaveProfiles {
    private const val TAG = "SaveProfiles"

    private const val EXTRA_ID = "saveProfileId"
    const val EXTRA_MODE = "saveProfileMode"
    const val MODE_OFF = "off"
    const val MODE_OWN = "own"
    const val MODE_SHARED = "shared"

    const val COMMON_DIR = "_Common"
    const val META_FILE = ".profile.json"
    private const val COMMON_ID = "common"
    private const val NOMEDIA = ".nomedia"
    private const val LOCAL_STASH_DIR = ".save-profile-local"

    private val identitySeeds = listOf(
        "AppData/Roaming/GSE Saves/settings",
        "AppData/Roaming/Goldberg SteamEmu Saves/settings",
    )

    init {
        System.loadLibrary("file_operations")
    }

    private val unsafeNameChars = Regex("""[/\\:*?"<>|]""")

    @JvmStatic
    fun getMode(shortcut: Shortcut?): String = when (shortcut?.getExtra(EXTRA_MODE, MODE_OFF)) {
        MODE_OWN -> MODE_OWN
        MODE_SHARED -> MODE_SHARED
        else -> MODE_OFF
    }

    @JvmStatic fun isEnabled(shortcut: Shortcut?): Boolean = getMode(shortcut) != MODE_OFF

    @JvmStatic fun isOwn(shortcut: Shortcut?): Boolean = getMode(shortcut) == MODE_OWN

    @JvmStatic fun isShared(shortcut: Shortcut?): Boolean = getMode(shortcut) == MODE_SHARED

    @JvmStatic
    fun getRoot(): File = File(Environment.getExternalStorageDirectory(), "Winlator/saves")

    @JvmStatic
    fun setMode(shortcut: Shortcut, mode: String?): Boolean {
        if (mode != null && mode != MODE_OFF && mode != MODE_OWN && mode != MODE_SHARED) return false
        val selected = mode?.takeUnless { it == MODE_OFF }
        if (getMode(shortcut) == (selected ?: MODE_OFF)) return true
        return shortcut.saveOptions(EXTRA_MODE to selected)
    }

    private fun validId(id: String): Boolean =
        id.isNotEmpty() && runCatching { UUID.fromString(id).toString() == id }.getOrDefault(false)

    internal fun profileId(shortcut: Shortcut): String? =
        shortcut.getExtra(EXTRA_ID).takeIf(::validId)

    // Resolve identity before cloning, launching or opening Backups, regardless of the current mode.
    @JvmStatic
    @Synchronized
    fun ensureId(shortcut: Shortcut, sessionOwned: Boolean = false): String {
        profileId(shortcut)?.let { return it }
        if (shortcut.getExtra(EXTRA_ID).isNotEmpty()) throw IOException("Invalid save profile ID")
        val id = reusableId(shortcut) ?: UUID.randomUUID().toString()
        shortcut.putExtra(EXTRA_ID, id)
        val saved = if (sessionOwned) shortcut.saveSessionData() else shortcut.saveData()
        if (!saved) {
            shortcut.putExtra(EXTRA_ID, null)
            throw IOException("Could not save the shortcut profile ID")
        }
        return id
    }

    @JvmStatic
    @Synchronized
    fun findProfileDir(shortcut: Shortcut?): File? {
        if (shortcut == null || !isEnabled(shortcut)) return null
        if (isShared(shortcut)) return File(getRoot(), COMMON_DIR).takeIf { readMetaId(it) == COMMON_ID }
        val id = shortcut.getExtra(EXTRA_ID)
        return if (id.isEmpty()) null else findById(id)
    }

    @JvmStatic
    @Synchronized
    fun obtainProfileDir(shortcut: Shortcut?, sessionOwned: Boolean = false): File? {
        if (shortcut == null || !isEnabled(shortcut) || !ensureRoot()) return null
        if (isShared(shortcut)) return obtainCommon()

        val id = ensureId(shortcut, sessionOwned)
        val candidates = profileIndex() ?: return null
        val matches = candidates.filterValues { it?.optString("id") == id }.keys
        if (matches.size > 1) return null
        matches.singleOrNull()?.let { return it.takeIf { dir -> readMetaId(dir) == id } }
        val expected = folderName(shortcut.name)
        if (candidates.any { (dir, meta) ->
                dir.name.equals(expected, true) && meta?.optString("id").isNullOrBlank()
            }) return null

        val dir = File(getRoot(), uniqueName(shortcut.name, null))
        if (!dir.mkdir()) {
            Log.e(TAG, "Could not create profile $dir")
            return null
        }
        if (!writeMeta(dir, id, shortcut.name, shortcut.path)) {
            dir.delete()
            return null
        }
        seedIdentity(dir)
        Log.i(TAG, "Created save profile ${dir.name} for ${shortcut.name}")
        return dir
    }

    @JvmStatic fun displayPath(profileDir: File): String = "Winlator/saves/${profileDir.name}/"

    @JvmStatic
    fun isUsedByOtherShortcut(context: Context, shortcut: Shortcut?): Boolean {
        if (shortcut == null || !isOwn(shortcut)) return true
        val id = shortcut.getExtra(EXTRA_ID)
        if (id.isEmpty()) return false
        try {
            for (other in ContainerManager(context).loadShortcuts()) {
                if (other.file.path == shortcut.file.path) continue
                if (id == other.getExtra(EXTRA_ID)) return true
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not check other shortcuts", e)
            return true
        }
        return false
    }

    /** Apply profile links before starting Wine, after preparing the prefix overlay. */
    @JvmStatic
    @Synchronized
    @Throws(IOException::class)
    fun apply(context: Context, container: Container, shortcut: Shortcut?) {
        if (!SaveRegistry.finishSession(context)) throw IOException("Previous registry export pending")
        val users = File(container.rootDir, ".wine/drive_c/users")
        val stash = File(container.rootDir, LOCAL_STASH_DIR)
        if (!isEnabled(shortcut)) {
            restoreLocal(users, stash)
            return
        }
        val profile = try {
            obtainProfileDir(shortcut, sessionOwned = true)
                ?: throw IOException("Selected save profile unavailable")
        } catch (failure: IOException) {
            rollback(users, stash, failure)
            throw failure
        }
        selectFolders(path(users), path(stash), path(profile), wineUser)
        try {
            SaveRegistry.beforeLaunch(context, container, profile)
        } catch (failure: IOException) {
            rollback(users, stash, failure)
            throw failure
        }
        Log.i(TAG, "Container ${container.id} uses save profile ${profile.name}")
    }

    /** Restore local folders while Wine is stopped. */
    @JvmStatic
    @Synchronized
    @Throws(IOException::class)
    fun prepareLocal(container: Container) {
        restoreLocal(File(container.rootDir, ".wine/drive_c/users"), File(container.rootDir, LOCAL_STASH_DIR))
    }

    @JvmStatic
    @Synchronized
    fun onShortcutRenamed(shortcut: Shortcut?, newName: String?) {
        if (shortcut == null || !isOwn(shortcut)) return
        val id = shortcut.getExtra(EXTRA_ID)
        if (id.isEmpty()) return
        var dir = findById(id) ?: return
        val wanted = uniqueName(newName, dir)
        if (wanted != dir.name) {
            val renamed = File(getRoot(), wanted)
            if (dir.renameTo(renamed)) dir = renamed
            else Log.w(TAG, "Could not rename profile $dir to $wanted")
        }
        writeMeta(dir, id, newName)
    }

    @JvmStatic
    @Synchronized
    fun deleteProfile(shortcut: Shortcut?): Boolean {
        if (!isOwn(shortcut)) return false
        val dir = findProfileDir(shortcut) ?: return true
        cache.remove(dir)
        return FileUtils.delete(dir)
    }

    private fun ensureRoot(): Boolean {
        val root = getRoot()
        if (!root.isDirectory && !root.mkdirs()) {
            Log.e(TAG, "Could not create $root")
            return false
        }
        val nomedia = File(root, NOMEDIA)
        if (!nomedia.exists()) {
            try {
                nomedia.createNewFile()
            } catch (_: IOException) {
                // A media index marker is optional.
            }
        }
        return true
    }

    private fun obtainCommon(): File? {
        val common = File(getRoot(), COMMON_DIR)
        if (!common.isDirectory && !common.mkdirs()) return null
        if (File(common, META_FILE).exists()) {
            if (readMetaId(common) != COMMON_ID) return null
        } else if (!writeMeta(common, COMMON_ID, COMMON_DIR)) return null
        return common
    }

    // A profile remains reserved even when its shortcut currently uses Shared or Off.
    private fun reusableId(shortcut: Shortcut): String? {
        val exe = normalizeExe(shortcut.path)
        if (!exe.contains('\\') || Files.notExists(getRoot().toPath())) return null
        val candidates = profileIndex() ?: throw IOException("Cannot read save profiles")
        val matches = candidates.entries.filter { (_, meta) ->
            meta != null && normalizeExe(meta.optString("exe")) == exe && validId(meta.optString("id"))
        }
        if (matches.isEmpty()) return null
        val manager = shortcut.container.manager ?: throw IOException("Cannot check save profile ownership")
        val shortcuts = try {
            manager.loadShortcuts()
        } catch (error: Exception) {
            throw IOException("Cannot check save profile ownership", error)
        }
        val reserved = shortcuts.asSequence()
            .filter { it.file.path != shortcut.file.path }
            .mapNotNull { profileId(it) }
            .toSet()
        val match = matches.singleOrNull { it.value?.optString("id").orEmpty() !in reserved } ?: return null
        val id = match.value?.optString("id") ?: return null
        if (candidates.values.count { it?.optString("id") == id } != 1)
            throw IOException("Duplicate save profile ID")
        val current = readMeta(match.key)
        if (current == null || current.optString("id") != id || normalizeExe(current.optString("exe")) != exe)
            throw IOException("Save profile changed")
        return id
    }

    private fun normalizeExe(path: String?): String =
        if (path == null) "" else NativeWindows.dos(path.trim { it <= ' ' }).lowercase(Locale.ROOT)

    private data class CachedMeta(val key: Any, val modified: FileTime, val size: Long, val json: JSONObject)
    private val cache = HashMap<File, CachedMeta>()

    // Keep checking membership for duplicate UUIDs. Reuse unchanged metadata only
    // during the scan. The selected folder is always verified from disk.
    private fun profileIndex(): Map<File, JSONObject?>? {
        val dirs = NativeFileIndex.folders(getRoot()) ?: return null
        val entries = dirs.filterNot { it.name.equals(COMMON_DIR, true) }.associateWith { dir ->
            val attrs = try {
                Files.readAttributes(File(dir, META_FILE).toPath(), BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
            } catch (_: IOException) {
                cache.remove(dir)
                return@associateWith null
            }
            if (!attrs.isRegularFile) return@associateWith null
            val key = attrs.fileKey() ?: return@associateWith readMeta(dir)
            val old = cache[dir]
            if (old != null && old.key == key && old.modified == attrs.lastModifiedTime() && old.size == attrs.size()) {
                old.json
            } else {
                cache.remove(dir)
                readMeta(dir)?.also { cache[dir] = CachedMeta(key, attrs.lastModifiedTime(), attrs.size(), it) }
            }
        }
        cache.keys.retainAll(entries.keys)
        return entries
    }

    private fun findById(id: String): File? {
        val match = profileIndex()?.entries?.singleOrNull { it.value?.optString("id") == id } ?: return null
        return match.key.takeIf { readMetaId(it) == id }
    }

    @JvmStatic fun readMetaId(dir: File): String? = readMeta(dir)?.takeUnless { it.isNull("id") }?.optString("id")

    private fun readMeta(dir: File): JSONObject? {
        val meta = File(dir, META_FILE)
        if (!meta.isFile) return null
        return try {
            JSONObject(FileUtils.readString(meta))
        } catch (_: Exception) {
            null
        }
    }

    private fun writeMeta(dir: File, id: String, name: String?, exe: String? = null): Boolean {
        return try {
            val meta = File(dir, META_FILE)
            cache.remove(dir)
            val json = readMeta(dir) ?: JSONObject()
            if (!json.has("createdAt")) json.put("createdAt", System.currentTimeMillis())
            json.put("id", id)
            json.put("name", name)
            if (!exe.isNullOrEmpty()) json.put("exe", exe)
            json.put("updatedAt", System.currentTimeMillis())
            FileUtils.writeString(meta, json.toString(2))
        } catch (e: Exception) {
            Log.w(TAG, "Could not write $META_FILE in $dir", e)
            false
        }
    }

    private fun uniqueName(name: String?, self: File?): String {
        val sanitized = folderName(name)
        val base = if (sanitized.equals(COMMON_DIR, ignoreCase = true)) "$sanitized (game)" else sanitized
        var candidate = base
        var index = 2
        while (File(getRoot(), candidate).exists() && !candidate.equals(self?.name, ignoreCase = true)) {
            candidate = "$base (${index++})"
        }
        return candidate
    }

    internal fun folderName(name: String?): String {
        if (name == null) return "Game"
        var safe = unsafeNameChars.replace(name, "_").trim { it <= ' ' }
        while (safe.endsWith(".")) safe = safe.dropLast(1).trim { it <= ' ' }
        while (safe.startsWith(".")) safe = safe.drop(1).trim { it <= ' ' }
        return safe.ifEmpty { "Game" }
    }

    private fun seedIdentity(profile: File) {
        val common = File(getRoot(), COMMON_DIR)
        for (relative in identitySeeds) {
            val source = File(common, relative)
            if (!source.isDirectory) continue
            try {
                seedFolder(path(source), path(File(profile, relative)))
            } catch (e: IOException) {
                Log.w(TAG, "Cannot seed profile identity", e)
            }
        }
    }

    private val wineUser = ImageFs.USER.toByteArray()

    private fun restoreLocal(users: File, stash: File) =
        selectFolders(path(users), path(stash), null, wineUser)

    private fun rollback(users: File, stash: File, failure: IOException) {
        try {
            restoreLocal(users, stash)
        } catch (error: IOException) {
            failure.addSuppressed(error)
        }
    }

    private fun path(file: File): ByteArray = file.absolutePath.toByteArray()

    @JvmStatic @Throws(IOException::class)
    private external fun selectFolders(users: ByteArray, stash: ByteArray, profile: ByteArray?, user: ByteArray)

    @JvmStatic @Throws(IOException::class)
    private external fun seedFolder(source: ByteArray, target: ByteArray)
}
