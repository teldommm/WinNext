package com.winlator.cmod.core

import android.os.Environment
import android.util.Log
import com.winlator.cmod.container.SaveProfiles
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.xenvironment.ImageFs
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Per-game snapshots of the live save profile or the detected save folders in a shared profile. */
@Suppress("DEPRECATION")
object GameSaveManager {
    init {
        System.loadLibrary("winlite_core")
    }

    private const val TAG = "GameSaveManager"
    const val EXTRA_ENABLED = "gameSavesEnabled"
    const val EXTRA_AUTO_BACKUP = "autoSaveBackup"
    const val AUTO_KEEP = 5
    const val KIND_MANUAL = "manual"
    const val KIND_AUTO = "auto"
    const val KIND_BEFORE_RESTORE = "before-restore"

    private const val BACKUP_KIND_MANUAL = 0
    private const val BACKUP_KIND_AUTO = 1
    private const val BACKUP_KIND_BEFORE_RESTORE = 2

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
    fun setEnabled(shortcut: Shortcut, enabled: Boolean): Boolean {
        shortcut.putExtra(EXTRA_ENABLED, if (enabled) "1" else "0")
        if (!enabled) shortcut.putExtra(EXTRA_AUTO_BACKUP, "0")
        return shortcut.saveData()
    }

    @JvmStatic
    fun isAutoBackupEnabled(shortcut: Shortcut): Boolean = shortcut.getExtra(EXTRA_AUTO_BACKUP, "0") == "1"

    @JvmStatic
    fun setAutoBackupEnabled(shortcut: Shortcut, enabled: Boolean): Boolean {
        shortcut.putExtra(EXTRA_AUTO_BACKUP, if (enabled) "1" else "0")
        if (enabled) shortcut.putExtra(EXTRA_ENABLED, "1")
        return shortcut.saveData()
    }

    @JvmStatic
    fun shouldAutoBackup(shortcut: Shortcut): Boolean = isAutoBackupEnabled(shortcut)

    @JvmStatic
    fun listBackups(shortcut: Shortcut): List<File> = listBackups(getGameDir(shortcut))

    private fun listBackups(dir: File): List<File> =
        nativeListBackups(dir.path)?.map { File(dir, it) } ?: emptyList()

    @JvmStatic
    fun getLatestBackup(shortcut: Shortcut): File? = listBackups(shortcut).firstOrNull()

    @JvmStatic
    fun kindOf(backup: File): String = nativeKindOf(backup.name)

    @JvmStatic
    @Synchronized
    fun onShortcutRenamed(oldName: String?, newName: String?) {
        val root = getBackupsRoot()
        when (nativeRenameBackupDirectory(root.path, oldName, newName)) {
            2 -> Log.w(TAG, "Backups of $newName already exist, keeping ${sanitize(oldName)}")
            3 -> Log.w(TAG, "Could not rename backups ${sanitize(oldName)} -> ${sanitize(newName)}")
        }
    }

    @JvmStatic
    @Synchronized
    fun getSaveRoots(shortcut: Shortcut): List<String> = saveRoots(shortcut, false)

    @JvmStatic
    @Synchronized
    fun rediscoverSaveRoots(shortcut: Shortcut): List<String> = saveRoots(shortcut, true)

    private fun saveRoots(shortcut: Shortcut, rediscover: Boolean): List<String> {
        val profile = profileDir(shortcut, false)?.path.orEmpty()
        val values = if (rediscover) {
            nativeRediscoverSaveRoots(
                getGameDir(shortcut).path, profile, shortcut.name, shortcut.path, shortcut.wmClass
            )
        } else {
            nativeGetSaveRoots(
                getGameDir(shortcut).path, profile, shortcut.name, shortcut.path, shortcut.wmClass
            )
        }
        return values?.toList() ?: emptyList()
    }

    @JvmStatic
    @Synchronized
    fun backup(shortcut: Shortcut, automatic: Boolean): BackupResult =
        backup(shortcut, if (automatic) BACKUP_KIND_AUTO else BACKUP_KIND_MANUAL, null)

