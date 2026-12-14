package com.winlator.cmod.core

import android.os.Environment
import android.util.Log
import com.winlator.cmod.container.SaveProfiles
import com.winlator.cmod.container.SaveRegistry
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.xenvironment.ImageFs
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Per-game snapshots of the live save profile or the detected save folders in a shared profile. */
@Suppress("DEPRECATION")
object GameSaveManager {
    private const val TAG = "GameSaveManager"
    const val EXTRA_ENABLED = "gameSavesEnabled"
    const val EXTRA_AUTO_BACKUP = "autoSaveBackup"
    const val AUTO_KEEP = 5
    const val KIND_MANUAL = "manual"
    const val KIND_AUTO = "auto"
    const val KIND_BEFORE_RESTORE = "before-restore"

    private const val AUTO_PREFIX = "auto_"
    private const val BEFORE_RESTORE_PREFIX = "before-restore_"
    private const val LEGACY_AUTO_FILE = "auto-latest.zip"
    private const val BEFORE_RESTORE_KEEP = 3
    private const val MAP_FILE = "save.json"
    private val identityRoots = listOf("AppData/Roaming/FLT", "AppData/Roaming/GSE Saves/settings")
    private val invalidNameCharacters = Regex("""[/\\:*?"<>|]""")

    class BackupResult internal constructor(
        @JvmField val ok: Boolean,
        @JvmField val path: String?,
        @JvmField val fileCount: Int,
        @JvmField val wholeProfile: Boolean,
        @JvmField val error: String?,
    )

    class RestoreResult internal constructor(
        @JvmField val ok: Boolean,
        @JvmField val fileCount: Int,
        @JvmField val error: String?,
    )

    @JvmStatic
    fun getBackupsRoot(): File = File(Environment.getExternalStorageDirectory(), "Winlator/backups")

    @JvmStatic
    fun getGameDir(shortcut: Shortcut): File = File(getBackupsRoot(), sanitize(shortcut.name))

    @JvmStatic
    fun isEnabled(shortcut: Shortcut): Boolean = shortcut.getExtra(EXTRA_ENABLED, "0") == "1"

    @JvmStatic
    fun setEnabled(shortcut: Shortcut, enabled: Boolean) {
        shortcut.putExtra(EXTRA_ENABLED, if (enabled) "1" else "0")
        if (!enabled) shortcut.putExtra(EXTRA_AUTO_BACKUP, "0")
        shortcut.saveData()
    }

    @JvmStatic
    fun isAutoBackupEnabled(shortcut: Shortcut): Boolean = shortcut.getExtra(EXTRA_AUTO_BACKUP, "0") == "1"

    @JvmStatic
    fun setAutoBackupEnabled(shortcut: Shortcut, enabled: Boolean) {
        shortcut.putExtra(EXTRA_AUTO_BACKUP, if (enabled) "1" else "0")
        if (enabled) shortcut.putExtra(EXTRA_ENABLED, "1")
        shortcut.saveData()
    }

    @JvmStatic
    fun shouldAutoBackup(shortcut: Shortcut): Boolean = isAutoBackupEnabled(shortcut)

    @JvmStatic
    fun listBackups(shortcut: Shortcut): List<File> = listBackups(getGameDir(shortcut))

    private fun listBackups(dir: File): List<File> =
        NativeFileIndex.endingIn(dir, ".zip").orEmpty().sortedByDescending { it.lastModified() }

    @JvmStatic
    fun getLatestBackup(shortcut: Shortcut): File? = listBackups(shortcut).firstOrNull()

    @JvmStatic
    fun kindOf(backup: File): String = when {
        backup.name.startsWith(AUTO_PREFIX) || backup.name == LEGACY_AUTO_FILE -> KIND_AUTO
        backup.name.startsWith(BEFORE_RESTORE_PREFIX) -> KIND_BEFORE_RESTORE
        else -> KIND_MANUAL
    }

    @JvmStatic
    @Synchronized
    fun onShortcutRenamed(oldName: String?, newName: String?) {
        val root = getBackupsRoot()
        val from = File(root, sanitize(oldName))
        val to = File(root, sanitize(newName))
        if (!from.isDirectory || from.name.equals(to.name, ignoreCase = true)) return
        if (to.exists()) {
            Log.w(TAG, "Backups of $newName already exist, keeping ${from.name}")
            return
        }
        if (!from.renameTo(to)) Log.w(TAG, "Could not rename backups $from -> $to")
    }

    @JvmStatic
    fun getSaveRoots(shortcut: Shortcut): List<String> =
        loadMap(shortcut).ifEmpty { rediscoverSaveRoots(shortcut) }

    @JvmStatic
    @Synchronized
    fun rediscoverSaveRoots(shortcut: Shortcut): List<String> {
        val roots = discover(shortcut)
        if (roots.isNotEmpty()) saveMap(shortcut, roots)
        return roots
    }

    @JvmStatic
    @Synchronized
    fun backup(shortcut: Shortcut, automatic: Boolean): BackupResult =
        backup(shortcut, if (automatic) KIND_AUTO else KIND_MANUAL, null)

