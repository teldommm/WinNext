package com.winlator.cmod.inputcontrols

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.view.MotionEvent
import androidx.core.graphics.ColorUtils
import com.winlator.cmod.inputcontrols.ControlAppearance.Layer
import com.winlator.cmod.math.Mathf
import com.winlator.cmod.math.NativeInput
import com.winlator.cmod.math.PointerAccel
import com.winlator.cmod.widget.InputControlsView
import com.winlator.cmod.widget.TouchHaptics
import com.winlator.cmod.winhandler.MouseEventFlags
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.ceil

class ControlElement(private val inputControlsView: InputControlsView) {
    enum class Type {
        BUTTON, D_PAD, RANGE_BUTTON, STICK, TRACKPAD;

        companion object {
            @JvmStatic
            fun names(): Array<String> = entries.map { it.name.replace('_', '-') }.toTypedArray()
        }
    }

    enum class Shape {
        CIRCLE, RECT, ROUND_RECT, SQUARE;

        companion object {
            @JvmStatic
            fun names(): Array<String> = entries.map { it.name.replace('_', ' ') }.toTypedArray()
        }
    }

    enum class Range(@JvmField val max: Byte) {
        FROM_A_TO_Z(26), FROM_0_TO_9(10), FROM_F1_TO_F12(12), FROM_NP0_TO_NP9(10);

        companion object {
            @JvmStatic
            fun names(): Array<String> = entries.map { it.name.replace('_', ' ') }.toTypedArray()
        }
    }

    var type = Type.BUTTON
        set(value) {
            field = value
            reset()
        }
    var shape = Shape.CIRCLE
        set(value) {
            field = value
            boundingBoxNeedsUpdate = true
        }
    private var storedRange: Range? = null
    var range: Range
        get() = storedRange ?: Range.FROM_A_TO_Z
        set(value) {
            storedRange = value
        }
    var orientation: Byte = 0
        set(value) {
            field = value
            boundingBoxNeedsUpdate = true
        }
    var scale = 1f
        set(value) {
            field = value
            boundingBoxNeedsUpdate = true
        }
    var opacity = 1f
        set(value) {
            field = value.coerceIn(0f, 1f)
        }
    var x: Short = 0
        private set
    var y: Short = 0
        private set
    var iconId: Byte = 0
        private set
    var text: String? = ""
        set(value) {
            field = value.orEmpty()
        }
    var isSelected = false
    var isToggleSwitch = false
    var isMouseMoveMode = false
    var isSwipeable = false
        set(value) {
            field = value
            if (value) isTouchThrough = false
        }
    var isTouchThrough = false
        set(value) {
            field = value
            if (value) isSwipeable = false
        }
    val isTouchThroughEnabled: Boolean
        get() = isTouchThrough && type == Type.BUTTON && !isToggleSwitch && !isMouseMoveMode
    val isSwipeEnabled: Boolean
        get() = isSwipeable && !isTouchThroughEnabled &&
            (type == Type.D_PAD || (type == Type.BUTTON && !isToggleSwitch && !isMouseMoveMode))

    var customColor = 0
    var customFillColor = 0
    var appearance = ControlAppearance.DEFAULT
    private var themeColorFilter: ColorFilter? = null
    private var themeColorFilterColor = 1
    private var customIconBitmap: Bitmap? = null
    var customIconPath: String? = null
        set(value) {
            customIconBitmap?.recycle()
            customIconBitmap = null
            field = value
        }

    private var bindings = Array(4) { Binding.NONE }
    private var states = BooleanArray(4)
    var bindingCount: Int
        get() = bindings.size
        set(value) {
            bindings = Array(value) { Binding.NONE }
            states = BooleanArray(value)
            boundingBoxNeedsUpdate = true
        }

    var currentPointerId = -1
        private set
    private var currentPosition: PointF? = null
    private val bounds = Rect()
    private var boundingBoxNeedsUpdate = true
    val boundingBox: Rect
        get() {
            if (boundingBoxNeedsUpdate) computeBoundingBox()
            return bounds
        }
    private val surfaceBounds = RectF()

    private val trackpadMotion = PointerAccel()
    private val stickOutput = FloatArray(6)
    private val deltaPoint = FloatArray(2)
    private val trackpadState = FloatArray(4)
    private val directionScratch = BooleanArray(4)
    private var trackpadLastMoveMs = 0L
    private var trackpadLastTickMs = 0L
    private var trackpadTickScheduled = false
    private val trackpadTick = Runnable(::onTrackpadStickTick)

    // The dynamic stick moves inside a fixed zone without changing its saved home coordinates.
    var dynamicStickFlag = false
        private set
    val isDynamicStick: Boolean get() = dynamicStickFlag && type == Type.STICK
    var zoneScale = DEFAULT_ZONE_SCALE
        set(value) {
            field = value.coerceIn(MIN_ZONE_SCALE, MAX_ZONE_SCALE)
        }
    var followSpeed = DEFAULT_FOLLOW_SPEED
        set(value) {
            field = value.coerceIn(0f, 1f)
        }
    private var anchorActive = false
    private val anchor = FloatArray(2)
    private var lastAnchorNanos = 0L
    private var lastFingerX = 0f
    private var lastFingerY = 0f
    private var anchorTickScheduled = false
    private val anchorTick = Runnable {
        anchorTickScheduled = false
        if (currentPointerId != -1 && anchorActive) {
            handleTouchMove(currentPointerId, lastFingerX, lastFingerY)
        }
    }
    private var scroller: RangeScroller? = null
    private var touchTime: Long? = null

    private fun reset() {
        setBinding(Binding.NONE)
        scroller = null
        val defaults = when (type) {
            Type.STICK -> arrayOf(Binding.KEY_W, Binding.KEY_D, Binding.KEY_S, Binding.KEY_A)
            Type.D_PAD -> arrayOf(
                Binding.GAMEPAD_DPAD_UP, Binding.GAMEPAD_DPAD_RIGHT,
                Binding.GAMEPAD_DPAD_DOWN, Binding.GAMEPAD_DPAD_LEFT
            )
            Type.TRACKPAD -> arrayOf(
                Binding.GAMEPAD_RIGHT_THUMB_UP, Binding.GAMEPAD_RIGHT_THUMB_RIGHT,
                Binding.GAMEPAD_RIGHT_THUMB_DOWN, Binding.GAMEPAD_RIGHT_THUMB_LEFT
            )
            Type.RANGE_BUTTON -> {
                scroller = RangeScroller(inputControlsView, this)
                null
            }
            Type.BUTTON -> null
        }
        if (defaults != null) {
            // A three-column range can be converted to a four-direction control in the editor.
            if (bindingCount < defaults.size) bindingCount = defaults.size
            defaults.copyInto(bindings)
        }
        text = ""
        iconId = 0
        storedRange = null
        boundingBoxNeedsUpdate = true
    }

    fun setX(value: Int) {
        x = value.toShort()
        boundingBoxNeedsUpdate = true
    }

