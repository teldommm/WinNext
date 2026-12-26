package ui.hud

import android.content.Context
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import graphics.GPUInformation
import kotlinx.coroutines.Job
import platform.metrics.NativeMetrics
import runtime.x11.NativeX11View
import java.util.Locale
import kotlin.math.hypot

/** Modern game overlay. NativeX11View supplies frame deltas for the active guest window. */
class HudView(context: Context, private val prefs: HudSettings) : View(context) {
    private val handler = Handler(Looper.getMainLooper())
    private val density = resources.displayMetrics.density
    private val panel = HudPanel(density)
    private val graph = HudFrameGraph(density, panel.textSize)
    private val meter = HudFrameMeter()
    @Volatile private var dualCell = prefs.getBoolean(KEY_DUAL_CELL, false)
    private val sensors by lazy { HudSensors(context, prefs.defaults) { dualCell } }

    private var reading = HudSensors.Reading()
    private var mask = metricMask(prefs)
    private var outline = prefs.getBoolean(KEY_OUTLINE, true)
    private var vertical = prefs.getBoolean(KEY_VERT, false)
    private var alignRight = prefs.getBoolean(KEY_ALIGN_RIGHT, false)
    private var requestedScale = prefs.getFloat(KEY_SCALE, 1f)
    private var userEnabled = false
    private var rendererActive = false
    private var renderer = DEFAULT_RENDERER
    private val detectedGpu = cleanGpuName(runCatching { GPUInformation.getRenderer(null, context) }.getOrNull())
    private var gpuName = detectedGpu
    private var fps = "0"
    private var averageTime = ZERO_AVERAGE
    private var p99Ns = 0L
    private var sourceTime = 0.0

    private var statsJob: Job? = null
    @Volatile private var statsGeneration = 0
    private var redrawScheduled = false

    private var touchX = 0f
    private var touchY = 0f
    private var startX = 0f
    private var startY = 0f
    private var touchDownMs = 0L
    private var dragging = false

