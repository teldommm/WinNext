package steam

import android.app.*
import android.content.*
import android.os.*
import app.resources.R
import org.json.JSONObject
import platform.ApplicationTasks
import steam.client.AuthCallback
import steam.client.Authenticator
import steam.client.CaBundleExtractor
import steam.client.ClientSession
import steam.client.DownloadListener
import steam.client.QrCallback
import steam.client.SteamStateObserver
import ui.uiStr
import java.io.File

/** Owns the native session so navigation and screen rotation do not interrupt a download. */
class SteamService : Service() {
    override fun onBind(intent: Intent?) = null
    override fun onCreate() {
        super.onCreate()
        if (!SteamSettings.enabled(this)) { stopSelf(); return }
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("steam", uiStr(R.string.ui_steam), NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, SteamActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        startForeground(NOTIFICATION_ID, Notification.Builder(this, "steam").setSmallIcon(R.drawable.ic_steam)
            .setContentTitle(uiStr(R.string.ui_steam)).setContentText(uiStr(R.string.ui_steam_session_active)).setContentIntent(open).build())
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        SteamSession.open(applicationContext)
        return START_NOT_STICKY
    }
    override fun onTaskRemoved(rootIntent: Intent?) {
        stopForeground(STOP_FOREGROUND_REMOVE)
        SteamSession.close()
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }
    override fun onDestroy() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
        SteamSession.close()
        super.onDestroy()
    }
    companion object {
        const val NOTIFICATION_ID = 310
        @JvmStatic fun shutdown(context: Context) {
            // Remove the visible notification before app exit can kill the process.
            context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
            context.stopService(Intent(context, SteamService::class.java))
            SteamSession.close()
        }
    }
}