    private fun backup(shortcut: Shortcut, kind: Int, protect: File?): BackupResult {
        val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
        val values = nativeBackup(
            profileDir(shortcut, false)?.path.orEmpty(),
            getGameDir(shortcut).path,
            SaveProfiles.isOwn(shortcut),
            kind,
            protect?.absolutePath,
            stamp,
            shortcut.name,
            shortcut.path,
            shortcut.wmClass,
        ) ?: return BackupResult(false, null, 0, false, "Backup failed")
        return BackupResult(
            values[0] == "1",
            values[1].takeIf { it.isNotEmpty() },
            values[2].toIntOrNull() ?: 0,
            values[3] == "1",
            values[4].takeIf { it.isNotEmpty() },
        )
    }

    @JvmStatic
    @Synchronized
    fun restore(shortcut: Shortcut, archive: File?): RestoreResult =
        GuestProcesses.withContainerEdits(GuestProcesses.SHARED_RUNTIME) {
            restoreWithinLease(shortcut, archive)
        } ?: RestoreResult(false, 0, "Close the running container before restoring saves")

    private fun restoreWithinLease(shortcut: Shortcut, archive: File?): RestoreResult {
        if (archive?.isFile != true) return RestoreResult(false, 0, "No backup found")
        val safety = backup(shortcut, BACKUP_KIND_BEFORE_RESTORE, archive)
        if (!safety.ok) Log.i(TAG, "No before-restore backup: ${safety.error}")

        try {
            val profile = profileDir(shortcut, true)
            if (profile == null || (!profile.exists() && !profile.mkdirs())) {
                return RestoreResult(false, 0, "Could not create Wine profile")
            }
            val values = nativeRestore(
                profile.path,
                getGameDir(shortcut).path,
                SaveProfiles.isOwn(shortcut),
                archive.absolutePath,
                shortcut.name,
                shortcut.path,
                shortcut.wmClass,
            ) ?: return RestoreResult(false, 0, "Restore failed")
            return RestoreResult(
                values[0] == "1",
                values[1].toIntOrNull() ?: 0,
                values[2].takeIf { it.isNotEmpty() },
            )
        } catch (error: Exception) {
            Log.e(TAG, "Restore failed", error)
            return RestoreResult(false, 0, error.message ?: error.javaClass.simpleName)
        }
    }

    private fun profileDir(shortcut: Shortcut, create: Boolean): File? {
        if (SaveProfiles.isEnabled(shortcut)) {
            return if (create) SaveProfiles.obtainProfileDir(shortcut, sessionOwned = true) else SaveProfiles.findProfileDir(shortcut)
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

    private fun sanitize(name: String?): String = nativeSanitizeName(name)

    @JvmStatic private external fun nativeKindOf(fileName: String): String
    @JvmStatic private external fun nativeSanitizeName(name: String?): String
    @JvmStatic private external fun nativeListBackups(directory: String): Array<String>?
    @JvmStatic private external fun nativeRenameBackupDirectory(
        backupsRoot: String, oldName: String?, newName: String?
    ): Int
    @JvmStatic private external fun nativeGetSaveRoots(
        directory: String, profile: String, game: String, executable: String, wmClass: String
    ): Array<String>?
    @JvmStatic private external fun nativeRediscoverSaveRoots(
        directory: String, profile: String, game: String, executable: String, wmClass: String
    ): Array<String>?
    @JvmStatic private external fun nativeBackup(
        profile: String, backupDirectory: String, ownProfile: Boolean, kind: Int,
        protectedArchive: String?, timestamp: String, game: String, executable: String, wmClass: String
    ): Array<String>?
    @JvmStatic private external fun nativeRestore(
        profile: String, backupDirectory: String, ownProfile: Boolean, archive: String,
        game: String, executable: String, wmClass: String
    ): Array<String>?
}
