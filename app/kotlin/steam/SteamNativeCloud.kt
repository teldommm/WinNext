package steam

import app.resources.R
import ui.uiStr
import android.content.Context
import components.ImageFs
import container.Container
import org.json.JSONArray
import org.json.JSONObject
import runtime.guest.GuestProcesses
import steam.client.ClientSession
import storage.NativeCloudFiles
import storage.windows.NativeWindows
import java.io.File
import java.util.UUID
import java.util.concurrent.CompletableFuture

/** Explicit native Cloud operation. No periodic job, Wine process or gameplay counters. */
object SteamNativeCloud {
    @Volatile var busy = false
        private set
    private const val MAX_FILE = 64L * 1024 * 1024
    data class Entry(val name: String, val local: File, val remoteSha: String?, val localSha: String?, val size: Long = 0, val time: Long = 0)
    data class Plan(val id: Int, val user: Long, val container: Container, val change: Long, val entries: List<Entry>) {
        val conflicts get() = entries.count { it.remoteSha != null && it.localSha != null && it.remoteSha != it.localSha }
    }
    enum class Choice { Cloud, Local }
    enum class Direction { Download, Upload }
    internal fun resolve(raw: String, roots: Map<String, File>, user: Long): File {
        var path = NativeWindows.unix(raw).replace("{64BitSteamID}", user.toString()).replace("{Steam3AccountID}", (user and 0xffffffffL).toString())
        require(path.isNotBlank() && !path.startsWith('/') && !Regex("^[A-Za-z]:").containsMatchIn(path) && path.split('/').none { it == ".." }) { uiStr(R.string.ui_unsafe_steam_cloud_path) }
        if (path.startsWith("ROOT_MOD", true)) path = "%Root%/" + path.substring(8).trimStart('/')
        var root = roots.getValue("steamuserdata")
        if (path.startsWith('%')) {
            val end = path.indexOf('%', 1); require(end > 1) { uiStr(R.string.ui_invalid_steam_cloud_root) }
            val key = path.substring(1, end).lowercase()
            root = requireNotNull(roots[key]) { uiStr(R.string.ui_unsupported_steam_cloud_root, key) }
            path = path.substring(end+1).trimStart('/')
        } else if (path.startsWith("remote/", true)) path = path.substring(7)
        require(!path.contains('%') && !path.contains('{') && !path.contains('}') && path.isNotBlank()) { uiStr(R.string.ui_unresolved_steam_cloud_path) }
        val base = root.canonicalFile
        return File(base, path).canonicalFile.also { require(it != base && it.toPath().startsWith(base.toPath())) { uiStr(R.string.ui_steam_cloud_path_escapes_its_save_folder) } }
    }
    private fun roots(context: Context, id: Int, container: Container, user: Long): Map<String, File> {
        val drive = File(container.rootDir, ".wine/drive_c")
        val profile = File(drive, "users/${ImageFs.USER}")
        return mapOf("gameinstall" to SteamGames.directory(context, id),
            "steamuserdata" to File(drive, "Program Files (x86)/Steam/userdata/${user and 0xffffffffL}/$id/remote"),
            "steamuserbasestorage" to File(drive, "Program Files (x86)/Steam/userdata/${user and 0xffffffffL}/$id/remote"),
            "winmydocuments" to File(profile, "Documents"), "steamclouddocuments" to File(profile, "Documents"),
            "winappdatalocal" to File(profile, "AppData/Local"), "winappdatalocallow" to File(profile, "AppData/LocalLow"),
            "winappdataroaming" to File(profile, "AppData/Roaming"), "winsavedgames" to File(profile, "Saved Games"),
            "winprogramdata" to File(drive, "ProgramData"), "root" to profile, "windowshome" to profile)
    }
    private fun remoteName(list: JSONObject, item: JSONObject): String {
        val prefixes = list.optJSONArray("pathPrefixes") ?: JSONArray()
        val index = item.optInt("pathPrefixIndex", -1)
        val prefix = if (index in 0 until prefixes.length()) NativeWindows.unix(prefixes.getString(index)).trimEnd('/') else ""
        val name = NativeWindows.unix(item.getString("fileName"))
        return if (name.startsWith('%') || prefix.isBlank()) name else "$prefix/$name"
    }
    private fun listing(session: ClientSession, id: Int): JSONObject = JSONObject(session.getCloudFileList(id) ?: error(uiStr(R.string.ui_steam_cloud_request_timed_out))).also { require(it.has("files") && it.has("currentChangeNumber")) { uiStr(R.string.ui_invalid_steam_cloud_response) } }
    fun preview(context: Context, id: Int, container: Container): Plan = operation(context, container) { session, user ->
        val listing = listing(session, id)
        val roots = roots(context, id, container, user)
        val entries = linkedMapOf<String, Entry>()
        val localPaths = mutableSetOf<String>()
        val files = listing.getJSONArray("files")
        require(files.length() <= 5000) { uiStr(R.string.ui_cloud_library_too_large_for_one_sync) }
        for (i in 0 until files.length()) {
            val item = files.getJSONObject(i)
            if (item.optInt("persistState") != 0) continue // Preserve deletions; never delete saves implicitly.
            val name = remoteName(listing, item)
            val target = resolve(name, roots, user)
            require(localPaths.add(target.path)) { uiStr(R.string.ui_conflicting_cloud_variants_map_to_the_same) }
            val hash = item.getString("sha").lowercase()
            require(hash.matches(Regex("[a-f0-9]{40}"))) { uiStr(R.string.ui_invalid_cloud_checksum) }
            require(item.getLong("size") in 0..MAX_FILE) { uiStr(R.string.ui_cloud_file_exceeds_64_mib) }
            entries[name] = Entry(name, target, hash, NativeCloudFiles.sha(target), item.getLong("size"), item.optLong("timestamp"))
        }
        // Discover NEW local saves only from the game's explicit Windows UFS patterns.
        val patterns = JSONObject(SteamGames.info(context, id).optJSONObject("ufs")?.optJSONObject("savefiles")?.toString() ?: "{}")
        patterns.put("winlite-remote", JSONObject().put("root", "SteamUserData").put("path", "").put("pattern", "*").put("recursive", "1"))
        for (key in patterns.keys()) {
            val pattern = patterns.optJSONObject(key) ?: continue
            val root = pattern.optString("root").trim('%').lowercase()
            if (root !in roots) continue
            val path = pattern.optString("path").trim('/', '\\')
            val token = (if (root == "steamuserdata") "" else "%${pattern.getString("root").trim('%')}%/") + if (path.isBlank()) "" else "$path/"
            val folder = resolve(token + ".winlite-path-probe", roots, user).parentFile!!
            val wildcard = pattern.optString("pattern", "*")
            require(!wildcard.contains('/') && !wildcard.contains('\\')) { uiStr(R.string.ui_unsupported_ufs_filename_pattern) }
            val regex = Regex(wildcard.split('*').joinToString(".*") { part -> part.split('?').joinToString(".") { Regex.escape(it) } }, RegexOption.IGNORE_CASE)
            val recursive = pattern.optString("recursive", "1") != "0"
            for (relative in NativeCloudFiles.saves(folder, recursive)) {
                if (!regex.matches(relative.substringAfterLast('/'))) continue
                require('\\' !in relative) { uiStr(R.string.ui_ambiguous_steam_cloud_filename) }
                val name = token + relative
                val target = resolve(name, roots, user)
                if (target.path in localPaths) continue
                require(entries.size < 5000) { uiStr(R.string.ui_cloud_library_too_large_for_one_sync) }
                require(target == File(folder, relative)) { uiStr(R.string.ui_ambiguous_steam_cloud_save_path) }
                val hash = checkNotNull(NativeCloudFiles.sha(target)) { uiStr(R.string.ui_local_save_disappeared_during_preview) }
                localPaths.add(target.path)
                entries[name] = Entry(name, target, null, hash)
            }
        }
        Plan(id, user, container, listing.getLong("currentChangeNumber"), entries.values.toList())
    }
    fun synchronize(context: Context, plan: Plan, direction: Direction, progress: (Int, Int) -> Unit): String = operation(context, plan.container) { session, user ->
        check(user == plan.user) { uiStr(R.string.ui_steam_account_changed_preview_again) }
        val now = listing(session, plan.id)
        check(now.getLong("currentChangeNumber") == plan.change) { uiStr(R.string.ui_steam_cloud_changed_preview_again) }
        plan.entries.forEach { e -> check(NativeCloudFiles.sha(e.local) == e.localSha) { uiStr(R.string.ui_local_saves_changed_preview_again) } }
        val downloads = if (direction == Direction.Download) plan.entries.filter { it.remoteSha != null && it.remoteSha != it.localSha } else emptyList()
        val uploads = if (direction == Direction.Upload) plan.entries.filter { it.localSha != null && it.localSha != it.remoteSha } else emptyList()
        val deadline = android.os.SystemClock.elapsedRealtime() + 300000
        val backup = File(context.filesDir, "steam-cloud-backups/$user/${plan.id}/${System.currentTimeMillis()}").apply { mkdirs() }
        val staged = mutableMapOf<Entry, File>()
        var done = 0; val total = downloads.size + uploads.size
        progress(0, total)
        if (total == 0) return@operation uiStr(R.string.ui_already_up_to_date)
        for ((index, entry) in downloads.withIndex()) {
            check(android.os.SystemClock.elapsedRealtime() < deadline) { uiStr(R.string.ui_sync_exceeded_five_minutes_retry_remaining_files) }
            val bytes = session.downloadCloudFile(plan.id, entry.name) ?: error(uiStr(R.string.ui_cloud_download_failed_originals_preserved))
            check(bytes.size.toLong() == entry.size) { uiStr(R.string.ui_cloud_size_mismatch_originals_preserved) }
            val file = File(backup, "$index.download")
            NativeCloudFiles.stageDownload(file, bytes, entry.remoteSha!!)
            staged[entry] = file
            progress(++done, total)
        }
        // All downloads are validated before replacing any save. Retain the previous copies and a manifest.
        val manifest = JSONArray()
        for ((index, entry) in downloads.withIndex()) {
            entry.localSha?.let { NativeCloudFiles.copyVerified(entry.local, File(backup, "$index.original"), it, null) }
            manifest.put(JSONObject().put("path", entry.local.path).put("backup", "$index.original"))
        }
        File(backup, "manifest.json").writeText(manifest.toString())
        for ((entry, file) in staged) {
            NativeCloudFiles.copyVerified(file, entry.local, entry.remoteSha!!, entry.localSha)
            if (entry.time > 0) entry.local.setLastModified(entry.time*1000)
        }
        if (uploads.isNotEmpty()) {
            val prefs = context.getSharedPreferences("steam-settings", 0)
            val client = prefs.getLong("native-cloud-client", 0).takeIf { it != 0L } ?: (UUID.randomUUID().mostSignificantBits and Long.MAX_VALUE).also { prefs.edit().putLong("native-cloud-client", it).commit() }
            check(listing(session, plan.id).getLong("currentChangeNumber") == plan.change) { uiStr(R.string.ui_cloud_changed_during_transfer_review_the_new) }
            val batch = session.beginCloudUploadBatch(plan.id, uploads.map { it.name }, emptyList(), client) ?: error(uiStr(R.string.ui_steam_refused_cloud_upload_local_saves_kept))
            var success = false
            try {
                for (entry in uploads) {
                    check(android.os.SystemClock.elapsedRealtime() < deadline) { uiStr(R.string.ui_sync_exceeded_five_minutes) }
                    val hash = checkNotNull(entry.localSha)
                    val content = NativeCloudFiles.readUpload(entry.local, hash)
                    check(session.uploadCloudFile(plan.id, entry.name, content, hash, entry.local.lastModified()/1000, batch.batchId)) { uiStr(R.string.ui_cloud_upload_failed_local_saves_kept) }
                    progress(++done, total)
                }
                success = true
            } finally { check(session.completeCloudUploadBatch(plan.id, batch.batchId, if (success) 1 else 2)) { uiStr(R.string.ui_steam_did_not_confirm_the_upload_batch) } }
            val confirmed = listing(session, plan.id)
            val finalHashes = mutableMapOf<String, String>()
            val a = confirmed.getJSONArray("files")
            for (i in 0 until a.length()) a.getJSONObject(i).let { if (it.optInt("persistState") == 0) finalHashes[remoteName(confirmed, it)] = it.optString("sha") }
            check(uploads.all { finalHashes[it.name]?.equals(it.localSha, true) == true }) { uiStr(R.string.ui_steam_has_not_confirmed_all_files_local) }
        }
        // Native completion is recorded only after transfers and upload verification succeed.
        val report = File(context.filesDir, "steam-cloud/$user/${plan.container.id}-${plan.id}.txt")
        report.parentFile?.mkdirs(); report.writeText("appid=${plan.id}\nphase=${if (direction == Direction.Download) "launch" else "exit"}\nstate=2\ntransfers=$total\n")
        progress(total, total)
        backup.path
    }
    @Synchronized private fun <T> operation(context: Context, container: Container, block: (ClientSession, Long) -> T): T {
        check(!busy && !SteamSession.gameActive && !SteamSession.downloading) { uiStr(R.string.ui_close_games_and_pause_downloads_before_cloud) }
        check(SteamSettings.enabled(context) && SteamSession.signedIn) { uiStr(R.string.ui_connect_to_steam_first) }
        busy = true
        val future = CompletableFuture<T>()
        SteamSession.work {
            var lease = false
            try {
                check(!SteamSession.gameActive && SteamSession.signedIn)
                check(GuestProcesses.acquireContainerEdit(container.id)) { uiStr(R.string.ui_close_this_container_before_syncing_saves) }; lease = true
                val user = SteamCredentials.load(context)?.getLong("id") ?: error(uiStr(R.string.ui_sign_in_first))
                future.complete(block(SteamSession.session ?: error(uiStr(R.string.ui_steam_disconnected)), user))
            } catch (error: Throwable) { future.completeExceptionally(error) }
            finally { if (lease) GuestProcesses.releaseContainerEdit(container.id); busy = false }
        }
        // Completion belongs to the worker, including after UI dismissal; do not release the gate early.
        return try { future.get() } catch (e: java.util.concurrent.ExecutionException) { throw (e.cause ?: e) }
    }
}
