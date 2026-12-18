package steam

import org.json.JSONObject
import storage.FileUtils
import java.io.File

/** The completion marker and its exact snapshot are published as one atomic file. */
internal object SteamLibraryCache {
    const val FILE_NAME = "steam-library-cache.json"
    private const val TTL_MS = 6L * 60 * 60 * 1000

    data class Completed(val account: Long, val fingerprint: String, val at: Long, val snapshot: String) {
        fun matches(account: Long, fingerprint: String, now: Long): Boolean =
            this.account == account && this.fingerprint == fingerprint && now - at in 0 until TTL_MS
    }

    fun read(file: File, account: Long): Completed? = runCatching {
        require(account > 0)
        val record = JSONObject(file.readText())
        val snapshot = record.getJSONObject("snapshot")
        val fingerprint = record.getString("fingerprint")
        require(record.getLong("account") == account && SteamLibrarySync.complete(snapshot, fingerprint))
        Completed(account, fingerprint, record.getLong("at"), snapshot.toString())
    }.getOrNull()

    fun publish(file: File, account: Long, fingerprint: String, snapshot: String, now: Long): Boolean = runCatching {
        val data = JSONObject(snapshot)
        require(account > 0 && SteamLibrarySync.complete(data, fingerprint))
        FileUtils.writeString(file, JSONObject().put("account", account)
            .put("fingerprint", fingerprint).put("at", now).put("snapshot", data).toString())
    }.getOrDefault(false)
}
