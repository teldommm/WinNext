package steam

import app.resources.R
import ui.uiStr
import android.content.Context
import org.json.JSONObject
import storage.FileUtils
import storage.NativeLibraryIndex
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.util.UUID

/** Installation records stay private; content may live on any directly writable filesystem. */
object SteamStorage {
    private fun prefs(context: Context) = context.getSharedPreferences("steam-settings", 0)
    private fun pendingKey(id: Int) = "pending-install-$id"
    private fun present(file: File): Boolean {
        if (Files.exists(file.toPath(), NOFOLLOW_LINKS)) return true
        check(Files.notExists(file.toPath(), NOFOLLOW_LINKS)) { uiStr(R.string.ui_cannot_inspect_steam_file, file) }
        return false
    }
    private fun pending(context: Context, id: Int): JSONObject? =
        prefs(context).getString(pendingKey(id), null)?.let(::JSONObject)

    fun root(context: Context): File = prefs(context).getString("download-root", null)
        ?.let(::File) ?: File(context.filesDir, "steam-library/common")

    internal fun checkRootChangeAllowed() {
        check(!SteamSession.downloading && !SteamSession.hasActiveDownload && !SteamSession.gameActive && SteamSession.installRequestId == 0) { uiStr(R.string.ui_pause_downloads_and_close_games_first) }
    }

    fun setRoot(context: Context, directory: File?) {
        checkRootChangeAllowed()
        if (directory == null) { check(prefs(context).edit().remove("download-root").commit()); return }
        require(directory.isAbsolute) { uiStr(R.string.ui_choose_an_absolute_filesystem_path) }
        val root = File(directory.canonicalFile, "WinLiteSteam").apply { check(mkdirs() || isDirectory) { uiStr(R.string.ui_cannot_create_steam_library) } }
        val probe = File.createTempFile(".winlite-write-", ".tmp", root)
        try { probe.writeText("Steam library") } finally { probe.delete() }
        check(prefs(context).edit().putString("download-root", root.path).commit()) { uiStr(R.string.ui_cannot_save_steam_library_location) }
    }

    fun download(context: Context, id: Int, name: String): File {
        require(id > 0 && name.isNotBlank() && name == File(name).name && name != "." && name != "..")
        val installed = File(context.filesDir, "steam-library/$id.json")
        val previous = pending(context, id)
        val record = when {
            previous != null -> previous
            installed.isFile -> JSONObject(installed.readText()).put("winliteInstallOrigin", "update")
            else -> {
                val root = root(context).canonicalFile
                check(root.isDirectory || root.mkdirs()) { uiStr(R.string.ui_cannot_create_steam_library) }
                var target = File(root, name)
                var suffix = 0
                while (present(target) || inUse(context, target, id)) {
                    suffix++
                    target = File(root, "$name [$id${if (suffix == 1) "" else "-$suffix"}]")
                }
                check(target.mkdir()) { uiStr(R.string.ui_cannot_reserve_steam_installation_directory) }
                JSONObject().put("winliteInstallPath", target.path)
                    .put("winliteInstallRoot", root.path)
                    .put("winliteInstallOrigin", "new")
            }
        }
        val dir = directory(context, record)
        if (!record.has("winliteOwnershipId")) record.put("winliteOwnershipId", UUID.randomUUID().toString())
        check(!inUse(context, dir, id)) { uiStr(R.string.ui_another_steam_game_uses_this_directory) }
        // Persist the exact location before writing metadata or downloading any content.
        check(prefs(context).edit().putString(pendingKey(id), record.put("appId", id).put("name", name).toString())
            .putInt("active-pending-install", id).commit()) { uiStr(R.string.ui_cannot_save_paused_steam_installation) }
        check(dir.parentFile?.isDirectory == true && (dir.isDirectory || dir.mkdir())) { uiStr(R.string.ui_cannot_create_steam_installation_directory) }
        val config = File(dir, ".winlite_depot")
        check(config.canonicalFile == config && !Files.isSymbolicLink(config.toPath()) && (config.isDirectory || config.mkdir())) { uiStr(R.string.ui_cannot_prepare_steam_download_metadata) }
        check(FileUtils.writeString(File(config, "ownership-id"), record.getString("winliteOwnershipId"))) {
            uiStr(R.string.ui_cannot_save_steam_file_ownership_id)
        }
        return dir
    }

    fun record(context: Context, id: Int, info: JSONObject, dir: File, branch: String, language: String): JSONObject {
        val pending = checkNotNull(pending(context, id)) { uiStr(R.string.ui_missing_steam_installation_record) }
        check(directory(context, pending) == dir)
        return JSONObject(info.toString()).put("winliteInstallPath", dir.path)
            .put("winliteInstallRoot", installationRoot(context, pending).path)
            .put("winliteInstallOrigin", pending.getString("winliteInstallOrigin"))
            .put("winliteOwnershipId", pending.getString("winliteOwnershipId"))
            .put("winliteInstallBranch", branch).put("winliteInstallLanguage", language)
    }

