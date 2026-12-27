package ui.hud

import ui.uiStr
import android.content.Context
import android.graphics.drawable.Drawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import app.resources.R
import graphics.GPUInformation
import kotlinx.coroutines.Job
import platform.metrics.NativeMetrics
import platform.util.StringUtils
import java.util.Locale

/** Classic HUD showing the native renderer's frame rate and system memory. */
class FrameRating(
    context: Context,
    private val graphicsDriverConfig: Map<String, String>,
    private val prefs: HudSettings
) : FrameLayout(context) {
    private val rowBackgrounds = ArrayList<Drawable>()
    private val content = LayoutInflater.from(context).inflate(R.layout.frame_rating, this, false)
    private val fpsView = content.findViewById<TextView>(R.id.TVFPS)
    private val rendererView = content.findViewById<TextView>(R.id.TVRenderer)
    private val gpuView = content.findViewById<TextView>(R.id.TVGPU)
    private val ramView = content.findViewById<TextView>(R.id.TVRAM)
    private var requestedScale = prefs.getFloat(KEY_SCALE, 1f)
    private var userEnabled = false

    private var nativeFrames = 0L
    private var elapsedMs = 0L

    private val memory = LongArray(NativeMetrics.COUNT)
    private var memoryJob: Job? = null
    @Volatile private var memoryGeneration = 0

    init {
        rendererView.text = DEFAULT_RENDERER
        gpuView.text = configuredGpu()
        addView(content)
        if (content is ViewGroup) {
            for (index in 0 until content.childCount) {
                val child = content.getChildAt(index)
                val background = child.background?.mutate() ?: continue
                child.background = background
                rowBackgrounds.add(background)
            }
        }
        pivotY = 0f
        applyBackgroundAlpha(prefs.getInt(KEY_ALPHA, HudView.DEFAULT_ALPHA_PERCENT) / 100f)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val unspecified = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        super.onMeasure(unspecified, unspecified)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        applyFittedScale()
    }

    private fun applyFittedScale() {
        val host = parent as? View ?: return
        val rtl = host.layoutDirection == LAYOUT_DIRECTION_RTL
        pivotX = if (rtl) width.toFloat() else 0f
        val availableWidth = if (rtl) right else host.width - left
        val scale = HudView.fitScale(requestedScale, width, height, availableWidth, host.height - top)
        scaleX = scale
        scaleY = scale
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        refreshMemory()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (isAttachedToWindow) refreshMemory()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (isAttachedToWindow) refreshMemory()
    }

    override fun onDetachedFromWindow() {
        stopMemory()
        super.onDetachedFromWindow()
    }

    private fun refreshMemory() {
        if (!userEnabled || !isAttachedToWindow || !isShown || windowVisibility != VISIBLE) {
            stopMemory()
            return
        }
        if (memoryJob != null) return
        val generation = ++memoryGeneration
        memoryJob = NativeMetrics.every(SAMPLE_MS) {
            NativeMetrics.read(NativeMetrics.MEMORY, memory)
            val total = memory[NativeMetrics.TOTAL_KIB]
            val available = memory[NativeMetrics.AVAILABLE_KIB]
            val ram = if (total > 0 && available >= 0) {
                val used = StringUtils.formatBytes((total - available) * 1024L, false)
                uiStr(R.string.ui_memory_usage, used, StringUtils.formatBytes(total * 1024L))
            } else uiStr(R.string.ui_n_a)
            post {
                if (generation == memoryGeneration) ramView.text = ram
            }
        }
    }

    private fun stopMemory() {
        val job = memoryJob ?: return
        ++memoryGeneration
        memoryJob = null
        job.cancel()
    }

    fun enableByUser() {
        userEnabled = true
        visibility = VISIBLE
        refreshMemory()
    }

    fun disableByUser() {
        userEnabled = false
        visibility = GONE
        stopMemory()
        resetNativeFrameCounter()
    }

    internal fun setRenderer(name: String?) {
        rendererView.text = name?.trim()?.takeIf { it.isNotEmpty() } ?: DEFAULT_RENDERER
    }

    internal fun reset() {
        stopMemory()
        resetNativeFrameCounter()
        rendererView.text = DEFAULT_RENDERER
        gpuView.text = configuredGpu()
    }

    internal fun resetNativeFrameCounter() {
        nativeFrames = 0
        elapsedMs = 0
        fpsView.text = "0"
    }

    internal fun onNativeFrames(count: Long, intervalMs: Long) {
        if (!userEnabled || intervalMs <= 0) return
        nativeFrames += count
        elapsedMs += intervalMs
        if (elapsedMs >= SAMPLE_MS) {
            fpsView.text = String.format(Locale.ENGLISH, "%.1f", nativeFrames * 1000f / elapsedMs)
            nativeFrames = 0
            elapsedMs = 0
        }
    }

    internal fun setNativeGpuName(name: String) {
        gpuView.text = name.trim().ifEmpty(::configuredGpu)
    }

    private fun configuredGpu(): String = GPUInformation.getRenderer(graphicsDriverConfig["version"], context)

    fun setHudScale(scale: Float, persist: Boolean): Boolean {
        val saved = !persist || prefs.put(KEY_SCALE to scale)
        requestedScale = if (saved) scale else prefs.getFloat(KEY_SCALE, 1f)
        applyFittedScale()
        return saved
    }

    fun setHudAlpha(alpha: Float, persist: Boolean): Boolean {
        val percent = Math.round(alpha.coerceIn(0f, 1f) * 100f)
        val saved = !persist || prefs.put(KEY_ALPHA to percent)
        val value = if (saved) alpha else getSavedAlphaPercent(prefs) / 100f
        applyBackgroundAlpha(value)
        return saved
    }

    private fun applyBackgroundAlpha(alpha: Float) {
        val opacity = Math.round(alpha.coerceIn(0f, 1f) * 255f)
        for (background in rowBackgrounds) background.alpha = opacity
    }

    companion object {
        private const val SAMPLE_MS = 500L
        private const val DEFAULT_RENDERER = "Vulkan"
        internal const val KEY_SCALE = OverlayOptions.CLASSIC_SCALE
        internal const val KEY_ALPHA = OverlayOptions.CLASSIC_ALPHA

        @JvmStatic
        fun getSavedScalePercent(prefs: HudSettings): Int =
            Math.round(prefs.getFloat(KEY_SCALE, 1f) * 50f)

        @JvmStatic
        fun getSavedAlphaPercent(prefs: HudSettings): Int =
            prefs.getInt(KEY_ALPHA, HudView.DEFAULT_ALPHA_PERCENT)
    }
}
