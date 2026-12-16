package com.winlator.cmod.container

import android.content.Context
import android.os.Environment
import android.util.Log
import com.winlator.cmod.core.FileUtils
import com.winlator.cmod.core.NativeFileIndex
import com.winlator.cmod.core.NativeWindows
import com.winlator.cmod.xenvironment.ImageFs
import org.json.JSONObject
import java.io.File
import java.io.IOException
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

    const val EXTRA_ID = "saveProfileId"
    const val EXTRA_MODE = "saveProfileMode"
    const val MODE_OFF = "off"
    const val MODE_OWN = "own"
    const val MODE_SHARED = "shared"

    const val COMMON_DIR = "_Common"
    const val META_FILE = ".profile.json"
    private const val COMMON_ID = "common"
    private const val NOMEDIA = ".nomedia"
    private const val LOCAL_STASH_DIR = ".save-profile-local"
    private const val TEMP_DIR = "AppData/Local/Temp"

    private val links = listOf(
        "${ImageFs.USER}/AppData" to "AppData",
        "${ImageFs.USER}/Documents" to "Documents",
        "${ImageFs.USER}/Saved Games" to "Saved Games",
        "Public/Documents" to "Public Documents",
    )
    private val identitySeeds = listOf(
        "AppData/Roaming/GSE Saves/settings",
        "AppData/Roaming/Goldberg SteamEmu Saves/settings",
    )

    init {
        System.loadLibrary("winlite_files")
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
        val previous = shortcut.getExtra(EXTRA_MODE, null)
        shortcut.putExtra(EXTRA_MODE, mode?.takeIf { it == MODE_OWN || it == MODE_SHARED })
        if (shortcut.saveData()) return true
        shortcut.putExtra(EXTRA_MODE, previous)
        return false
    }

    /** Give the shortcut a profile ID before it is cloned. */
    @JvmStatic
    fun ensureId(shortcut: Shortcut, sessionOwned: Boolean = false): String {
        val existing = shortcut.getExtra(EXTRA_ID)
        if (existing.isNotEmpty()) return existing
        val id = UUID.randomUUID().toString()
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
        if (isShared(shortcut)) return File(getRoot(), COMMON_DIR).takeIf { it.isDirectory }
        val id = shortcut.getExtra(EXTRA_ID)
        return if (id.isEmpty()) null else findById(id)
    }

    @JvmStatic
    @Synchronized
    fun obtainProfileDir(shortcut: Shortcut?, sessionOwned: Boolean = false): File? {
        if (shortcut == null || !isEnabled(shortcut) || !ensureRoot()) return null
        if (isShared(shortcut)) return obtainCommon()

        val id = ensureId(shortcut, sessionOwned)
        findById(id)?.let { return it }

        val orphan = findOrphan(shortcut)
        if (orphan != null) {
            if (!writeMeta(orphan, id, shortcut.name, shortcut.path)) return null
            Log.i(TAG, "Save profile ${orphan.name} taken over by ${shortcut.name}")
            return orphan
        }

        val dir = File(getRoot(), uniqueName(shortcut.name, null))
        if (!dir.mkdirs() && !dir.isDirectory) {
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
                if (other == null || other.file.path == shortcut.file.path) continue
                if (isOwn(other) && id == other.getExtra(EXTRA_ID)) return true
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
        val profile = obtainProfileDir(shortcut, sessionOwned = true)
        if (profile == null) {
            Log.e(TAG, "No save profile, container ${container.id} keeps its own folders")
            restoreLocal(users, stash)
            return
        }
        try {
            for ((local, selected) in links) {
                selectFolder(path(File(users, local)), path(File(stash, local)), path(File(profile, selected)))
            }
            SaveRegistry.beforeLaunch(context, container, profile)
        } catch (failure: IOException) {
            try {
                restoreLocal(users, stash)
            } catch (rollback: IOException) {
                failure.addSuppressed(rollback)
            }
            throw failure
        }
        val temp = File(profile, TEMP_DIR)
        if (temp.isDirectory) FileUtils.clear(temp)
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
        if (!File(common, META_FILE).isFile && !writeMeta(common, COMMON_ID, COMMON_DIR)) return null
        return common
    }

    /** Reuse an unowned profile by executable first, then by name and last update time. */
    private fun findOrphan(shortcut: Shortcut): File? {
        val dirs = NativeFileIndex.folders(getRoot())
        if (dirs.isNullOrEmpty()) return null
        val manager = shortcut.container?.manager ?: return null

        val liveIds = HashSet<String>()
        try {
            for (other in manager.loadShortcuts()) {
                if (other == null || !isOwn(other)) continue
                if (shortcut.file != null && other.file.path == shortcut.file.path) continue
                val id = other.getExtra(EXTRA_ID)
                if (id.isNotEmpty()) liveIds.add(id)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not list shortcuts, not looking for a left-behind profile", e)
            return null
        }

        val exe = normalizeExe(shortcut.path)
        val name = shortcut.name.orEmpty()
        val folderName = sanitize(name)
        var best: File? = null
        var bestScore = 0
        var bestTime = 0L
        for (dir in dirs) {
            if (dir.name == COMMON_DIR) continue
            val meta = readMeta(dir) ?: continue
            val id = meta.optString("id", "")
            if (id.isEmpty() || id in liveIds) continue
            val metaExe = normalizeExe(meta.optString("exe", ""))
            val score = when {
                exe.isNotEmpty() && exe == metaExe -> 2
                name.equals(meta.optString("name", ""), ignoreCase = true) ||
                    folderName.equals(dir.name, ignoreCase = true) -> 1
                else -> continue
            }
            val time = meta.optLong("updatedAt", dir.lastModified())
            if (score > bestScore || (score == bestScore && time > bestTime)) {
                best = dir
                bestScore = score
                bestTime = time
            }
        }
        return best
    }

    private fun normalizeExe(path: String?): String =
        if (path == null) "" else NativeWindows.dos(path.trim { it <= ' ' }).lowercase(Locale.ROOT)

    private fun findById(id: String): File? =
        NativeFileIndex.folders(getRoot())?.firstOrNull { it.name != COMMON_DIR && id == readMetaId(it) }

    @JvmStatic fun readMetaId(dir: File): String? = readMeta(dir)?.optString("id", null)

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
        val sanitized = sanitize(name)
        val base = if (sanitized.equals(COMMON_DIR, ignoreCase = true)) "$sanitized (game)" else sanitized
        var candidate = base
        var index = 2
        while (File(getRoot(), candidate).exists() && !candidate.equals(self?.name, ignoreCase = true)) {
            candidate = "$base (${index++})"
        }
        return candidate
    }

    private fun sanitize(name: String?): String {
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

    private fun restoreLocal(users: File, stash: File) {
        var failure: IOException? = null
        for ((local, _) in links) {
            try {
                selectFolder(path(File(users, local)), path(File(stash, local)), null)
            } catch (e: IOException) {
                if (failure == null) failure = e else failure.addSuppressed(e)
            }
        }
        if (failure != null) throw failure
    }

    private fun path(file: File): ByteArray = file.absolutePath.toByteArray()

    @JvmStatic @Throws(IOException::class)
    private external fun selectFolder(local: ByteArray, stash: ByteArray, profile: ByteArray?)

    @JvmStatic @Throws(IOException::class)
    private external fun seedFolder(source: ByteArray, target: ByteArray)
}
