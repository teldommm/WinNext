package com.winlator.cmod

import android.app.Activity
import android.app.ActivityManager
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.DisplayMetrics
import android.util.Log
import android.util.Rational
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.GravityCompat
import androidx.drawerlayout.widget.DrawerLayout
import androidx.preference.PreferenceManager
import com.winlator.cmod.container.Container
import com.winlator.cmod.container.ContainerManager
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.contentdialog.DXVKConfig
import com.winlator.cmod.contentdialog.DebugDialog
import com.winlator.cmod.contentdialog.GraphicsDriverConfig
import com.winlator.cmod.contentdialog.RendererOptions
import com.winlator.cmod.contents.AdrenotoolsManager
import com.winlator.cmod.contents.ContentsManager
import com.winlator.cmod.core.AppUtils
import com.winlator.cmod.core.Callback
import com.winlator.cmod.core.DebugLogFile
import com.winlator.cmod.core.GPUInformation
import com.winlator.cmod.core.GameLaunchPreparation
import com.winlator.cmod.core.GameSession
import com.winlator.cmod.core.GameThreadHints
import com.winlator.cmod.core.GpuTurbo
import com.winlator.cmod.core.LaunchEnvironment
import com.winlator.cmod.core.PreloaderDialog
import com.winlator.cmod.core.ProcessHelper
import com.winlator.cmod.core.RuntimeSelection
import com.winlator.cmod.core.ThreadPlacementController
import com.winlator.cmod.core.WineRequestHandler
import com.winlator.cmod.core.WinlatorLogcatLogger
import com.winlator.cmod.inputcontrols.ControlsProfile
import com.winlator.cmod.inputcontrols.ExternalController
import com.winlator.cmod.inputcontrols.InputControlsManager
import com.winlator.cmod.math.Mathf
import com.winlator.cmod.math.MotionAccumulator
import com.winlator.cmod.midi.MidiHandler
import com.winlator.cmod.services.NotificationService
import com.winlator.cmod.steam.SteamAchievements
import com.winlator.cmod.steam.SteamCloud
import com.winlator.cmod.steam.SteamLaunch
import com.winlator.cmod.steam.SteamService
import com.winlator.cmod.steam.SteamSession
import com.winlator.cmod.steam.SteamSocial
import com.winlator.cmod.ui.HudPanelCallbacks
import com.winlator.cmod.ui.HudPanelState
import com.winlator.cmod.ui.HudSidebarPanelHost
import com.winlator.cmod.ui.IngameSidebarController
import com.winlator.cmod.ui.IngameSidebarHost
import com.winlator.cmod.ui.InputPanelCallbacks
import com.winlator.cmod.ui.InputPanelState
import com.winlator.cmod.ui.InputProfileOption
import com.winlator.cmod.ui.InputSidebarPanelHost
import com.winlator.cmod.ui.ScreenPanelCallbacks
import com.winlator.cmod.ui.ScreenSidebarPanelHost
import com.winlator.cmod.ui.ScreenSidebarState
import com.winlator.cmod.ui.SidebarRailCallbacks
import com.winlator.cmod.ui.SidebarRailItemData
import com.winlator.cmod.ui.SidebarRailState
import com.winlator.cmod.ui.SidebarTextInputFocus
import com.winlator.cmod.ui.TaskManagerCallbacks
import com.winlator.cmod.ui.TaskManagerPanelHost
import com.winlator.cmod.ui.TaskManagerPanelState
import com.winlator.cmod.ui.ThemedAlertHost
import com.winlator.cmod.ui.ThemedLoadingOverlayHost
import com.winlator.cmod.ui.UiStrings
import com.winlator.cmod.ui.inputcontrols.ControlsEditorController
import com.winlator.cmod.ui.toast.WinToast
import com.winlator.cmod.widget.FrameRating
import com.winlator.cmod.widget.InputControlsView
import com.winlator.cmod.widget.MagnifierView
import com.winlator.cmod.widget.NativeX11View
import com.winlator.cmod.widget.TouchpadView
import com.winlator.cmod.widget.UnbufferedInput
import com.winlator.cmod.widget.WinlatorHUD
import com.winlator.cmod.widget.XServerRendererView
import com.winlator.cmod.winhandler.GamepadMode
import com.winlator.cmod.winhandler.TaskManagerSidebar
import com.winlator.cmod.winhandler.WinHandler
import com.winlator.cmod.xenvironment.ImageFs
import com.winlator.cmod.xenvironment.XEnvironment
import com.winlator.cmod.xserver.ScreenInfo
import com.winlator.cmod.xserver.SurfaceFormat
import com.winlator.cmod.xserver.XServer
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class XServerDisplayActivity : AppCompatActivity() {
    private val exiting = AtomicBoolean()
    @Volatile private var quitAfterExit = false
    @Volatile private var relaunchAfterExit = false
    @Volatile private var ownsSteamSessionPause = false
    @Volatile private var environment: XEnvironment? = null

    var xServerView: XServerRendererView? = null
        private set
    var xServer: XServer? = null
        private set
    var winHandler: WinHandler? = null
        private set
    var inputControlsView: InputControlsView? = null
        private set
    var container: Container? = null
        private set
    var refreshRate = 60f
        private set

    private lateinit var preferences: SharedPreferences
    private lateinit var handler: Handler
    private lateinit var inputControlsManager: InputControlsManager
    private lateinit var sessionGraphics: SessionGraphicsSettings
    private lateinit var preloaderDialog: PreloaderDialog
    private var drawerLayout: DrawerLayout? = null
    private var wineRequestHandler: WineRequestHandler? = null
    private var taskManagerSidebar: TaskManagerSidebar? = null
    private var ingameSidebar: IngameSidebarController? = null
    private var sidebarRailState: SidebarRailState? = null
    private var configChangedCallback: (() -> Unit)? = null
    private var touchpadView: TouchpadView? = null
    private var classicHud: FrameRating? = null
    private var modernHud: WinlatorHUD? = null
    private var magnifierView: MagnifierView? = null
    private var controlsEditor: ControlsEditorController? = null
    private var controlsEditorHost: FrameLayout? = null
    private var editInputControlsCallback: (() -> Unit)? = null
    private var refreshInputPanel: (() -> Unit)? = null
    private var editorResultProfileId = -1
    private var shortcut: Shortcut? = null
    private var debugDialog: DebugDialog? = null
    private var winlatorLogcatLogger: WinlatorLogcatLogger? = null
    private var graphicsDriver = Container.DEFAULT_GRAPHICS_DRIVER
    private lateinit var graphicsDriverConfig: HashMap<String, String>
    private var taskAffinityMask: Short = 0
    private var taskAffinityMaskWoW64: Short = 0
    private val assignedAffinity = HashMap<Int, Int>()

    private var capturedMouse: CapturedMouseInput? = null
    private var globalCursorSpeed = 1f
    private var cursorLock = false
    private var isRelativeMouseMovement = false
    private var isMouseDisabled = false
    private var isTapToClickEnabled = true
    private var hideCursor = false
    private var isTouchscreenTimeout = false
    private var touchMode = TouchpadView.MODE_TRACKPAD
    private var simulateTouchScreen = false

    private var midiHandler: MidiHandler? = null
    private var playtime: SessionPlaytime? = null
    private var gameSession: GameSession? = null
    private var sessionInputClosed = false
    private var stickInputThread: Thread? = null
    private var isPaused = false
    private var backgroundSuspended = false
    private var controlsEditorFroze = false
    private var gameInForeground = false
    private var threadHintsGuestStarted = false
    private var threadPlacementController: ThreadPlacementController? = null
    private var gameThreadHints: GameThreadHints? = null
    private var profileMotion = false
    private var motionProfile: MotionAccumulator.Profile? = null
    private var gpuTurboWanted = false

    private val screenSidebarState = ScreenSidebarState()
    private var activeSidebarPanelId = R.id.LLSubFPS

    private val controlsEditorActivityResultLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        editorResultProfileId = result.data?.getIntExtra("profile_id", -1) ?: -1
        editInputControlsCallback?.invoke()
        editInputControlsCallback = null
    }

    public override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppUtils.hideSystemUI(this)
        AppUtils.keepScreenOn(this)
        setContentView(R.layout.xserver_display_activity)

        preloaderDialog = PreloaderDialog(this)
        preferences = PreferenceManager.getDefaultSharedPreferences(this)
        refreshRate = if (preferences.getBoolean("high_refresh_rate_mode", false)) {
            pickHighestRefreshRate().also { rate ->
                val attributes = window.attributes
                attributes.preferredRefreshRate = rate
                window.attributes = attributes
            }
        } else {
            windowManager.defaultDisplay.refreshRate
        }
        cursorLock = preferences.getBoolean("cursor_lock", true)
        handler = Handler(Looper.getMainLooper())

        val contentsManager = ContentsManager(this)
        contentsManager.syncContents()
        val drawer = findViewById<DrawerLayout>(R.id.DrawerLayout)
        drawerLayout = drawer
        configureDrawer(drawer)

        val enableLogs = preferences.getBoolean("enable_wine_debug", false) ||
            preferences.getBoolean("enable_box64_logs", false)
        wireSidebarListeners(drawer)

        val imageFs = ImageFs.find(this)
        val devInputDir = File(imageFs.rootDir, "dev/input")
        if (devInputDir.exists() || devInputDir.mkdirs()) {
            repeat(4) { File(devInputDir, "event$it").delete() }
        }

        val inputHandler = WinHandler(this)
        winHandler = inputHandler
        val requestHandler = WineRequestHandler(this)
        wineRequestHandler = requestHandler
        inputHandler.setFakeInputPath(devInputDir.absolutePath)

        val containerManager = ContainerManager(this)
        val shortcutPath = intent.getStringExtra("shortcut_path")
        Log.d(TAG, "Shortcut Path: $shortcutPath")
        val target = RuntimeSelection.target(
            intent.getIntExtra("container_id", 0), intent.getStringExtra("shortcut_name"), shortcutPath
        )
        playtime = SessionPlaytime(this, handler, target.shortcutName).also { it.recordLaunch() }

        if (containerManager.getContainerById(target.containerId) == null) {
            Log.e(TAG, "Failed to retrieve container with ID: ${target.containerId}")
            finish()
            return
        }
        val session = GameSession.open(target.containerId)
        if (session == null) {
            Toast.makeText(this, "This container is busy applying components.", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        gameSession = session
        current = this
        val currentContainers = ContainerManager(this)
        val selectedContainer = currentContainers.getContainerById(target.containerId)
        if (selectedContainer == null || !currentContainers.activateContainer(selectedContainer)) {
            Toast.makeText(this, "Could not activate the selected Wine container.", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        container = selectedContainer
        val selectedShortcut = if (!shortcutPath.isNullOrEmpty()) {
            val file = File(shortcutPath)
            if (!file.isFile) {
                finish()
                return
            }
            Shortcut(selectedContainer, file).also {
                shortcut = it
                if (!SteamLaunch.canLaunch(this, it)) {
                    Toast.makeText(
                        this, "Configure the Steam game first, then enable Steam and sign in if required.",
                        Toast.LENGTH_LONG
                    ).show()
                    finish()
                    return
                }
            }
        } else {
            null
        }
        sessionGraphics = SessionGraphicsSettings(this, selectedContainer, selectedShortcut)

        val affinity = LaunchEnvironment.cpuAffinity(selectedContainer, selectedShortcut)
        taskAffinityMask = affinity.nativeMask
        taskAffinityMaskWoW64 = affinity.wow64Mask
        val wineInfo = RuntimeSelection.wine(this, contentsManager, selectedContainer.wineVersion)
        if (wineInfo.path.isNullOrEmpty()) {
            failStartup(getString(R.string.ui_selected_wine_proton_is_not_installed))
            return
        }
        imageFs.winePath = wineInfo.path
        configureLogging(enableLogs)

        val graphics = RuntimeSelection.graphics(wineInfo.isArm64EC, selectedContainer, selectedShortcut)
        graphicsDriver = graphics.driver
        graphicsDriverConfig = GraphicsDriverConfig.parseGraphicsDriverConfig(graphics.driverConfig)
        val gamepadMode = GamepadMode.resolve(selectedContainer, selectedShortcut)
        inputHandler.setGamepadEnabled(gamepadMode != GamepadMode.NONE)

        Log.d(TAG, "Intent Extras: ${intent.extras}")
        if (selectedShortcut != null) {
            selectedShortcut.putExtra("lastRunAt", System.currentTimeMillis().toString())
            if (!selectedShortcut.saveSessionData()) Log.w(TAG, "Could not save the shortcut launch time")
            simulateTouchScreen = selectedShortcut.getExtra("simTouchScreen") == "1"
            isRelativeMouseMovement = selectedShortcut.getExtra("enableRelativeMouse") == "1"
            isMouseDisabled = selectedShortcut.getExtra("disableMouse") == "1"
            isTapToClickEnabled = selectedShortcut.getExtra("tapToClick") != "0"
            hideCursor = selectedShortcut.getExtra("hideCursor") == "1"
        }

        if (!preferences.getBoolean("remove_loading_bar_when_booting_games", false)) {
            preloaderDialog.show(R.string.starting_up)
        }
        inputControlsManager = InputControlsManager(this)
        val screenSize = selectedShortcut?.getExtra("screenSize", selectedContainer.screenSize)
            ?: selectedContainer.screenSize
        val server = XServer(
            ScreenInfo(screenSize), selectedShortcut?.getSurfaceFormat() ?: selectedContainer.getSurfaceFormat()
        )
        xServer = server
        server.winHandler = inputHandler
        server.isRelativeMouseMovement = isRelativeMouseMovement
        server.isMouseDisabled = isMouseDisabled
        syncGameInput()

        val midiSoundFont = selectedShortcut?.getExtra("midiSoundFont", selectedContainer.midiSoundFont)
            ?: selectedContainer.midiSoundFont
        if (midiSoundFont.isNotEmpty()) {
            val midi = MidiHandler()
            midiHandler = midi
            try {
                midi.start(this, midiSoundFont)
            } catch (error: IOException) {
                Log.e(TAG, "Cannot start MIDI", error)
            }
        }

        NotificationService.startSession(this)
        val preparation = GameLaunchPreparation(
            this, preferences, imageFs, contentsManager, selectedContainer, selectedShortcut, wineInfo,
            graphics, graphicsDriverConfig, gamepadMode, affinity.topology
        )
        val launch = {
            val renderer = setupGameViews(server, drawer, inputHandler)
            if (selectedShortcut?.getExtra("controlsProfile").isNullOrEmpty()) restoreDefaultInputControls()
            setupSidebarInputControls()
            val lodBias = autoTextureLodBias(server)
            session.prepare { startGame(preparation, lodBias, session, server, renderer, inputHandler, requestHandler) }
        }
        if (server.screenInfo.height > server.screenInfo.width) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            configChangedCallback = launch
        } else {
            launch()
        }
    }

    private fun configureDrawer(drawer: DrawerLayout) {
        drawer.setOnApplyWindowInsetsListener { _, insets -> insets.replaceSystemWindowInsets(0, 0, 0, 0) }
        drawer.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED)
        drawer.setScrimColor(0x52000000)
        drawer.addDrawerListener(object : DrawerLayout.SimpleDrawerListener() {
            override fun onDrawerSlide(drawerView: View, slideOffset: Float) {
                drawerView.alpha = (slideOffset * 1.8f).coerceAtMost(1f)
                if (slideOffset > 0) releaseGamePointerCapture()
            }

            override fun onDrawerOpened(drawerView: View) = openSidebarPanel(activeSidebarPanelId)
            override fun onDrawerClosed(drawerView: View) = onSidebarClosed()
        })
    }

    private fun configureLogging(enableLogs: Boolean) {
        ProcessHelper.removeAllDebugCallbacks()
        val captureLogcat = preferences.getBoolean("enable_winlator_logs", false)
        if (enableLogs || captureLogcat) DebugLogFile.setFilename(executable())
        if (enableLogs) {
            debugDialog = DebugDialog(this).also { ProcessHelper.addDebugCallback(it) }
        }
        if (captureLogcat) {
            val logger = WinlatorLogcatLogger(DebugLogFile.getWinlatorLogFile(this))
            winlatorLogcatLogger = logger
            logger.start()
            ProcessHelper.addDebugCallback(logger)
        }
    }

    private fun pickHighestRefreshRate(): Float {
        val rate = windowManager.defaultDisplay.supportedModes.maxOfOrNull { it.refreshRate } ?: 0f
        Log.d(TAG, "Picking refresh rate $rate")
        return rate
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        configChangedCallback?.invoke()
        configChangedCallback = null
    }

    protected override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == MainActivity.EDIT_INPUT_CONTROLS_REQUEST_CODE.toInt() && resultCode == Activity.RESULT_OK) {
            editInputControlsCallback?.invoke()
            editInputControlsCallback = null
        }
    }

    public override fun onResume() {
        super.onResume()
        gameInForeground = true
        startMotionProfile()
        if (environment != null) {
            xServerView?.onResume()
            startThreadPlacement()
        }
        if (gpuTurboWanted) GpuTurbo.apply(true)
        if (backgroundSuspended && !isPaused) resumeGame()
        backgroundSuspended = false
        syncGameInput()
        syncTaskManagerPolling()
        startThreadHints()
        restoreGamePointerCapture()
        if (!isPaused && !exiting.get() && !isFinishing) playtime?.start()
    }

    public override fun onPause() {
        gameInForeground = false
        syncGameInput()
        finishMotionProfile()
        stopThreadHints()
        taskManagerSidebar?.stop()
        stopThreadPlacement(release = false)
        if (!isInPictureInPictureMode) GpuTurbo.revert()
        super.onPause()

        if (!isInPictureInPictureMode) {
            if (environment != null) xServerView?.onPause()
            if (!exiting.get() && !isPaused && !controlsEditorFroze && !isRealSteamGame() &&
                preferences.getBoolean("pause_resume_wine", true)
            ) {
                suspendGame()
                backgroundSuspended = true
            }
        }
        playtime?.stop()
    }

    protected override fun onStop() {
        super.onStop()
        playtime?.stop()
    }

    private fun suspendGame() {
        if (exiting.get()) return
        winHandler?.setPaused(true)
        stopThreadHints()
        environment?.setAudioSuspended(true)
        gameSession?.setPaused(true)
    }

    private fun resumeGame() {
        syncGameInput()
        environment?.setAudioSuspended(false)
        gameSession?.setPaused(false)
        startThreadHints()
    }

    private fun enterPipMode() {
        val screen = xServer?.screenInfo ?: return
        val builder = PictureInPictureParams.Builder().setAspectRatio(Rational(screen.width.toInt(), screen.height.toInt()))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            xServerView?.let { view ->
                val location = IntArray(2)
                view.getLocationOnScreen(location)
                val (left, top) = location
                builder.setSourceRectHint(Rect(left, top, left + view.width, top + view.height))
            }
        }
        enterPictureInPictureMode(builder.build())
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        val view = xServerView ?: return
        view.setPipMode(isInPictureInPictureMode)
        if (!isInPictureInPictureMode) {
            view.post {
                val renderer = xServerView ?: return@post
                if (renderer.width > 0 && renderer.height > 0) {
                    renderer.onSurfaceChanged(renderer.width, renderer.height)
                }
            }
        }
    }

    fun markSteamSessionPaused() {
        ownsSteamSessionPause = true
    }

    @JvmOverloads
    fun exitSteamLaunchFailure(relaunch: Boolean = false) {
        relaunchAfterExit = relaunch
        exit()
    }

    private fun isRealSteamGame(): Boolean = shortcut?.let {
        it.getExtra("steamAppId").isNotEmpty() && it.getExtra("steamLaunchMode", "RealSteam") == "RealSteam"
    } == true

    private fun launchedByExternalFrontend(): Boolean = referrer?.let {
        it.scheme == "android-app" && it.host != null && it.host != packageName
    } == true

    private fun returnToExternalFrontend() {
        SteamService.shutdown(applicationContext)
        stopService(Intent(applicationContext, NotificationService::class.java))
        if (isTaskRoot) {
            finishAndRemoveTask()
        } else {
            val tasks = getSystemService(ActivityManager::class.java)?.appTasks.orEmpty()
            if (tasks.any { it.taskInfo.let { info -> info.id == taskId && info.baseActivity?.packageName == packageName } }) {
                moveTaskToBack(true)
            }
            finish()
        }
        Process.killProcess(Process.myPid())
    }

    private fun exit() {
        val session = gameSession ?: return
        if (!exiting.compareAndSet(false, true)) return
        syncGameInput()
        stopThreadHints()
        val shutdownOverlay = if (preferences.getBoolean("remove_loading_bar_when_booting_games", false)) {
            null
        } else {
            ThemedLoadingOverlayHost.show(this, getString(R.string.shutdown))
        }
        playtime?.stop()

        val flushSteamCloud = isRealSteamGame()
        if (flushSteamCloud && (isPaused || backgroundSuspended || controlsEditorFroze)) resumeGame()
        if (session.requestStop()) {
            finishGameSession(session, { completeExit(shutdownOverlay) }, flushSteamCloud)
        }
    }

    private fun failStartup(message: String) {
        runOnUiThread {
            val session = gameSession ?: return@runOnUiThread
            if (!exiting.compareAndSet(false, true) || !session.requestStop()) return@runOnUiThread
            playtime?.stop()
            finishGameSession(session, {
                if (current === this) current = null
                if (!isDestroyed && !isFinishing) {
                    preloaderDialog.closeOnUiThread()
                    ThemedAlertHost.requiredInfo(this, message) { completeExit(null) }
                }
            }, flushSteamCloud = false)
        }
    }

    private fun finishGameSession(session: GameSession, complete: Runnable, flushSteamCloud: Boolean) {
        val context = applicationContext
        val save = Runnable { GameLaunchPreparation.saveProgress(context, shortcut, true) }
        val onComplete = Runnable { runOnUiThread(complete) }
        if (flushSteamCloud) {
            SteamCloud.finishGameSession(session, context, shortcut, ::prepareSessionDrain, ::stopSessionComponents, save, onComplete)
        } else {
            prepareSessionDrain()
            session.finish(::stopSessionComponents, save, onComplete)
        }
    }

    private fun prepareSessionDrain() {
        stopSessionInput()
        stopThreadPlacement(release = true)
        gpuTurboWanted = false
        GpuTurbo.revert()
    }

    private fun completeExit(shutdownOverlay: View?) {
        if (!isDestroyed) ThemedLoadingOverlayHost.dismiss(shutdownOverlay)
        when {
            quitAfterExit -> {
                stopService(Intent(applicationContext, NotificationService::class.java))
                finishAndRemoveTask()
                Process.killProcess(Process.myPid())
            }
            relaunchAfterExit -> AppUtils.restartApplication(applicationContext, Intent(intent))
            launchedByExternalFrontend() -> returnToExternalFrontend()
            else -> AppUtils.restartApplication(applicationContext)
        }
    }

    private fun stopSessionInput() {
        if (sessionInputClosed) return
        sessionInputClosed = true
        capturedMouse?.reset()
        winHandler?.stop()
        stickInputThread = inputControlsView?.releaseInputResources()
        releaseGamePointerCapture()
        wineRequestHandler?.stop()
        midiHandler?.stop()
    }

    private fun stopSessionComponents() {
        try {
            environment?.stopEnvironmentComponents()
        } finally {
            try {
                winHandler?.closeAfterStop()
                try {
                    stickInputThread?.join()
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                }
            } finally {
                // Also close a view left behind by a partial startup.
                xServerView?.forceCleanup()
            }
        }
    }

    protected override fun onDestroy() {
        // Normal exit owns teardown after Steam has flushed its pending saves.
        val interrupted = exiting.compareAndSet(false, true)
        gameInForeground = false
        playtime?.stop()
        if (::preloaderDialog.isInitialized) preloaderDialog.close()
        stopSessionInput()
        finishMotionProfile()
        stopThreadHints()
        releaseInGameControlsEditor()
        if (current === this) current = null
        debugDialog?.let {
            ProcessHelper.removeDebugCallback(it)
            it.close()
        }
        debugDialog = null
        winlatorLogcatLogger?.let {
            ProcessHelper.removeDebugCallback(it)
            it.stop()
        }
        winlatorLogcatLogger = null
        taskManagerSidebar?.stop()
        stopThreadPlacement(release = true)
        gpuTurboWanted = false
        GpuTurbo.revert()

        val session = gameSession
        if (interrupted && session != null && session.requestStop()) {
            session.finish(::stopSessionComponents, {
                GameLaunchPreparation.saveProgress(applicationContext, shortcut, false)
            }, {})
        } else if (session == null) {
            winHandler?.closeAfterStop()
            xServerView?.forceCleanup()
        }
        if (ownsSteamSessionPause) {
            ownsSteamSessionPause = false
            if (!shortcut?.getExtra("steamAppId").isNullOrEmpty()) {
                SteamSocial.closeGuest()
                SteamAchievements.stop()
            }
            SteamSession.endGame(applicationContext)
        }
        super.onDestroy()
    }

    override fun onBackPressed() {
        val editor = controlsEditor
        if (editor != null) {
            if (editor.isSettingsOpen()) editor.closeSettings() else closeInGameControlsEditor()
            return
        }
        if (environment != null) {
            drawerLayout?.let { drawer ->
                if (drawer.isDrawerOpen(GravityCompat.START)) drawer.closeDrawers() else drawer.openDrawer(GravityCompat.START)
            }
        }
    }

    private fun startGame(
        preparation: GameLaunchPreparation,
        lodBias: Float,
        session: GameSession,
        server: XServer,
        renderer: NativeX11View,
        inputHandler: WinHandler,
        requestHandler: WineRequestHandler
    ) {
        if (exiting.get()) return
        try {
            val prepared = preparation.prepare(server, renderer, lodBias, { message ->
                runOnUiThread {
                    if (!exiting.get()) WinToast.show(this, UiStrings.get(message), Toast.LENGTH_LONG)
                }
            }, { runOnUiThread(::exit) })
            environment = prepared.environment
            inputHandler.setDirectXInputSlots(prepared.xinputSlots)
            if (exiting.get()) return

            if (prepared.diagnosticsEnabled) runOnUiThread {
                if (!exiting.get()) {
                    profileMotion = true
                    startMotionProfile()
                }
            }
            prepareGamepadsForGuest(inputHandler)
            if (exiting.get() || !session.startGuest {
                    inputHandler.start(renderer.nativeDisplayHandle())
                    requestHandler.start()
                    prepared.environment.startEnvironmentComponents()
                }
            ) return

            prepared.companionCommand?.let { if (!exiting.get()) inputHandler.exec(it) }
            handler.post {
                if (!isDestroyed && !exiting.get()) {
                    threadHintsGuestStarted = true
                    if (gameInForeground) startThreadPlacement()
                    startThreadHints()
                }
            }
        } catch (failure: GameLaunchPreparation.Failure) {
            Log.e(TAG, "Game preparation failed", failure)
            failStartup(failure.userMessage)
        } catch (failure: Exception) {
            Log.e(TAG, "Guest environment startup failed", failure)
            failStartup(getString(R.string.ui_guest_environment_start_failed))
        }
    }

    private fun prepareGamepadsForGuest(inputHandler: WinHandler) {
        // Create the pad slots on the UI thread before Wine enumerates /dev/input.
        val ready = CountDownLatch(1)
        runOnUiThread {
            try {
                if (!exiting.get()) inputHandler.prepareGamepadsForWine()
            } finally {
                ready.countDown()
            }
        }
        try {
            if (!ready.await(3, TimeUnit.SECONDS)) Log.w(TAG, "Gamepad preparation timed out")
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    private fun createRendererView(server: XServer): NativeX11View {
        val selectedContainer = container
        val selectedShortcut = shortcut
        val validationValue = selectedContainer?.let {
            LaunchEnvironment.configured(it, selectedShortcut).get("WINLATOR_VULKAN_VALIDATION")
        }
        val validationEnabled = validationValue == "1" || validationValue.equals("true", true) ||
            validationValue.equals("yes", true)
        val driverId = (selectedShortcut?.getRendererDriverId() ?: selectedContainer?.rendererDriverId)
            ?.takeIf { it.isNotEmpty() } ?: graphicsDriverConfig["version"]
        var driverPath = ""
        var libraryName = ""
        if (AdrenotoolsManager.isCustomDriver(driverId)) {
            val drivers = AdrenotoolsManager(this)
            val library = drivers.ensureDriverLibrary(driverId)
            if (library.isNotEmpty() && GPUInformation.getVulkanVersion(driverId, this) != "Unknown") {
                driverPath = drivers.getDriverPath(driverId)
                libraryName = library
            } else {
                Log.w("LudashiX11", "Using system Vulkan because renderer driver is unavailable: $driverId")
            }
        }

        val presentMode = selectedShortcut?.getRendererPresentMode() ?: selectedContainer?.rendererPresentMode ?: "fifo"
        val swapRedBlue = selectedShortcut?.getRendererSwapRB() ?: selectedContainer?.rendererSwapRB ?: false
        return NativeX11View(
            this, server, validationEnabled, driverPath, libraryName, AppUtils.getNativeLibDir(this),
            RendererOptions.toVkPresentMode(presentMode), swapRedBlue
        ).also { renderer ->
            renderer.setReadyCallback {
                renderer.setCursorVisible(isDrawnCursorVisible())
                preloaderDialog.closeOnUiThread()
            }
            renderer.setCursorVisible(false)
            if (selectedShortcut != null) renderer.setUnviewableWMClasses("explorer.exe")
            sessionGraphics.initializeRenderer(renderer)
        }
    }

    private fun setupGameViews(server: XServer, drawer: DrawerLayout, inputHandler: WinHandler): NativeX11View {
        val root = findViewById<FrameLayout>(R.id.FLXServerDisplay)
        val renderer = createRendererView(server)
        xServerView = renderer
        root.addView(renderer)

        globalCursorSpeed = clampSpeedPercent(Math.round(preferences.getFloat("cursor_speed", 1f) * 100f)) / 100f
        val touchpad = TouchpadView(this, server)
        touchpadView = touchpad
        touchpad.sensitivity = globalCursorSpeed
        touchpad.setTapToClickEnabled(isTapToClickEnabled)
        touchpad.setMouseEnabled(!isMouseDisabled)
        touchpad.setFourFingersTapCallback {
            if (!drawer.isDrawerOpen(GravityCompat.START)) drawer.openDrawer(GravityCompat.START)
        }
        val captured = CapturedMouseInput(server, inputHandler, touchpad)
        capturedMouse = captured
        if (cursorLock) touchpad.setOnCapturedPointerListener { _, event ->
            if (canSendGameInput()) captured.dispatch(event, globalCursorSpeed)
            true
        }
        touchpad.isFocusable = true
        touchpad.isFocusableInTouchMode = true
        root.addView(touchpad)

        val controls = InputControlsView(this)
        inputControlsView = controls
        controls.overlayOpacity = preferences.getFloat("overlay_opacity", InputControlsView.DEFAULT_OVERLAY_OPACITY)
        controls.touchpadView = touchpad
        controls.xServer = server
        controls.visibility = View.GONE
        isTouchscreenTimeout = preferences.getBoolean("touchscreen_timeout_enabled", false)
        controls.setAutoHideEnabled(isTouchscreenTimeout)
        root.addView(controls)
        UnbufferedInput.install(this, touchpad, controls)

        val hudMode = resolveHudMode()
        if (hudMode == 1 || hudMode == 2) enableHudLazily(hudMode)

        applyDisplayMode(shortcut?.getDisplayMode() ?: container?.displayMode ?: Container.DISPLAY_MODE_ASPECT_FIT)
        shortcut?.let { selectedShortcut ->
            val savedProfile = selectedShortcut.getExtra("controlsProfile")
            savedProfile.toIntOrNull()?.let { inputControlsManager.getProfile(it) }?.let(::showInputControls)
            touchMode = if (selectedShortcut.getExtra("simTouchScreen") == "1") {
                TouchpadView.MODE_TOUCHSCREEN
            } else {
                TouchpadView.MODE_TRACKPAD
            }
            touchpad.setTouchMode(touchMode)
            if (!isDrawnCursorVisible()) renderer.setCursorVisible(false)
        }

        AppUtils.observeSoftKeyboardVisibility(drawer, renderer::setScreenOffsetYRelativeToCursor)
        initGpuTurbo()
        setupSidebarHudControls()
        sessionGraphics.attachSidebar(ingameSidebar, renderer)
        return renderer
    }

    private fun startInGameControlsEditor(profileId: Int) {
        if (controlsEditor != null) return
        val controls = inputControlsView ?: return
        val profile = InputControlsManager.loadProfile(this, ControlsProfile.getProfileFile(this, profileId))
        if (profile == null) {
            editInputControlsCallback = null
            WinToast.show(this, UiStrings.get(R.string.ui_profile_not_found), Toast.LENGTH_SHORT)
            return
        }

        drawerLayout?.closeDrawers()
        if (!isPaused) {
            suspendGame()
            controlsEditorFroze = true
        }
        controls.visibility = View.GONE

        val root = findViewById<FrameLayout>(R.id.FLXServerDisplay)
        val host = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
            // Block touches that the canvas and toolbar do not consume.
            isClickable = true
        }
        controlsEditorHost = host
        root.addView(host)

        // Dispose the toolbar after it finishes handling the Done click.
        val editor = ControlsEditorController(this, host, profile, true) {
            handler.post(::closeInGameControlsEditor)
        }
        controlsEditor = editor
        editor.showMixWarningIfNeeded()
    }

    private fun closeInGameControlsEditor() {
        val editor = controlsEditor ?: return
        val editedProfileId = editor.getProfileId()
        releaseInGameControlsEditor()
        if (controlsEditorFroze) {
            controlsEditorFroze = false
            if (!isPaused && !backgroundSuspended) resumeGame()
        }
        editorResultProfileId = editedProfileId
        editInputControlsCallback?.invoke()
        editInputControlsCallback = null
        restoreGamePointerCapture()
    }

    private fun releaseInGameControlsEditor() {
        val editor = controlsEditor ?: return
        editor.flush()
        editor.release()
        controlsEditor = null
        controlsEditorHost?.let { findViewById<FrameLayout>(R.id.FLXServerDisplay)?.removeView(it) }
        controlsEditorHost = null
    }

    private fun applyDisplayMode(mode: Int) {
        val renderer = xServerView as? NativeX11View ?: return
        renderer.setDisplayMode(mode)
        touchpadView?.refreshTransform()
        screenSidebarState.displayMode = mode
    }

    private fun wireSidebarListeners(drawer: DrawerLayout) {
        val sidebarView = findViewById<ComposeView>(R.id.IngameSidebarCompose) ?: return
        val railItems = listOf(
            SidebarRailItemData(R.id.LLSubGraphics, R.drawable.ic_sidebar_gpu, "Graphics"),
            SidebarRailItemData(R.id.LLSubScreen, R.drawable.ic_sidebar_effects, "Screen"),
            SidebarRailItemData(R.id.LLSubInput, R.drawable.icon_mouse, "Input"),
            SidebarRailItemData(R.id.LLSubFPS, R.drawable.ic_sidebar_performance, "HUD"),
            SidebarRailItemData(R.id.LLSubTaskManager, R.drawable.ic_sidebar_task_manager, "Task Manager")
        )
        val sidebar = IngameSidebarHost.attach(sidebarView, railItems, R.id.LLSubFPS, object : SidebarRailCallbacks {
            override fun onSelect(subId: Int) = openSidebarPanel(subId)

            override fun onPauseToggle() {
                if (isPaused) {
                    isPaused = false
                    resumeGame()
                    if (gameInForeground && !exiting.get()) playtime?.start()
                } else {
                    playtime?.stop()
                    isPaused = true
                    suspendGame()
                }
                sidebarRailState?.paused = isPaused
                drawer.closeDrawers()
                val message = if (isPaused) "Game paused. Open the side menu to resume." else "Game resumed"
                WinToast.show(this@XServerDisplayActivity, message, Toast.LENGTH_SHORT)
            }

            override fun onExit() {
                drawer.closeDrawers()
                ThemedAlertHost.confirm(
                    this@XServerDisplayActivity, getString(R.string.exit_game),
                    getString(R.string.do_you_want_to_exit_game), getString(R.string.exit), ::exit, true
                )
            }
        })
        ingameSidebar = sidebar
        sidebarRailState = sidebar.railState
        openSidebarPanel(R.id.LLSubFPS)

        ScreenSidebarPanelHost.attach(sidebar, R.id.LLSubScreen, screenSidebarState, object : ScreenPanelCallbacks {
            override fun onPipMode() {
                enterPipMode()
                drawer.closeDrawers()
            }

            override fun onDisplayModeChanged(mode: Int) = applyDisplayMode(mode)

            override fun onMagnifier() {
                showMagnifier()
                drawer.closeDrawers()
            }
        })

        val taskManagerState = TaskManagerPanelHost.attach(sidebar, R.id.LLSubTaskManager, object : TaskManagerCallbacks {
            override fun onNewTask() {
                ThemedAlertHost.prompt(
                    this@XServerDisplayActivity, getString(R.string.new_task), "taskmgr.exe", getString(R.string.ok)
                ) { command -> winHandler?.exec(command) }
            }

            override fun onBringToFront(pid: Int, name: String) {
                winHandler?.bringToFront(name)
            }

            override fun onEndProcess(pid: Int, name: String) {
                ThemedAlertHost.confirm(
                    this@XServerDisplayActivity, getString(R.string.end_process),
                    getString(R.string.do_you_want_to_end_this_process), getString(R.string.ok), {
                        winHandler?.killProcess(name)
                        WinToast.show(
                            this@XServerDisplayActivity, UiStrings.get(R.string.ui_ending_process, name), Toast.LENGTH_SHORT
                        )
                    }, true
                )
            }

            override fun onProcessorAffinityChanged(pid: Int, affinityMask: Int) {
                winHandler?.setProcessAffinity(pid, affinityMask)
                taskManagerSidebar?.updateNow()
            }
        })
        taskManagerSidebar = TaskManagerSidebar(this, taskManagerState)
    }

    private fun showMagnifier() {
        val renderer = xServerView ?: return
        if (magnifierView != null) return
        val root = findViewById<FrameLayout>(R.id.FLXServerDisplay)
        val magnifier = MagnifierView(this)
        magnifierView = magnifier
        magnifier.zoomButtonCallback = Callback { value ->
            xServerView?.let { view ->
                view.setMagnifierZoom(Mathf.clamp(view.getMagnifierZoom() + value, 1f, 3f))
                magnifier.setZoomValue(view.getMagnifierZoom())
            }
        }
        magnifier.setZoomValue(renderer.getMagnifierZoom())
        magnifier.hideButtonCallback = Runnable {
            root.removeView(magnifier)
            magnifierView = null
        }
        root.addView(magnifier)
    }

    private fun onSidebarClosed() {
        taskManagerSidebar?.stop()
        sidebarRailState?.exitMode = false
        clearSidebarTextInputFocus()
        restoreGamePointerCapture()
    }

    private fun clearSidebarTextInputFocus() {
        if (!SidebarTextInputFocus.active) return
        currentFocus?.let { focus ->
            getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(focus.windowToken, 0)
            focus.clearFocus()
        }
        SidebarTextInputFocus.active = false
    }

    private fun isSidebarOpen(): Boolean = drawerLayout?.isDrawerOpen(GravityCompat.START) == true

    private fun syncTaskManagerPolling() {
        val taskManager = taskManagerSidebar ?: return
        if (gameInForeground && !exiting.get() && activeSidebarPanelId == R.id.LLSubTaskManager && isSidebarOpen()) {
            taskManager.start()
        } else {
            taskManager.stop()
        }
    }

    private fun openSidebarPanel(panelId: Int) {
        if (panelId != activeSidebarPanelId) clearSidebarTextInputFocus()
        sidebarRailState?.selectedId = panelId
        activeSidebarPanelId = panelId
        syncTaskManagerPolling()
    }

    val hudGraphicsFallback: String
        get() = if (graphicsDriver.equals("freedreno", ignoreCase = true)) "freedreno" else "Vulkan"

    val isShowFPS: Boolean
        get() = container != null && resolveHudMode() != 0

    private fun setupSidebarHudControls() {
        val sidebar = ingameSidebar ?: return
        val enableLogs = preferences.getBoolean("enable_wine_debug", false) ||
            preferences.getBoolean("enable_box64_logs", false)
        val currentMode = when {
            modernHud != null -> 2
            classicHud != null -> 1
            else -> resolveHudMode()
        }
        val state = HudPanelState(
            currentMode != 0, currentMode == 2, WinlatorHUD.getSavedScalePercent(this),
            WinlatorHUD.getSavedAlphaPercent(this), FrameRating.getSavedScalePercent(this),
            FrameRating.getSavedAlphaPercent(this), enableLogs
        )
        HudSidebarPanelHost.attach(sidebar, R.id.LLSubFPS, state, object : HudPanelCallbacks {
            override fun onHudMasterToggled(enabled: Boolean, styleIsModern: Boolean) {
                val style = if (!enabled) 0 else if (styleIsModern) 2 else 1
                if (enabled) {
                    enableHudLazily(style)
                } else {
                    classicHud?.disableByUser()
                    modernHud?.disableByUser()
                    xServerView?.setFrameRating(null)
                }
                saveHudMode(style)
            }

            override fun onStyleChanged(isModern: Boolean) {
                val style = if (isModern) 2 else 1
                classicHud?.disableByUser(false)
                modernHud?.disableByUser(false)
                enableHudLazily(style)
                saveHudMode(style)
            }

            override fun onHudScale(percent: Int, commit: Boolean, isModern: Boolean) {
                val scale = 1f + (percent - 50f) / 50f
                if (isModern) modernHud?.setHudScale(scale, commit) else classicHud?.setHudScale(scale, commit)
            }

            override fun onHudAlpha(percent: Int, commit: Boolean, isModern: Boolean) {
                if (isModern) modernHud?.setHudAlpha(percent / 100f, commit) else classicHud?.setHudAlpha(percent / 100f, commit)
            }

            override fun onResetHudLayout(isModern: Boolean) {
                val modern = modernHud
                val classic = classicHud
                val activity = this@XServerDisplayActivity
                when {
                    isModern && modern != null -> modern.resetLayout()
                    isModern -> {
                        WinlatorHUD.resetSavedLayout(activity)
                        WinlatorHUD.resetSavedMetrics(activity)
                    }
                    classic != null -> classic.resetLayout()
                    else -> FrameRating.resetSavedLayout(activity)
                }
                WinToast.show(activity, UiStrings.get(R.string.ui_hud_layout_reset), Toast.LENGTH_SHORT)
            }

            override fun onShowLogs() {
                debugDialog?.show()
                drawerLayout?.closeDrawers()
            }
        })
    }

    private fun enableHudLazily(style: Int) {
        val root = findViewById<FrameLayout>(R.id.FLXServerDisplay) ?: return
        val renderer = xServerView ?: return
        if (style == 2) {
            val hud = modernHud ?: WinlatorHUD(this).also {
                modernHud = it
                it.visibility = View.GONE
                root.addView(it)
            }
            hud.enableByUser()
            renderer.setFrameRating(hud)
        } else {
            val hud = classicHud ?: FrameRating(this, graphicsDriverConfig).also {
                classicHud = it
                it.visibility = View.GONE
                root.addView(it, FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT
                ))
            }
            hud.enableByUser()
            renderer.setFrameRating(hud)
        }
    }

    private fun resolveHudMode(): Int {
        shortcut?.getExtra("hudMode")?.toIntOrNull()?.let { return it }
        val selected = container ?: return 0
        return selected.getExtra("hudMode").toIntOrNull() ?: if (selected.isShowFPS) 1 else 0
    }

    private fun saveHudMode(mode: Int) {
        val selected = shortcut
        if (selected != null) {
            selected.putExtra("hudMode", mode.toString())
            if (!selected.saveSessionData()) WinToast.show(this, R.string.ui_shortcut_save_failed)
        } else {
            container?.let {
                it.putExtra("hudMode", mode.toString())
                it.isShowFPS = mode != 0
                if (!it.saveSessionData()) WinToast.show(this, R.string.ui_container_save_failed)
            }
        }
    }

    private fun setupSidebarInputControls() {
        val controls = inputControlsView ?: return
        val sidebar = ingameSidebar ?: return
        val callbacks = object : InputPanelCallbacks {
            override fun onControlsSettingsChanged(
                profileId: Int, showTouchscreenControls: Boolean, touchscreenHaptics: Boolean
            ) {
                controls.isShowTouchscreenControls = showTouchscreenControls
                val profiles = inputControlsManager.getProfiles()
                val position = profiles.indexOfFirst { it.id == profileId }
                preferences.edit()
                    .putBoolean("show_touchscreen_controls_enabled", showTouchscreenControls)
                    .putBoolean("touchscreen_haptics_enabled", touchscreenHaptics)
                    .putInt("selected_profile_index", position)
                    .apply()
                val profile = profiles.getOrNull(position)
                if (profile != null) showInputControls(profile) else hideInputControls()
            }

            override fun onTouchscreenTimeout(enabled: Boolean) {
                isTouchscreenTimeout = enabled
                controls.setAutoHideEnabled(enabled)
                preferences.edit().putBoolean("touchscreen_timeout_enabled", enabled).apply()
            }

            override fun onEditProfiles(selectedProfileId: Int) {
                val editInGame = selectedProfileId >= 0 && inputControlsManager.getProfile(selectedProfileId) != null
                editorResultProfileId = -1
                editInputControlsCallback = {
                    val profileId = if (editorResultProfileId >= 0) editorResultProfileId else selectedProfileId
                    editorResultProfileId = -1
                    val showControls = controls.isShowTouchscreenControls
                    hideInputControls()
                    inputControlsManager.loadProfiles(true)
                    controls.invalidateIconCache()
                    onControlsSettingsChanged(
                        profileId, showControls, preferences.getBoolean("touchscreen_haptics_enabled", false)
                    )
                    refreshInputPanel?.invoke()
                }
                if (editInGame) {
                    startInGameControlsEditor(selectedProfileId)
                } else {
                    controlsEditorActivityResultLauncher.launch(
                        Intent(this@XServerDisplayActivity, MainActivity::class.java)
                            .putExtra("edit_input_controls", true)
                            .putExtra("selected_profile_id", selectedProfileId.coerceAtLeast(0))
                    )
                }
            }

            override fun onControlsOpacity(percent: Int, commit: Boolean) {
                val opacity = percent / 100f
                if (commit) preferences.edit().putFloat("overlay_opacity", opacity).apply()
                controls.overlayOpacity = opacity
                controls.invalidate()
            }

            override fun onShowKeyboard() {
                AppUtils.showKeyboard(this@XServerDisplayActivity)
                drawerLayout?.closeDrawers()
            }

            override fun onVibration() {
                showVibrationDialog()
                drawerLayout?.closeDrawers()
            }

            override fun onTouchMode(mode: Int) {
                if (mode == TouchpadView.MODE_OFF) {
                    isMouseDisabled = true
                    // Release touchpad buttons before the server blocks mouse input.
                    touchpadView?.setMouseEnabled(false)
                    xServer?.isMouseDisabled = true
                } else {
                    isMouseDisabled = false
                    xServer?.isMouseDisabled = false
                    touchMode = if (mode == TouchpadView.MODE_TOUCHSCREEN) TouchpadView.MODE_TOUCHSCREEN else TouchpadView.MODE_TRACKPAD
                    simulateTouchScreen = touchMode == TouchpadView.MODE_TOUCHSCREEN
                    touchpadView?.let {
                        it.setMouseEnabled(true)
                        it.setTouchMode(touchMode)
                    }
                }
                xServerView?.setCursorVisible(isDrawnCursorVisible())
            }

            override fun onCursorSpeed(percent: Int, commit: Boolean) {
                globalCursorSpeed = clampSpeedPercent(percent) / 100f
                touchpadView?.sensitivity = globalCursorSpeed
                if (commit) preferences.edit().putFloat("cursor_speed", globalCursorSpeed).apply()
            }

            override fun onTapToClick(enabled: Boolean) {
                isTapToClickEnabled = enabled
                touchpadView?.setTapToClickEnabled(enabled)
            }

            override fun onHideCursor(enabled: Boolean) {
                hideCursor = enabled
                xServerView?.setCursorVisible(isDrawnCursorVisible())
                shortcut?.let {
                    it.putExtra("hideCursor", if (enabled) "1" else null)
                    if (!it.saveSessionData()) WinToast.show(this@XServerDisplayActivity, R.string.ui_shortcut_save_failed)
                }
            }

            override fun onRelativeMouse(enabled: Boolean) {
                isRelativeMouseMovement = enabled
                xServer?.isRelativeMouseMovement = enabled
            }
        }

        val refresh = {
            val profiles = inputControlsManager.getProfiles(true)
            val activeProfileId = controls.profile?.id
            val state = InputPanelState(
                profiles.map { InputProfileOption(it.id, it.name) },
                profiles.firstOrNull { it.id == activeProfileId }?.id ?: -1,
                controls.isShowTouchscreenControls,
                isTouchscreenTimeout,
                preferences.getBoolean("touchscreen_haptics_enabled", false),
                Math.round(preferences.getFloat("overlay_opacity", InputControlsView.DEFAULT_OVERLAY_OPACITY) * 100f),
                isRelativeMouseMovement,
                if (isMouseDisabled) TouchpadView.MODE_OFF else touchMode,
                Math.round(globalCursorSpeed * 100f),
                isTapToClickEnabled,
                hideCursor
            )
            InputSidebarPanelHost.attach(sidebar, R.id.LLSubInput, state, callbacks)
        }
        refreshInputPanel = refresh
        refresh()
    }

    private fun restoreDefaultInputControls() {
        val controls = inputControlsView ?: return
        controls.isShowTouchscreenControls = preferences.getBoolean("show_touchscreen_controls_enabled", false)
        val selected = preferences.getInt("selected_profile_index", -1)
        val profile = inputControlsManager.getProfiles(true).getOrNull(selected)
        if (profile != null) showInputControls(profile) else hideInputControls()
        Log.d(TAG, "Input controls restored from preferences.")
    }

    private fun showInputControls(profile: ControlsProfile) {
        val controls = inputControlsView ?: return
        controls.profile = profile
        controls.visibility = View.VISIBLE
        controls.requestFocus()
        touchpadView?.sensitivity = globalCursorSpeed
        controls.invalidate()
        winHandler?.sendGamepadState()
    }

    private fun hideInputControls() {
        val controls = inputControlsView ?: return
        controls.isShowTouchscreenControls = true
        controls.visibility = View.GONE
        controls.profile = null
        touchpadView?.let {
            it.sensitivity = globalCursorSpeed
            it.setIgnoredPointerMask(0)
        }
        controls.invalidate()
        winHandler?.sendGamepadState()
    }

    private fun showVibrationDialog() {
        val inputHandler = winHandler ?: return
        val slots = 0 until inputHandler.getMaxControllers()
        ThemedAlertHost.multiChoice(
            this, getString(R.string.vibration), slots.map { getString(R.string.vibration_slot, it + 1) },
            getString(R.string.ok), { positions ->
                for (slot in slots) inputHandler.setVibrationEnabledForSlot(slot, slot in positions)
            }, slots.map(inputHandler::isVibrationEnabledForSlot)
        )
    }

    private fun autoTextureLodBias(server: XServer): Float {
        if (!sessionGraphics.isConfiguredUpscalerEnabled()) return 0f
        return try {
            val metrics = DisplayMetrics()
            windowManager.defaultDisplay.getRealMetrics(metrics)
            DXVKConfig.autoLodBias(server.screenInfo.width.toInt(), server.screenInfo.height.toInt(),
                metrics.widthPixels, metrics.heightPixels)
        } catch (_: Exception) {
            0f
        }
    }

    private fun isDrawnCursorVisible(): Boolean = !isMouseDisabled && !simulateTouchScreen && !hideCursor

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        syncGameInput()
        if (hasFocus) restoreGamePointerCapture() else releaseGamePointerCapture()
    }

    private fun canSendGameInput(): Boolean =
        gameInForeground && hasWindowFocus() && !isPaused && !controlsEditorFroze && controlsEditor == null && !exiting.get()

    private fun syncGameInput() {
        val enabled = canSendGameInput()
        if (!enabled) capturedMouse?.reset()
        winHandler?.setPaused(!enabled)
    }

    private fun restoreGamePointerCapture() {
        val touchpad = touchpadView ?: return
        if (!cursorLock || !canSendGameInput() || isInPictureInPictureMode || ThemedAlertHost.isShowing() ||
            drawerLayout?.isDrawerVisible(GravityCompat.START) == true
        ) return
        if (touchpad.requestFocus() && !touchpad.hasPointerCapture()) touchpad.requestPointerCapture()
    }

    private fun releaseGamePointerCapture() {
        touchpadView?.let { if (it.hasPointerCapture()) it.releasePointerCapture() }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (isPaused && controlsEditor == null && !ThemedAlertHost.isShowing() && !isSidebarOpen()) return true
        return super.dispatchTouchEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (ExternalController.isBlockedControllerMotionEvent(event)) return true
        if (!canSendGameInput()) return super.dispatchGenericMotionEvent(event)
        if (winHandler?.onGenericMotionEvent(event) == true) return true
        val handledByTouchpad = touchpadView?.onExternalMouseEvent(event) == true
        // Both handlers must see the event even when the touchpad consumes it.
        val handledByFramework = super.dispatchGenericMotionEvent(event)
        return handledByTouchpad || handledByFramework
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (ExternalController.isBlockedControllerKeyEvent(event)) return true
        if (SidebarTextInputFocus.active && isSidebarOpen()) return super.dispatchKeyEvent(event)
        val fromController = ExternalController.isControllerKeyEvent(event)
        if (controlsEditor != null || !canSendGameInput()) {
            return fromController || super.dispatchKeyEvent(event)
        }

        if (event.action == KeyEvent.ACTION_DOWN && fromController &&
            (event.keyCode == KeyEvent.KEYCODE_BUTTON_MODE || event.keyCode == KeyEvent.KEYCODE_HOME ||
                event.keyCode == KeyEvent.KEYCODE_BUTTON_SELECT)
        ) {
            if (inputControlsView?.onKeyEvent(event) != true) winHandler?.onKeyEvent(event)
            return true
        }
        if (inputControlsView?.onKeyEvent(event) == true) return true
        if (winHandler?.onKeyEvent(event) == true) return true
        if (xServer?.keyboard?.onKeyEvent(event) == true) return true
        // Consumed controller events must not become framework fallback keys for UI navigation.
        return fromController || super.dispatchKeyEvent(event)
    }

    private fun executable(): String = shortcut?.executable ?: "wfm.exe"

    private fun startMotionProfile() {
        if (!profileMotion || !gameInForeground || motionProfile != null || exiting.get()) return
        motionProfile = MotionAccumulator.Profile().also { it.start() }
    }

    private fun finishMotionProfile() {
        val profile = motionProfile ?: return
        Log.i("Winlator_NativeX11", profile.finish())
        motionProfile = null
    }

    private fun startThreadPlacement() {
        val fallback = container?.getExtra("threadPlacement", "0") ?: "0"
        val enabled = shortcut?.getExtra("threadPlacement", fallback) ?: fallback
        if (enabled != "1") return
        if (threadPlacementController == null) threadPlacementController = ThreadPlacementController.create()
        threadPlacementController?.start()
    }

    private fun stopThreadPlacement(release: Boolean) {
        val controller = threadPlacementController ?: return
        if (release) {
            controller.release()
            threadPlacementController = null
        } else {
            controller.stop()
        }
    }

    private fun startThreadHints() {
        if (gameThreadHints != null || !gameInForeground || !threadHintsGuestStarted ||
            isPaused || controlsEditorFroze || exiting.get() || !GameThreadHints.isSupported()
        ) return
        val fallback = container?.getExtra(GameThreadHints.EXTRA_ENABLED, "0")
        if ((shortcut?.getExtra(GameThreadHints.EXTRA_ENABLED, fallback) ?: fallback) != "1") return
        val view = xServerView as? NativeX11View ?: return
        val controller = threadPlacementController ?: ThreadPlacementController.create()?.also {
            threadPlacementController = it
        } ?: return
        gameThreadHints = GameThreadHints.create(this, controller, view.nativeDisplayHandle())
        if (gameThreadHints != null) view.setThreadHintsFrameMeterEnabled(true)
    }

    private fun stopThreadHints() {
        val hints = gameThreadHints ?: return
        hints.close()
        gameThreadHints = null
        (xServerView as? NativeX11View)?.setThreadHintsFrameMeterEnabled(false)
    }

    private fun initGpuTurbo() {
        gpuTurboWanted = GpuTurbo.isSupported() && sessionGraphics.readExtra(GpuTurbo.EXTRA_ENABLED) == "1"
        GpuTurbo.clearStale()
        if (gameInForeground) GpuTurbo.apply(gpuTurboWanted)
    }

    fun assignNativeTaskAffinity(processId: Int, className: String?, wow64: Boolean) {
        val inputHandler = winHandler ?: return
        if (taskAffinityMask == 0.toShort() || taskAffinityMaskWoW64 == 0.toShort()) return
        val mask = (if (wow64) taskAffinityMaskWoW64 else taskAffinityMask).toInt()
        if (processId > 0) {
            // Sending the same mask again overwrites the game's own per-thread affinity.
            synchronized(assignedAffinity) {
                if (assignedAffinity.put(processId, mask) == mask) return
            }
            inputHandler.setProcessAffinity(processId, mask)
        } else if (!className.isNullOrEmpty()) {
            inputHandler.setProcessAffinity(className, mask)
        }
    }

    companion object {
        @JvmField var NOTIFICATION_CHANNEL_ID = "Winlator"
        @JvmField var NOTIFICATION_ID = -1
        private const val TAG = "XServerDisplayActivity"
        @Volatile private var current: XServerDisplayActivity? = null

        private fun clampSpeedPercent(percent: Int): Int = percent.coerceIn(10, 200)

        /** Requests normal guest shutdown and save finalization from the notification. */
        @JvmStatic
        fun requestQuit(): Boolean {
            val activity = current ?: return false
            if (activity.isFinishing || activity.isDestroyed) return false
            activity.runOnUiThread {
                activity.quitAfterExit = true
                activity.exit()
            }
            return true
        }
    }
}