    fun setY(value: Int) {
        y = value.toShort()
        boundingBoxNeedsUpdate = true
    }

    fun setIconId(value: Int) {
        iconId = value.toByte()
    }

    fun getBindingAt(index: Int): Binding =
        if (index < bindings.size) bindings[index] else Binding.NONE

    fun setBindingAt(index: Int, binding: Binding) {
        if (index >= bindings.size) {
            val previous = bindings
            bindings = Array(index + 1) { previous.getOrElse(it) { Binding.NONE } }
            states = BooleanArray(bindings.size)
            boundingBoxNeedsUpdate = true
        }
        bindings[index] = binding
    }

    fun setBinding(binding: Binding) {
        bindings.fill(binding)
    }

    fun setDynamicStick(enabled: Boolean) {
        dynamicStickFlag = enabled
        anchorActive = false
    }

    val dynamicZone: RectF
        get() {
            val box = boundingBox
            val half = box.width() * 0.5f * zoneScale
            val cx = box.centerX()
            val cy = box.centerY()
            return RectF(
                maxOf(0f, cx - half), maxOf(0f, cy - half),
                minOf(inputControlsView.maxWidth.toFloat(), cx + half),
                minOf(inputControlsView.maxHeight.toFloat(), cy + half)
            )
        }

    fun pressDynamicStick(pointerId: Int, x: Float, y: Float): Boolean {
        if (!isDynamicStick || currentPointerId != -1 || inputControlsView.isEditMode) return false
        currentPointerId = pointerId
        stepAnchor(x, y, boundingBox.width() * 0.5f, true)
        return handleTouchMove(pointerId, x, y)
    }

    private fun stepAnchor(x: Float, y: Float, radius: Float, spawn: Boolean) {
        lastFingerX = x
        lastFingerY = y
        val now = System.nanoTime()
        val box = boundingBox
        val homeX = box.centerX().toFloat()
        val homeY = box.centerY().toFloat()
        val spawnAtFinger = spawn || (!anchorActive && followSpeed == 0f)
        if (!anchorActive) {
            anchor[0] = homeX
            anchor[1] = homeY
            lastAnchorNanos = now
            anchorActive = true
        }
        val moving = NativeInput.anchor(
            anchor, x, y, homeX, homeY, radius, zoneScale,
            inputControlsView.maxWidth, inputControlsView.maxHeight,
            followSpeed, (now - lastAnchorNanos) / 1_000_000f, spawnAtFinger
        )
        lastAnchorNanos = now
        if (moving && !anchorTickScheduled) {
            anchorTickScheduled = true
            inputControlsView.postOnAnimation(anchorTick)
        }
    }

    private fun stickCenterX(box: Rect): Float = if (anchorActive) anchor[0] else box.centerX().toFloat()
    private fun stickCenterY(box: Rect): Float = if (anchorActive) anchor[1] else box.centerY().toFloat()

    val touchDownHaptic: Int
        get() = when (type) {
            Type.D_PAD, Type.STICK, Type.TRACKPAD -> TouchHaptics.NONE
            Type.BUTTON, Type.RANGE_BUTTON -> TouchHaptics.PRESS
        }

    private fun computeBoundingBox() {
        val snap = inputControlsView.snappingSize
        val halfWidth: Int
        val halfHeight: Int
        when (type) {
            Type.BUTTON -> when (shape) {
                Shape.RECT, Shape.ROUND_RECT -> {
                    halfWidth = snap * 4
                    halfHeight = snap * 2
                }
                Shape.SQUARE -> {
                    halfWidth = (snap * 2.5f).toInt()
                    halfHeight = halfWidth
                }
                Shape.CIRCLE -> {
                    halfWidth = snap * 3
                    halfHeight = halfWidth
                }
            }
            Type.D_PAD -> {
                halfWidth = snap * 8
                halfHeight = halfWidth
            }
            Type.TRACKPAD, Type.STICK -> {
                halfWidth = snap * 6
                halfHeight = halfWidth
            }
            Type.RANGE_BUTTON -> {
                val longSide = snap * ((bindings.size * 4) / 2)
                val shortSide = snap * 2
                val vertical = orientation.toInt() == 1
                halfWidth = if (vertical) shortSide else longSide
                halfHeight = if (vertical) longSide else shortSide
            }
        }
        val width = (halfWidth * scale).toInt()
        val height = (halfHeight * scale).toInt()
        bounds.set(x - width, y - height, x + width, y + height)
        boundingBoxNeedsUpdate = false
    }

    fun containsPoint(x: Float, y: Float): Boolean =
        boundingBox.contains((x + 0.5f).toInt(), (y + 0.5f).toInt())

    private fun bindingText(index: Int): String {
        val binding = getBindingAt(index)
        val label = binding.toString().replace("NUMPAD ", "NP").replace("BUTTON ", "")
        if (label.length <= 7) return label
        return buildString {
            if (binding.isMouse) append('M')
            for (part in label.split(' ')) append(part.first())
        }
    }

    private fun displayText(): String {
        text?.takeIf { it.isNotEmpty() }?.let { return it }
        if (type != Type.BUTTON) return bindingText(0)
        return bindings.indices.filter { bindings[it] != Binding.NONE }
            .joinToString("+") { bindingText(it) }
            .ifEmpty { bindingText(0) }
    }

    fun toJSONObject(): JSONObject? = try {
        JSONObject().apply {
            put("type", type.name)
            put("shape", shape.name)
            put("bindings", JSONArray().apply { for (binding in bindings) put(binding.name) })
            put("scale", scale as Any)
            put("x", (x.toFloat() / inputControlsView.maxWidth).toDouble())
            put("y", (y.toFloat() / inputControlsView.maxHeight).toDouble())
            put("toggleSwitch", isToggleSwitch)
            put("text", text)
            put("iconId", iconId.toInt())
            if (opacity != 1f) put("opacity", opacity.toDouble())
            if (customColor != 0) put("customColor", customColor)
            if (customFillColor != 0) put("fillColor", customFillColor)
            appearance.writeTo(this)
            if (isMouseMoveMode) put("mouseMoveMode", true)
            if (isSwipeable) put("swipeable", true)
            if (isTouchThrough) put("touchThrough", true)
            if (dynamicStickFlag) put("dynamicStick", true)
            // Keep the stick tuning while the feature is switched off.
            if (zoneScale != DEFAULT_ZONE_SCALE) put("zoneScale", zoneScale as Any)
            if (followSpeed != DEFAULT_FOLLOW_SPEED) put("followSpeed", followSpeed as Any)
            customIconPath?.let { put("customIconPath", it) }
            if (type == Type.RANGE_BUTTON) {
                storedRange?.let {
                    put("range", it.name)
                    if (orientation.toInt() != 0) put("orientation", orientation.toInt())
                }
            }
        }
    } catch (error: JSONException) {
        null
    }

    fun setAppearanceColor(layer: Layer, color: Int?) {
        appearance = appearance.withColor(layer, color)
        if (color == null && layer == Layer.SYMBOL) customColor = 0
        if (color == null && layer == Layer.FILL) customFillColor = 0
    }

