package storage.saves

import android.os.Environment
import android.util.Log
import components.ImageFs
import container.SaveProfiles
import container.SaveRegistry
import container.Shortcut
import runtime.guest.GuestProcesses
import runtime.process.ProcessHelper
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/** Per-game snapshots of the live save profile or the detected save folders in a shared profile. */
@Suppress("DEPRECATION")
object GameSaveManager {
    init {
        System.loadLibrary("guest_runtime")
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
        @JvmField val error: String?,
        internal val noData: Boolean = false,
    )

    class RestoreResult internal constructor(
        @JvmField val ok: Boolean,
        @JvmField val fileCount: Int,
        @JvmField val error: String?,
    )

    @JvmStatic
    fun getBackupsRoot(): File = File(Environment.getExternalStorageDirectory(), "Winlator/backups")

    private fun profileId(shortcut: Shortcut): String? {
        val id = shortcut.getExtra(SaveProfiles.EXTRA_ID)
        return id.takeIf { runCatching { UUID.fromString(id).toString() }.getOrNull() == id }
    }

    private fun historyKey(shortcut: Shortcut): String? =
        profileId(shortcut)?.let { "$it-${SaveProfiles.getMode(shortcut)}" }

    private fun folderName(title: String, key: String): String {
        val safe = SaveProfiles.folderName(title)
        val suffix = " [$key]"
        // Keep the suffix intact and never split a UTF-8 character.
        var budget = 255 - suffix.encodeToByteArray().size
        var end = 0
        while (end < safe.length) {
            val point = safe.codePointAt(end)
            budget -= when {
                point < 0x80 -> 1
                point < 0x800 -> 2
                point < 0x10000 -> 3
                else -> 4
            }
            if (budget < 0) break
            end += Character.charCount(point)
        }
        return safe.substring(0, end).trimEnd() + suffix
    }

    // Cloned shortcuts can have different titles and still share the same history.
    @Synchronized
    fun getGameDir(shortcut: Shortcut): File? {
        val key = historyKey(shortcut) ?: return null
        val root = getBackupsRoot()
        val wanted = File(root, folderName(shortcut.name, key))
        if (Files.notExists(root.toPath(), LinkOption.NOFOLLOW_LINKS)) return wanted
        val matches = root.listFiles { file -> file.name.endsWith(" [$key]") } ?: return null
        if (matches.isEmpty()) return wanted
        return matches.singleOrNull()?.takeIf { Files.isDirectory(it.toPath(), LinkOption.NOFOLLOW_LINKS) }
    }

    @Synchronized
    fun onShortcutRenamed(shortcut: Shortcut, newName: String) {
        val id = profileId(shortcut) ?: return
        val root = getBackupsRoot()
        val entries = root.listFiles() ?: return
        for (mode in listOf(SaveProfiles.MODE_OWN, SaveProfiles.MODE_SHARED, SaveProfiles.MODE_OFF)) {
            val key = "$id-$mode"
            val source = entries.singleOrNull { it.name.endsWith(" [$key]") } ?: continue
            if (!Files.isDirectory(source.toPath(), LinkOption.NOFOLLOW_LINKS)) continue
            val target = File(root, folderName(newName, key))
            if (source != target && Files.notExists(target.toPath(), LinkOption.NOFOLLOW_LINKS) &&
                !source.renameTo(target)) Log.w(TAG, "Could not rename backup folder $source")
        }
    }

    private fun mapDirectory(shortcut: Shortcut): ByteArray {
        val key = historyKey(shortcut) ?: throw IOException("Invalid save profile ID")
        val files = shortcut.container.manager?.context?.filesDir ?: throw IOException("Storage unavailable")
        return File(files, "backup-roots/$key").path.utf8()
    }

    @JvmStatic
    fun isEnabled(shortcut: Shortcut): Boolean = shortcut.getExtra(EXTRA_ENABLED, "0") == "1"

    @JvmStatic
    fun setEnabled(shortcut: Shortcut, enabled: Boolean): Boolean =
        if (enabled) shortcut.saveOptions(EXTRA_ENABLED to "1")
        else shortcut.saveOptions(EXTRA_ENABLED to "0", EXTRA_AUTO_BACKUP to "0")

    @JvmStatic
    fun isAutoBackupEnabled(shortcut: Shortcut): Boolean = shortcut.getExtra(EXTRA_AUTO_BACKUP, "0") == "1"

    @JvmStatic
    fun setAutoBackupEnabled(shortcut: Shortcut, enabled: Boolean): Boolean =
        if (enabled) shortcut.saveOptions(EXTRA_ENABLED to "1", EXTRA_AUTO_BACKUP to "1")
        else shortcut.saveOptions(EXTRA_AUTO_BACKUP to "0")

    @JvmStatic
    fun listBackups(shortcut: Shortcut): List<File> = getGameDir(shortcut)?.let { listBackups(it) }.orEmpty()

    // File paths cross JNI as standard UTF-8, including supplementary characters.
    private fun String.utf8(): ByteArray = encodeToByteArray(throwOnInvalidSequence = true)
    private fun Array<ByteArray>.decoded() = map { it.decodeToString(throwOnInvalidSequence = true) }

    private fun listBackups(dir: File): List<File> =
        nativeListBackups(dir.path.utf8())?.decoded()?.map { File(dir, it) } ?: emptyList()

    @JvmStatic
    fun getLatestBackup(shortcut: Shortcut): File? = listBackups(shortcut).firstOrNull()

    @JvmStatic
    fun kindOf(backup: File): String = nativeKindOf(backup.name)