object SteamSession {
    private val worker = ApplicationTasks(1)
    private val main = Handler(Looper.getMainLooper())
    @Volatile var session: ClientSession? = null
        private set
    @Volatile var status = uiStr(R.string.steam_ui_connecting)
        private set
    @Volatile var qrUrl = ""
        private set
    @Volatile var library = "{}"
        private set
    @Volatile var downloading = false
        private set
    val guard = SteamGuardPrompt()
    @Volatile var connected = false
        private set
    @Volatile var signedIn = false
        private set
    @Volatile var signingIn = false
        private set
    @Volatile var downloadId = 0
        private set
    @Volatile var downloadName = ""
        private set
    @Volatile private var activeDownload: Any? = null
    internal val hasActiveDownload get() = activeDownload != null
    @Volatile internal var downloadFinalizing = false
        private set
    @Volatile internal var downloadPending = false
        private set
    private var requireDlcOnResume = false
    @Volatile var installRequestId = 0
        private set
    @Volatile var installError = ""
        private set
    @Volatile var installErrorAppId = 0
        private set
    @Volatile internal var entitlementLibrary = "{}"
        private set
    @Volatile private var downloadMeter: SteamDownloadMeter? = null
    internal fun downloadReading() = downloadMeter?.read(SystemClock.elapsedRealtime())
    @Volatile var downloadDone = 0L
        private set
    @Volatile var downloadTotal = 0L
        private set
    @Volatile private var authAttempt = 0
    private var ca = ""
    @Volatile private var activeCmUrl = ""
    private var app: Context? = null
    @Volatile var gameActive = false
        private set
    private var generation = 0
    @Volatile private var closing = true
    private val recovery = SteamSessionRecovery()
    @Volatile private var restoreDeadline = 0L
    @Volatile private var restoreStage = uiStr(R.string.ui_connecting_to_steam)
    private val restoreWatch = object : Runnable {
        override fun run() {
            if (closing || gameActive || !restoring || restoreDeadline == 0L) return
            val remaining = (restoreDeadline - SystemClock.elapsedRealtime()).coerceAtLeast(0)
            if (remaining == 0L) {
                recoveryBlocked = true; restoring = false
                status = uiStr(R.string.steam_ui_restore_timeout)
                val timedOut = session
                work { if (session === timedOut) { session = null; timedOut?.setStateObserver(null); timedOut?.disconnect(); timedOut?.close(); connected = false; signedIn = false } }
                return
            }
            status = uiStr(R.string.steam_ui_remaining, restoreStage, remaining / 1000)
            main.postDelayed(this, 1000)
        }
    }
    private fun startRestoreDeadline() {
        restoreDeadline = SystemClock.elapsedRealtime() + 45_000
        main.removeCallbacks(restoreWatch); main.post(restoreWatch)
    }
    private fun ensurePolling() { main.removeCallbacks(poll); main.post(poll) }
    private fun restoreFailure(error: Exception) {
        restoring = false; recoveryBlocked = true
        status = uiStr(R.string.ui_steam_connection_failed_retry_connection, error.message ?: uiStr(R.string.ui_unknown_error))
    }
    @Volatile var savedAccount = false
        private set
    @Volatile var restoring = false
        private set
    @Volatile var authError = ""
        private set
    @Volatile private var recoveryBlocked = false
    private val librarySync = SteamLibrarySync().also { sync ->
        // A signed-in session whose licence set matches the last finished sync keeps the cached library instead of
        // re-requesting every package and app through PICS (the whole library again on each login and after every game).
        sync.cacheUsable = { fingerprint -> app?.let { libraryCacheUsable(it, fingerprint) } == true }
    }
    @Volatile private var forceFullLibrary = false
    private var libraryPublished = false
    private var partialSnapshot: String? = null
    private var libraryPublishedAt = 0L
    private fun libraryCacheUsable(context: Context, fingerprint: String): Boolean {
        if (forceFullLibrary) { forceFullLibrary = false; return false }
        val account = session?.steamId() ?: return false
        if (account <= 0 || SteamCredentials.load(context)?.optLong("id") != account) return false
        val cached = SteamLibraryCache.read(File(context.filesDir, SteamLibraryCache.FILE_NAME), account)
            ?: return false
        if (!cached.matches(account, fingerprint, System.currentTimeMillis())) return false
        library = cached.snapshot
        return true
    }
    private val polling = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile private var licensesReceived = false
    @Volatile var libraryProgress = 0
        private set
    @Volatile var libraryLoading = true
        private set
    @Volatile var libraryError = ""
        private set
    private val poll = object : Runnable {
        override fun run() {
            if (closing || gameActive || app?.let { !SteamSettings.enabled(it) } == true) return
            if (polling.compareAndSet(false, true)) work {
                try {
                    if (gameActive) return@work
                    var s = session
                    if (s != null && savedAccount && !recoveryBlocked) {
                        val now = SystemClock.elapsedRealtime()
                        recovery.observe(if (signedIn) 3 else if (connected) 2 else 0, now)
                        if (!signedIn && recovery.shouldRetry(now)) {
                            try { replaceSession(app ?: return@work) } catch (error: Exception) { restoreFailure(error) }
                            s = session
                        } else if (!signedIn && recovery.exhausted(now)) {
                            restoring = false
                            status = uiStr(R.string.ui_steam_session_could_not_be_restored_reconnect)
                        }
                    }
                    if (s != null && signedIn) {
                        SteamAchievements.syncPending(app ?: return@work)
                        val active = s
                        librarySync.step(object : SteamLibrarySync.Gateway {
                            override fun snapshot() = active.getLibrarySnapshotJson()
                            // JNI returns only decoded products. Unknown IDs can yield [] while
                            // the native snapshot records a complete response for every ID.
                            override fun packages(ids: List<Int>, tokens: List<Long>): Boolean {
                                if (!downloading) status = librarySync.message
                                return active.getPicsPackageInfo(ids, tokens) != null
                            }
                            override fun apps(ids: List<Int>, tokens: List<Long>): Boolean {
                                if (!downloading) status = librarySync.message
                                return active.getPicsAppProductInfo(ids, tokens) != null
                            }
                            override fun tokens(ids: List<Int>): Map<Int, Long> {
                                val json = active.getPicsAccessTokens(ids, emptyList()) ?: error(uiStr(R.string.ui_steam_access_token_request_timed_out_try))
                                val tokens = JSONObject(json).optJSONObject("appTokens") ?: return emptyMap()
                                return ids.mapNotNull { id -> tokens.optString(id.toString()).toULongOrNull()?.toLong()?.let { id to it } }.toMap()
                            }
                        }, licensesReceived, SystemClock.elapsedRealtime())
                        val snapshot = active.getLibrarySnapshotJson()
                        // A cached pass never overwrites the snapshot with the live, intentionally empty PICS store.
                        val finished = !librarySync.loading && librarySync.error.isEmpty()
                        if (finished && snapshot !== partialSnapshot &&
                            (!libraryPublished || (!librarySync.fromCache && library !== snapshot))) {
                            val context = app ?: return@work
                            val account = active.steamId()
                            val matchingAccount = account > 0 && SteamCredentials.load(context)?.optLong("id") == account
                            if (closing || session !== active) return@work
                            val live = JSONObject(snapshot)
                            if (SteamLibrarySync.licenseFingerprint(live) != librarySync.fingerprint) {
                                refreshLibrary()
                                return@work
                            }
                            if (!matchingAccount) {
                                library = "{}"
                                entitlementLibrary = "{}"
                                libraryError = uiStr(R.string.ui_steam_account_changed_during_library_sync_reload)
                                libraryLoading = false
                                if (!downloading) status = libraryError
                                return@work
                            }
                            val missing = if (librarySync.fromCache) null else
                                librarySync.batchFailure ?: SteamLibrarySync.incompleteReason(live)
                            if (missing != null) {
                                // Keep a complete library for these licenses if one is already on screen.
                                partialSnapshot = snapshot
                                val previous = JSONObject(library)
                                if (!SteamLibrarySync.complete(previous, librarySync.fingerprint)) library = snapshot
                                android.util.Log.w("SteamSession", missing)
                            } else {
                                partialSnapshot = null
                                // Later metadata changes update the same completed pass without extending its TTL.
                                val completedAt = if (libraryPublished) libraryPublishedAt else System.currentTimeMillis()
                                if (!librarySync.fromCache && !SteamLibraryCache.publish(
                                        File(context.filesDir, SteamLibraryCache.FILE_NAME), account,
                                        librarySync.fingerprint, snapshot, completedAt)) {
                                    entitlementLibrary = "{}"
                                    libraryProgress = 99
                                    libraryError = uiStr(R.string.ui_could_not_save_complete_steam_library_reload)
                                    libraryLoading = false
                                    if (!downloading) status = libraryError
                                    return@work
                                }
                                if (!librarySync.fromCache) {
                                    library = snapshot
                                    libraryPublishedAt = completedAt
                                }
                                libraryPublished = true
                            }
                        }
                        entitlementLibrary = validatedEntitlements(snapshot)
                        libraryProgress = librarySync.progress
                        libraryError = if (partialSnapshot != null)
                            uiStr(R.string.ui_some_steam_metadata_is_unavailable_showing_available)
                        else librarySync.error
                        libraryLoading = librarySync.loading
                        if (!downloading) status = libraryError.ifEmpty { librarySync.message }
                    }
                } finally { polling.set(false) }
            }
            main.postDelayed(this, 3000)
        }
    }
    fun message(text: String) { status = text }
    fun work(action: () -> Unit) { worker.launch { try { action() } catch (e: Exception) { status = e.message ?: uiStr(R.string.ui_steam_operation_failed) } catch (e: LinkageError) { status = uiStr(R.string.ui_steam_native_library_unavailable) } } }
    fun open(context: Context) {
        if (!SteamSettings.enabled(context) || gameActive) return
        app = context.applicationContext
        if (!downloading && !downloadPending) {
            runCatching { SteamStorage.activePending(context) }.onFailure { status = it.message ?: uiStr(R.string.ui_cannot_read_paused_download) }.getOrNull()?.let { (id, name) ->
                downloadId = id
                downloadName = name
                downloadPending = true
            }
        }
        if (session != null && !closing) { ensurePolling(); return }
        closing = false
        val current = ++generation
        work {
            if (session != null || current != generation || closing || gameActive) return@work
            recovery.reset(); recoveryBlocked = false; restoreDeadline = 0L
            ensurePolling()
            try { replaceSession(context) } catch (error: Exception) { restoreFailure(error) }
        }
    }
    // Always destroy the previous transport before another auth attempt. Keep the library cache.
    private fun replaceSession(context: Context, restoreSaved: Boolean = true) {
        if (!restoreSaved) recoveryBlocked = false
        val saved = if (restoreSaved) SteamCredentials.load(context) else null
        savedAccount = saved != null; restoring = savedAccount
        restoreStage = uiStr(R.string.steam_ui_closing_connection)
        if (restoring && (restoreDeadline == 0L || recoveryBlocked)) startRestoreDeadline()
        val previous = session
        session = null
        ++authAttempt; guard.cancel(); signingIn = false; qrUrl = ""; connected = false; signedIn = false
        previous?.let { it.cancelDownload(); it.cancelLogin(); it.disconnect(); it.close() }
        if (downloading) status = uiStr(R.string.ui_pausing_download_after_session_loss)
        entitlementLibrary = "{}"
        partialSnapshot = null; librarySync.reset(); licensesReceived = false; libraryLoading = true; libraryProgress = 0; libraryError = ""; libraryPublished = false
        restoreStage = uiStr(R.string.steam_ui_finding_server)
        library = saved?.optLong("id")?.let { account ->
            SteamLibraryCache.read(File(context.filesDir, SteamLibraryCache.FILE_NAME), account)?.snapshot
        } ?: "{}"
        ca = CaBundleExtractor.ensureBundle(context)
        check(ca.isNotEmpty()) { uiStr(R.string.ui_no_trusted_ca_bundle_available) }
        val s = ClientSession()
        session = s
        if (saved != null) recovery.began(SystemClock.elapsedRealtime())
        s.setAutoPersonaOnline(SteamSocial.enabled(context))
        s.setCaBundlePath(ca)
        val connectionGate = SteamConnectionGate()
        s.setStateObserver(object : SteamStateObserver {
            override fun onStateChanged(state: Int) {
                connectionGate.observe(state)
                if (session !== s || closing || recoveryBlocked || gameActive) return
                connected = state >= 2; signedIn = state == 3
                if (signedIn) {
                    SteamSocial.appEvent(context)
                    signingIn = false; restoring = false; authError = ""; restoreDeadline = 0L
                    context.getSharedPreferences("steam-settings", 0).edit().putString("last-cm-url", activeCmUrl).apply()
                }
                else if (savedAccount && !recoveryBlocked) restoring = true
                restoreStage = if (state >= 2) uiStr(R.string.steam_ui_auth_saved) else uiStr(R.string.steam_ui_connecting_server)
                status = if (!signedIn && savedAccount) restoreStage else
                    uiStr(when (state) {
                        0 -> R.string.steam_ui_disconnected
                        1 -> R.string.steam_ui_connecting
                        2 -> R.string.steam_ui_connected_login
                        3 -> R.string.steam_ui_signed_in
                        else -> R.string.ui_steam
                    })
            }
            override fun onClientMessage(emsg: Int, eresult: Int, body: ByteArray) {
                if (session !== s || closing) return
                if (emsg in listOf(766, 767, 146, 147, 152)) SteamSocial.appEvent(context)
                if (emsg == 766) work { if (session === s && !gameActive) SteamUserData.capturePersona(context, s.getSelfPersona()) }
                if (emsg == 780) {
                    entitlementLibrary = "{}"
                    val repeated = licensesReceived
                    licensesReceived = true
                    if (repeated) work {
                        if (session === s && librarySync.fingerprinted &&
                            SteamLibrarySync.licenseFingerprint(JSONObject(s.getLibrarySnapshotJson())) != librarySync.fingerprint) {
                            refreshLibrary()
                        }
                    }
                }
                if (emsg == 751 || emsg == 757 || emsg == 5500) {
                    val code = SteamLogonResult.code(body, eresult)
                    if (code != null && code != 1) {
                        status = uiStr(R.string.ui_steam_ended_refused_the_session_code, code)
                        if (SteamLogonResult.requiresNewLogin(code)) {
                            recoveryBlocked = true; restoring = false; savedAccount = false; signedIn = false
                            authError = uiStr(R.string.ui_steam_rejected_the_saved_login_code_sign, code)
                            work { if (session === s) { SteamCredentials.clear(context); replaceSession(context, false) } }
                        } else if (code == 84) {
                            recoveryBlocked = true; restoring = false
                            status = uiStr(R.string.ui_steam_is_limiting_sign_in_attempts_wait)
                        }
                    }
                }
            }
        })
        val cachedUrl = context.getSharedPreferences("steam-settings", 0).getString("last-cm-url", "").orEmpty()
        val url = if (recovery.attemptNumber == 1 && cachedUrl.startsWith("wss://")) cachedUrl else ClientSession.pickCmUrl(ca)
        check(!closing && !gameActive && !recoveryBlocked) { uiStr(R.string.ui_steam_restoration_canceled) }
        activeCmUrl = url
        restoreStage = uiStr(R.string.steam_ui_connecting_server)
        check(url.startsWith("wss://")) { uiStr(R.string.ui_could_not_locate_a_steam_server) }
        check(s.connect(url)) { uiStr(R.string.ui_steam_connection_failed) }
        if (saved != null) {
            check(connectionGate.awaitConnected(10_000) && !closing && !gameActive && !recoveryBlocked) { uiStr(R.string.ui_steam_transport_did_not_become_ready_retry) }
            restoreStage = uiStr(R.string.steam_ui_auth_saved)
            if (s.state() != 3) check(s.logonWithRefreshToken(saved.getString("token"), saved.getString("account"), saved.getLong("id"))) { uiStr(R.string.ui_saved_steam_login_could_not_start_reconnect) }
        }
    }
    fun login(username: String, password: String) {
        if (gameActive || app?.let { !SteamSettings.enabled(it) } == true) return
        if (signingIn || username.isBlank() || password.isEmpty()) return
        SteamSocial.reset()
        signingIn = true; authError = ""; recoveryBlocked = false
        work {
            try {
                val context = app ?: error(uiStr(R.string.ui_steam_is_starting))
                val s = session ?: error(uiStr(R.string.ui_steam_is_starting))
                check(!downloading && s.state() == 2) { uiStr(R.string.ui_wait_for_the_steam_connection_before_signing) }
                guard.cancel(); s.cancelLogin()
                val attempt = ++authAttempt
                status = uiStr(R.string.steam_ui_signing_in)
                s.startLoginWithCredentials(username.trim(), password, true, object : Authenticator {
                    override fun acceptDeviceConfirmation(): java.util.concurrent.CompletableFuture<Boolean> {
                        if (session !== s || attempt != authAttempt) return java.util.concurrent.CompletableFuture.completedFuture(false)
                        status = uiStr(R.string.steam_ui_approve_login)
                        return java.util.concurrent.CompletableFuture.completedFuture(true)
                    }
                    override fun getDeviceCode(previousCodeWasIncorrect: Boolean) = if (session !== s || attempt != authAttempt) java.util.concurrent.CompletableFuture.completedFuture("") else guard.request(
                        if (previousCodeWasIncorrect) uiStr(R.string.steam_ui_guard_incorrect) else uiStr(R.string.steam_ui_guard_enter))
                    override fun getEmailCode(email: String?, previousCodeWasIncorrect: Boolean) = if (session !== s || attempt != authAttempt) java.util.concurrent.CompletableFuture.completedFuture("") else guard.request(
                        if (previousCodeWasIncorrect) uiStr(R.string.ui_incorrect_code_enter_the_new_email_code) else uiStr(R.string.ui_enter_the_steam_guard_code_sent_to, email ?: uiStr(R.string.ui_your_email)))
                }, authCallback(context, s, attempt)
                )
            } catch (e: Exception) { signingIn = false; throw e }
        }
    }
    private fun authCallback(context: Context, s: ClientSession, attempt: Int): AuthCallback = AuthCallback { result ->
                    if (session === s && attempt == authAttempt) {
                        if (result.success && result.refreshToken.isNotBlank()) work {
                            if (session !== s || attempt != authAttempt) return@work
                            try {
                                check(result.steamId > 0 && result.accountName.isNotBlank()) { uiStr(R.string.ui_steam_returned_incomplete_account_details) }
                                SteamCredentials.save(context, result.accountName, result.refreshToken, result.steamId)
                                library = SteamLibraryCache.read(File(context.filesDir, SteamLibraryCache.FILE_NAME), result.steamId)?.snapshot ?: "{}"
                                guard.cancel(); savedAccount = true; restoring = true
                                restoreStage = uiStr(R.string.steam_ui_auth_account); startRestoreDeadline()
                                recovery.reset(); recovery.began(SystemClock.elapsedRealtime())
                                check(s.logonWithRefreshToken(result.refreshToken, result.accountName, result.steamId)) { uiStr(R.string.ui_steam_logon_failed) }
                            } finally { signingIn = false }
                        } else if (!result.hadRemoteInteraction) {
                            signingIn = false; guard.cancel()
                            authError = result.errorMessage.ifBlank { uiStr(R.string.ui_steam_sign_in_failed) }
                            status = authError
                            // Auth jobs that timed out must not be retried on the same CM transport.
                            work { if (session === s) replaceSession(context, false) }
                        }
                    }
        }
    fun loginQr() {
        if (gameActive || signingIn || app?.let { !SteamSettings.enabled(it) } != false) return
        signingIn = true; authError = ""; qrUrl = ""; recoveryBlocked = false
        SteamSocial.reset()
        work {
            try {
                val context = app ?: error(uiStr(R.string.ui_steam_is_starting))
                val s = session ?: error(uiStr(R.string.ui_steam_is_starting))
                check(!downloading && s.state() == 2) { uiStr(R.string.ui_wait_for_the_steam_connection_before_signing) }
                guard.cancel(); s.cancelLogin()
                val attempt = ++authAttempt
                status = uiStr(R.string.steam_qr_help)
                s.startLoginWithQr(QrCallback { url ->
                    if (session === s && attempt == authAttempt) qrUrl = url
                }, authCallback(context, s, attempt))
            } catch (error: Exception) { signingIn = false; qrUrl = ""; throw error }
        }
    }
    fun retryLibrary() = work {
        check(!gameActive && app?.let { SteamSettings.enabled(it) } == true) { uiStr(R.string.ui_steam_is_disabled_or_paused_for_a) }
        refreshLibrary()
    }
    private fun refreshLibrary() {
        entitlementLibrary = "{}"
        forceFullLibrary = true; libraryPublished = false
        partialSnapshot = null; librarySync.reset(); libraryLoading = true; libraryProgress = 0; libraryError = ""
        status = uiStr(R.string.ui_reloading_steam_library)
    }
    fun reconnect() = work {
        check(!gameActive) { uiStr(R.string.ui_exit_the_running_game_before_reconnecting_the) }
        val context = app ?: return@work
        check(SteamSettings.enabled(context)) { uiStr(R.string.ui_steam_is_disabled) }
        recovery.reset(); recoveryBlocked = false; restoreDeadline = 0L
        ensurePolling()
        try { replaceSession(context) } catch (error: Exception) { restoreFailure(error) }
    }
    fun cancelLogin() {
        ++authAttempt; guard.cancel(); signingIn = false; qrUrl = ""
        work { session?.cancelLogin(); status = uiStr(R.string.ui_sign_in_cancelled) }
    }
    fun info(id: Int): JSONObject {
        val raw = session?.getPicsAppInfo(id) ?: error(uiStr(R.string.ui_no_steam_metadata_for, id))
        return JSONObject(raw).getJSONObject("appinfo")
    }
    private fun validatedEntitlements(snapshot: String): String {
        if (!licensesReceived) return "{}"
        val live = JSONObject(snapshot)
        if (SteamCatalog.packageMetadataReady(live)) return snapshot
        if (libraryPublished && librarySync.fromCache && SteamLibrarySync.licenseFingerprint(live) == librarySync.fingerprint) {
            return library
        }
        return "{}"
    }

