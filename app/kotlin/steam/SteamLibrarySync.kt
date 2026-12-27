package steam

import app.resources.R
import ui.uiStr
import org.json.JSONArray
import org.json.JSONObject

/** Advances one bounded PICS request at a time. Reading snapshots alone does not populate PICS. */
class SteamLibrarySync {
    interface Gateway {
        fun snapshot(): String
        fun packages(ids: List<Int>, tokens: List<Long>): Boolean
        fun apps(ids: List<Int>, tokens: List<Long>): Boolean
        fun tokens(ids: List<Int>): Map<Int, Long>
    }
    var loading = true
        private set
    var error = ""
        private set
    var progress = 0
        private set
    var message = uiStr(R.string.steam_ui_loading_library, 0)
        private set
    /** Licence fingerprint taken before any PICS request of this pass; stored with the finished snapshot. */
    var fingerprint = ""
        private set
    /** True when this pass was satisfied by the cached snapshot instead of PICS requests. */
    var fromCache = false
        private set
    /** Owner hook: does a finished, recent sync with this exact licence set exist in the cache? */
    var cacheUsable: ((String) -> Boolean)? = null
    var fingerprinted = false
        private set
    private var started: Long? = null
    internal var batchFailure: String? = null
        private set
    private enum class Attempt { SENT, FAILED, RETRIED }
    private val packageAttempts = mutableMapOf<Int, Attempt>()
    private val appAttempts = mutableMapOf<Int, Attempt>()
    fun reset() {
        loading = true; error = ""; progress = 0; message = uiStr(R.string.steam_ui_loading_library, 0)
        started = null; batchFailure = null; packageAttempts.clear(); appAttempts.clear()
        fingerprint = ""; fromCache = false; fingerprinted = false
    }
    companion object {
        fun licenseFingerprint(snapshot: JSONObject): String {
            val packages = snapshot.getJSONArray("packages")
            return (0 until packages.length()).map { packages.getJSONObject(it) }
                .map { "${it.getInt("id")}:${it.optInt("flags")}" }.sorted().joinToString(",")
        }
        fun complete(snapshot: JSONObject, fingerprint: String): Boolean = runCatching {
            licenseFingerprint(snapshot) == fingerprint && incompleteReason(snapshot) == null
        }.getOrDefault(false)

        internal fun incompleteReason(snapshot: JSONObject): String? {
            val packages = snapshot.getJSONArray("packages")
            for (i in 0 until packages.length()) {
                val pkg = packages.getJSONObject(i)
                // Package 0 is Steam's base package. Only app IDs must be nonzero.
                val id = pkg.getInt("id")
                if (!pkg.optBoolean("pics_fetched")) return uiStr(R.string.ui_missing_pics_for_package, id)
                if (pkg.optJSONArray("depot_ids") == null) return uiStr(R.string.ui_missing_depot_list_for_package, id)
            }
            val apps = snapshot.getJSONArray("owned_apps")
            for (i in 0 until apps.length()) {
                val app = apps.getJSONObject(i)
                val id = app.getInt("id")
                if (id == 0) return uiStr(R.string.ui_invalid_steam_app_id_at_index, i)
                if (!app.optBoolean("pics_fetched")) return uiStr(R.string.ui_missing_pics_for_app, id)
            }
            return null
        }
    }

    // Finish the first pass before retrying only the entries still missing from the native store.
    private fun pending(rows: JSONArray, attempts: Map<Int, Attempt>): List<JSONObject> {
        val batch = mutableListOf<JSONObject>()
        val retry = mutableListOf<JSONObject>()
        for (index in 0 until rows.length()) {
            val row = rows.getJSONObject(index)
            when (attempts[row.getInt("id")]) {
                null -> batch.add(row)
                Attempt.RETRIED -> Unit
                Attempt.FAILED -> if (retry.size < 100) retry.add(row)
                Attempt.SENT -> if (retry.size < 100 && !row.optBoolean("pics_fetched")) retry.add(row)
            }
            if (batch.size == 100) break
        }
        return batch.ifEmpty { retry }
    }

    private fun record(attempts: MutableMap<Int, Attempt>, ids: List<Int>, received: Boolean, kind: String) {
        val retry = ids.first() in attempts
        if (retry && !received) batchFailure = uiStr(R.string.ui_failed_pics_batch_starting_at_id, kind, ids.first())
        val outcome = when {
            retry -> Attempt.RETRIED
            received -> Attempt.SENT
            else -> Attempt.FAILED
        }
        ids.forEach { attempts[it] = outcome }
    }

    fun step(gateway: Gateway, licensesReceived: Boolean, now: Long) {
        if (!loading) return
        val since = started ?: now.also { started = it }
        try {
            val snapshot = JSONObject(gateway.snapshot())
            val packages = snapshot.getJSONArray("packages")
            if (!licensesReceived) {
                check(now - since < 45_000) { uiStr(R.string.ui_steam_did_not_return_your_licenses_try) }
                message = uiStr(R.string.steam_ui_loading_library, progress)
                return
            }
            if (!fingerprinted) {
                // Package ids and licence flags only: PICS responses later rewrite the change numbers.
                fingerprint = licenseFingerprint(snapshot)
                fingerprinted = true
                if (cacheUsable?.invoke(fingerprint) == true) {
                    loading = false; progress = 100; fromCache = true
                    message = uiStr(R.string.steam_ui_library_ready)
                    return
                }
            }
            check(licenseFingerprint(snapshot) == fingerprint) { uiStr(R.string.ui_steam_licenses_changed_reload_the_library) }
            val pendingPackages = pending(packages, packageAttempts)
            if (pendingPackages.isNotEmpty()) {
                val ids = pendingPackages.map { it.getInt("id") }
                message = uiStr(R.string.steam_ui_loading_library, progress)
                val received = gateway.packages(ids, pendingPackages.map { it.optString("access_token", "0").toULong().toLong() })
                record(packageAttempts, ids, received, uiStr(R.string.steam_package_kind))
                progress = maxOf(progress, packageAttempts.size * 50 / packages.length())
                message = uiStr(R.string.steam_ui_loading_library, progress)
                return
            }
            val owned = snapshot.getJSONArray("owned_apps")
            val pendingApps = pending(owned, appAttempts)
            if (pendingApps.isNotEmpty()) {
                val ids = pendingApps.map { it.getInt("id") }
                message = uiStr(R.string.steam_ui_loading_library, progress)
                val tokens = gateway.tokens(ids)
                val received = gateway.apps(ids, pendingApps.map { tokens[it.getInt("id")] ?: it.optString("access_token", "0").toULong().toLong() })
                record(appAttempts, ids, received, uiStr(R.string.steam_app_kind))
                progress = maxOf(progress, (50 + appAttempts.size * 50 / owned.length()).coerceAtMost(99))
                message = uiStr(R.string.steam_ui_loading_library, progress)
                return
            }
            // The service validates the final revision separately for display and cache publication.
            loading = false; progress = 100
            message = uiStr(R.string.steam_ui_library_ready)
        } catch (e: Exception) {
            loading = false; error = e.message ?: uiStr(R.string.ui_steam_library_could_not_be_loaded)
            message = error
        }
    }
}