    @JvmStatic
    @Synchronized
    fun getSaveRoots(shortcut: Shortcut): List<String> = saveRoots(shortcut, false)

    @JvmStatic
    @Synchronized
    fun rediscoverSaveRoots(shortcut: Shortcut): List<String> = saveRoots(shortcut, true)

    private fun saveRoots(shortcut: Shortcut, rediscover: Boolean): List<String> {
        val directory = try {
            SaveProfiles.ensureId(shortcut)
            mapDirectory(shortcut)
        } catch (error: IOException) {
            Log.w(TAG, "Cannot prepare backup storage", error)
            return emptyList()
        }
        if (SaveProfiles.isOwn(shortcut)) return emptyList()
        val profile = profileDir(shortcut, false)?.path.orEmpty()
        val game = shortcut.name.utf8()
        val executable = shortcut.path.utf8()
        val wmClass = shortcut.wmClass.utf8()
        val values = if (rediscover) {
            nativeRediscoverSaveRoots(directory, profile.utf8(), game, executable, wmClass)
        } else {
            nativeGetSaveRoots(directory, profile.utf8(), game, executable, wmClass)
        }
        return values?.decoded().orEmpty()
    }

    @JvmStatic
    @Synchronized
    fun backup(shortcut: Shortcut, automatic: Boolean): BackupResult = try {
        if (automatic) {
            SaveProfiles.ensureId(shortcut, sessionOwned = true)
            backup(shortcut, BACKUP_KIND_AUTO, null)
        } else {
            GuestProcesses.withContainerEdits(GuestProcesses.SHARED_RUNTIME) {
                SaveProfiles.ensureId(shortcut)
                val context = shortcut.container.manager?.context ?: throw IOException("Storage unavailable")
                if (!SaveRegistry.finishSession(context)) throw IOException("Registry recovery pending")
                val profile = profileDir(shortcut, false)
                if (profile != null && SaveProfiles.isOwn(shortcut)) SaveRegistry.flushPending(context, profile)
                backup(shortcut, BACKUP_KIND_MANUAL, null, profile)
            } ?: BackupResult(false, null, 0, "Close the running container before backing up saves")
        }
    } catch (error: IOException) {
        BackupResult(false, null, 0, error.message)
    }

    private fun backup(shortcut: Shortcut, kind: Int, protect: File?, profile: File? = profileDir(shortcut, false)): BackupResult {
        val directory = getGameDir(shortcut) ?: throw IOException("Backup folder unavailable or ambiguous")
        val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
        val values = nativeBackup(
            profile?.path.orEmpty().utf8(),
            directory.path.utf8(), mapDirectory(shortcut),
            SaveProfiles.isOwn(shortcut),
            kind,
            protect?.absolutePath?.utf8(),
            stamp.utf8(),
            shortcut.name.utf8(),
            shortcut.path.utf8(),
            shortcut.wmClass.utf8(),
        )?.decoded() ?: return BackupResult(false, null, 0, "Backup failed")
        return BackupResult(
            values[0] == "1",
            values[1].takeIf { it.isNotEmpty() },
            values[2].toIntOrNull() ?: 0,
            values[3].takeIf { it.isNotEmpty() },
            values[4] == "1",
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
        try {
            val directory = getGameDir(shortcut) ?: throw IOException("Backup folder unavailable or ambiguous")
            if (archive.parentFile != directory || archive.canonicalFile != File(directory.canonicalFile, archive.name))
                return RestoreResult(false, 0, "Invalid backup location")
            val context = shortcut.container.manager?.context
            if (context != null && !SaveRegistry.finishSession(context))
                return RestoreResult(false, 0, "Registry recovery pending")
            val profile = profileDir(shortcut, true)
            if (profile == null || (!profile.exists() && !profile.mkdirs())) {
                return RestoreResult(false, 0, "Could not create Wine profile")
            }
            if (context != null && SaveProfiles.isEnabled(shortcut)) SaveRegistry.flushPending(context, profile)
            val safety = backup(shortcut, BACKUP_KIND_BEFORE_RESTORE, archive, profile)
            if (!safety.ok && !safety.noData) {
                return RestoreResult(false, 0, "Could not back up current saves: ${safety.error}")
            }
            val values = nativeRestore(
                profile.path.utf8(),
                directory.path.utf8(), mapDirectory(shortcut),
                SaveProfiles.isOwn(shortcut),
                archive.absolutePath.utf8(),
            )?.decoded() ?: return RestoreResult(false, 0, "Restore failed")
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

    @JvmStatic private external fun nativeKindOf(fileName: String): String
    @JvmStatic private external fun nativeListBackups(directory: ByteArray): Array<ByteArray>?
    @JvmStatic private external fun nativeGetSaveRoots(
        directory: ByteArray, profile: ByteArray, game: ByteArray, executable: ByteArray, wmClass: ByteArray
    ): Array<ByteArray>?
    @JvmStatic private external fun nativeRediscoverSaveRoots(
        directory: ByteArray, profile: ByteArray, game: ByteArray, executable: ByteArray, wmClass: ByteArray
    ): Array<ByteArray>?
    @JvmStatic private external fun nativeBackup(
        profile: ByteArray, backupDirectory: ByteArray, mapDirectory: ByteArray, ownProfile: Boolean, kind: Int,
        protectedArchive: ByteArray?, timestamp: ByteArray, game: ByteArray, executable: ByteArray, wmClass: ByteArray
    ): Array<ByteArray>?
    @JvmStatic private external fun nativeRestore(
        profile: ByteArray, backupDirectory: ByteArray, mapDirectory: ByteArray, ownProfile: Boolean, archive: ByteArray
    ): Array<ByteArray>?
}