    fun resumeDownload(id: Int) {
        if (downloadPending && downloadId == id) install(id, requireDlcOnResume)
    }

    @Synchronized fun install(id: Int, requireDlc: Boolean = false) {
        if (installRequestId != 0 || downloading || gameActive) return
        installRequestId = id
        installError = ""
        installErrorAppId = id
        work {
            try {
                installNow(id, requireDlc)
            } catch (error: Exception) {
                installError = error.message ?: uiStr(R.string.ui_steam_download_could_not_start)
                status = installError
            } catch (_: LinkageError) {
                installError = uiStr(R.string.ui_steam_native_library_unavailable)
                status = installError
            } finally {
                installRequestId = 0
            }
        }
    }

    private fun installNow(id: Int, requireDlc: Boolean) {
        check(app?.let { SteamSettings.enabled(it) } == true && !gameActive && !closing) { uiStr(R.string.steam_game_session_unavailable) }
        val context = app ?: error(uiStr(R.string.ui_steam_is_starting))
        val s = session ?: error(uiStr(R.string.ui_steam_is_starting))
        check(s.state() == 3) { uiStr(R.string.ui_sign_in_first) }
        val recordFile = File(context.filesDir, "steam-library/$id.json")
        val previous = if (recordFile.isFile) SteamGames.info(context, id) else JSONObject()
        val info = info(id)
        val isDemo = info.optJSONObject("common")?.optString("type").equals("demo", true)
        if (isDemo && !recordFile.isFile) {
            val license = s.requestFreeLicense(id)?.let(::JSONObject)
            if (license?.optBoolean("granted") == true) refreshLibrary()
            // A demo can already be licensed. Depot access remains authoritative.
        }
        val inventory = JSONObject(validatedEntitlements(s.getLibrarySnapshotJson()))
        if (requireDlc) {
            check(SteamCatalog.packageMetadataReady(inventory)) { uiStr(R.string.steam_dlc_wait_licenses) }
        }
        val name = SteamCatalog.installName(info)
        val branch = SteamInstallOptions.branch(context, id)
        val language = SteamInstallOptions.language(context, id)
        val selectedDlc = SteamCatalog.selectedDlc(info, inventory, SteamInstallOptions.excludedDlc(context, id))
        val depots = SteamCatalog.depots(info, branch, language, selectedDlc, ::info)
        val freeToDownload = info.optJSONObject("common")?.let {
            it.optString("freetodownload", it.optString("FreeToDownload")) in listOf("1", "true")
        } == true
        if (requireDlc) check(depots.any { it.dlcAppId > 0 }) { uiStr(R.string.steam_dlc_no_content) }
        check(session === s && signedIn && !gameActive && !closing) { uiStr(R.string.ui_steam_session_changed_while_preparing_the_download) }
        val dir = SteamStorage.download(context, id, name)
        SteamGoldberg.restore(dir)
        val token = Any()
        activeDownload = token
        downloadMeter = null
        downloadFinalizing = false
        requireDlcOnResume = requireDlc
        downloadPending = true
        downloading = true
        downloadId = id
        downloadName = name
        downloadDone = 0
        downloadTotal = 0
        status = uiStr(R.string.steam_downloading_game, name)
        val tier = SteamDownloadSettings.tier(context)
        try {
            s.downloadApp(id, depots.map { it.id }.toIntArray(), depots.map { it.manifest }.toLongArray(),
                depots.map { if (freeToDownload || it.manifestAppId == 0) id else it.manifestAppId }.toIntArray(),
                depots.map { it.manifestBranch }.toTypedArray(), dir.absolutePath, false, ca,
                SteamDownloadSettings.network(tier), object : DownloadListener {
                    @androidx.annotation.Keep
                    override fun onDepotsResolved(depotIds: IntArray) {
                        if (activeDownload !== token || session !== s) return
                        downloadMeter = SteamDownloadMeter(depotIds.toList(), depots.associate { it.id to it.size })
                    }

                    override fun onProgress(depotId: Int, depotDone: Long, depotTotal: Long, depotsDone: Int, depotsTotal: Int, verifying: Boolean) {
                        if (activeDownload !== token || session !== s || !signedIn) return
                        downloadMeter?.update(depotId, depotDone, depotTotal, depotsDone, verifying, SystemClock.elapsedRealtime())
                        val reading = downloadReading()
                        downloadDone = reading?.done ?: depotDone
                        downloadTotal = reading?.total ?: depotTotal
                        downloadFinalizing = !verifying && depotsDone + 1 >= depotsTotal &&
                            depotTotal > 0 && depotDone >= depotTotal
                        status = if (downloadFinalizing) {
                            uiStr(R.string.ui_finalizing_files, name)
                        } else {
                            val percent = if (depotTotal > 0) depotDone * 100 / depotTotal else 0
                            uiStr(R.string.steam_depot_progress, name, depotsDone + 1, depotsTotal, percent) + if (verifying) uiStr(R.string.ui_verifying) else ""
                        }
                    }

                    override fun onComplete(success: Boolean, error: String, bytesWritten: Long, depotsCompleted: Int, depotsSkipped: Int) {
                        work {
                            if (activeDownload !== token) return@work
                            try {
                                if (session !== s || gameActive || closing) {
                                    status = uiStr(R.string.ui_download_paused)
                                } else if (success) {
                                    downloadFinalizing = true
                                    status = uiStr(R.string.ui_finishing_installation, name)
                                    val actual = installedSteamManifests(dir)
                                    val denied = File(dir, ".winlite_depot/denied.depots").takeIf { it.isFile }
                                        ?.readLines()?.mapNotNull { it.toIntOrNull() }.orEmpty().toSet()
                                    val installed = depots.filter { it.id !in denied && actual[it.id] == it.manifest }
                                    check(installed.any { it.dlcAppId == 0 }) { uiStr(R.string.ui_no_base_game_depots_were_installed) }
                                    val record = SteamStorage.record(context, id, info, dir, branch, language)
                                    record.put("winliteInstalledDepots", SteamCatalog.installedManifestList(previous, depots, installed, actual))
                                    SteamInstallRecord.write(context.filesDir, id, record)
                                    SteamGoldberg.clearBackups(dir)
                                    SteamStorage.finishPending(context, id)
                                    if (depots.any { it.dlcAppId != 0 && it !in installed }) {
                                        installError = uiStr(R.string.steam_dlc_incomplete)
                                    }
                                    downloadPending = false
                                    status = uiStr(R.string.ui_installed, name)
                                    main.post { SteamGames.changed() }
                                } else {
                                    installError = if (isDemo && error.contains("entitled", ignoreCase = true)) {
                                        uiStr(R.string.steam_demo_no_access)
                                    } else error
                                    status = uiStr(R.string.steam_download_failed, installError)
                                }
                            } catch (failure: Exception) {
                                installError = failure.message ?: uiStr(R.string.ui_steam_could_not_finalize_the_installation)
                                status = installError
                            } finally {
                                activeDownload = null
                                downloadFinalizing = false
                                downloading = false
                            }
                        }
                    }
                }, SteamDownloadSettings.processing(tier), SteamDownloadSettings.rateLimit(context))
        } catch (failure: Throwable) {
            activeDownload = null
            downloading = false
            throw failure
        }
    }