    private fun resolveAppearanceColor(layer: Layer, preview: Boolean): Int? {
        val color = findAppearanceOverride(layer, preview)
        val idle = layer.idleLayer()
        return if (color == null && idle != layer) findAppearanceOverride(idle, preview) else color
    }

    private fun findAppearanceOverride(layer: Layer, preview: Boolean): Int? {
        if (preview) inputControlsView.getAppearanceDraft(this, layer, false)?.let { return it }
        appearance.getColor(layer)?.let { return it }
        if ((layer == Layer.SYMBOL && customColor != 0) || (layer == Layer.FILL && customFillColor != 0)) {
            return null
        }
        if (preview) inputControlsView.getAppearanceDraft(this, layer, true)?.let { return it }
        return inputControlsView.profile?.appearance?.getColor(layer)
    }

    private fun legacySymbolColor(): Int {
        if (customColor != 0) return customColor
        val color = inputControlsView.profile?.themeColor ?: 0
        return if (color != 0) color else DEFAULT_ACCENT
    }

    private fun legacyFillColor(): Int =
        if (customFillColor != 0) customFillColor else inputControlsView.profile?.fillColor ?: 0

    fun getEditorAppearanceColor(layer: Layer): Int {
        resolveAppearanceColor(layer, false)?.let { return it }
        if (layer.idleLayer() == Layer.SYMBOL) {
            if (type == Type.TRACKPAD) return withRawAlpha(legacySymbolColor(), 140)
            if (type == Type.BUTTON && (iconId > 0 || customIconPath != null)) {
                return withRawAlpha(legacySymbolColor(), 230)
            }
        }
        val fallback = if (layer == Layer.PRESSED_FILL && type == Type.STICK) Layer.FILL else layer
        return defaultAppearanceColor(fallback, legacySymbolColor(), legacyFillColor())
    }

    private fun renderedSymbol(active: Boolean): Int =
        resolveAppearanceColor(if (active) Layer.PRESSED_SYMBOL else Layer.SYMBOL, true)
            ?: legacySymbolColor()