    private val parentListener = OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> clampToParent(false) }
    private val preferenceListener = { key: String ->
        when {
            key == KEY_DUAL_CELL -> dualCell = prefs.getBoolean(KEY_DUAL_CELL, false)
            key == KEY_OUTLINE -> {
                outline = prefs.getBoolean(KEY_OUTLINE, true)
                invalidate()
            }
            key.startsWith(METRIC_PREFIX) -> {
                val nextMask = metricMask(prefs)
                if (mask != nextMask) {
                    mask = nextMask
                    stopStats()
                    startStats()
                    refreshAverage()
                    updatePanel()
                }
            }
        }
    }

    private val redraw = Runnable {
        redrawScheduled = false
        val now = System.nanoTime()
        meter.sample(now)?.let { sample ->
            fps = sample.fps.toString()
            sourceTime = if (sample.hasFrames) sample.sourceFrameTimeMs else 0.0
            graph.record(sample, now)
            refreshAverage()
            updatePanel()
        }
        invalidate()
        scheduleRedraw()
    }

    private val graphRedraw = Runnable {
        if (canRender() && mask and SHOW_FRAME_GRAPH != 0) postInvalidateOnAnimation()
    }

    init {
        pivotX = 0f
        pivotY = 0f
        x = prefs.getFloat(KEY_X, DEFAULT_POS)
        y = prefs.getFloat(KEY_Y, DEFAULT_POS)
        applyHudAlpha(prefs.getInt(KEY_ALPHA, DEFAULT_ALPHA_PERCENT) / 100f)
        panel.update(mask, reading, renderer, gpuName, fps, averageTime, p99Ns)
        visibility = GONE
        setLayerType(LAYER_TYPE_HARDWARE, null)
    }

    override fun onDraw(canvas: Canvas) {
        if (visibility != VISIBLE) return
        val animate = panel.draw(canvas, width.toFloat(), vertical, isPressed, outline, graph, System.nanoTime())
        if (animate) {
            handler.removeCallbacks(graphRedraw)
            handler.postDelayed(graphRedraw, 30)
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(panel.width(vertical), panel.height(vertical))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val host = parent as? View ?: return
        if (!alignRight || oldw <= 0 || w == oldw) return
        val scale = fitScale(requestedScale, w, h, host.width, host.height)
        x += oldw * scaleX - w * scale
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        clampToParent(false)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean = when (event.actionMasked) {
        MotionEvent.ACTION_DOWN -> {
            touchX = event.rawX
            touchY = event.rawY
            startX = x
            startY = y
            touchDownMs = SystemClock.uptimeMillis()
            dragging = false
            isPressed = true
            invalidate()
            true
        }
        MotionEvent.ACTION_MOVE -> {
            val dx = event.rawX - touchX
            val dy = event.rawY - touchY
            if (touchDownMs != 0L) {
                if (!dragging && hypot(dx, dy) > DRAG_THRESHOLD) dragging = true
                if (dragging) {
                    x = startX + dx
                    y = startY + dy
                    clampToParent(false)
                }
            }
            true
        }
        MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> {
            cancelTouch()
            true
        }
        MotionEvent.ACTION_UP -> {
            if (event.pointerCount == 1) {
                if (dragging) savePosition()
                else if (touchDownMs != 0L && SystemClock.uptimeMillis() - touchDownMs < TAP_INTERVAL_MS) performClick()
            }
            cancelTouch()
            true
        }
        else -> false
    }

    override fun performClick(): Boolean {
        super.performClick()
        if (prefs.put(KEY_VERT to !vertical)) vertical = !vertical
        updatePanel()
        return true
    }

    private fun cancelTouch() {
        dragging = false
        touchDownMs = 0
        isPressed = false
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        prefs.onChanged = preferenceListener
        (parent as? View)?.addOnLayoutChangeListener(parentListener)
        mask = metricMask(prefs)
        outline = prefs.getBoolean(KEY_OUTLINE, true)
        refreshAverage()
        updatePanel()
        refreshWork()
    }

    override fun onDetachedFromWindow() {
        prefs.onChanged = null
        (parent as? View)?.removeOnLayoutChangeListener(parentListener)
        cancelTouch()
        stopStats()
        stopRedraw()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (isAttachedToWindow) refreshWork()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (isAttachedToWindow) refreshWork()
    }

    private fun canRender(): Boolean = userEnabled && isAttachedToWindow && isShown && windowVisibility == VISIBLE

    private fun refreshWork() {
        if (canRender()) {
            scheduleRedraw()
            startStats()
        } else {
            stopRedraw()
            stopStats()
        }
    }

    private fun scheduleRedraw() {
        if (!canRender() || redrawScheduled) return
        redrawScheduled = true
        handler.postDelayed(redraw, if (mask and SHOW_FRAME_GRAPH != 0) 100 else 400)
    }

    private fun stopRedraw() {
        handler.removeCallbacks(redraw)
        handler.removeCallbacks(graphRedraw)
        redrawScheduled = false
    }

    private fun startStats() {
        if (statsJob != null || !canRender() || mask and HudSensors.MASK == 0) return
        val generation = ++statsGeneration
        val selected = mask
        val sampler = sensors
        statsJob = NativeMetrics.every(1500) {
            if (generation != statsGeneration) return@every
            val result = sampler.read(selected)
            handler.post {
                if (generation == statsGeneration && result != reading) {
                    reading = result
                    updatePanel()
                }
            }
        }
    }

    private fun stopStats() {
        val job = statsJob ?: return
        ++statsGeneration
        statsJob = null
        job.cancel()
        NativeMetrics.afterSamples(NativeMetrics::stopGpu)
    }

    fun enableByUser() {
        userEnabled = true
        visibility = VISIBLE
        refreshWork()
    }

    fun disableByUser() {
        userEnabled = false
        visibility = GONE
        refreshWork()
    }

    internal fun onRendererDetected(name: String?) {
        rendererActive = true
        renderer = name?.trim()?.takeIf { it.isNotEmpty() } ?: DEFAULT_RENDERER
        updatePanel()
    }

    internal fun onRendererGone() {
        rendererActive = false
        renderer = DEFAULT_RENDERER
        resetNativeFrameCounter()
    }

    internal fun setNativeGpuName(name: String?) {
        val next = cleanGpuName(name).ifEmpty { detectedGpu }
        if (gpuName == next) return
        gpuName = next
        updatePanel()
    }

    internal fun resetNativeFrameCounter() {
        meter.reset()
        graph.clear()
        handler.removeCallbacks(graphRedraw)
        fps = "0"
        p99Ns = 0L
        sourceTime = 0.0
        refreshAverage()
        updatePanel()
    }

    internal fun startNativeFrameSample() = meter.start(System.nanoTime())

    internal fun pauseNativeFrameSampling() {
        meter.reset()
        graph.pause(System.nanoTime())
    }

    internal fun onNativeFrames(source: Long, generated: Long, p99: Long) {
        p99Ns = p99
        if (userEnabled) meter.record(source, generated, System.nanoTime())
    }

    private fun refreshAverage() {
        averageTime = if (mask and SHOW_AVG_MS != 0 && rendererActive && sourceTime > 0) {
            String.format(Locale.US, "%.1fms", sourceTime)
        } else ZERO_AVERAGE
    }

    private fun updatePanel() {
        panel.update(mask, reading, renderer, gpuName, fps, averageTime, p99Ns)
        if (width != panel.width(vertical) || height != panel.height(vertical)) requestLayout()
        invalidate()
    }

    fun setHudScale(scale: Float, persist: Boolean): Boolean {
        val saved = !persist || prefs.put(KEY_SCALE to scale)
        requestedScale = if (saved) scale else prefs.getFloat(KEY_SCALE, 1f)
        clampToParent(persist && saved)
        return saved
    }

    fun setHudAlpha(alpha: Float, persist: Boolean): Boolean {
        val percent = Math.round(alpha.coerceIn(0f, 1f) * 100f)
        val saved = !persist || prefs.put(KEY_ALPHA to percent)
        val value = if (saved) alpha else getSavedAlphaPercent(prefs) / 100f
        applyHudAlpha(value)
        invalidate()
        return saved
    }

    private fun applyHudAlpha(value: Float) {
        val alpha = value.coerceIn(0f, 1f)
        val detailOpacity = 0.5f + 0.5f * alpha
        panel.setOpacity(alpha, detailOpacity)
        graph.setOpacity(detailOpacity)
    }

    private fun clampToParent(persist: Boolean) {
        val host = parent as? View ?: return
        val w = host.width
        val h = host.height
        if (w <= 0 || h <= 0 || width <= 0 || height <= 0) return
        val scale = fitScale(requestedScale, width, height, w, h)
        scaleX = scale
        scaleY = scale
        alignRight = x + width * scale * 0.5f > w * 0.5f
        val clampedX = x.coerceIn(0f, (w - width * scale).coerceAtLeast(0f))
        val clampedY = y.coerceIn(0f, (h - height * scale).coerceAtLeast(0f))
        if (clampedX != x || clampedY != y) {
            x = clampedX
            y = clampedY
            if (persist) savePosition()
        }
    }

    private fun savePosition() {
        if (!prefs.put(KEY_X to x, KEY_Y to y, KEY_ALIGN_RIGHT to alignRight)) {
            x = prefs.getFloat(KEY_X, DEFAULT_POS)
            y = prefs.getFloat(KEY_Y, DEFAULT_POS)
            alignRight = prefs.getBoolean(KEY_ALIGN_RIGHT, false)
            clampToParent(false)
        }
    }

    companion object {
        const val PREFS = "winlator_hud"
        const val KEY_OUTLINE = "hud_outline"
        const val KEY_DUAL_CELL = "hud_dual_cell_correction"
        const val DEFAULT_ALPHA_PERCENT = OverlayOptions.DEFAULT_ALPHA
        const val SHOW_FPS = 1
        const val SHOW_GPU_USAGE = 1 shl 1
        const val SHOW_CPU_USAGE = 1 shl 2
        const val SHOW_POWER = 1 shl 3
        const val SHOW_RENDERER = 1 shl 5
        const val SHOW_RAM = 1 shl 6
        const val SHOW_GPU_NAME = 1 shl 7
        const val SHOW_CPU_TEMP = 1 shl 8
        const val SHOW_BATTERY_TEMP = 1 shl 9
        const val SHOW_CHARGE_STATE = 1 shl 10
        const val SHOW_FRAME_GRAPH = 1 shl 12
        const val SHOW_AVG_MS = 1 shl 13

        private const val METRIC_PREFIX = "hud_metric_"
        private const val KEY_X = "hud_x"
        private const val KEY_Y = "hud_y"
        internal const val KEY_SCALE = OverlayOptions.SCALE
        internal const val KEY_ALPHA = OverlayOptions.ALPHA
        private const val KEY_VERT = "hud_vertical"
        private const val KEY_ALIGN_RIGHT = "hud_align_right"
        private const val DEFAULT_POS = 16f
        private const val DEFAULT_RENDERER = "Vulkan"
        private const val ZERO_AVERAGE = "0.0ms"
        private const val DRAG_THRESHOLD = 10f
        private const val TAP_INTERVAL_MS = 300L
        private const val SHOW_DEFAULT = SHOW_FPS or SHOW_GPU_USAGE or SHOW_CPU_USAGE or SHOW_POWER or
            SHOW_RENDERER or SHOW_RAM or SHOW_GPU_NAME or SHOW_CPU_TEMP or SHOW_BATTERY_TEMP or
            SHOW_CHARGE_STATE or SHOW_FRAME_GRAPH or SHOW_AVG_MS
        internal fun defaultValue(key: String) = when {
            key == KEY_X || key == KEY_Y -> DEFAULT_POS.toString()
            key == KEY_OUTLINE -> "true"
            key.startsWith(METRIC_PREFIX) -> (SHOW_DEFAULT and key.removePrefix(METRIC_PREFIX).toInt() != 0).toString()
            else -> "false"
        }

        internal val gameKeys = buildSet {
            addAll(listOf(KEY_X, KEY_Y, KEY_VERT, KEY_ALIGN_RIGHT, KEY_OUTLINE, KEY_DUAL_CELL,
                KEY_SCALE, KEY_ALPHA, FrameRating.KEY_SCALE, FrameRating.KEY_ALPHA))
            var bits = SHOW_DEFAULT
            while (bits != 0) {
                val bit = Integer.lowestOneBit(bits)
                add(METRIC_PREFIX + bit)
                bits = bits xor bit
            }
        }

        private val gpuPrefix = Regex("(?i)^wrapper\\s*[:\\-]?\\s*")

        private fun cleanGpuName(raw: String?): String {
            val text = raw.orEmpty().trim().replaceFirst(gpuPrefix, "").trim()
            return when (text.lowercase(Locale.US)) {
                "unknown", "device", "n/a" -> ""
                else -> text
            }
        }

        internal fun fitScale(requested: Float, width: Int, height: Int, availableWidth: Int, availableHeight: Int): Float {
            if (width <= 0 || height <= 0 || availableWidth <= 0 || availableHeight <= 0) return requested
            return minOf(requested, availableWidth.toFloat() / width, availableHeight.toFloat() / height)
        }

        private fun metricMask(prefs: HudSettings): Int {
            var flags = 0
            var remaining = SHOW_DEFAULT
            while (remaining != 0) {
                val bit = Integer.lowestOneBit(remaining)
                if (isOptionEnabled(prefs, bit)) flags = flags or bit
                remaining = remaining xor bit
            }
            return flags
        }

        fun isOptionEnabled(prefs: HudSettings, bit: Int): Boolean =
            prefs.getBoolean(METRIC_PREFIX + bit, SHOW_DEFAULT and bit != 0)

        fun setOptionPreference(prefs: HudSettings, bit: Int, enabled: Boolean) =
            prefs.put(METRIC_PREFIX + bit to enabled)

        fun getSavedScalePercent(prefs: HudSettings): Int = Math.round(prefs.getFloat(KEY_SCALE, 1f) * 50f)
        fun getSavedAlphaPercent(prefs: HudSettings): Int = prefs.getInt(KEY_ALPHA, DEFAULT_ALPHA_PERCENT)
    }
}
