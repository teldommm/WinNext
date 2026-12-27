package ui.session

import ui.uiStr
import input.InputDefaults
import input.InputPreferences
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
import android.view.Display
import androidx.activity.addCallback
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import android.util.Log
import android.util.Rational
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewConfiguration
import kotlin.math.abs
import android.view.View
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.ui.platform.ComposeView
import android.view.Gravity
import androidx.drawerlayout.widget.DrawerLayout
import androidx.preference.PreferenceManager
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import app.resources.R
import audio.midi.MidiHandler
import components.ImageFs
import components.content.AdrenotoolsManager
import components.content.ContentsManager
import container.Container
import container.ContainerManager
import container.Shortcut
import graphics.DXVKConfig
import graphics.GPUInformation
import graphics.GpuTurbo
import graphics.GraphicsDriverConfig
import graphics.XServerRendererView
import input.CapturedMouseInput
import input.TouchpadView
import input.UnbufferedInput
import input.controls.ControlsProfile
import input.controls.InputControlsManager
import input.gamepad.ExternalController
import input.math.Mathf
import input.math.MotionAccumulator
import platform.AppUtils
import platform.Callback
import platform.logging.DebugLogFile
import platform.logging.LogcatLogger
import platform.services.NotificationService
import runtime.GameLaunchPreparation
import runtime.GameSession
import runtime.LaunchEnvironment
import runtime.RuntimeSelection
import runtime.SessionPlaytime
import runtime.cpu.SessionThreads
import runtime.guest.GamepadMode
import runtime.guest.WinHandler
import runtime.guest.XEnvironment
import runtime.process.ProcessHelper
import runtime.wine.WineRequestHandler
import runtime.x11.NativeX11View
import runtime.x11.ScreenInfo
import runtime.x11.XServer
import steam.SteamAchievements
import steam.SteamCloud
import steam.SteamLaunch
import steam.SteamService
import steam.SteamSession
import steam.SteamSocial
import ui.ThemedAlertHost
import ui.ThemedLoadingOverlayHost
import ui.dialogs.DebugDialog
import ui.dialogs.PreloaderDialog
import ui.inputcontrols.InputControlsView
import ui.session.sidebar.IngameSidebarController
import ui.session.sidebar.IngameSidebarHost
import ui.session.sidebar.InputPanelCallbacks
import ui.session.sidebar.InputPanelState
import ui.session.sidebar.InputProfileOption
import ui.session.sidebar.InputSidebarPanelHost
import ui.session.sidebar.ScreenPanelCallbacks
import ui.session.sidebar.ScreenSidebarPanelHost
import ui.session.sidebar.ScreenSidebarState
import ui.session.sidebar.PanelActions
import ui.session.sidebar.PanelPreferences
import ui.session.sidebar.TaskManagerCallbacks
import ui.session.sidebar.TaskManagerPanelHost
import ui.session.sidebar.TaskManagerSidebar
import ui.settings.graphics.RendererOptions
import ui.shell.MainActivity
import ui.toast.WinToast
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
    private var panelGravity = Gravity.LEFT
    private var panelOwnsInput = false
    private var edgePointer = NO_EDGE_POINTER
    private var edgeStartX = 0f
    private var edgeStartY = 0f
    private var edgeClaimed = false
    private val edgeLocation = IntArray(2)
    private var configChangedCallback: (() -> Unit)? = null
    private var touchpadView: TouchpadView? = null
    private var magnifierView: MagnifierView? = null
    private var controlsEditor: SessionControlsEditor? = null
    private var editInputControlsCallback: ((Int?) -> Unit)? = null
    private var refreshInputPanel: (() -> Unit)? = null
    private var shortcut: Shortcut? = null
    private var debugDialog: DebugDialog? = null
    private var logcatLogger: LogcatLogger? = null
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
    private val sessionThreads = SessionThreads()
    private var profileMotion = false
    private var motionProfile: MotionAccumulator.Profile? = null
    private var gpuTurboWanted = false

    private val screenSidebarState = ScreenSidebarState()

    private val controlsEditorActivityResultLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        editInputControlsCallback?.invoke(result.data?.getIntExtra("profile_id", -1)?.takeIf { it > 0 })
        editInputControlsCallback = null
    }

    public override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        onBackPressedDispatcher.addCallback(this) { handleSessionBack() }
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
            sessionDisplay().refreshRate
        }
        handler = Handler(Looper.getMainLooper())

        val drawer = findViewById<DrawerLayout>(R.id.DrawerLayout)
        drawerLayout = drawer
        configureDrawer(drawer)

        val enableLogs = preferences.getBoolean("enable_wine_debug", false) ||
            preferences.getBoolean("enable_box64_logs", false)

        val imageFs = ImageFs.find(this)
        val devInputDir = File(imageFs.rootDir, "dev/input")
        if (devInputDir.exists() || devInputDir.mkdirs()) {
            repeat(4) { File(devInputDir, "event$it").delete() }
        }

        val inputHandler = WinHandler(this, { inputControlsView }) { enabled -> xServer?.isLocalInputEnabled = enabled }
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
            Toast.makeText(this, uiStr(R.string.ui_this_container_is_busy_applying_components), Toast.LENGTH_LONG).show()
            finish()
            return
        }
        gameSession = session
        current = this
        val currentContainers = ContainerManager(this)
        val selectedContainer = currentContainers.getContainerById(target.containerId)
        if (selectedContainer == null || !currentContainers.activateContainer(selectedContainer)) {
            Toast.makeText(this, uiStr(R.string.ui_could_not_activate_the_selected_wine_container), Toast.LENGTH_LONG).show()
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
                        this, uiStr(R.string.ui_configure_the_steam_game_first_then_enable),
                        Toast.LENGTH_LONG
                    ).show()
                    finish()
                    return
                }
            }
        } else {
            null
        }
        for (slot in 0 until inputHandler.getMaxControllers()) {
            (selectedShortcut?.getExtra("vibration_slot_$slot", null) ?: selectedContainer.getExtra("vibration_slot_$slot")).toIntOrNull()?.let {
                inputHandler.setVibrationEnabledForSlot(slot, it == 1)
            }
        }
        wireSidebarListeners(drawer)
        sessionGraphics = SessionGraphicsSettings(this, selectedContainer, selectedShortcut)

        val affinity = LaunchEnvironment.cpuAffinity(selectedContainer, selectedShortcut)
        taskAffinityMask = affinity.nativeMask
        taskAffinityMaskWoW64 = affinity.wow64Mask
        if (!preferences.getBoolean("remove_loading_bar_when_booting_games", false)) {
            preloaderDialog.show(R.string.starting_up)
        }
        lifecycleScope.launch {
            val (contentsManager, wineInfo) = try {
                withContext(Dispatchers.IO) {
                    val contents = ContentsManager(this@XServerDisplayActivity).apply { syncContents() }
                    contents to RuntimeSelection.wine(this@XServerDisplayActivity, contents, selectedContainer.wineVersion)
                }
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (error: Exception) {
                Log.e(TAG, "Cannot load runtime profiles", error)
                failStartup(getString(R.string.ui_selected_wine_proton_is_not_installed))
                return@launch
            }
            if (exiting.get() || isFinishing) return@launch
            if (wineInfo.path.isNullOrEmpty()) {
                failStartup(getString(R.string.ui_selected_wine_proton_is_not_installed))
                return@launch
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
            }

            val input = InputPreferences(this@XServerDisplayActivity).resolve(selectedContainer::getExtra) { selectedShortcut?.getExtra(it).orEmpty() }
            simulateTouchScreen = input.mode == TouchpadView.MODE_TOUCHSCREEN
            touchMode = if (simulateTouchScreen) TouchpadView.MODE_TOUCHSCREEN else TouchpadView.MODE_TRACKPAD
            isMouseDisabled = input.mode == TouchpadView.MODE_OFF
            isRelativeMouseMovement = input.relative
            isTapToClickEnabled = input.tap
            cursorLock = input.capture
            hideCursor = input.hideCursor
            globalCursorSpeed = input.speed / 100f

            inputControlsManager = InputControlsManager(this@XServerDisplayActivity)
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
                    midi.start(this@XServerDisplayActivity, midiSoundFont)
                } catch (error: IOException) {
                    Log.e(TAG, "Cannot start MIDI", error)
                }
            }

            NotificationService.startSession(this@XServerDisplayActivity)
            val preparation = GameLaunchPreparation(
                this@XServerDisplayActivity, preferences, imageFs, contentsManager, selectedContainer, selectedShortcut, wineInfo,
                graphics, graphicsDriverConfig, gamepadMode, affinity.topology
            )
            val launch = {
                val renderer = setupGameViews(server, drawer, inputHandler, input)
                val profiles = inputControlsManager.getProfiles()
                val id = input.profile
                val profile = profiles.firstOrNull { id > 0 && it.id == id }
                if (profile != null) showInputControls(profile) else hideInputControls()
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
    }

    private fun configureDrawer(drawer: DrawerLayout) {
        ViewCompat.setOnApplyWindowInsetsListener(drawer) { _, insets ->
            WindowInsetsCompat.Builder(insets)
                .setInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime(), Insets.NONE)
                .build()
        }
        drawer.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED)
        drawer.setDrawerElevation(0f)
        drawer.setScrimColor(0x52000000)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            drawer.addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
                if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) {
                    updatePanelGestureExclusion()
                }
            }
        }
        drawer.addDrawerListener(object : DrawerLayout.SimpleDrawerListener() {
            override fun onDrawerSlide(drawerView: View, slideOffset: Float) {
                drawerView.alpha = (slideOffset * 1.8f).coerceAtMost(1f)
                if (slideOffset > 0 && !panelOwnsInput) {
                    panelOwnsInput = true
                    updatePanelGestureExclusion()
                    releaseGamePointerCapture()
                    syncGameInput()
                }
            }

            override fun onDrawerOpened(drawerView: View) {
                // Only let DrawerLayout handle dragging once the panel is open.
                if (ingameSidebar?.preferences?.edge == true && controlsEditor == null) {
                    drawer.setDrawerLockMode(DrawerLayout.LOCK_MODE_UNLOCKED, drawerView)
                }
                syncTaskManagerPolling()
            }
            // A cancelled edge drag can reach idle without ever firing onDrawerClosed.
            override fun onDrawerStateChanged(newState: Int) {
                if (newState == DrawerLayout.STATE_IDLE && panelOwnsInput && !drawer.isDrawerVisible(panelGravity)) {
                    if (drawer.getDrawerLockMode(panelGravity) != DrawerLayout.LOCK_MODE_LOCKED_CLOSED) {
                        drawer.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED, panelGravity)
                    }
                    panelOwnsInput = false
                    onSidebarClosed()
                }
            }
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
            val logger = LogcatLogger(DebugLogFile.getAppLogFile(this))
            logcatLogger = logger
            logger.start()
            ProcessHelper.addDebugCallback(logger)
        }
    }

    private fun sessionDisplay(): Display {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) return checkNotNull(display)
        @Suppress("DEPRECATION")
        return windowManager.defaultDisplay
    }

    private fun pickHighestRefreshRate(): Float {
        val rate = sessionDisplay().supportedModes.maxOfOrNull { it.refreshRate } ?: 0f
        Log.d(TAG, "Picking refresh rate $rate")
        return rate
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updatePanelGestureExclusion()
        configChangedCallback?.invoke()
        configChangedCallback = null
    }

    public override fun onResume() {
        super.onResume()
        gameInForeground = true
        updatePanelGestureExclusion()
        startMotionProfile()
        if (environment != null) {
            xServerView?.onResume()
            sessionThreads.startPlacement(container, shortcut)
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
        updatePanelGestureExclusion()
        syncGameInput()
        finishMotionProfile()
        sessionThreads.stopHints(xServerView as? NativeX11View)
        taskManagerSidebar?.stop()
        sessionThreads.stopPlacement(release = false)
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
        sessionThreads.stopHints(xServerView as? NativeX11View)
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
        updatePanelGestureExclusion()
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
            val ownsTask = tasks.any { task ->
                val info = task.taskInfo
                @Suppress("DEPRECATION")
                val id = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) info.taskId else info.id
                id == taskId && info.baseActivity?.packageName == packageName
            }
            if (ownsTask) {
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
        sessionThreads.stopHints(xServerView as? NativeX11View)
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
        sessionThreads.stopPlacement(release = true)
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
        sessionThreads.stopHints(xServerView as? NativeX11View)
        releaseInGameControlsEditor()
        if (current === this) current = null
        debugDialog?.let {
            ProcessHelper.removeDebugCallback(it)
            it.close()
        }
        debugDialog = null
        logcatLogger?.let {
            ProcessHelper.removeDebugCallback(it)
            it.stop()
        }
        logcatLogger = null
        taskManagerSidebar?.stop()
        sessionThreads.stopPlacement(release = true)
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

    private fun handleSessionBack() {
        val editor = controlsEditor
        if (editor != null) {
            if (!editor.dismissSettings()) closeInGameControlsEditor()
            return
        }
        if (environment != null) {
            drawerLayout?.let { drawer ->
                when {
                    ingameSidebar?.videoInput?.active == true -> clearSidebarTextInputFocus()
                    ingameSidebar?.configuring == true -> {
                        ingameSidebar?.configuring = false
                        syncTaskManagerPolling()
                    }
                    panelOwnsInput || drawer.isDrawerVisible(panelGravity) -> drawer.closeDrawers()
                    else -> drawer.openDrawer(panelGravity)
                }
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
                    if (!exiting.get()) WinToast.show(this, uiStr(message), Toast.LENGTH_LONG)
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
                    if (gameInForeground) sessionThreads.startPlacement(container, shortcut)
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
                Log.w("WinLiteX11", "Using system Vulkan because renderer driver is unavailable: $driverId")
            }
        }

        val presentMode = selectedShortcut?.getRendererPresentMode() ?: selectedContainer?.rendererPresentMode ?: "fifo"
        val swapRedBlue = selectedShortcut?.getRendererSwapRB() ?: selectedContainer?.rendererSwapRB ?: false
        return NativeX11View(
            this, server, validationEnabled, driverPath, libraryName, AppUtils.getNativeLibDir(this),
            RendererOptions.toVkPresentMode(presentMode), swapRedBlue,
            cacheDirectory = if (selectedShortcut != null) selectedShortcut.renderCacheDir?.path
                else selectedContainer?.renderCacheDir("desktop")?.path,
            graphicsFallback = { hudGraphicsFallback },
            onWindowMapped = ::assignNativeTaskAffinity,
            onStartupError = { Toast.makeText(this, uiStr(R.string.ui_native_x11, it), Toast.LENGTH_LONG).show() },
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

    private fun setupGameViews(server: XServer, drawer: DrawerLayout, inputHandler: WinHandler, input: InputDefaults): NativeX11View {
        val root = findViewById<FrameLayout>(R.id.FLXServerDisplay)
        val renderer = createRendererView(server)
        xServerView = renderer
        root.addView(renderer)

        val touchpad = TouchpadView(this, server)
        touchpadView = touchpad
        ingameSidebar?.let { applyPanelPreferences(drawer, it.preferences) }
        touchpad.sensitivity = globalCursorSpeed
        touchpad.setTapToClickEnabled(isTapToClickEnabled)
        touchpad.setMouseEnabled(!isMouseDisabled)
        touchpad.setFourFingersTapCallback {
            if (!panelOwnsInput && controlsEditor == null) drawer.openDrawer(panelGravity)
        }
        val captured = CapturedMouseInput(server, inputHandler, touchpad)
        capturedMouse = captured
        touchpad.setOnCapturedPointerListener { _, event ->
            if (cursorLock && canSendGameInput() && !isSidebarOpen()) captured.dispatch(event, globalCursorSpeed)
            true
        }
        touchpad.isFocusable = true
        touchpad.isFocusableInTouchMode = true
        root.addView(touchpad)

        val controls = InputControlsView(this)
        inputControlsView = controls
        controls.overlayOpacity = input.opacity / 100f
        controls.touchpadView = touchpad
        controls.xServer = server
        controls.visibility = View.GONE
        isTouchscreenTimeout = input.autoHide
        controls.isShowTouchscreenControls = input.showControls
        controls.touchHapticsEnabled = input.feedback
        controls.setAutoHideEnabled(isTouchscreenTimeout)
        root.addView(controls)
        UnbufferedInput.install(this, touchpad, controls)

        val hud = SessionHud(this, root, renderer, graphicsDriverConfig, shortcut)
        hud.showInitialMode()

        applyDisplayMode(shortcut?.getDisplayMode() ?: container?.displayMode ?: Container.DISPLAY_MODE_ASPECT_FIT)
        touchpad.setTouchMode(touchMode)
        renderer.setCursorVisible(isDrawnCursorVisible())

        AppUtils.observeSoftKeyboardVisibility(drawer, renderer::setScreenOffsetYRelativeToCursor)
        initGpuTurbo()
        ingameSidebar?.let { sidebar ->
            val enableLogs = preferences.getBoolean("enable_wine_debug", false) ||
                preferences.getBoolean("enable_box64_logs", false)
            hud.attachSidebar(sidebar, enableLogs) {
                debugDialog?.show()
                drawerLayout?.closeDrawers()
            }
        }
        sessionGraphics.attachSidebar(ingameSidebar, renderer)
        return renderer
    }

    private fun startInGameControlsEditor(profileId: Int) {
        if (controlsEditor != null) return
        val controls = inputControlsView ?: return
        val profile = InputControlsManager.loadProfile(this, ControlsProfile.getProfileFile(this, profileId))
        if (profile == null) {
            editInputControlsCallback = null
            WinToast.show(this, uiStr(R.string.ui_profile_not_found), Toast.LENGTH_SHORT)
            return
        }

        drawerLayout?.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED)
        drawerLayout?.closeDrawers()
        if (!isPaused) {
            suspendGame()
            controlsEditorFroze = true
        }
        controls.visibility = View.GONE

        val root = findViewById<FrameLayout>(R.id.FLXServerDisplay)
        controlsEditor = SessionControlsEditor(this, root, profile, controls.overlayOpacity) {
            // Dispose the toolbar after it finishes handling the Done click.
            handler.post(::closeInGameControlsEditor)
        }.also { it.showMixWarningIfNeeded() }
        updatePanelGestureExclusion()
    }

    private fun closeInGameControlsEditor() {
        val editedProfileId = controlsEditor?.profileId ?: return
        releaseInGameControlsEditor()
        ingameSidebar?.let { sidebar -> drawerLayout?.let { applyPanelPreferences(it, sidebar.preferences) } }
        if (controlsEditorFroze) {
            controlsEditorFroze = false
            if (!isPaused && !backgroundSuspended) resumeGame()
        }
        editInputControlsCallback?.invoke(editedProfileId)
        editInputControlsCallback = null
        restoreGamePointerCapture()
    }

    private fun releaseInGameControlsEditor() {
        val editor = controlsEditor ?: return
        editor.release()
        controlsEditor = null
    }

    private fun applyDisplayMode(mode: Int) {
        val renderer = xServerView as? NativeX11View ?: return
        renderer.setDisplayMode(mode)
        touchpadView?.refreshTransform()
        screenSidebarState.displayMode = mode
    }

    private fun wireSidebarListeners(drawer: DrawerLayout) {
        val sidebarView = findViewById<ComposeView>(R.id.IngameSidebarCompose) ?: return
        val panel = PanelPreferences(this)
        val panelActions = object : PanelActions {
            override fun onSelect(itemId: Int) = openSidebarPanel(itemId)
            override fun onClose() = drawer.closeDrawers()

            override fun onSettings() {
                clearSidebarTextInputFocus()
                ingameSidebar?.configuring = true
                syncTaskManagerPolling()
            }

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
                ingameSidebar?.paused = isPaused
                drawer.closeDrawers()
                val message = if (isPaused) uiStr(R.string.ui_game_paused_open_the_side_menu_to) else uiStr(R.string.ui_game_resumed)
                WinToast.show(this@XServerDisplayActivity, message, Toast.LENGTH_SHORT)
            }

            override fun onExit() {
                drawer.closeDrawers()
                ThemedAlertHost.confirm(
                    this@XServerDisplayActivity, getString(R.string.exit_game),
                    getString(R.string.do_you_want_to_exit_game), getString(R.string.exit), ::exit, true
                )
            }
        }
        val sidebar = IngameSidebarHost.attach(sidebarView, panel, panelActions)
        ingameSidebar = sidebar
        applyPanelPreferences(drawer, panel)

        ScreenSidebarPanelHost.attach(sidebar, R.id.LLSubScreen, screenSidebarState, object : ScreenPanelCallbacks {
            override fun onPipMode() {
                enterPipMode()
                drawer.closeDrawers()
            }

            override fun onDisplayModeChanged(mode: Int) {
                if (mode == screenSidebarState.displayMode) return
                if (sessionGraphics.saveDisplayMode(mode)) applyDisplayMode(mode)
            }

            override fun onGamePanel() = panelActions.onSettings()

            override fun onMagnifier() {
                showMagnifier()
                drawer.closeDrawers()
            }
        })

        val taskManagerState = TaskManagerPanelHost.attach(sidebar, R.id.LLSubTaskManager, object : TaskManagerCallbacks {
            override fun onNewTask() {
                ThemedAlertHost.prompt(
                    this@XServerDisplayActivity, getString(R.string.new_task), "taskmgr.exe", getString(R.string.ok), fieldLabel = uiStr(R.string.ui_command)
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
                            this@XServerDisplayActivity, uiStr(R.string.ui_ending_process, name), Toast.LENGTH_SHORT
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

    private fun applyPanelPreferences(drawer: DrawerLayout, panel: PanelPreferences) {
        ingameSidebar?.openFromLeft = panel.left
        panelGravity = if (panel.left) Gravity.LEFT else Gravity.RIGHT
        val view = drawer.findViewById<View>(R.id.SidebarScrollView)
        val params = view.layoutParams as DrawerLayout.LayoutParams
        if (params.gravity != panelGravity) {
            params.gravity = panelGravity
            view.layoutParams = params
        }
        updatePanelGestureExclusion()
    }

    private fun canStartPanelSwipe(): Boolean =
        gameInForeground && !isInPictureInPictureMode && !panelOwnsInput && !exiting.get() &&
            controlsEditor == null && touchpadView != null && ingameSidebar?.preferences?.edge == true

    private fun panelEdgeWidth(drawer: DrawerLayout): Int =
        (PANEL_EDGE_DP * drawer.resources.displayMetrics.density).toInt().coerceAtMost(drawer.width)

    private fun updatePanelGestureExclusion() {
        edgePointer = NO_EDGE_POINTER
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val drawer = drawerLayout ?: return
        if (!canStartPanelSwipe() || drawer.width == 0 || drawer.height == 0) {
            drawer.systemGestureExclusionRects = emptyList()
            return
        }
        val width = panelEdgeWidth(drawer)
        val left = if (panelGravity == Gravity.LEFT) 0 else drawer.width - width
        drawer.systemGestureExclusionRects = listOf(Rect(left, 0, left + width, drawer.height))
    }

    private fun onSidebarClosed() {
        taskManagerSidebar?.stop()
        ingameSidebar?.let {
            it.configuring = false
            if (!it.preferences.rememberTab) it.selected = R.id.LLSubFPS
            drawerLayout?.let { drawer -> applyPanelPreferences(drawer, it.preferences) }
        }
        clearSidebarTextInputFocus()
        syncGameInput()
        restoreGamePointerCapture()
    }

    private fun clearSidebarTextInputFocus() {
        ingameSidebar?.videoInput?.clear()
    }

    private fun isSidebarOpen(): Boolean = drawerLayout?.isDrawerOpen(panelGravity) == true

    private fun syncTaskManagerPolling() {
        val taskManager = taskManagerSidebar ?: return
        if (gameInForeground && !exiting.get() && ingameSidebar?.activeTab == R.id.LLSubTaskManager && isSidebarOpen()) {
            taskManager.start()
        } else {
            taskManager.stop()
        }
    }

    private fun openSidebarPanel(panelId: Int) {
        val sidebar = ingameSidebar ?: return
        if (panelId != sidebar.activeTab) clearSidebarTextInputFocus()
        sidebar.selected = panelId
        sidebar.configuring = false
        syncTaskManagerPolling()
    }

    val hudGraphicsFallback: String
        get() = when (graphicsDriver.lowercase()) {
            "freedreno" -> "freedreno"
            "gladio" -> "Gladio"
            else -> "Vulkan"
        }

    private fun saveInput(key: String, value: String): Boolean {
        if (container?.saveSessionOptions(this, shortcut, key to value) == true) return true
        refreshInputPanel?.invoke()
        return false
    }

    private fun setupSidebarInputControls() {
        val controls = inputControlsView ?: return
        val sidebar = ingameSidebar ?: return
        var savedOpacity = controls.overlayOpacity
        var savedSpeed = globalCursorSpeed
        val callbacks = object : InputPanelCallbacks {
            override fun onProfile(profileId: Int) {
                val profile = inputControlsManager.getProfile(profileId)
                if (!saveInput(InputDefaults.PROFILE, (profile?.id ?: 0).toString())) return
                if (profile != null) showInputControls(profile) else hideInputControls()
            }

            override fun onTouchControls(enabled: Boolean) {
                if (!saveInput("showControls", enabled.flag())) return
                controls.isShowTouchscreenControls = enabled
                controls.invalidate()
                winHandler?.sendGamepadState()
            }

            override fun onFeedback(enabled: Boolean) {
                if (!saveInput("touchFeedback", enabled.flag())) return
                controls.touchHapticsEnabled = enabled
            }

            override fun onTouchscreenTimeout(enabled: Boolean) {
                if (!saveInput("autoHide", enabled.flag())) return
                isTouchscreenTimeout = enabled
                controls.setAutoHideEnabled(enabled)
            }

            override fun onEditProfiles(selectedProfileId: Int) {
                val editInGame = selectedProfileId >= 0 && inputControlsManager.getProfile(selectedProfileId) != null
                editInputControlsCallback = { resultId ->
                    val showControls = controls.isShowTouchscreenControls
                    hideInputControls()
                    inputControlsManager.loadProfiles()
                    controls.invalidateIconCache()
                    controls.isShowTouchscreenControls = showControls
                    val chosen = resultId?.let(inputControlsManager::getProfile)
                    val profile = if (chosen != null && chosen.id != selectedProfileId &&
                        saveInput(InputDefaults.PROFILE, chosen.id.toString())) chosen
                    else inputControlsManager.getProfile(selectedProfileId)
                    profile?.let(::showInputControls)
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
                if (commit) {
                    if (!saveInput("controlsOpacity", percent.toString())) {
                        controls.overlayOpacity = savedOpacity
                        controls.invalidate()
                        refreshInputPanel?.invoke()
                        return
                    }
                    savedOpacity = opacity
                }
                controls.overlayOpacity = opacity
                controls.invalidate()
            }

            override fun onShowKeyboard() {
                clearSidebarTextInputFocus()
                drawerLayout?.closeDrawers()
                AppUtils.showKeyboard(this@XServerDisplayActivity)
            }

            override fun onVibration() {
                showVibrationDialog()
                drawerLayout?.closeDrawers()
            }

            override fun onTouchMode(mode: Int) {
                if (!saveInput(InputDefaults.MODE, mode.toString())) return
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
                if (commit) {
                    if (!saveInput(InputDefaults.SPEED, percent.toString())) {
                        globalCursorSpeed = savedSpeed
                        touchpadView?.sensitivity = savedSpeed
                        refreshInputPanel?.invoke()
                        return
                    }
                    savedSpeed = clampSpeedPercent(percent) / 100f
                }
                globalCursorSpeed = clampSpeedPercent(percent) / 100f
                touchpadView?.sensitivity = globalCursorSpeed
            }

            override fun onTapToClick(enabled: Boolean) {
                if (!saveInput("tapToClick", enabled.flag())) return
                isTapToClickEnabled = enabled
                touchpadView?.setTapToClickEnabled(enabled)
            }

            override fun onHideCursor(enabled: Boolean) {
                if (!saveInput("hideCursor", enabled.flag())) return
                hideCursor = enabled
                xServerView?.setCursorVisible(isDrawnCursorVisible())
            }

            override fun onRelativeMouse(enabled: Boolean) {
                if (!saveInput(InputDefaults.RELATIVE, enabled.flag())) return
                isRelativeMouseMovement = enabled
                xServer?.isRelativeMouseMovement = enabled
            }
        }

        val refresh = {
            val profiles = inputControlsManager.getProfiles()
            val activeProfileId = controls.profile?.id
            val state = InputPanelState(
                profiles.map { InputProfileOption(it.id, it.name) },
                profiles.firstOrNull { it.id == activeProfileId }?.id ?: -1,
                controls.isShowTouchscreenControls,
                isTouchscreenTimeout,
                controls.touchHapticsEnabled,
                Math.round(controls.overlayOpacity * 100f),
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
                val changes = slots.filter { inputHandler.isVibrationEnabledForSlot(it) != (it in positions) }.map {
                    val enabled = it in positions
                    val key = "vibration_slot_$it"
                    key to enabled.flag()
                }
                if (container?.saveSessionOptions(this, shortcut, *changes.toTypedArray()) == true) {
                    slots.forEach { inputHandler.setVibrationEnabledForSlot(it, it in positions) }
                }
            }, slots.map(inputHandler::isVibrationEnabledForSlot)
        )
    }

    private fun autoTextureLodBias(server: XServer): Float {
        if (!sessionGraphics.isConfiguredUpscalerEnabled()) return 0f
        return try {
            val (width, height) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val bounds = windowManager.maximumWindowMetrics.bounds
                bounds.width() to bounds.height()
            } else {
                val metrics = DisplayMetrics()
                @Suppress("DEPRECATION")
                sessionDisplay().getRealMetrics(metrics)
                metrics.widthPixels to metrics.heightPixels
            }
            DXVKConfig.autoLodBias(server.screenInfo.width.toInt(), server.screenInfo.height.toInt(),
                width, height)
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
        gameInForeground && hasWindowFocus() && !panelOwnsInput && !isPaused && !controlsEditorFroze && controlsEditor == null && !exiting.get()

    private fun syncGameInput() {
        val enabled = canSendGameInput()
        if (!enabled) capturedMouse?.reset()
        winHandler?.setPaused(!enabled)
    }

    private fun restoreGamePointerCapture() {
        val touchpad = touchpadView ?: return
        if (!cursorLock || !canSendGameInput() || isInPictureInPictureMode || ThemedAlertHost.isShowing() ||
            drawerLayout?.isDrawerVisible(panelGravity) == true
        ) return
        if (touchpad.requestFocus() && !touchpad.hasPointerCapture()) touchpad.requestPointerCapture()
    }

    private fun releaseGamePointerCapture() {
        touchpadView?.let { if (it.hasPointerCapture()) it.releasePointerCapture() }
    }

    private fun handlePanelSwipe(event: MotionEvent): Boolean {
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            edgeClaimed = false
            edgePointer = NO_EDGE_POINTER
        }
        // A claimed stream has already sent CANCEL to the game. Swallow its remaining events.
        if (edgeClaimed) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) edgeClaimed = false
            return true
        }
        if (action != MotionEvent.ACTION_DOWN && edgePointer == NO_EDGE_POINTER) return false
        val drawer = drawerLayout ?: return false
        when (action) {
            MotionEvent.ACTION_DOWN -> {
                if (!canStartPanelSwipe() || event.getToolType(0) != MotionEvent.TOOL_TYPE_FINGER ||
                    drawer.isDrawerVisible(panelGravity) || ThemedAlertHost.isShowing()) return false
                drawer.getLocationInWindow(edgeLocation)
                val x = event.x - edgeLocation[0]
                val distance = if (panelGravity == Gravity.LEFT) x else drawer.width - x
                if (distance < 0f || distance > panelEdgeWidth(drawer)) return false
                magnifierView?.takeIf { it.isShown }?.let { lens ->
                    lens.getLocationInWindow(edgeLocation)
                    val lx = event.x - edgeLocation[0]
                    val ly = event.y - edgeLocation[1]
                    if (lx in 0f..lens.width.toFloat() && ly in 0f..lens.height.toFloat()) return false
                }
                edgeStartX = event.x
                edgeStartY = event.y
                edgePointer = event.getPointerId(0)
            }
            MotionEvent.ACTION_MOVE -> {
                val index = event.findPointerIndex(edgePointer)
                if (index < 0 || !canStartPanelSwipe() || ThemedAlertHost.isShowing()) {
                    edgePointer = NO_EDGE_POINTER
                    return false
                }
                val delta = event.getX(index) - edgeStartX
                val dx = if (panelGravity == Gravity.LEFT) delta else -delta
                val dy = abs(event.getY(index) - edgeStartY)
                val trigger = (PANEL_TRIGGER_DP * resources.displayMetrics.density).toInt()
                if (dx > trigger && dx > dy * PANEL_HORIZONTAL_RATIO) {
                    edgePointer = NO_EDGE_POINTER
                    edgeClaimed = true
                    // Both InputControlsView and TouchpadView release held input on CANCEL.
                    val cancel = MotionEvent.obtain(event)
                    try {
                        cancel.action = MotionEvent.ACTION_CANCEL
                        super.dispatchTouchEvent(cancel)
                    } finally {
                        cancel.recycle()
                    }
                    releaseGamePointerCapture()
                    drawer.openDrawer(panelGravity)
                    return true
                }
                if (dy > ViewConfiguration.get(this).scaledTouchSlop && dy > dx) {
                    edgePointer = NO_EDGE_POINTER
                }
            }
            MotionEvent.ACTION_POINTER_UP -> if (event.getPointerId(event.actionIndex) == edgePointer) {
                edgePointer = NO_EDGE_POINTER
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_UP -> edgePointer = NO_EDGE_POINTER
        }
        return false
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (handlePanelSwipe(event)) return true
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            ingameSidebar?.videoInput?.clearOutside(event.x, event.y)
        }
        // Keep the four-finger shortcut available while game input is paused.
        if (isPaused && controlsEditor == null && !ThemedAlertHost.isShowing() && !panelOwnsInput &&
            event.actionMasked == MotionEvent.ACTION_POINTER_DOWN && event.pointerCount == 4) {
            edgePointer = NO_EDGE_POINTER
            drawerLayout?.openDrawer(panelGravity)
            return true
        }
        return super.dispatchTouchEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (ExternalController.isBlockedControllerMotionEvent(event)) return true
        if (isSidebarOpen() || !canSendGameInput()) return super.dispatchGenericMotionEvent(event)
        if (winHandler?.onGenericMotionEvent(event) == true) return true
        val handledByTouchpad = touchpadView?.onExternalMouseEvent(event) == true
        // Both handlers must see the event even when the touchpad consumes it.
        val handledByFramework = super.dispatchGenericMotionEvent(event)
        return handledByTouchpad || handledByFramework
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (ExternalController.isBlockedControllerKeyEvent(event)) return true
        if (panelOwnsInput || isSidebarOpen()) {
            if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) onBackPressedDispatcher.onBackPressed()
                return true
            }
            return super.dispatchKeyEvent(event)
        }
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
        Log.i("WinLite_NativeX11", profile.finish())
        motionProfile = null
    }

    private fun startThreadHints() {
        if (!gameInForeground || !threadHintsGuestStarted || isPaused || controlsEditorFroze || exiting.get()) return
        sessionThreads.startHints(container, shortcut, xServerView as? NativeX11View)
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
        private const val TAG = "XServerDisplayActivity"
        private const val NO_EDGE_POINTER = -1
        private const val PANEL_EDGE_DP = 35
        private const val PANEL_TRIGGER_DP = 32
        private const val PANEL_HORIZONTAL_RATIO = 2f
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