    private fun backup(shortcut: Shortcut, kind: String, protect: File?): BackupResult {
        val automatic = kind == KIND_AUTO
        try {
            val profile = profileDir(shortcut, false)
                ?: return BackupResult(false, null, 0, false, "No save folder yet: start the game once")
            if (!profile.isDirectory) return BackupResult(false, null, 0, false, "Wine profile not found")

            val roots = scopeRoots(shortcut, profile)
            val wholeProfile = roots == null && !SaveProfiles.isOwn(shortcut)
            if (automatic && wholeProfile) {
                return BackupResult(false, null, 0, false, "No per-game save location detected")
            }

            val directory = getGameDir(shortcut)
            if (!directory.exists() && !directory.mkdirs()) {
                return BackupResult(false, null, 0, wholeProfile, "Could not create backup folder")
            }

            val prefix = when (kind) {
                KIND_AUTO -> AUTO_PREFIX
                KIND_BEFORE_RESTORE -> BEFORE_RESTORE_PREFIX
                else -> ""
            }
            val output = uniqueBackupFile(directory, prefix)
            val count = NativeZip.backup(profile, roots, output, automatic && getLatestBackup(shortcut) != null)
            if (count < 0) return BackupResult(false, null, 0, false, "No changes since the last backup")
            if (count == 0) return BackupResult(false, null, 0, wholeProfile, "No save files to back up")
            when (kind) {
                KIND_AUTO -> prune(directory, kind, AUTO_KEEP, protect)
                KIND_BEFORE_RESTORE -> prune(directory, kind, BEFORE_RESTORE_KEEP, protect)
            }
            return BackupResult(true, output.absolutePath, count, wholeProfile, null)
        } catch (error: Exception) {
            Log.e(TAG, "Backup failed", error)
            return BackupResult(false, null, 0, false, error.message ?: error.javaClass.simpleName)
        }
    }

    private fun uniqueBackupFile(directory: File, prefix: String): File {
        val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
        var file = File(directory, "$prefix$stamp.zip")
        var suffix = 2
        while (file.exists()) {
            file = File(directory, "$prefix$stamp-$suffix.zip")
            suffix++
        }
        return file
    }

    /** A null scope covers the whole profile. Discovered scopes also keep registry and identity data. */
    private fun scopeRoots(shortcut: Shortcut, profile: File): List<String>? {
        if (SaveProfiles.isOwn(shortcut)) return null
        val roots = getSaveRoots(shortcut).toMutableList()
        if (roots.isEmpty()) return null
        roots.addAll(identityRoots.filter { it !in roots && File(profile, it).exists() })
        if (File(profile, SaveRegistry.FILE).isFile) roots.add(SaveRegistry.FILE)
        return roots
    }

    private fun prune(directory: File, kind: String, keep: Int, protect: File?) {
        val candidates = listBackups(directory).filter { it != protect && kindOf(it) == kind }
        for (file in candidates.drop(keep)) {
            if (!file.delete()) Log.w(TAG, "Could not prune old backup $file")
        }
    }

    @JvmStatic
    @Synchronized
    fun restore(shortcut: Shortcut, archive: File?): RestoreResult {
        if (archive?.isFile != true) return RestoreResult(false, 0, "No backup found")
        val safety = backup(shortcut, KIND_BEFORE_RESTORE, archive)
        if (!safety.ok) Log.i(TAG, "No before-restore backup: ${safety.error}")

        try {
            val profile = profileDir(shortcut, true)
            if (profile == null || (!profile.exists() && !profile.mkdirs())) {
                return RestoreResult(false, 0, "Could not create Wine profile")
            }
            val count = NativeZip.restore(profile, scopeRoots(shortcut, profile), archive, getGameDir(shortcut))
            return RestoreResult(true, count, null)
        } catch (error: Exception) {
            Log.e(TAG, "Restore failed", error)
            return RestoreResult(false, 0, error.message ?: error.javaClass.simpleName)
        }
    }

    private fun profileDir(shortcut: Shortcut, create: Boolean): File? {
        if (SaveProfiles.isEnabled(shortcut)) {
            return if (create) SaveProfiles.obtainProfileDir(shortcut) else SaveProfiles.findProfileDir(shortcut)
        }
        if (!ProcessHelper.hasRunningWineProcesses()) {
            try {
                SaveProfiles.prepareLocal(shortcut.container)
            } catch (error: IOException) {
                Log.e(TAG, "Cannot restore local saves", error)
                return null
            }
        }
        return File(shortcut.container.rootDir, ".wine/drive_c/users/${ImageFs.USER}")
    }

    private fun loadMap(shortcut: Shortcut): List<String> {
        val file = File(getGameDir(shortcut), MAP_FILE)
        if (!file.isFile) return emptyList()
        return try {
            val roots = JSONObject(FileUtils.readString(file)).optJSONArray("roots") ?: return emptyList()
            val profile = profileDir(shortcut, false) ?: return emptyList()
            (0 until roots.length()).mapNotNull { index ->
                roots.optString(index, "").takeIf { it.isNotEmpty() && File(profile, it).exists() }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveMap(shortcut: Shortcut, roots: List<String>) {
        try {
            val directory = getGameDir(shortcut)
            directory.mkdirs()
            val json = JSONObject().apply {
                put("game", shortcut.name)
                put("roots", JSONArray(roots))
                put("updatedAt", System.currentTimeMillis())
            }
            FileUtils.writeString(File(directory, MAP_FILE), json.toString(2))
        } catch (error: Exception) {
            Log.w(TAG, "Could not persist save map", error)
        }
    }

    private fun discover(shortcut: Shortcut): List<String> {
        val profile = profileDir(shortcut, false)
        if (profile?.isDirectory != true) return emptyList()
        return try {
            NativeZip.discover(profile, shortcut.name, shortcut.path, shortcut.wmClass)
        } catch (error: IOException) {
            Log.w(TAG, "Cannot discover save folders", error)
            emptyList()
        }
    }

    private fun sanitize(name: String?): String {
        val safe = name?.replace(invalidNameCharacters, "_")?.trim { it <= ' ' }.orEmpty()
        return if (safe.isEmpty() || safe == "." || safe == "..") "Game" else safe
    }
}