    fun cancel() = work { session?.cancelDownload() }
    fun discardPaused(id: Int) = work {
        check(!downloading && installRequestId == 0 && !gameActive) { uiStr(R.string.ui_pause_the_download_and_close_the_game) }
        check(downloadId == id && downloadName.isNotBlank()) { uiStr(R.string.ui_no_paused_download_to_remove) }
        check(activeDownload == null) { uiStr(R.string.ui_wait_for_the_downloader_to_stop) }
        val context = app ?: error(uiStr(R.string.ui_steam_is_not_connected))
        SteamStorage.removePending(context, id)
        downloadId = 0
        downloadPending = false
        downloadName = ""
        downloadDone = 0
        downloadTotal = 0
        downloadMeter = null
        status = uiStr(R.string.ui_paused_download_removed_unverified_files_were_kept)
        main.post { SteamGames.changed() }
    }
    /** All ordinary runtimes, including the container desktop, suspend app Steam work. */
    @JvmStatic fun pauseForCustomGame(context: Context): Boolean {
        if (app == null || closing || !SteamSettings.enabled(context) || gameActive) return false
        check(!SteamNativeCloud.busy) { uiStr(R.string.ui_wait_for_steam_cloud_sync_to_finish) }
        if (downloading) {
            downloading = false
            work { session?.cancelDownload() }
        }
        SteamSocial.status.value = uiStr(R.string.steam_friends_empty)
        try { beginGame(context) } catch (error: Exception) {
            // Steam is optional for a custom executable: never fail its launch on a CM timeout.
            gameActive = true
            recoveryBlocked = true; restoring = false
            main.removeCallbacks(poll); main.removeCallbacks(restoreWatch)
            work {
                if (!gameActive) return@work
                val old = session; session = null
                old?.let { it.setStateObserver(null); it.cancelLogin(); it.logOffAndDisconnect(); it.close() }
                connected = false; signedIn = false
            }
            android.util.Log.w("SteamSession", "Custom launch continues; optional Steam pause queued", error)
        }
        return true
    }
    @JvmStatic fun beginGame(context: Context) {
        check(SteamSettings.enabled(context)) { uiStr(R.string.ui_steam_is_disabled_in_steam_stores_settings) }
        check(!SteamNativeCloud.busy) { uiStr(R.string.steam_wait_for_sync) }
        check(!downloading && installRequestId == 0 && !gameActive) { uiStr(R.string.ui_pause_the_download_and_close_any_running) }
        gameActive = true
        val ready = java.util.concurrent.CountDownLatch(1)
        val failure = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)
        work {
            try {
                if (!gameActive) return@work
                recoveryBlocked = true; restoring = false; signingIn = false
                main.removeCallbacks(poll); main.removeCallbacks(restoreWatch)
                val old = session; session = null
                old?.let { it.setStateObserver(null); it.cancelLogin(); it.logOffAndDisconnect(); it.close() }
                connected = false; signedIn = false
                status = uiStr(R.string.steam_ui_suspended)
            } catch (e: Exception) { failure.set(e) }
            finally { ready.countDown() }
        }
        if (!ready.await(15, java.util.concurrent.TimeUnit.SECONDS)) {
            gameActive = false
            error(uiStr(R.string.ui_could_not_pause_the_steam_session_in))
        }
        failure.get()?.let { endGame(context); error(uiStr(R.string.ui_could_not_hand_off_the_steam_session, it.message)) }
    }
    @JvmStatic fun endGame(context: Context) {
        if (!gameActive) return
        gameActive = false
        if (SteamSettings.enabled(context) && SteamCredentials.load(context) != null) {
            app = context.applicationContext; closing = false
            work {
                if (gameActive || closing || !SteamSettings.enabled(context)) return@work
                recovery.reset(); recoveryBlocked = false; restoreDeadline = 0L
                ensurePolling()
                try { replaceSession(context.applicationContext) } catch (error: Exception) { restoreFailure(error) }
            }
        }
    }
    fun close() {
        closing = true; savedAccount = false; restoring = false; recoveryBlocked = true
        ++generation; ++authAttempt; guard.cancel(); signingIn = false; qrUrl = ""; signedIn = false; connected = false
        main.removeCallbacks(poll); main.removeCallbacks(restoreWatch)
        restoreDeadline = 0L
        work {
            session?.let { it.cancelDownload(); it.cancelLogin(); it.logOffAndDisconnect(); it.close() }
            session = null
            partialSnapshot = null; librarySync.reset(); licensesReceived = false; libraryLoading = true; libraryProgress = 0; libraryError = ""
            library = "{}"; entitlementLibrary = "{}"; qrUrl = ""
            activeDownload = null; downloading = false; downloadFinalizing = false; status = uiStr(R.string.steam_ui_disconnected)
        }
    }
}