    fun finishPending(context: Context, id: Int) {
        val settings = prefs(context)
        val change = settings.edit().remove(pendingKey(id))
        if (settings.getInt("active-pending-install", 0) == id) {
            val next = settings.all.keys.asSequence().filter { it.startsWith("pending-install-") }
                .mapNotNull { it.removePrefix("pending-install-").toIntOrNull() }.firstOrNull { it != id }
            if (next == null) change.remove("active-pending-install") else change.putInt("active-pending-install", next)
        }
        check(change.commit()) { uiStr(R.string.ui_cannot_clear_steam_installation_state) }
    }

    internal fun activePending(context: Context): Pair<Int, String>? {
        val id = prefs(context).getInt("active-pending-install", 0)
        val record = pending(context, id) ?: return null
        check(record.getInt("appId") == id) { uiStr(R.string.ui_invalid_paused_steam_installation) }
        return id to record.getString("name")
    }

    fun directory(context: Context, info: JSONObject): File {
        val dir = File(info.getString("winliteInstallPath"))
        val root = installationRoot(context, info)
        check(dir.isAbsolute && dir.canonicalFile == dir && dir.parentFile == root) { uiStr(R.string.ui_unsafe_steam_installation_directory) }
        return dir
    }

    fun installationRoot(context: Context, info: JSONObject): File {
        val root = File(info.getString("winliteInstallRoot"))
        check(root.isAbsolute && root.canonicalFile == root) { uiStr(R.string.ui_unsafe_steam_installation_root) }
        return root
    }

    internal fun inUse(context: Context, target: File, exclude: Int? = null): Boolean {
        var shared = false
        NativeLibraryIndex.installed(context.filesDir, true) { id, data ->
            if (id != exclude && directory(context, JSONObject(checkNotNull(data))) == target) shared = true
        }
        for ((key, value) in prefs(context).all) {
            val id = key.removePrefix("pending-install-").toIntOrNull() ?: continue
            if (key.startsWith("pending-install-") && id != exclude &&
                directory(context, JSONObject(value as String)) == target) shared = true
        }
        return shared
    }

    init { System.loadLibrary("file_operations") }

    /** Only unchanged manifest files may be removed; unknown and modified content is retained. */
    @JvmStatic
    private external fun removeUnchangedFile(path: ByteArray, sha1: String): Boolean

    internal fun removeInstalled(context: Context, id: Int, record: JSONObject) {
        val dir = directory(context, record)
        val current = pending(context, id)
        if (current != null) {
            check(directory(context, current) == dir) { uiStr(R.string.ui_steam_installation_location_changed) }
        }
        removeOwnedFiles(dir, current ?: record)
    }

    private fun removeOwnedFiles(dir: File, record: JSONObject) {
        check(dir.parentFile?.isDirectory == true) { uiStr(R.string.ui_steam_library_is_unavailable) }
        if (!present(dir)) return
        check(dir.isDirectory && dir.canonicalFile == dir) { uiStr(R.string.ui_unsafe_steam_installation_directory) }
        val config = File(dir, ".winlite_depot")
        val ownershipId = record.optString("winliteOwnershipId")
        if (ownershipId.isEmpty()) return
        check(ownershipId.matches(Regex("[0-9a-f-]{36}"))) { uiStr(R.string.ui_invalid_steam_ownership_id) }
        val ledger = File(config, "owned-$ownershipId.json")
        check(config.canonicalFile == config && ledger.canonicalFile == ledger &&
            !Files.isSymbolicLink(config.toPath()) && !Files.isSymbolicLink(ledger.toPath())) { uiStr(R.string.ui_unsafe_steam_ownership_record) }
        if (!present(ledger)) return
        val owned = JSONObject(ledger.readText())
        val parents = mutableSetOf<File>()
        for (relative in owned.keys()) {
            check(relative.split('/').all { it.isNotEmpty() && it != "." && it != ".." } &&
                !relative.contains('\\') && relative.substringBefore('/') != ".winlite_depot") { uiStr(R.string.ui_invalid_steam_ownership_path) }
            val file = File(dir, relative)
            if (file.canonicalFile != file) continue
            val expected = owned.getString(relative)
            if (!removeUnchangedFile(file.path.toByteArray(), expected)) continue
            var parent = file.parentFile
            while (parent != null && parent != dir) {
                parents.add(parent)
                parent = parent.parentFile
            }
        }
        // Remove only empty directories; never follow links or recursively delete.
        for (parent in parents.sortedByDescending { it.path.length }) {
            if (parent.canonicalFile == parent && parent.list()?.isEmpty() == true) parent.delete()
        }
        // The metadata and any unverified files remain available for manual recovery.
    }

    fun removePending(context: Context, id: Int) {
        check(id > 0) { uiStr(R.string.ui_invalid_paused_steam_download) }
        check(!File(context.filesDir, "steam-library/$id.json").isFile) { uiStr(R.string.ui_installed_games_cannot_be_deleted_as_a) }
        val stored = pending(context, id) ?: error(uiStr(R.string.ui_no_paused_download_directory_recorded))
        val dir = directory(context, stored)
        check(!inUse(context, dir, id)) { uiStr(R.string.ui_another_steam_game_uses_this_directory) }
        removeOwnedFiles(dir, stored)
        finishPending(context, id)
    }
}
