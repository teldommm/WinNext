package steam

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
    var message = "Loading Steam library… 0%"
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
        loading = true; error = ""; progress = 0; message = "Loading Steam library… 0%"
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
                if (!pkg.optBoolean("pics_fetched")) return "Missing PICS for package $id"
                if (pkg.optJSONArray("depot_ids") == null) return "Missing depot list for package $id"
            }
            val apps = snapshot.getJSONArray("owned_apps")
            for (i in 0 until apps.length()) {
                val app = apps.getJSONObject(i)
                val id = app.getInt("id")
                if (id == 0) return "Invalid Steam app ID at index $i"
                if (!app.optBoolean("pics_fetched")) return "Missing PICS for app $id"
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
        if (retry && !received) batchFailure = "Empty or failed PICS $kind batch starting at ID ${ids.first()}"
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
                check(now - since < 45_000) { "Steam did not return your licenses. Try loading the library again." }
                message = "Loading Steam library… $progress%"
                return
            }
            if (!fingerprinted) {
                // Package ids and licence flags only: PICS responses later rewrite the change numbers.
                fingerprint = licenseFingerprint(snapshot)
                fingerprinted = true
                if (cacheUsable?.invoke(fingerprint) == true) {
                    loading = false; progress = 100; fromCache = true
                    message = "Steam library is up to date"
                    return
                }
            }
            check(licenseFingerprint(snapshot) == fingerprint) { "Steam licenses changed. Reload the library." }
            val pendingPackages = pending(packages, packageAttempts)
            if (pendingPackages.isNotEmpty()) {
                val ids = pendingPackages.map { it.getInt("id") }
                message = "Loading Steam library… $progress%"
                val received = gateway.packages(ids, pendingPackages.map { it.optString("access_token", "0").toULong().toLong() })
                record(packageAttempts, ids, received, "package")
                progress = maxOf(progress, packageAttempts.size * 50 / packages.length())
                message = "Loading Steam library… $progress%"
                return
            }
            val owned = snapshot.getJSONArray("owned_apps")
            val pendingApps = pending(owned, appAttempts)
            if (pendingApps.isNotEmpty()) {
                val ids = pendingApps.map { it.getInt("id") }
                message = "Loading Steam library… $progress%"
                val tokens = gateway.tokens(ids)
                val received = gateway.apps(ids, pendingApps.map { tokens[it.getInt("id")] ?: it.optString("access_token", "0").toULong().toLong() })
                record(appAttempts, ids, received, "app")
                progress = maxOf(progress, (50 + appAttempts.size * 50 / owned.length()).coerceAtMost(99))
                message = "Loading Steam library… $progress%"
                return
            }
            // The service validates the final revision separately for display and cache publication.
            loading = false; progress = 100
            message = "Steam library is up to date"
        } catch (e: Exception) {
            loading = false; error = e.message ?: "Steam library could not be loaded"
            message = error
        }
    }
}
