package runtime.x11

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import android.view.SurfaceHolder
import android.widget.FrameLayout
import androidx.annotation.Keep
import androidx.preference.PreferenceManager
import graphics.XServerRendererView
import ui.hud.FrameRating
import ui.hud.HudView
import java.io.File
import java.util.TreeSet

/** Android surface and input adapter. X11 clients, resources, DRI3 and Present live in C++. */
class NativeX11View(
    context: Context,
    inputProxy: XServer,
    validationEnabled: Boolean,
    driverPath: String?,
    libraryName: String?,
    nativeLibDir: String?,
    presentMode: Int,
    swapRB: Boolean,
    cacheDirectory: String?,
    private val graphicsFallback: () -> String,
    private val onWindowMapped: (Int, String?, Boolean) -> Unit,
    private val onStartupError: (String) -> Unit,
) : XServerRendererView(context, inputProxy), SurfaceHolder.Callback {
    private var handle = 0L
    private var fullscreen = false
    private var cursorVisible = false
    private var destroyed = false
    private var fpsLimit = 0
    @Volatile private var zoom = 1f
    private var filterMode = 0
    private var postFXMode = 0
    private var stretchMode = 0
    private var sharpness = 0.5f
    private var effectStrength = 0.65f
    private var paused = false
    private var perfHint = false
    private var lsfgRequested = false
    private var lsfgCachePath: String? = null
    private var lsfgMultiplier = 2
    private var lsfgTargetRate = 0
    private var lsfgFlowScale = 70
    private var lsfgRefresh = 60f
    private var visualRevision = 0L
    private var lsfgRejected: Runnable? = null
    private var readyCallback: Runnable? = null
    private var ready = false
    private var started = false
    private val highRefreshRate = PreferenceManager.getDefaultSharedPreferences(context)
        .getBoolean("high_refresh_rate_mode", false)
    private val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager?
    private var displayListenerRegistered = false
    private var diagnosticsEnabled = false
    private var votedSurface: Surface? = null
    private var votedRate = 0f
    private var reportedRefresh = -1f
    private var reportedRequest = -1f
    private var classicHud: FrameRating? = null
    private var modernHud: HudView? = null
    private var hudMode = 0
    private val samplingFrames get() = hudMode != 0
    private var hudWindow = 0L
    private var hudSourceFrames = 0L
    private var hudGeneratedFrames = 0L
    private var hudTime = 0L
    private var hudLsfg = false
    private var threadHintsFrameMeter = false
    private var hudRenderer = ""
    private var hudGpu = ""
    private val hudSample = LongArray(4)
    private val hudNames = ByteArray(514)

    private val lsfgCheck = object : Runnable {
        override fun run() {
            synchronized(this@NativeX11View) {
                if (destroyed || paused || handle == 0L || !lsfgRequested) return
                val state = nativeVisualState(handle)
                if (state[0] >= visualRevision && state[1] and VISUAL_READY != 0L && state[1] and LSFG_ACTIVE == 0L) {
                    lsfgRequested = false
                    applyVisualOptions()
                    lsfgRejected?.run()
                    return
                }
                postDelayed(this, 100L)
            }
        }
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(id: Int) = Unit
        override fun onDisplayRemoved(id: Int) = Unit
        override fun onDisplayChanged(id: Int) {
            synchronized(this@NativeX11View) {
                if (!destroyed && display?.displayId == id) updateOptions()
            }
        }
    }

    private fun hudLabel(offset: Int): String {
        var length = 0
        while (length < 256 && hudNames[offset + length] != 0.toByte()) length++
        return String(hudNames, offset, length, Charsets.US_ASCII)
    }

    private val hudCheck = object : Runnable {
        override fun run() {
            synchronized(this@NativeX11View) {
                if (destroyed || paused || handle == 0L || !samplingFrames) return
                postDelayed(this, 100L)
                val labels = nativeHudSnapshot(handle, hudSample, hudNames)
                if (labels >= 0) updateHud(labels)
            }
        }
    }

    private fun updateHud(labels: Int) {
        val window = hudSample[0]
        if (window == 0L && hudTime == 0L && hudWindow != 0L) return
        val sourceFrames = hudSample[1]
        val generatedFrames = hudSample[3]
        val lsfg = hudSample[2] != 0L
        val now = SystemClock.elapsedRealtime()
        val windowChanged = window != hudWindow
        val newSourceBaseline = windowChanged || hudTime == 0L || sourceFrames < hudSourceFrames
        val newGeneratedBaseline = lsfg != hudLsfg || generatedFrames < hudGeneratedFrames
        if (window != 0L) {
            if (windowChanged) {
                resetHudFrameCounters()
            } else if (newSourceBaseline || newGeneratedBaseline) {
                classicHud?.resetNativeFrameCounter()
            }
            if (newSourceBaseline) modernHud?.startNativeFrameSample()
            if (windowChanged || labels != 0) {
                hudRenderer = hudLabel(0)
                hudGpu = hudLabel(257)
                val rendererName = hudRenderer.ifEmpty {
                    graphicsFallback()
                }
                modernHud?.onRendererDetected(rendererName)
                modernHud?.setNativeGpuName(hudGpu)
                classicHud?.let {
                    it.visibility = VISIBLE
                    it.setRenderer(rendererName)
                    it.setNativeGpuName(hudGpu)
                }
            }
            // LSFG counts the whole scene. Wait for this window's first Present.
            if (sourceFrames > 0L && !newSourceBaseline && now > hudTime) {
                val sourceDelta = sourceFrames - hudSourceFrames
                val generatedDelta = if (newGeneratedBaseline) 0L else generatedFrames - hudGeneratedFrames
                modernHud?.onNativeFrames(sourceDelta, generatedDelta)
                if (!newGeneratedBaseline) classicHud?.onNativeFrames(sourceDelta + generatedDelta, now - hudTime)
            }
        } else if (hudWindow != 0L) {
            modernHud?.setNativeGpuName("")
            modernHud?.onRendererGone()
            classicHud?.let {
                it.reset()
                it.visibility = GONE
            }
        }
        hudLsfg = lsfg
        hudWindow = window
        hudSourceFrames = sourceFrames
        hudGeneratedFrames = generatedFrames
        hudTime = now
    }

    private val startupCheck = object : Runnable {
        override fun run() {
            synchronized(this@NativeX11View) {
                if (destroyed || handle == 0L || ready) return
                val error = nativeError(handle)
                if (error.isNotEmpty()) {
                    Log.e("WinLiteX11", error)
                    onStartupError(error)
                    ready = true
                    readyCallback?.run()
                    return
                }
                if (started && nativeStartupContent(handle)) {
                    ready = true
                    readyCallback?.run()
                    return
                }
            }
            postDelayed(this, 100L)
        }
    }

    init {
        handle = nativeCreate(
            inputProxy.screenInfo.width.toInt(), inputProxy.screenInfo.height.toInt(),
            validationEnabled, driverPath, libraryName, nativeLibDir, presentMode, swapRB, cacheDirectory,
        )
        check(handle != 0L) { "Cannot create native X11 session" }
        try {
            setRawInputEnabled(!inputProxy.isRelativeMouseMovement)
            nativeWindowListener(handle, this)
            layoutParams = FrameLayout.LayoutParams(-1, -1)
            holder.addCallback(this)
            updateOptions()
            inputProxy.xServerView = this
        } catch (failure: Throwable) {
            close()
            throw failure
        }
    }

    @Keep
    private fun onNativeWindowMapped(pid: Int, className: String?, wow64: Boolean) {
        post {
            if (!destroyed) {
                onWindowMapped(pid, className, wow64)
            }
        }
    }

    @Synchronized
    fun setReadyCallback(callback: Runnable?) {
        readyCallback = callback
        if (ready) callback!!.run()
    }

    @Synchronized
    fun setDiagnosticsEnabled(enabled: Boolean) = setDiagnosticsEnabled(enabled, true)

    @Synchronized
    fun setDiagnosticsEnabled(enabled: Boolean, commandCacheEnabled: Boolean) {
        diagnosticsEnabled = enabled
        if (enabled) {
            reportedRefresh = -1f
            reportedRequest = -1f
        }
        if (handle != 0L) nativeDiagnostics(handle, enabled, commandCacheEnabled)
    }

    @Synchronized
    private fun startDisplayListener() {
        if (!destroyed && !displayListenerRegistered && displayManager != null && isAttachedToWindow) {
            displayManager.registerDisplayListener(displayListener, Handler(Looper.getMainLooper()))
            displayListenerRegistered = true
        }
    }

    @Synchronized
    private fun stopDisplayListener() {
        if (displayListenerRegistered && displayManager != null) {
            displayManager.unregisterDisplayListener(displayListener)
            displayListenerRegistered = false
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        startDisplayListener()
        updateOptions()
    }

    override fun onDetachedFromWindow() {
        stopDisplayListener()
        super.onDetachedFromWindow()
    }

    @Synchronized
    fun start(socket: String, shm: String?) {
        check(handle != 0L && !destroyed) { "Native X11 session was closed" }
        val parent = File(socket).parentFile
        check(parent == null || parent.isDirectory || parent.mkdirs()) { "Cannot create native X11 socket directory" }
        nativeStart(handle, socket, shm)
        started = true
        post(startupCheck)
    }

    @Synchronized
    private fun updateOptions() {
        if (handle == 0L) return
        val display = display
        val refresh = display?.refreshRate ?: 60f
        var requested = 0f
        val rates = TreeSet<Int>(reverseOrder())
        if (display != null) {
            val current = display.mode
            for (mode in display.supportedModes) {
                rates.add(Math.round(mode.refreshRate))
                if (highRefreshRate && mode.physicalWidth == current.physicalWidth &&
                    mode.physicalHeight == current.physicalHeight
                ) {
                    requested = maxOf(requested, mode.refreshRate)
                }
            }
        }

        val surface = holder.surface
        if (requested > 0f && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && surface != null &&
            surface.isValid && (surface !== votedSurface || requested != votedRate)
        ) {
            try {
                surface.setFrameRate(requested, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT)
                votedSurface = surface
                votedRate = requested
            } catch (error: IllegalArgumentException) {
                Log.w("WinLiteX11", "Surface refresh-rate vote failed", error)
            } catch (error: IllegalStateException) {
                Log.w("WinLiteX11", "Surface refresh-rate vote failed", error)
            }
        }
        if (diagnosticsEnabled && (refresh != reportedRefresh || requested != reportedRequest)) {
            Log.i("WinLiteX11", "X11Refresh active=$refresh requested=$requested high_refresh=$highRefreshRate")
            reportedRefresh = refresh
            reportedRequest = requested
        }
        if (rates.isEmpty()) rates.add(Math.round(refresh))
        nativeRefreshRates(handle, rates.toIntArray(), Math.round(refresh))
        nativeOptions(handle, fullscreen, cursorVisible, fpsLimit, refresh)
        if (lsfgRefresh != refresh) {
            lsfgRefresh = refresh
            if (lsfgRequested) applyVisualOptions()
        }
    }

    @Synchronized
    override fun surfaceCreated(holder: SurfaceHolder) = updateOptions()

    @Synchronized
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        onSurfaceChanged(width, height)
        if (handle != 0L) nativeSurface(handle, holder.surface)
        updateOptions()
    }

    @Synchronized
    override fun surfaceDestroyed(holder: SurfaceHolder) {
        votedSurface = null
        votedRate = 0f
        if (handle != 0L) nativeSurface(handle, null)
    }

    @Synchronized
    override fun onPause() {
        paused = true
        stopDisplayListener()
        removeCallbacks(hudCheck)
        removeCallbacks(lsfgCheck)
        hudTime = 0L
        modernHud?.pauseNativeFrameSampling()
        if (handle != 0L) nativeHudEnabled(handle, false)
    }

    @Synchronized
    override fun onResume() {
        val wasPaused = paused
        paused = false
        startDisplayListener()
        updateOptions()
        if (wasPaused) startHudPolling()
        if (lsfgRequested) {
            removeCallbacks(lsfgCheck)
            post(lsfgCheck)
        }
    }

    override fun onDestroy() = close()
    override fun forceCleanup() = close()

    @Synchronized
    fun close() {
        if (destroyed) return
        destroyed = true
        val old = handle
        handle = 0L
        try {
            holder.removeCallback(this)
            stopDisplayListener()
            removeCallbacks(startupCheck)
            removeCallbacks(hudCheck)
            removeCallbacks(lsfgCheck)
        } finally {
            if (old != 0L) nativeDestroy(old)
        }
    }

    @Synchronized
    override fun onPointerMove(x: Short, y: Short) {
        if (handle != 0L) nativeInput(handle, 0, x.toInt(), y.toInt())
    }

    @Synchronized
    fun moveRelative(dx: Int, dy: Int) {
        if (handle != 0L) nativeInput(handle, 3, dx, dy)
    }

    @Synchronized
    fun warpPointer(x: Int, y: Int) {
        if (handle != 0L) nativeInput(handle, 4, x, y)
    }

    @Synchronized
    fun setRawInputEnabled(enabled: Boolean) {
        if (handle != 0L) nativeInput(handle, 5, if (enabled) 1 else 0, 0)
    }

    @Synchronized
    fun moveAbsolute(x: Int, y: Int) {
        if (handle != 0L) nativeInput(handle, 0, x, y)
    }

    @Synchronized
    fun positionPointerSilently(x: Int, y: Int) {
        if (handle != 0L) nativeInput(handle, 6, x, y)
    }

    @Synchronized
    fun pointerState(field: Int): Int = if (handle != 0L) nativePointerState(handle, field) else 0

    @Synchronized
    fun button(button: Pointer.Button, down: Boolean) {
        if (handle != 0L) nativeInput(handle, 1, button.code().toInt(), if (down) 1 else 0)
    }

    @Synchronized
    fun key(code: Int, keysym: Int, down: Boolean) {
        if (handle != 0L) nativeKey(handle, code, keysym, down)
    }

    @Synchronized
    fun setLocalInputEnabled(enabled: Boolean) {
        if (handle != 0L) nativeSetLocalInputEnabled(handle, enabled)
    }

    override fun toggleFullscreen() {
        fullscreen = !fullscreen
        updateOptions()
    }

    override fun isFullscreen(): Boolean = fullscreen

    override fun setCursorVisible(visible: Boolean) {
        cursorVisible = visible
        updateOptions()
    }

    @Synchronized
    override fun setFpsLimit(fps: Int) {
        fpsLimit = maxOf(0, fps)
        updateOptions()
    }

    @Synchronized
    fun setThreadHintsDxvkLimit(limit: Int) {
        if (handle != 0L) nativeThreadHintsDxvkLimit(handle, limit)
    }

    @Synchronized
    fun enableVulkanPacer(state: File, dxvkLimit: Int): Boolean =
        handle != 0L && nativeEnableVulkanPacer(handle, state.absolutePath, fpsLimit, dxvkLimit)

    @Synchronized
    override fun setMagnifierZoom(zoom: Float) {
        this.zoom = if (zoom.isFinite()) zoom.coerceIn(1f, 3f) else 1f
        if (handle != 0L) nativeMagnifierZoom(handle, this.zoom)
    }

    override fun getMagnifierZoom(): Float = zoom

    @Synchronized
    override fun setScreenOffsetYRelativeToCursor(relative: Boolean) {
        if (handle != 0L) nativeKeyboardOffset(handle, relative)
    }

    @Synchronized
    fun getEffectiveDesktopSize(): Int {
        val size = if (handle == 0L) 0 else nativeDesktopSize(handle)
        return if (size != 0) size else (xServer.screenInfo.width.toInt() shl 16) or xServer.screenInfo.height.toInt()
    }

    @Synchronized
    fun mapAbsolutePoint(x: Float, y: Float, viewWidth: Int, viewHeight: Int, output: FloatArray): Boolean =
        handle != 0L && nativeMapAbsolute(handle, x, y, viewWidth.toFloat(), viewHeight.toFloat(), output)

    @Synchronized
    override fun setUnviewableWMClasses(vararg classes: String?) {
        if (handle != 0L) nativeUnviewableWMClasses(handle, classes)
    }

    override fun requestRender() = Unit

    override fun queueEvent(action: Runnable) {
        post(action)
    }

    override fun onSurfaceChanged(width: Int, height: Int) {
        val desktop = getEffectiveDesktopSize()
        viewTransformation.update(width, height, desktop ushr 16, desktop and 0xffff, isIntegerScaling())
    }

    override fun setFpsWindowId(windowId: Int) = Unit
    override fun setPipMode(pipMode: Boolean) = Unit

    @Synchronized
    override fun setFrameRating(frameRating: Any?) {
        classicHud = frameRating as? FrameRating
        modernHud = frameRating as? HudView
        setHudMode(when {
            classicHud != null -> 1
            modernHud != null -> 2
            else -> 0
        })
    }

    @Synchronized
    private fun setHudMode(mode: Int) {
        removeCallbacks(hudCheck)
        hudMode = mode
        hudWindow = 0L
        hudSourceFrames = 0L
        hudGeneratedFrames = 0L
        hudTime = 0L
        hudRenderer = ""
        hudGpu = ""
        hudLsfg = false
        resetHudFrameCounters()
        startHudPolling()
    }

    private fun startHudPolling() {
        if (handle == 0L || destroyed || paused) return
        nativeHudEnabled(handle, samplingFrames || threadHintsFrameMeter)
        if (samplingFrames) post(hudCheck)
    }

    @Synchronized
    fun setThreadHintsFrameMeterEnabled(enabled: Boolean) {
        if (threadHintsFrameMeter == enabled) return
        threadHintsFrameMeter = enabled
        if (handle != 0L && !paused && !samplingFrames) nativeHudEnabled(handle, enabled)
    }

    /** Registry ID only. The worker resolves a fresh shared reference for each sample. */
    @Synchronized
    fun nativeDisplayHandle(): Long = if (destroyed) 0L else handle

    private fun resetHudFrameCounters() {
        classicHud?.resetNativeFrameCounter()
        modernHud?.resetNativeFrameCounter()
    }

    private fun applyVisualOptions() {
        if (handle == 0L || destroyed) return
        visualRevision = nativeVisualOptions(
            handle, filterMode, postFXMode, stretchMode, sharpness, effectStrength, perfHint,
            lsfgRequested, lsfgCachePath, lsfgMultiplier, lsfgTargetRate, lsfgFlowScale, lsfgRefresh,
        )
    }

    @Synchronized
    fun setLsfgSettings(cachePath: String?, multiplier: Int, targetRate: Int, flowScale: Int) {
        val requested = cachePath != null
        if (lsfgRequested == requested && lsfgCachePath == cachePath && lsfgMultiplier == multiplier &&
            lsfgTargetRate == targetRate && lsfgFlowScale == flowScale
        ) return
        lsfgRequested = requested
        lsfgCachePath = cachePath
        lsfgMultiplier = multiplier
        lsfgTargetRate = targetRate
        lsfgFlowScale = flowScale
        applyVisualOptions()
        removeCallbacks(lsfgCheck)
        if (requested && !paused) post(lsfgCheck)
    }

    @Synchronized
    fun setOnLsfgRejected(callback: Runnable?) {
        lsfgRejected = callback
    }

    @Synchronized
    fun setGraphicsOptions(filter: Int, sharpness: Float, effect: Int, strength: Float) {
        filterMode = filter
        this.sharpness = sharpness
        postFXMode = effect
        effectStrength = strength
        applyVisualOptions()
    }

    @Synchronized
    fun setDisplayMode(mode: Int) {
        fullscreen = mode == 1 || mode == 2
        stretchMode = when (mode) {
            3 -> 2
            2 -> 1
            else -> 0
        }
        onSurfaceChanged(width, height)
        updateOptions()
        applyVisualOptions()
    }

    fun isIntegerScaling(): Boolean = stretchMode == 2

    @Synchronized
    fun setPerfHintEnabled(enabled: Boolean) {
        perfHint = enabled
        applyVisualOptions()
    }

    companion object {
        init {
            System.loadLibrary("x11_server")
        }

        private const val VISUAL_READY = 1L
        private const val LSFG_ACTIVE = 4L

        @JvmStatic
        private external fun nativeVisualOptions(
            handle: Long, filter: Int, postFX: Int, stretch: Int, sharpness: Float, effectStrength: Float,
            perfHint: Boolean, lsfg: Boolean, cachePath: String?, multiplier: Int, targetRate: Int,
            flowScale: Int, refreshRate: Float,
        ): Long

        @JvmStatic
        private external fun nativeCreate(
            width: Int, height: Int, validationEnabled: Boolean,
            driverPath: String?, libraryName: String?, nativeLibDir: String?, presentMode: Int, swapRB: Boolean, cacheDirectory: String?,
        ): Long

        @JvmStatic private external fun nativeWindowListener(handle: Long, view: NativeX11View)
        @JvmStatic private external fun nativeVisualState(handle: Long): LongArray
        @JvmStatic private external fun nativePointerState(handle: Long, field: Int): Int
        @JvmStatic private external fun nativeKey(handle: Long, code: Int, keysym: Int, down: Boolean)
        @JvmStatic private external fun nativeSetLocalInputEnabled(handle: Long, enabled: Boolean)
        @JvmStatic private external fun nativeStartupContent(handle: Long): Boolean
        @JvmStatic private external fun nativeHudEnabled(handle: Long, enabled: Boolean)
        @JvmStatic private external fun nativeHudSnapshot(handle: Long, frames: LongArray, labels: ByteArray): Int
        @JvmStatic private external fun nativeStart(handle: Long, socket: String, shm: String?)
        @JvmStatic private external fun nativeDestroy(handle: Long)
        @JvmStatic private external fun nativeSurface(handle: Long, surface: Surface?)
        @JvmStatic private external fun nativeInput(handle: Long, kind: Int, a: Int, b: Int)
        @JvmStatic private external fun nativeOptions(handle: Long, fullscreen: Boolean, cursor: Boolean, fps: Int, refresh: Float)
        @JvmStatic private external fun nativeThreadHintsDxvkLimit(handle: Long, limit: Int)
        @JvmStatic private external fun nativeEnableVulkanPacer(handle: Long, path: String, fps: Int, dxvkLimit: Int): Boolean
        @JvmStatic private external fun nativeMagnifierZoom(handle: Long, zoom: Float)
        @JvmStatic private external fun nativeRefreshRates(handle: Long, rates: IntArray, active: Int)
        @JvmStatic private external fun nativeKeyboardOffset(handle: Long, enabled: Boolean)
        @JvmStatic private external fun nativeDesktopSize(handle: Long): Int
    @JvmStatic private external fun nativeMapAbsolute(handle: Long, x: Float, y: Float, viewWidth: Float, viewHeight: Float, output: FloatArray): Boolean
        @JvmStatic private external fun nativeDiagnostics(handle: Long, enabled: Boolean, commandCacheEnabled: Boolean)
        @JvmStatic private external fun nativeUnviewableWMClasses(handle: Long, values: Array<out String?>)
        @JvmStatic private external fun nativeError(handle: Long): String
        @JvmStatic private external fun nativeHasContent(handle: Long): Boolean
    }
}