    private fun effectiveOpacity(): Float {
        val combined = opacity * inputControlsView.overlayOpacity
        return if (inputControlsView.isEditMode && !inputControlsView.isAppearancePreview) {
            maxOf(0.35f, combined)
        } else {
            combined
        }
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        withRawAlpha(color, (alpha * effectiveOpacity()).toInt().coerceIn(0, 255))

    private fun isVisuallyPressed(): Boolean =
        if (inputControlsView.isAppearancePreview) inputControlsView.isAppearancePreviewPressed(this)
        else isSelected || currentPointerId != -1

    private fun invalidateSelf() {
        val rect = boundingBox
        var pad = maxOf(4, inputControlsView.snappingSize * 2)
        if (type == Type.STICK) {
            val thumbRadius = rect.height() * 0.5f * STICK_THUMB_RADIUS_RATIO
            pad = maxOf(pad, ceil(thumbRadius + outlineWidth() * 0.5f).toInt() + 1)
        }
        inputControlsView.invalidateElement(
            Rect(rect.left - pad, rect.top - pad, rect.right + pad, rect.bottom + pad)
        )
    }

    private fun setupPaint(paint: Paint, style: Paint.Style, color: Int, strokeWidth: Float = 0f) {
        paint.style = style
        paint.color = color
        paint.strokeWidth = strokeWidth
        paint.textAlign = Paint.Align.CENTER
        paint.colorFilter = null
        paint.isAntiAlias = true
    }

    private fun drawCenteredText(
        canvas: Canvas, text: String, cx: Float, cy: Float, maxWidth: Float, maxSize: Float, color: Int
    ) {
        val paint = inputControlsView.paint
        setupPaint(paint, Paint.Style.FILL, withAlpha(color, color ushr 24))
        val previousTypeface = paint.typeface
        paint.typeface = LABEL_TYPEFACE
        val testSize = 48f
        paint.textSize = testSize
        paint.textSize = minOf(testSize * maxWidth / paint.measureText(text), maxSize)
        canvas.drawText(text, cx, cy - (paint.descent() + paint.ascent()) * 0.5f, paint)
        paint.typeface = previousTypeface
    }

    private fun outlineWidth(): Float = maxOf(1f, inputControlsView.snappingSize * 0.10f)

    private fun surfaceFill(accent: Int, fillColor: Int, active: Boolean): Int {
        val fill = resolveAppearanceColor(if (active) Layer.PRESSED_FILL else Layer.FILL, true)
        if (fill != null) return withAlpha(fill, fill ushr 24)
        if (active && type != Type.STICK) {
            return withAlpha(tintSurface(PRESSED_SURFACE, accent, fillColor, 0.35f), SOFT_PRESSED_SURFACE_ALPHA)
        }
        return withAlpha(if (fillColor != 0) fillColor else DARK_SURFACE, SOFT_SURFACE_ALPHA)
    }

    private fun surfaceOutline(accent: Int, fillColor: Int, active: Boolean): Int {
        val outline = resolveAppearanceColor(if (active) Layer.PRESSED_OUTLINE else Layer.OUTLINE, true)
        if (outline != null) return withAlpha(outline, outline ushr 24)
        val alpha = if (active) SOFT_PRESSED_OUTLINE_ALPHA else SOFT_OUTLINE_ALPHA
        return withAlpha(tintSurface(SOFT_OUTLINE, accent, fillColor, 0.55f), alpha)
    }

    private fun drawPressedHalo(canvas: Canvas, paint: Paint, radius: Float, accent: Int, fillColor: Int, active: Boolean) {
        val previewPressed = inputControlsView.isAppearancePreviewPressed(this)
        if (!active || type == Type.STICK ||
            (!previewPressed && (currentPointerId == -1 || inputControlsView.isEditMode))
        ) return
        val sigma = inputControlsView.snappingSize * PRESSED_HALO_SIGMA_RATIO
        val outline = resolveAppearanceColor(Layer.PRESSED_OUTLINE, true)
        val color = if (outline == null) {
            withAlpha(tintSurface(PRESSED_HALO, accent, fillColor, 0.55f), SOFT_PRESSED_HALO_ALPHA)
        } else {
            withAlpha(outline, (outline ushr 24) * SOFT_PRESSED_HALO_ALPHA / 100)
        }
        ButtonEdgeGradient.drawPressedHalo(canvas, paint, surfaceBounds, radius, sigma, color)
    }

    private fun drawSurfaceHighlight(canvas: Canvas, paint: Paint, radius: Float, accent: Int, fillColor: Int, active: Boolean) {
        val pressedAlpha = if (type == Type.STICK) STICK_HELD_BASE_HIGHLIGHT_ALPHA else PRESSED_INNER_HIGHLIGHT_ALPHA
        val highlightAlpha = if (active) pressedAlpha else INNER_HIGHLIGHT_ALPHA
        val outline = resolveAppearanceColor(if (active) Layer.PRESSED_OUTLINE else Layer.OUTLINE, true)
        val color = if (outline == null) {
            withAlpha(tintSurface(INNER_HIGHLIGHT, accent, fillColor, 0.55f), highlightAlpha)
        } else {
            withAlpha(outline, (outline ushr 24) * highlightAlpha / 100)
        }
        ButtonEdgeGradient.drawInnerHighlight(canvas, paint, surfaceBounds, radius, color)
    }

    private fun drawSurfaceRoundRect(
        canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float,
        radius: Float, accent: Int, fillColor: Int, active: Boolean
    ) {
        val paint = inputControlsView.paint
        setupPaint(paint, Paint.Style.FILL, surfaceFill(accent, fillColor, active))
        surfaceBounds.set(left, top, right, bottom)
        drawPressedHalo(canvas, paint, radius, accent, fillColor, active)
        canvas.drawRoundRect(left, top, right, bottom, radius, radius, paint)
        drawSurfaceHighlight(canvas, paint, radius, accent, fillColor, active)
        setupPaint(paint, Paint.Style.STROKE, surfaceOutline(accent, fillColor, active), outlineWidth() * SOFT_OUTLINE_WIDTH_SCALE)
        canvas.drawRoundRect(left, top, right, bottom, radius, radius, paint)
    }

    private fun drawSurfaceRoundRect(
        canvas: Canvas, box: Rect, radius: Float, accent: Int, fillColor: Int, active: Boolean
    ) {
        drawSurfaceRoundRect(
            canvas, box.left.toFloat(), box.top.toFloat(), box.right.toFloat(), box.bottom.toFloat(),
            radius, accent, fillColor, active
        )
    }

    private fun drawSurfaceCircle(canvas: Canvas, cx: Float, cy: Float, radius: Float, accent: Int, fillColor: Int, active: Boolean) {
        val paint = inputControlsView.paint
        setupPaint(paint, Paint.Style.FILL, surfaceFill(accent, fillColor, active))
        surfaceBounds.set(cx - radius, cy - radius, cx + radius, cy + radius)
        drawPressedHalo(canvas, paint, radius, accent, fillColor, active)
        canvas.drawCircle(cx, cy, radius, paint)
        drawSurfaceHighlight(canvas, paint, radius, accent, fillColor, active)
        setupPaint(paint, Paint.Style.STROKE, surfaceOutline(accent, fillColor, active), outlineWidth() * SOFT_OUTLINE_WIDTH_SCALE)
        canvas.drawCircle(cx, cy, radius, paint)
    }

    private fun drawTriangle(canvas: Canvas, cx: Float, cy: Float, size: Float, direction: Int, color: Int) {
        val paint = inputControlsView.paint
        val path = inputControlsView.path
        path.reset()
        when (direction) {
            0 -> {
                path.moveTo(cx, cy - size)
                path.lineTo(cx - size * 0.85f, cy + size * 0.65f)
                path.lineTo(cx + size * 0.85f, cy + size * 0.65f)
            }
            1 -> {
                path.moveTo(cx + size, cy)
                path.lineTo(cx - size * 0.65f, cy - size * 0.85f)
                path.lineTo(cx - size * 0.65f, cy + size * 0.85f)
            }
            2 -> {
                path.moveTo(cx, cy + size)
                path.lineTo(cx - size * 0.85f, cy - size * 0.65f)
                path.lineTo(cx + size * 0.85f, cy - size * 0.65f)
            }
            else -> {
                path.moveTo(cx - size, cy)
                path.lineTo(cx + size * 0.65f, cy - size * 0.85f)
                path.lineTo(cx + size * 0.65f, cy + size * 0.85f)
            }
        }
        path.close()
        setupPaint(paint, Paint.Style.FILL, color)
        canvas.drawPath(path, paint)
    }

    private fun drawDPadPiece(canvas: Canvas, cx: Float, cy: Float, size: Float, direction: Int, accent: Int, fillColor: Int, active: Boolean) {
        val half = size * 0.5f
        drawSurfaceRoundRect(
            canvas, cx - half, cy - half, cx + half, cy + half, size * 0.28f, accent, fillColor, active
        )
        val symbol = renderedSymbol(active)
        drawTriangle(canvas, cx, cy, size * 0.22f, direction, withAlpha(symbol, symbol ushr 24))
    }

    private fun drawMouseGlyph(canvas: Canvas, cx: Float, cy: Float, size: Float, color: Int) {
        val paint = inputControlsView.paint
        val width = size * 0.42f
        val height = size * 0.62f
        val radius = width * 0.5f
        setupPaint(paint, Paint.Style.STROKE, color, maxOf(1f, size * 0.035f))
        canvas.drawRoundRect(cx - width * 0.5f, cy - height * 0.5f, cx + width * 0.5f, cy + height * 0.5f, radius, radius, paint)
        canvas.drawLine(cx, cy - height * 0.48f, cx, cy - height * 0.15f, paint)
    }

    fun draw(canvas: Canvas) {
        val box = boundingBox
        val active = isVisuallyPressed()
        val accent = legacySymbolColor()
        val fillColor = legacyFillColor()
        when (type) {
            Type.BUTTON -> drawButton(canvas, box, accent, fillColor, active)
            Type.D_PAD -> drawDPad(canvas, box, accent, fillColor)
            Type.RANGE_BUTTON -> drawRange(canvas, box, accent, fillColor, active)
            Type.STICK -> drawStick(canvas, box, accent, fillColor, active)
            Type.TRACKPAD -> {
                val radius = box.height() * 0.18f
                drawSurfaceRoundRect(canvas, box, radius, accent, fillColor, active)
                val override = resolveAppearanceColor(if (active) Layer.PRESSED_SYMBOL else Layer.SYMBOL, true)
                val symbol = if (override != null) withAlpha(override, override ushr 24) else withAlpha(accent, 140)
                drawMouseGlyph(
                    canvas, box.centerX().toFloat(), box.centerY().toFloat(),
                    minOf(box.width(), box.height()) * 0.45f, symbol
                )
            }
        }
    }

    private fun drawButton(canvas: Canvas, box: Rect, accent: Int, fillColor: Int, active: Boolean) {
        val snap = inputControlsView.snappingSize
        val cx = box.centerX().toFloat()
        val cy = box.centerY().toFloat()
        val width = box.width().toFloat()
        val height = box.height().toFloat()
        when (shape) {
            Shape.CIRCLE -> drawSurfaceCircle(canvas, cx, cy, width * 0.5f, accent, fillColor, active)
            Shape.RECT, Shape.SQUARE -> drawSurfaceRoundRect(canvas, box, snap * 1.05f * scale, accent, fillColor, active)
            Shape.ROUND_RECT -> drawSurfaceRoundRect(canvas, box, height * 0.45f, accent, fillColor, active)
        }
        if (iconId > 0 || customIconPath != null) {
            drawIcon(canvas, cx, cy, width, height, active)
        } else {
            drawCenteredText(canvas, displayText(), cx, cy, width * 0.55f, snap * 2.1f * scale, renderedSymbol(active))
        }
    }

    private fun drawDPad(canvas: Canvas, box: Rect, accent: Int, fillColor: Int) {
        val cx = box.centerX().toFloat()
        val cy = box.centerY().toFloat()
        val piece = minOf(box.width(), box.height()) * 0.30f
        val distance = piece * 1.15f
        val editorSelected = isSelected && inputControlsView.isEditMode && !inputControlsView.isAppearancePreview
        val previewPressed = inputControlsView.isAppearancePreviewPressed(this)
        drawDPadPiece(canvas, cx, cy - distance, piece, 0, accent, fillColor, previewPressed || editorSelected || states.getOrElse(0) { false })
        drawDPadPiece(canvas, cx + distance, cy, piece, 1, accent, fillColor, editorSelected || states.getOrElse(1) { false })
        drawDPadPiece(canvas, cx, cy + distance, piece, 2, accent, fillColor, editorSelected || states.getOrElse(2) { false })
        drawDPadPiece(canvas, cx - distance, cy, piece, 3, accent, fillColor, editorSelected || states.getOrElse(3) { false })
    }

    private fun drawRange(canvas: Canvas, box: Rect, accent: Int, fillColor: Int, active: Boolean) {
        val scroller = checkNotNull(scroller)
        val snap = inputControlsView.snappingSize
        val paint = inputControlsView.paint
        val strokeWidth = maxOf(1f, snap * 0.16f * scale)
        val radius = snap * 0.9f * scale
        val size = scroller.elementSize
        val maxTextSize = snap * 2 * scale
        val offsets = scroller.getRangeIndex()
        val path = inputControlsView.path
        path.reset()
        drawSurfaceRoundRect(canvas, box, radius, accent, fillColor, active)
        canvas.save()
        path.addRoundRect(
            box.left.toFloat(), box.top.toFloat(), box.right.toFloat(), box.bottom.toFloat(),
            radius, radius, Path.Direction.CW
        )
        canvas.clipPath(path)
        val isPressing = currentPointerId != -1 && !scroller.isScrolling
        val pressedBinding = scroller.binding
        val horizontal = orientation.toInt() == 0
        val firstEdge = if (horizontal) box.left else box.top
        val lastEdge = if (horizontal) box.right else box.bottom
        var start = firstEdge - scroller.scrollOffset % size
        for (i in offsets[0].toInt() until offsets[1].toInt()) {
            val index = if (horizontal) i % range.max else i
            val segmentPressed = isPressing && pressedBinding == rangeBinding(range, index)
            if (start < lastEdge && start + size > firstEdge) {
                val label = rangeText(range, index)
                val color = renderedSymbol(active || segmentPressed)
                if (segmentPressed) {
                    setupPaint(paint, Paint.Style.FILL, surfaceFill(accent, fillColor, true))
                    if (horizontal) {
                        canvas.drawRect(start, box.top.toFloat(), start + size, box.bottom.toFloat(), paint)
                    } else {
                        canvas.drawRect(box.left.toFloat(), start, box.right.toFloat(), start + size, paint)
                    }
                }
                if (horizontal) {
                    drawCenteredText(canvas, label, start + size * 0.5f, y.toFloat(), size - strokeWidth * 2, maxTextSize, color)
                } else {
                    drawCenteredText(canvas, label, x.toFloat(), start + size * 0.5f, box.width() - strokeWidth * 2, maxTextSize, color)
                }
            }
            start += size
        }
        canvas.restore()
    }

    private fun drawStick(canvas: Canvas, box: Rect, accent: Int, fillColor: Int, active: Boolean) {
        val paint = inputControlsView.paint
        val cx = stickCenterX(box)
        val cy = stickCenterY(box)
        val outer = box.height() * 0.5f
        val radius = outer * STICK_THUMB_RADIUS_RATIO
        drawSurfaceCircle(canvas, cx, cy, outer, accent, fillColor, active)

        val heldPosition = if (currentPointerId != -1) currentPosition else null
        val previewHeld = inputControlsView.isAppearancePreviewPressed(this)
        val thumbX = heldPosition?.x ?: (cx + if (previewHeld) outer * 0.42f else 0f)
        val thumbY = heldPosition?.y ?: (cy - if (previewHeld) outer * 0.32f else 0f)
        val capActive = heldPosition != null || previewHeld
        val cap = resolveAppearanceColor(if (capActive) Layer.HELD_STICK_CAP else Layer.STICK_CAP, true)
        val capColor = cap ?: defaultAppearanceColor(Layer.STICK_CAP, accent, fillColor)
        setupPaint(paint, Paint.Style.FILL, withAlpha(capColor, capColor ushr 24))
        canvas.drawCircle(thumbX, thumbY, radius, paint)
        if (capActive) {
            surfaceBounds.set(thumbX - radius, thumbY - radius, thumbX + radius, thumbY + radius)
            val highlight = if (cap == null) {
                withAlpha(tintSurface(INNER_HIGHLIGHT, accent, 0.35f), STICK_HELD_THUMB_HIGHLIGHT_ALPHA)
            } else {
                withAlpha(cap, (cap ushr 24) * STICK_HELD_THUMB_HIGHLIGHT_ALPHA / 100)
            }
            ButtonEdgeGradient.drawInnerHighlight(canvas, paint, surfaceBounds, radius, highlight)
        }
        val rimLayer = if (capActive) Layer.HELD_STICK_CAP_OUTLINE else Layer.STICK_CAP_OUTLINE
        val rim = resolveAppearanceColor(rimLayer, true) ?: defaultAppearanceColor(Layer.STICK_CAP_OUTLINE, accent, fillColor)
        setupPaint(paint, Paint.Style.STROKE, withAlpha(rim, rim ushr 24), outlineWidth())
        canvas.drawCircle(thumbX, thumbY, radius, paint)
    }

    private fun drawIcon(canvas: Canvas, cx: Float, cy: Float, width: Float, height: Float, active: Boolean) {
        val paint = inputControlsView.paint
        val custom = customIconPath?.let { path ->
            if (customIconBitmap?.isRecycled != false) {
                try {
                    customIconBitmap = BitmapFactory.decodeFile(path)
                } catch (_: Exception) {
                    // Fall back to the built-in icon when the custom file cannot be loaded.
                }
            }
            customIconBitmap
        }
        val icon = custom ?: inputControlsView.getIcon(iconId) ?: return
        paint.color = DEFAULT_ACCENT
        val symbol = resolveAppearanceColor(if (active) Layer.PRESSED_SYMBOL else Layer.SYMBOL, true)
        paint.alpha = withAlpha(0, symbol?.ushr(24) ?: 230) ushr 24
        if (custom == null) {
            val tint = symbol?.or(OPAQUE_ALPHA) ?: legacySymbolColor()
            if (themeColorFilter == null || themeColorFilterColor != tint) {
                themeColorFilter = PorterDuffColorFilter(tint, PorterDuff.Mode.SRC_IN)
                themeColorFilterColor = tint
            }
            paint.colorFilter = themeColorFilter
        }

        val inset = if (shape == Shape.CIRCLE || shape == Shape.SQUARE) 1.65f else 0.85f
        val margin = (inputControlsView.snappingSize * inset * scale).toInt()
        val halfSize = ((minOf(width, height) - margin) * 0.5f).toInt()
        val source = Rect(0, 0, icon.width, icon.height)
        val destination = Rect((cx - halfSize).toInt(), (cy - halfSize).toInt(), (cx + halfSize).toInt(), (cy + halfSize).toInt())
        canvas.drawBitmap(icon, source, destination, paint)
        paint.colorFilter = null
        paint.alpha = 255
    }

    private fun keepButtonPressedAfterMinTime(): Boolean {
        val binding = getBindingAt(0)
        return !isToggleSwitch && !isTouchThroughEnabled &&
            (binding == Binding.GAMEPAD_BUTTON_L3 || binding == Binding.GAMEPAD_BUTTON_R3)
    }

    private fun setButtonBindingsActive(active: Boolean) {
        for (binding in bindings) {
            if (binding != Binding.NONE) inputControlsView.handleInputEvent(binding, active)
        }
    }

    fun handleTouchDown(pointerId: Int, x: Float, y: Float): Boolean {
        if (currentPointerId != -1 || !containsPoint(x, y)) return false
        currentPointerId = pointerId
        invalidateSelf()
        when (type) {
            Type.BUTTON -> {
                if (isMouseMoveMode) {
                    inputControlsView.touchpadView?.mouseMove(x, y, MotionEvent.ACTION_DOWN)
                } else {
                    if (keepButtonPressedAfterMinTime()) touchTime = System.currentTimeMillis()
                    if (!isToggleSwitch || !isSelected) setButtonBindingsActive(true)
                }
            }
            Type.RANGE_BUTTON -> checkNotNull(scroller).handleTouchDown(x, y)
            Type.STICK, Type.D_PAD, Type.TRACKPAD -> {
                if (type == Type.TRACKPAD) {
                    setCurrentPosition(x, y)
                    trackpadMotion.begin(SystemClock.uptimeMillis())
                    resetTrackpadVelocity()
                }
                invalidateSelf()
                return handleTouchMove(pointerId, x, y)
            }
        }
        invalidateSelf()
        return true
    }

    private fun setCurrentPosition(x: Float, y: Float) {
        val position = currentPosition ?: PointF().also { currentPosition = it }
        position.set(x, y)
    }

    private fun screenDensity(): Float = inputControlsView.resources.displayMetrics.density

    private fun resetTrackpadVelocity() {
        trackpadState[0] = 0f
        trackpadState[1] = 0f
        trackpadLastMoveMs = 0L
    }

    private fun scheduleTrackpadTick() {
        if (trackpadTickScheduled) return
        trackpadTickScheduled = true
        trackpadLastTickMs = SystemClock.uptimeMillis()
        inputControlsView.postOnAnimation(trackpadTick)
    }

    // Decay the velocity between move events while the finger stays on the trackpad.
    private fun onTrackpadStickTick() {
        trackpadTickScheduled = false
        if (currentPointerId == -1 || type != Type.TRACKPAD) return
        val firstBinding = getBindingAt(0)
        if (!firstBinding.isGamepad) return
        val now = SystemClock.uptimeMillis()
        val dt = (now - trackpadLastTickMs) / 1000f
        trackpadLastTickMs = now
        if ((now - trackpadLastMoveMs) / 1000f > TRACKPAD_STILL_S) {
            NativeInput.trackpad(trackpadState, 0f, 0f, dt, 1f, TRACKPAD_FULL_SPEED_DP, true)
            inputControlsView.handleStickInput(firstBinding, trackpadState[2], trackpadState[3])
            if (trackpadState[0] == 0f && trackpadState[1] == 0f) return
        }
        trackpadTickScheduled = true
        inputControlsView.postOnAnimation(trackpadTick)
    }

    /** Sends two signed components through the bindings for their corresponding directions. */
    private fun applyMouseMoveBindings(x: Float, y: Float) {
        var outX = 0f
        var outY = 0f
        if (x != 0f) {
            val binding = getBindingAt(if (x > 0) 1 else 3)
            if (binding.isMouseMove) {
                outX += InputControlsView.mouseDirectionX(binding) * abs(x)
                outY += InputControlsView.mouseDirectionY(binding) * abs(x)
            }
        }
        if (y != 0f) {
            val binding = getBindingAt(if (y > 0) 2 else 0)
            if (binding.isMouseMove) {
                outX += InputControlsView.mouseDirectionX(binding) * abs(y)
                outY += InputControlsView.mouseDirectionY(binding) * abs(y)
            }
        }
        inputControlsView.setStickMouse(this, Mathf.clamp(outX, -1f, 1f), Mathf.clamp(outY, -1f, 1f))
    }

    private fun usesNativeGamepadDPad(): Boolean =
        type == Type.D_PAD &&
            getBindingAt(0) == Binding.GAMEPAD_DPAD_UP &&
            getBindingAt(1) == Binding.GAMEPAD_DPAD_RIGHT &&
            getBindingAt(2) == Binding.GAMEPAD_DPAD_DOWN &&
            getBindingAt(3) == Binding.GAMEPAD_DPAD_LEFT

    private fun directions(mask: Int): BooleanArray {
        for (index in directionScratch.indices) directionScratch[index] = mask and (1 shl index) != 0
        return directionScratch
    }

    fun handleTouchMove(pointerId: Int, x: Float, y: Float): Boolean {
        if (pointerId != currentPointerId) return false
        when (type) {
            Type.BUTTON -> {
                if (!isMouseMoveMode) return false
                inputControlsView.touchpadView?.mouseMove(x, y, MotionEvent.ACTION_MOVE)
            }
            Type.RANGE_BUTTON -> {
                checkNotNull(scroller).handleTouchMove(x, y)
                invalidateSelf()
            }
            Type.STICK -> moveStick(x, y)
            Type.TRACKPAD -> moveTrackpad(x, y)
            Type.D_PAD -> moveDPad(x, y)
        }
        return true
    }

    private fun moveStick(x: Float, y: Float) {
        val box = boundingBox
        val radius = box.width() * 0.5f
        val dynamic = isDynamicStick && !inputControlsView.isEditMode
        if (dynamic) stepAnchor(x, y, radius, false)
        val cx = stickCenterX(box)
        val cy = stickCenterY(box)
        val firstBinding = getBindingAt(0)
        val mask = NativeInput.stick(
            stickOutput, x - cx, y - cy, radius, STICK_DEAD_ZONE,
            STICK_SENSITIVITY, STICK_CROSS_ZONE, InputControlsView.STICK_MOUSE_CURVE,
            firstBinding.isGamepad
        )
        val visualX = cx + stickOutput[4] * radius
        val visualY = cy + stickOutput[5] * radius
        val previous = currentPosition
        val redraw = previous == null || abs(previous.x - visualX) >= 0.5f ||
            abs(previous.y - visualY) >= 0.5f || dynamic
        if (redraw) setCurrentPosition(visualX, visualY)

        if (firstBinding.isGamepad) {
            inputControlsView.handleStickInput(firstBinding, stickOutput[0], stickOutput[1])
            states.fill(true, 0, 4)
        } else {
            // Mouse movement uses the raw two-dimensional deflection before key-axis snapping.
            applyMouseMoveBindings(stickOutput[0], stickOutput[1])
            val directionStates = directions(mask)
            for (index in directionStates.indices) {
                val binding = getBindingAt(index)
                if (binding.isMouseMove) continue
                val value = stickOutput[if (index == 1 || index == 3) 2 else 3]
                val state = directionStates[index]
                if (state != states[index] || (state && binding.isGamepad)) {
                    inputControlsView.handleInputEvent(binding, state, value)
                }
                states[index] = state
            }
        }
        if (redraw) invalidateSelf()
    }

    private fun moveTrackpad(x: Float, y: Float) {
        val touchpad = inputControlsView.touchpadView ?: return
        val previous = currentPosition ?: PointF().also { currentPosition = it }
        touchpad.computeDeltaPoint(previous.x, previous.y, x, y, deltaPoint)
        val deltaX = deltaPoint[0]
        val deltaY = deltaPoint[1]
        val rawDx = x - previous.x
        val rawDy = y - previous.y
        previous.set(x, y)

        val firstBinding = getBindingAt(0)
        if (firstBinding.isGamepad) {
            val now = SystemClock.uptimeMillis()
            val dt = if (trackpadLastMoveMs == 0L) 1f / 60f else (now - trackpadLastMoveMs) / 1000f
            trackpadLastMoveMs = now
            NativeInput.trackpad(trackpadState, rawDx, rawDy, dt, screenDensity(), TRACKPAD_FULL_SPEED_DP, false)
            inputControlsView.handleStickInput(firstBinding, trackpadState[2], trackpadState[3])
            scheduleTrackpadTick()
            states.fill(true, 0, 4)
            return
        }

        val directionStates = directions(NativeInput.directions(deltaX, deltaY, TRACKPAD_MIN_SPEED, 0))
        var cursorX = 0f
        var cursorY = 0f
        for (index in directionStates.indices) {
            val value = if (index == 1 || index == 3) deltaX else deltaY
            when (val binding = getBindingAt(index)) {
                Binding.MOUSE_MOVE_LEFT, Binding.MOUSE_MOVE_RIGHT -> cursorX = value * touchpad.sensitivity
                Binding.MOUSE_MOVE_UP, Binding.MOUSE_MOVE_DOWN -> cursorY = value * touchpad.sensitivity
                else -> {
                    inputControlsView.handleInputEvent(binding, directionStates[index], value)
                    states[index] = directionStates[index]
                }
            }
        }
        trackpadMotion.add(cursorX, cursorY, rawDx, rawDy, SystemClock.uptimeMillis(), screenDensity())
        val cursorDx = trackpadMotion.x()
        val cursorDy = trackpadMotion.y()
        if (cursorDx == 0 && cursorDy == 0) return
        val server = inputControlsView.xServer ?: return
        if (server.isRelativeMouseMovement) {
            server.winHandler?.mouseEvent(MouseEventFlags.MOVE, cursorDx.toFloat(), cursorDy.toFloat(), 0)
        } else {
            server.injectPointerMoveDelta(cursorDx, cursorDy)
        }
    }

    private fun moveDPad(x: Float, y: Float) {
        val box = boundingBox
        val radius = box.width() * 0.5f
        val nativePad = usesNativeGamepadDPad()
        var held = 0
        if (nativePad) {
            for (index in directionScratch.indices) {
                if (states[index]) held = held or (1 shl index)
            }
        }
        val directionStates = directions(
            NativeInput.dpad(stickOutput, x - box.left - radius, y - box.top - radius, radius, DPAD_DEAD_ZONE, held)
        )
        val hadDirection = directionStates.indices.any { states[it] }
        val newDirection = directionStates.indices.any { directionStates[it] && !states[it] }
        val changed = directionStates.indices.any { directionStates[it] != states[it] }
        if (nativePad) {
            if (!changed) return
            inputControlsView.handleDPadInput(directionStates[0], directionStates[1], directionStates[2], directionStates[3])
            directionStates.copyInto(states)
        } else {
            val deltaX = stickOutput[0]
            val deltaY = stickOutput[1]
            applyMouseMoveBindings(
                if (directionStates[1] || directionStates[3]) deltaX else 0f,
                if (directionStates[0] || directionStates[2]) deltaY else 0f
            )
            for (index in directionStates.indices) {
                val binding = getBindingAt(index)
                val state = directionStates[index]
                if (!binding.isMouseMove) {
                    val value = if (index == 1 || index == 3) deltaX else deltaY
                    inputControlsView.handleInputEvent(binding, state, value)
                }
                states[index] = state
            }
        }
        if (newDirection) {
            inputControlsView.playTouchHaptic(if (hadDirection) TouchHaptics.TICK else TouchHaptics.PRESS)
        }
        if (changed) invalidateSelf()
    }

    fun handleTouchUp(pointerId: Int): Boolean = finishTouch(pointerId, false)

    fun cancelTouch() {
        if (currentPointerId != -1) finishTouch(currentPointerId, true)
    }

    fun resetInput() {
        cancelTouch()
        if (type == Type.RANGE_BUTTON) checkNotNull(scroller).cancelTouch()
        if (type == Type.BUTTON && isSelected) {
            setButtonBindingsActive(false)
            isSelected = false
            invalidateSelf()
        }
    }

    private fun finishTouch(pointerId: Int, cancelled: Boolean): Boolean {
        if (pointerId != currentPointerId) return false
        if (type == Type.BUTTON) finishButtonTouch(cancelled) else finishDirectionalTouch(cancelled)
        currentPointerId = -1
        invalidateSelf()
        return true
    }

    private fun finishButtonTouch(cancelled: Boolean) {
        val pressedAt = touchTime
        when {
            isMouseMoveMode -> {
                val action = if (cancelled) MotionEvent.ACTION_CANCEL else MotionEvent.ACTION_UP
                inputControlsView.touchpadView?.mouseMove(0f, 0f, action)
                invalidateSelf()
            }
            cancelled -> {
                if (!isSelected) setButtonBindingsActive(false)
                touchTime = null
            }
            keepButtonPressedAfterMinTime() && pressedAt != null -> {
                isSelected = System.currentTimeMillis() - pressedAt > BUTTON_MIN_TIME_TO_KEEP_PRESSED
                if (!isSelected) setButtonBindingsActive(false)
                touchTime = null
                invalidateSelf()
            }
            !isToggleSwitch || isSelected -> setButtonBindingsActive(false)
        }
        if (!cancelled && !isMouseMoveMode && isToggleSwitch) {
            isSelected = !isSelected
            invalidateSelf()
        }
    }

    private fun finishDirectionalTouch(cancelled: Boolean) {
        if (type == Type.TRACKPAD) {
            inputControlsView.removeCallbacks(trackpadTick)
            trackpadTickScheduled = false
            resetTrackpadVelocity()
        }
        val firstBinding = getBindingAt(0)
        when {
            (type == Type.STICK || type == Type.TRACKPAD) && firstBinding.isGamepad -> {
                inputControlsView.handleStickInput(firstBinding, 0f, 0f)
                states.fill(false)
            }
            usesNativeGamepadDPad() -> {
                inputControlsView.handleDPadInput(false, false, false, false)
                states.fill(false)
            }
            else -> {
                for (index in states.indices) {
                    val binding = getBindingAt(index)
                    if (states[index] && !binding.isMouseMove) inputControlsView.handleInputEvent(binding, false)
                    states[index] = false
                }
                if (type == Type.STICK || type == Type.D_PAD) inputControlsView.setStickMouse(this, 0f, 0f)
            }
        }
        when (type) {
            Type.RANGE_BUTTON -> {
                val scroller = checkNotNull(scroller)
                if (cancelled) scroller.cancelTouch() else scroller.handleTouchUp()
            }
            Type.STICK -> {
                anchorActive = false
                if (anchorTickScheduled) {
                    inputControlsView.removeCallbacks(anchorTick)
                    anchorTickScheduled = false
                }
                invalidateSelf()
            }
            else -> Unit
        }
        currentPosition = null
    }

    companion object {
        const val STICK_DEAD_ZONE = 0.15f
        const val DPAD_DEAD_ZONE = 0.3f
        const val STICK_SENSITIVITY = 2f
        const val STICK_CROSS_ZONE = 0.3f
        const val TRACKPAD_MIN_SPEED = 0.8f
        const val BUTTON_MIN_TIME_TO_KEEP_PRESSED: Short = 300
        const val TRACKPAD_FULL_SPEED_DP = 300f
        const val DEFAULT_ZONE_SCALE = 3f
        const val MIN_ZONE_SCALE = 1.5f
        const val MAX_ZONE_SCALE = 5f
        const val DEFAULT_FOLLOW_SPEED = 0.5f

        private const val TRACKPAD_STILL_S = 0.03f
        private const val DARK_SURFACE = 0xff2d2f31.toInt()
        private const val PRESSED_SURFACE = 0xffc6c9cc.toInt()
        private const val SOFT_OUTLINE = 0xffb8b5b0.toInt()
        private const val INNER_HIGHLIGHT = 0xffdcdde0.toInt()
        private const val PRESSED_HALO = 0xffe6e3de.toInt()
        private const val STICK_THUMB_OUTLINE = 0xffe2dcd2.toInt()
        private const val DEFAULT_ACCENT = -1
        private const val OPAQUE_ALPHA = 0xff000000.toInt()
        private const val SOFT_SURFACE_ALPHA = 36
        private const val SOFT_OUTLINE_ALPHA = 72
        private const val SOFT_PRESSED_SURFACE_ALPHA = 28
        private const val SOFT_PRESSED_OUTLINE_ALPHA = 100
        private const val SOFT_OUTLINE_WIDTH_SCALE = 0.70f
        private const val INNER_HIGHLIGHT_ALPHA = 24
        private const val PRESSED_INNER_HIGHLIGHT_ALPHA = 55
        private const val SOFT_PRESSED_HALO_ALPHA = 8
        private const val PRESSED_HALO_SIGMA_RATIO = 0.16f
        private const val STICK_THUMB_ALPHA = 88
        private const val STICK_THUMB_OUTLINE_ALPHA = 68
        private const val STICK_HELD_BASE_HIGHLIGHT_ALPHA = 41
        private const val STICK_HELD_THUMB_HIGHLIGHT_ALPHA = 14
        private const val STICK_THUMB_RADIUS_RATIO = 0.54f
        private val LABEL_TYPEFACE = Typeface.create("sans-serif", Typeface.BOLD)

        private fun withRawAlpha(color: Int, alpha: Int): Int =
            (color and 0x00ffffff) or (alpha shl 24)

        private fun tintSurface(base: Int, accent: Int, strength: Float): Int {
            val opaque = accent or OPAQUE_ALPHA
            return if (opaque == DEFAULT_ACCENT) base else ColorUtils.blendARGB(base, opaque, strength)
        }

        private fun tintSurface(base: Int, accent: Int, fill: Int, strength: Float): Int =
            if (fill == 0) tintSurface(base, accent, strength)
            else ColorUtils.blendARGB(base, fill or OPAQUE_ALPHA, strength)

        @JvmStatic
        fun defaultAppearanceColor(layer: Layer, symbol: Int, fill: Int): Int {
            val accent = if (symbol != 0) symbol else DEFAULT_ACCENT
            return when (layer) {
                Layer.FILL -> withRawAlpha(if (fill != 0) fill else DARK_SURFACE, SOFT_SURFACE_ALPHA)
                Layer.SYMBOL, Layer.PRESSED_SYMBOL -> accent
                Layer.OUTLINE -> withRawAlpha(tintSurface(SOFT_OUTLINE, accent, fill, 0.55f), SOFT_OUTLINE_ALPHA)
                Layer.PRESSED_FILL -> withRawAlpha(tintSurface(PRESSED_SURFACE, accent, fill, 0.35f), SOFT_PRESSED_SURFACE_ALPHA)
                Layer.PRESSED_OUTLINE -> withRawAlpha(tintSurface(SOFT_OUTLINE, accent, fill, 0.55f), SOFT_PRESSED_OUTLINE_ALPHA)
                Layer.STICK_CAP, Layer.HELD_STICK_CAP -> withRawAlpha(tintSurface(DEFAULT_ACCENT, accent, 0.35f), STICK_THUMB_ALPHA)
                Layer.STICK_CAP_OUTLINE, Layer.HELD_STICK_CAP_OUTLINE ->
                    withRawAlpha(tintSurface(STICK_THUMB_OUTLINE, accent, 0.55f), STICK_THUMB_OUTLINE_ALPHA)
            }
        }

        private fun rangeText(range: Range, index: Int): String = when (range) {
            Range.FROM_A_TO_Z -> ('A' + index).toString()
            Range.FROM_0_TO_9 -> ((index + 1) % 10).toString()
            Range.FROM_F1_TO_F12 -> "F${index + 1}"
            Range.FROM_NP0_TO_NP9 -> "NP${(index + 1) % 10}"
        }

        private fun rangeBinding(range: Range, index: Int): Binding = Binding.valueOf(
            when (range) {
                Range.FROM_A_TO_Z -> "KEY_${'A' + index}"
                Range.FROM_0_TO_9 -> "KEY_${(index + 1) % 10}"
                Range.FROM_F1_TO_F12 -> "KEY_F${index + 1}"
                Range.FROM_NP0_TO_NP9 -> "KEY_KP_${(index + 1) % 10}"
            }
        )
    }
}
