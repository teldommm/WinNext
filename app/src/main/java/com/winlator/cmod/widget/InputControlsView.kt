package com.winlator.cmod.widget

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import android.graphics.Rect
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.util.ArrayMap
import android.util.Log
import android.util.SparseArray
import android.view.Choreographer
import android.view.HapticFeedbackConstants
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.PointerIcon
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import androidx.preference.PreferenceManager
import com.winlator.cmod.R
import com.winlator.cmod.inputcontrols.Binding
import com.winlator.cmod.inputcontrols.ControlAppearance
import com.winlator.cmod.inputcontrols.ControlElement
import com.winlator.cmod.inputcontrols.ControlsProfile
import com.winlator.cmod.inputcontrols.ExternalController
import com.winlator.cmod.inputcontrols.ExternalControllerBinding
import com.winlator.cmod.inputcontrols.GamepadState
import com.winlator.cmod.math.Mathf
import com.winlator.cmod.math.NativeInput
import com.winlator.cmod.ui.inputcontrols.EditorCanvasColors
import com.winlator.cmod.winhandler.MouseEventFlags
import com.winlator.cmod.xserver.Pointer
import com.winlator.cmod.xserver.XServer
import java.io.File
import java.io.IOException
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

class InputControlsView(context: Context) : View(context) {

    interface EditorListener {
        fun onSelectionChanged(element: ControlElement?)
        fun onElementsChanged()
        fun onUndoAvailabilityChanged(available: Boolean)
        fun onElementGestureChanged(active: Boolean)
    }

    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.FILTER_BITMAP_FLAG)
    val path = Path()
    var isEditMode = false
        set(value) {
            if (value && !field) releaseStaleElements()
            field = value
            if (value) {
                canvasColors = EditorCanvasColors.resolve(context)
                touchSlop = ViewConfiguration.get(context).scaledTouchSlop
            }
        }
    var isShowTouchscreenControls = true
        set(value) {
            field = value
            runOnUi(::resetAutoHide)
        }
    var overlayOpacity = DEFAULT_OVERLAY_OPACITY
    var snappingSize = 0
        private set
    var selectedElement: ControlElement? = null
        private set
    var touchpadView: TouchpadView? = null
    var xServer: XServer? = null
    val isAppearancePreview: Boolean get() = isEditMode && appearancePreview
    val maxWidth: Int get() = if (snappingSize > 0) Mathf.roundTo(width.toFloat(), snappingSize.toFloat()).toInt() else width
    val maxHeight: Int get() = if (snappingSize > 0) Mathf.roundTo(height.toFloat(), snappingSize.toFloat()).toInt() else height

    private val preferences = PreferenceManager.getDefaultSharedPreferences(context)
    private var editorListener: EditorListener? = null
    private var editorOverlayMode = false
    private var canvasColors: EditorCanvasColors? = null
    private var readyToDraw = false
    private val zoneDash = DashPathEffect(floatArrayOf(12f, 10f), 0f)
    private val cursor = Point()
    private var cursorX = 0f
    private var cursorY = 0f
    private var moveCursor = false
    private var offsetX = 0f
    private var offsetY = 0f
    private var touchSlop = 0
    private var activeEditPointerId = -1
    private var downTouchX = 0f
    private var downTouchY = 0f
    private var draggingElement = false
    private var dragStartX = 0
    private var dragStartY = 0
    private var guideLineX = Float.NaN
    private var guideLineY = Float.NaN
    private var elementSettleAnimator: ValueAnimator? = null
    private var cursorAnimator: ValueAnimator? = null
    private var undoAction: (() -> Unit)? = null
    private var pinching = false
    private var gestureConsumed = false
    private var pinchPointerId = -1
    private var pinchStartDistance = 0f
    private var pinchStartScale = 0f
    private var elementGestureActive = false

    private var appearancePreview = false
    private var appearancePreviewPressed = false
    private var appearancePreviewProfile = false
    private var appearanceDraftLayer: ControlAppearance.Layer? = null
    private var appearanceDraftColor: Int? = null
    private val icons = SparseArray<Bitmap>()
    private var touchHaptics: TouchHaptics? = null
    private var touchHapticsEnabled = false

    private val mouseSources = ArrayList<Any>()
    private var mouseRuntime = 0L
    private val mouseMoveLock = Any()
    private var mouseMoveThread: HandlerThread? = null
    private var mouseMoveHandler: Handler? = null
    private var mouseMoveRunning = false
    private val mouseMoveFrame = Choreographer.FrameCallback(::onMouseMoveFrame)
    private val startMouseFrames = Runnable {
        synchronized(mouseMoveLock) {
            if (isMouseLooper()) Choreographer.getInstance().postFrameCallback(mouseMoveFrame)
        }
    }

    private val joystickAxisSides = HashMap<String, ByteArray>()
    private val triggerBindingPressed = HashMap<String, BooleanArray>()
    private val joystickValues = FloatArray(JOYSTICK_AXES.size)
    private val heldBindings = ArrayMap<ExternalController, SparseArray<Binding>>()

    private var touchRouter = 0L
    private var layoutCount = -1
    private var layoutWidth = 0
    private var layoutHeight = 0
    private var touchLayout = FloatArray(LAYOUT_FIELDS)
    private val touchPoints = FloatArray(MAX_TOUCH_POINTERS * 3)
    private var touchRoutes = IntArray(ROUTE_HEADER)

    private val autoHideHandler = Handler(Looper.getMainLooper())
    private val concealRunnable = Runnable(::conceal)
    private var autoHideEnabled = false
    private var concealed = false
    private var swallowingWakeGesture = false

    @get:Synchronized
    @set:Synchronized
    var profile: ControlsProfile? = null
        set(value) {
            if (value !== field) {
                resetTouchRouting()
                field?.elements?.forEach { element ->
                    if (isEditMode) element.cancelTouch() else element.resetInput()
                }
            }
            val previousSelection = selectedElement
            if (isEditMode) {
                finishPendingAnimations()
                updateUndo(null)
                guideLineX = Float.NaN
                guideLineY = Float.NaN
            }
            field = value
            deselectAllElements()
            clearStickMouseSources()
            if (isEditMode) {
                invalidate()
                if (previousSelection != null) editorListener?.onSelectionChanged(null)
            } else {
                runOnUi(::resetAutoHide)
            }
        }

    init {
        isClickable = true
        isFocusable = true
        isFocusableInTouchMode = true
        requestFocus()
        setBackgroundColor(0)
        pointerIcon = PointerIcon.load(resources, R.drawable.hidden_pointer_arrow)
        layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
        )
    }

    fun setEditorOverlayMode(overlayMode: Boolean) {
        editorOverlayMode = overlayMode
        invalidate()
    }

    fun setEditorListener(listener: EditorListener?) {
        editorListener = listener
    }

    fun setAppearancePreview(enabled: Boolean, pressed: Boolean, entireProfile: Boolean, opacity: Float) {
        appearancePreview = enabled
        appearancePreviewPressed = pressed
        appearancePreviewProfile = entireProfile
        overlayOpacity = if (enabled) opacity else 1f
        if (!enabled) {
            appearanceDraftLayer = null
            appearanceDraftColor = null
        }
        invalidate()
    }

    fun isAppearancePreviewPressed(element: ControlElement): Boolean =
        isAppearancePreview && appearancePreviewPressed && (appearancePreviewProfile || element === selectedElement)

    fun setAppearanceDraft(layer: ControlAppearance.Layer?, color: Int?) {
        appearanceDraftLayer = layer
        appearanceDraftColor = color
        invalidate()
    }

    fun getAppearanceDraft(element: ControlElement, layer: ControlAppearance.Layer, profileScope: Boolean): Int? {
        if (!isAppearancePreview || layer != appearanceDraftLayer || profileScope != appearancePreviewProfile) {
            return null
        }
        return if (profileScope || element === selectedElement) appearanceDraftColor else null
    }

    fun invalidateElement(rect: Rect?) {
        if (rect == null) invalidate() else invalidate(rect.left, rect.top, rect.right, rect.bottom)
    }

    @Synchronized
    override fun onDraw(canvas: Canvas) {
        readyToDraw = width > 0 && height > 0
        if (!readyToDraw) return
        snappingSize = (width / 100).coerceAtLeast(1)

        if (isEditMode) {
            if (!isAppearancePreview) {
                drawGrid(canvas)
                drawCursor(canvas)
            } else if (!editorOverlayMode) {
                canvas.drawColor(editorColors().background)
            }
        }

        val activeProfile = profile
        if (activeProfile != null && isShowTouchscreenControls) {
            if (!activeProfile.isElementsLoaded) activeProfile.loadElements(this)
            if (isEditMode && !isAppearancePreview) drawDynamicZones(canvas, activeProfile)
            for (element in activeProfile.elements) element.draw(canvas)
        }
        if (isEditMode && !isAppearancePreview) drawGuides(canvas)
        super.onDraw(canvas)
    }

    private fun editorColors(): EditorCanvasColors = canvasColors ?: EditorCanvasColors.resolve(context)

    private fun drawGrid(canvas: Canvas) {
        val colors = editorColors()
        paint.style = Paint.Style.FILL
        paint.strokeWidth = snappingSize * 0.0625f
        canvas.drawColor(if (editorOverlayMode) OVERLAY_SCRIM else colors.background)
        paint.isAntiAlias = false
        paint.color = if (editorOverlayMode) OVERLAY_GRID_LINE else colors.gridLine

        val gridWidth = maxWidth.toFloat()
        val gridHeight = maxHeight.toFloat()
        for (i in 0..maxWidth step snappingSize) canvas.drawLine(i.toFloat(), 0f, i.toFloat(), gridHeight, paint)
        for (i in 0..maxHeight step snappingSize) canvas.drawLine(0f, i.toFloat(), gridWidth, i.toFloat(), paint)

        val cx = Mathf.roundTo(gridWidth * 0.5f, snappingSize.toFloat())
        val cy = Mathf.roundTo(gridHeight * 0.5f, snappingSize.toFloat())
        paint.color = if (editorOverlayMode) OVERLAY_GRID_CENTER else colors.gridCenter
        for (i in 0 until maxHeight step snappingSize * 2) {
            canvas.drawLine(cx, i.toFloat(), cx, (i + snappingSize).toFloat(), paint)
        }
        for (i in 0 until maxWidth step snappingSize * 2) {
            canvas.drawLine(i.toFloat(), cy, (i + snappingSize).toFloat(), cy, paint)
        }
        paint.isAntiAlias = true
    }

    private fun drawCursor(canvas: Canvas) {
        paint.style = Paint.Style.FILL
        paint.strokeWidth = snappingSize * 0.0625f
        paint.color = editorColors().cursor
        paint.isAntiAlias = false
        canvas.drawLine(0f, cursorY, maxWidth.toFloat(), cursorY, paint)
        canvas.drawLine(cursorX, 0f, cursorX, maxHeight.toFloat(), paint)
        paint.isAntiAlias = true
    }

    private fun drawDynamicZones(canvas: Canvas, activeProfile: ControlsProfile) {
        val guide = editorColors().guide and 0x00FFFFFF
        for (element in activeProfile.elements) {
            if (!element.isDynamicStick) continue
            val zone = element.dynamicZone
            val selected = element === selectedElement

            paint.pathEffect = null
            paint.style = Paint.Style.FILL
            paint.color = guide or ((if (selected) 0x22 else 0x10) shl 24)
            canvas.drawRect(zone, paint)

            paint.style = Paint.Style.STROKE
            paint.strokeWidth = maxOf(2f, snappingSize * 0.1f)
            paint.color = guide or ((if (selected) 0xCC else 0x66) shl 24)
            paint.pathEffect = zoneDash
            canvas.drawRect(zone, paint)
        }
        paint.pathEffect = null
        paint.style = Paint.Style.FILL
    }

    private fun drawGuides(canvas: Canvas) {
        if (guideLineX.isNaN() && guideLineY.isNaN()) return
        paint.style = Paint.Style.FILL
        paint.strokeWidth = maxOf(2f, snappingSize * 0.125f)
        paint.color = editorColors().guide
        if (!guideLineX.isNaN()) canvas.drawLine(guideLineX, 0f, guideLineX, height.toFloat(), paint)
        if (!guideLineY.isNaN()) canvas.drawLine(0f, guideLineY, width.toFloat(), guideLineY, paint)
    }

    @Synchronized
    fun addElement(): Boolean {
        val editedProfile = profile ?: return false
        if (!isEditMode) return false
        finishPendingAnimations()
        val element = ControlElement(this)
        element.setX(cursor.x)
        element.setY(cursor.y)
        keepInside(element)
        editedProfile.addElement(element)
        editedProfile.save()
        selectElement(element)
        updateUndo { removeWithoutUndo(editedProfile, element) }
        notifyElementsChanged()
        return true
    }

    @Synchronized
    fun removeElement(): Boolean {
        val editedProfile = profile ?: return false
        val removed = selectedElement ?: return false
        if (!isEditMode) return false
        finishPendingAnimations()
        val index = editedProfile.elements.indexOf(removed)
        editedProfile.removeElement(removed)
        selectElement(null)
        editedProfile.save()
        updateUndo {
            editedProfile.addElementAt(index, removed)
            editedProfile.save()
            selectElement(removed)
            notifyElementsChanged()
        }
        return true
    }

    @Synchronized
    fun duplicateElement(): Boolean {
        val editedProfile = profile ?: return false
        val original = selectedElement ?: return false
        if (!isEditMode || snappingSize <= 0) return false
        finishPendingAnimations()
        val copy = ControlsProfile.elementFromJSON(original.toJSONObject(), this) ?: return false
        val step = snappingSize * 4
        copy.setX((original.x + step).coerceIn(0, maxWidth))
        copy.setY((original.y + step).coerceIn(0, maxHeight))
        keepInside(copy)
        editedProfile.addElement(copy)
        editedProfile.save()
        selectElement(copy)
        updateUndo { removeWithoutUndo(editedProfile, copy) }
        notifyElementsChanged()
        return true
    }

    @Synchronized
    fun undo(): Boolean {
        if (!isEditMode || undoAction == null) return false
        finishPendingAnimations()
        val action = undoAction ?: return false
        updateUndo(null)
        action()
        invalidate()
        return true
    }

    @Synchronized
    fun recordElementSnapshot(element: ControlElement?) {
        val editedProfile = profile ?: return
        val snapshot = element?.toJSONObject() ?: return
        val x = element.x.toInt()
        val y = element.y.toInt()
        updateUndo {
            val index = editedProfile.elements.indexOf(element)
            if (index >= 0) {
                ControlsProfile.elementFromJSON(snapshot, this)?.let { restored ->
                    restored.setX(x)
                    restored.setY(y)
                    editedProfile.removeElement(element)
                    editedProfile.addElementAt(index, restored)
                    editedProfile.save()
                    selectElement(restored)
                    notifyElementsChanged()
                }
            }
        }
    }

    @Synchronized
    fun recordProfileAppearanceSnapshot() {
        val edited = profile ?: return
        val appearance = edited.appearance
        val symbol = edited.themeColor
        val fill = edited.fillColor
        updateUndo {
            edited.appearance = appearance
            edited.themeColor = symbol
            edited.fillColor = fill
            edited.save()
            notifyElementsChanged()
        }
    }

    private fun removeWithoutUndo(editedProfile: ControlsProfile, element: ControlElement) {
        editedProfile.removeElement(element)
        if (selectedElement === element) selectElement(null)
        editedProfile.save()
        notifyElementsChanged()
    }

    private fun updateUndo(action: (() -> Unit)?) {
        val availabilityChanged = (undoAction != null) != (action != null)
        undoAction = action
        if (availabilityChanged) editorListener?.onUndoAvailabilityChanged(action != null)
    }

    private fun notifyElementsChanged() {
        editorListener?.onElementsChanged()
    }

    private fun boundsWidth(): Float = minOf(width, maxWidth).toFloat()
    private fun boundsHeight(): Float = minOf(height, maxHeight).toFloat()

    private fun clampAxisToGrid(value: Float, half: Float, extent: Float): Float {
        val hi = extent - half
        if (half > hi) return extent * 0.5f
        val gridLo = ceil(half / snappingSize) * snappingSize
        val gridHi = floor(hi / snappingSize) * snappingSize
        return if (gridLo <= gridHi) value.coerceIn(gridLo, gridHi) else value.coerceIn(half, hi)
    }

    fun keepInside(element: ControlElement?) {
        if (element == null || width <= 0 || height <= 0) return
        val box = element.boundingBox
        val x = Math.round(clampAxis(element.x.toFloat(), box.width() * 0.5f, boundsWidth()))
        val y = Math.round(clampAxis(element.y.toFloat(), box.height() * 0.5f, boundsHeight()))
        if (x != element.x.toInt()) element.setX(x)
        if (y != element.y.toInt()) element.setY(y)
        invalidate()
    }

    @Synchronized
    private fun deselectAllElements() {
        selectedElement = null
        profile?.elements?.forEach { it.isSelected = false }
    }

    private fun selectElement(element: ControlElement?) {
        val previous = selectedElement
        deselectAllElements()
        selectedElement = element
        element?.isSelected = true
        invalidate()
        if (previous !== element) editorListener?.onSelectionChanged(element)
    }

    @Synchronized
    private fun intersectElement(x: Float, y: Float): ControlElement? =
        profile?.elements?.firstOrNull { it.containsPoint(x, y) }

    override fun onDetachedFromWindow() {
        releaseInputResources()
        super.onDetachedFromWindow()
    }

    fun releaseInputResources(): Thread? {
        if (isEditMode) releaseStaleElements() else releaseSessionInput(emptySet())
        if (touchRouter != 0L) NativeInput.closeTouch(touchRouter)
        touchRouter = 0L
        autoHideHandler.removeCallbacks(concealRunnable)
        return stopMouseMoveThread()
    }

    fun setStickMouse(source: Any, x: Float, y: Float) {
        updateMouse(source, x, y, 0L, 0f, 0f, 0f, 0f)
    }

    private fun updateMouse(source: Any, x: Float, y: Float, keys: Long, rx: Float, ry: Float, hx: Float, hy: Float) {
        synchronized(mouseMoveLock) {
            if (!isAttachedToWindow) return
            val existing = mouseSources.indexOf(source)
            val added = existing < 0
            if (added && keys == 0L && x == 0f && y == 0f) return
            if (mouseRuntime == 0L) {
                mouseRuntime = NativeInput.openMouse()
                if (mouseRuntime == 0L) throw OutOfMemoryError("Stick mouse")
            }
            val index = if (added) mouseSources.size else existing
            val active = NativeInput.mouseSource(
                mouseRuntime, index, x, y, keys, rx, ry, hx, hy, ControlElement.STICK_DEAD_ZONE, STICK_MOUSE_CURVE,
            )
            if (!active) {
                if (!added) mouseSources.removeAt(index)
                if (mouseSources.isEmpty()) return
            } else if (added) {
                mouseSources.add(source)
            }
            // Releasing an opposing source can restart a previously idle cursor.
            if (mouseMoveRunning) return
            val handler = mouseMoveHandler ?: HandlerThread("StickMouse", Process.THREAD_PRIORITY_DISPLAY).let { thread ->
                thread.start()
                mouseMoveThread = thread
                Handler(thread.looper).also { mouseMoveHandler = it }
            }
            mouseMoveRunning = handler.post(startMouseFrames)
        }
    }

    private fun isMouseLooper(): Boolean =
        mouseMoveHandler?.let { Looper.myLooper() === it.looper } == true

    private fun clearStickMouseSources() {
        synchronized(mouseMoveLock) {
            mouseSources.clear()
            if (mouseRuntime != 0L) NativeInput.closeMouse(mouseRuntime)
            mouseRuntime = 0L
        }
    }

    private fun stopMouseMoveThread(): Thread? = synchronized(mouseMoveLock) {
        clearStickMouseSources()
        val thread = mouseMoveThread
        thread?.quitSafely()
        mouseMoveThread = null
        mouseMoveHandler = null
        mouseMoveRunning = false
        thread
    }

    private fun onMouseMoveFrame(frameTimeNanos: Long) {
        val motion = synchronized(mouseMoveLock) {
            if (!isMouseLooper()) return
            val next = NativeInput.mouseFrame(mouseRuntime, frameTimeNanos, touchpadView?.sensitivity ?: 1f)
            if (next == Long.MIN_VALUE) {
                mouseMoveRunning = false
                return
            }
            Choreographer.getInstance().postFrameCallback(mouseMoveFrame)
            next
        }
        val server = xServer ?: return
        if (motion == 0L) return
        val dx = (motion shr 32).toInt()
        val dy = motion.toInt()
        if (server.isRelativeMouseMovement) {
            server.winHandler?.mouseEvent(MouseEventFlags.MOVE, dx.toFloat(), dy.toFloat(), 0)
        } else {
            server.injectPointerMoveDelta(dx, dy)
        }
    }

    private fun processJoystickInput(controller: ExternalController) {
        val state = controller.state
        val values = joystickValues
        values[0] = state.thumbLX
        values[1] = state.thumbLY
        values[2] = state.thumbRX
        values[3] = state.thumbRY
        values[4] = state.getDPadX().toFloat()
        values[5] = state.getDPadY().toFloat()

        // Bindings that move the mouse use the whole stick or hat vector.
        processJoystickMouse(controller, values)
        val sides = joystickAxisSides.getOrPut(controller.id) { ByteArray(JOYSTICK_AXES.size) }
        for (i in JOYSTICK_AXES.indices) {
            val value = values[i]
            val side = if (abs(value) > ControlElement.STICK_DEAD_ZONE) Mathf.sign(value) else 0
            val previous = sides[i]
            // A fast flick can move straight to the opposite side. Release the old binding first.
            if (previous != 0.toByte() && previous != side) {
                val binding = axisBinding(controller, JOYSTICK_AXES[i], previous)
                if (binding != null && !binding.isMouseMove) handleInputEvent(controller, binding, false, 0f, false)
            }
            if (side != 0.toByte()) {
                val binding = axisBinding(controller, JOYSTICK_AXES[i], side)
                if (binding != null && !binding.isMouseMove && (binding.isGamepad || previous != side)) {
                    handleInputEvent(controller, binding, true, value, false)
                }
            }
            sides[i] = side
        }

        // Digital triggers go through onKeyEvent. WinHandler publishes the merged state once.
        if (controller.hasAnalogTriggers()) {
            processTriggerInput(controller, state.triggerL, KeyEvent.KEYCODE_BUTTON_L2, 0)
            processTriggerInput(controller, state.triggerR, KeyEvent.KEYCODE_BUTTON_R2, 1)
        }
    }

    private fun processJoystickMouse(controller: ExternalController, values: FloatArray) {
        var keys = 0L
        for ((i, axis) in JOYSTICK_AXES.withIndex()) {
            val negative = direction(axisBinding(controller, axis, -1))
            val positive = direction(axisBinding(controller, axis, 1))
            keys = keys or ((negative or (positive shl 4)) shl (8 * i))
        }
        if (keys == 0L) setStickMouse(controller.id, 0f, 0f)
        else updateMouse(controller.id, values[0], values[1], keys, values[2], values[3], values[4], values[5])
    }

    private fun processTriggerInput(controller: ExternalController, value: Float, keyCode: Int, index: Int) {
        val controllerBinding = controller.getControllerBinding(keyCode) ?: return
        val binding = controllerBinding.binding
        val pressed = triggerBindingPressed.getOrPut(controller.id) { BooleanArray(TRIGGER_KEYS.size) }
        val isPressed = value > ControlElement.STICK_DEAD_ZONE
        if (binding.isMouseMove) {
            val magnitude = if (isPressed) value else 0f
            setStickMouse(controllerBinding, mouseDirectionX(binding) * magnitude, mouseDirectionY(binding) * magnitude)
        } else if (isPressed) {
            if (binding.isGamepad || !pressed[index]) handleInputEvent(controller, binding, true, value, false)
        } else if (pressed[index]) {
            handleInputEvent(controller, binding, false, 0f, false)
        }
        pressed[index] = isPressed
    }

    fun processExternalControllerMotion(controller: ExternalController) {
        if (isEditMode || controller.controllerBindingCount == 0) return
        if (profile?.getController(controller.deviceId) !== controller) return
        processJoystickInput(controller)
    }

    /** Release digital bindings even if the device disappears before ACTION_UP. */
    fun releaseExternalController(controller: ExternalController) {
        val held = heldBindings.remove(controller)
        if (held != null) {
            for (i in 0 until held.size()) handleInputEvent(controller, held.valueAt(i), false, 0f, false)
        }
        joystickAxisSides.remove(controller.id)?.forEachIndexed { index, side ->
            if (side != 0.toByte()) {
                val binding = axisBinding(controller, JOYSTICK_AXES[index], side)
                if (binding != null && !binding.isMouseMove) handleInputEvent(controller, binding, false, 0f, false)
            }
        }
        triggerBindingPressed.remove(controller.id)?.forEachIndexed { index, pressed ->
            if (pressed) {
                val controllerBinding = controller.getControllerBinding(TRIGGER_KEYS[index])
                if (controllerBinding != null) {
                    if (controllerBinding.binding.isMouseMove) setStickMouse(controllerBinding, 0f, 0f)
                    else handleInputEvent(controller, controllerBinding.binding, false, 0f, false)
                }
            }
        }
        setStickMouse(controller.id, 0f, 0f)
    }

    private fun routeTouch(event: MotionEvent, action: Int, elements: List<ControlElement>): Boolean {
        val count = if (action == MOVE) event.pointerCount else 1
        if (count > MAX_TOUCH_POINTERS) return false
        for (i in 0 until count) {
            val index = if (action == MOVE) i else event.actionIndex
            touchPoints[3 * i] = event.getPointerId(index).toFloat()
            touchPoints[3 * i + 1] = event.getX(index)
            touchPoints[3 * i + 2] = event.getY(index)
        }
        if (touchRouter == 0L) touchRouter = NativeInput.openTouch()
        if (touchRouter == 0L) return false
        val size = elements.size
        val refresh = action == PRESS || layoutCount != size || width != layoutWidth || height != layoutHeight
        if (refresh) {
            if (touchLayout.size < size * LAYOUT_FIELDS) touchLayout = FloatArray(size * LAYOUT_FIELDS)
            if (touchRoutes.size < size + ROUTE_HEADER) touchRoutes = IntArray(size + ROUTE_HEADER)
            for ((i, element) in elements.withIndex()) {
                val box = element.boundingBox
                val at = i * LAYOUT_FIELDS
                touchLayout[at] = box.left.toFloat()
                touchLayout[at + 1] = box.top.toFloat()
                touchLayout[at + 2] = box.right.toFloat()
                touchLayout[at + 3] = box.bottom.toFloat()
                touchLayout[at + 4] = if (element.isDynamicStick) element.zoneScale else 0f
                touchLayout[at + 5] = if (element.isSwipeEnabled) 1f else 0f
                touchLayout[at + 6] = element.currentPointerId.toFloat()
            }
            layoutCount = size
            layoutWidth = width
            layoutHeight = height
        }
        return NativeInput.routeTouch(
            touchRouter, action, if (refresh) touchLayout else null, size,
            touchPoints, count, touchRoutes, maxWidth, maxHeight,
        )
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        UnbufferedInput.onTouchEvent(this, event)
        if (!isEditMode && xServer?.isLocalInputEnabled == false) return true
        touchHapticsEnabled = preferences.getBoolean("touchscreen_haptics_enabled", false) && !isEditMode
        if (handleAutoHideTouch(event)) return true
        if (isEditMode) {
            if (readyToDraw) handleEditTouch(event)
        } else {
            profile?.let { handleGameTouch(event, it.elements) }
        }
        return true
    }

    private fun handleGameTouch(event: MotionEvent, elements: List<ControlElement>) {
        // A new gesture may reuse the ID of a pointer that never delivered its final event.
        val actionMasked = event.actionMasked
        if (actionMasked == MotionEvent.ACTION_DOWN || actionMasked == MotionEvent.ACTION_CANCEL) {
            releaseStaleElements()
        }
        if (actionMasked == MotionEvent.ACTION_CANCEL) {
            touchpadView?.onTouchEvent(event)
            return
        }

        val action = when (actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> PRESS
            MotionEvent.ACTION_MOVE -> MOVE
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> RELEASE
            else -> return
        }
        if (!routeTouch(event, action, elements)) {
            releaseStaleElements()
            touchpadView?.onTouchEvent(event)
            return
        }
        touchpadView?.setIgnoredPointerMask(touchRoutes[0])
        val pointerId = event.getPointerId(event.actionIndex)
        when (action) {
            PRESS -> if (!pressControls(event, elements, pointerId)) touchpadView?.onTouchEvent(event)
            MOVE -> moveControls(event, elements)
            RELEASE -> {
                touchpadView?.endButtonCameraDrag(pointerId)
                var handled = false
                for (i in 0 until touchRoutes[3]) {
                    handled = handled or elements[touchRoutes[4 + i]].handleTouchUp(pointerId)
                }
                if (!handled) touchpadView?.onTouchEvent(event)
            }
        }
    }

    private fun pressControls(event: MotionEvent, elements: List<ControlElement>, pointerId: Int): Boolean {
        val x = touchPoints[1]
        val y = touchPoints[2]
        var handled = false
        var hapticPlayed = false
        var touchThrough = false
        var relativeMouseButton = false
        for (i in 0 until touchRoutes[3]) {
            val index = touchRoutes[4 + i]
            val element = elements[index]
            if (index == touchRoutes[2]) {
                handled = handled or element.pressDynamicStick(pointerId, x, y)
                continue
            }
            if (!element.handleTouchDown(pointerId, x, y)) continue
            handled = true
            touchThrough = touchThrough || element.isTouchThroughEnabled
            relativeMouseButton = relativeMouseButton ||
                (element.type == ControlElement.Type.BUTTON && element.isMouseMoveMode)
            val haptic = element.touchDownHaptic
            if (!hapticPlayed && haptic != TouchHaptics.NONE) {
                playTouchHaptic(haptic)
                hapticPlayed = true
            }
        }
        if (touchThrough && !relativeMouseButton && !event.isFromSource(InputDevice.SOURCE_MOUSE)) {
            touchpadView?.beginButtonCameraDrag(pointerId, x, y)
        }
        return handled
    }

    private fun moveControls(event: MotionEvent, elements: List<ControlElement>) {
        var anyUnhandled = false
        var at = 1
        for (i in 0 until event.pointerCount) {
            val id = touchPoints[3 * i].toInt()
            val x = touchPoints[3 * i + 1]
            val y = touchPoints[3 * i + 2]
            val release = touchRoutes[at++]
            val press = touchRoutes[at++]
            val count = touchRoutes[at++]
            var taken = release >= 0
            if (taken) {
                elements[release].handleTouchUp(id)
                val target = elements[press]
                if (target.handleTouchDown(id, x, y)) playTouchHaptic(target.touchDownHaptic)
            }
            repeat(count) {
                taken = taken or elements[touchRoutes[at++]].handleTouchMove(id, x, y)
            }
            taken = taken or (touchpadView?.moveButtonCameraDrag(id, x, y) == true)
            anyUnhandled = anyUnhandled || !taken
        }
        if (anyUnhandled) touchpadView?.onTouchEvent(event)
    }

    fun setAutoHideEnabled(enabled: Boolean) {
        autoHideEnabled = enabled
        runOnUi(::resetAutoHide)
    }

    private fun isAutoHideActive(): Boolean =
        autoHideEnabled && !isEditMode && profile != null && isShowTouchscreenControls && visibility == VISIBLE

    // Swallow the entire touchscreen gesture that wakes concealed controls.
    private fun handleAutoHideTouch(event: MotionEvent): Boolean {
        if (event.isFromSource(InputDevice.SOURCE_MOUSE)) return false
        val action = event.actionMasked
        val gestureEnds = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL
        if (!isAutoHideActive()) {
            if (gestureEnds) swallowingWakeGesture = false
            return swallowingWakeGesture
        }
        if (action == MotionEvent.ACTION_DOWN) {
            swallowingWakeGesture = concealed
            if (concealed) reveal()
        }
        if (gestureEnds) scheduleConceal() else autoHideHandler.removeCallbacks(concealRunnable)

        val swallow = swallowingWakeGesture
        if (gestureEnds) swallowingWakeGesture = false
        return swallow
    }

    private fun scheduleConceal() {
        autoHideHandler.removeCallbacks(concealRunnable)
        if (isAutoHideActive()) autoHideHandler.postDelayed(concealRunnable, AUTO_HIDE_DELAY_MS)
    }

    private fun conceal() {
        val elementHeld = layoutCount >= 0 && touchRoutes[0] != 0
        if (!isAutoHideActive() || concealed || elementHeld) return
        concealed = true
        animate().cancel()
        animate().alpha(0f).setDuration(AUTO_HIDE_FADE_OUT_MS).start()
    }

    private fun reveal() {
        concealed = false
        animate().cancel()
        animate().alpha(1f).setDuration(AUTO_HIDE_FADE_IN_MS).start()
    }

    private fun resetAutoHide() {
        autoHideHandler.removeCallbacks(concealRunnable)
        swallowingWakeGesture = false
        concealed = false
        animate().cancel()
        alpha = 1f
        scheduleConceal()
    }

    private fun runOnUi(action: () -> Unit) {
        if (Looper.myLooper() === Looper.getMainLooper()) action() else post(action)
    }

    override fun setVisibility(visibility: Int) {
        super.setVisibility(visibility)
        // Android can set visibility from the View constructor.
        @Suppress("SENSELESS_COMPARISON")
        if (autoHideHandler != null) runOnUi(::resetAutoHide)
    }

    fun onKeyEvent(event: KeyEvent): Boolean {
        if (!ExternalController.isControllerKeyEvent(event) || event.repeatCount != 0) return false
        val controller = profile?.getController(event.deviceId) ?: return false
        val keyCode = event.keyCode
        val binding = controller.getControllerBinding(keyCode)?.binding ?: return false
        if (keyCode in TRIGGER_KEYS && controller.hasAnalogTriggers()) return true
        when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                heldBindings.getOrPut(controller) { SparseArray() }.put(keyCode, binding)
                handleInputEvent(controller, binding, true)
            }
            KeyEvent.ACTION_UP -> {
                heldBindings[controller]?.remove(keyCode)
                handleInputEvent(controller, binding, false)
            }
        }
        return true
    }

    fun handleInputEvent(binding: Binding, isActionDown: Boolean) {
        handleInputEvent(null, binding, isActionDown, 0f)
    }

    fun handleInputEvent(controller: ExternalController?, binding: Binding, isActionDown: Boolean) {
        handleInputEvent(controller, binding, isActionDown, 0f)
    }

    fun handleStickInput(firstBinding: Binding, deltaX: Float, deltaY: Float) {
        if (!firstBinding.isGamepad) return
        val state = profile?.gamepadState ?: return
        val changed: Boolean
        when (firstBinding) {
            Binding.GAMEPAD_LEFT_THUMB_UP, Binding.GAMEPAD_LEFT_THUMB_DOWN,
            Binding.GAMEPAD_LEFT_THUMB_LEFT, Binding.GAMEPAD_LEFT_THUMB_RIGHT -> {
                changed = java.lang.Float.compare(state.thumbLX, deltaX) != 0 ||
                    java.lang.Float.compare(state.thumbLY, deltaY) != 0
                state.thumbLX = deltaX
                state.thumbLY = deltaY
            }
            else -> {
                changed = java.lang.Float.compare(state.thumbRX, deltaX) != 0 ||
                    java.lang.Float.compare(state.thumbRY, deltaY) != 0
                state.thumbRX = deltaX
                state.thumbRY = deltaY
            }
        }
        if (changed) xServer?.winHandler?.sendGamepadState()
    }

    /** Publish all four D-pad directions in one update. */
    fun handleDPadInput(up: Boolean, right: Boolean, down: Boolean, left: Boolean) {
        val dpad = profile?.gamepadState?.dpad ?: return
        if (dpad[0] == up && dpad[1] == right && dpad[2] == down && dpad[3] == left) return
        dpad[0] = up
        dpad[1] = right
        dpad[2] = down
        dpad[3] = left
        xServer?.winHandler?.sendGamepadState()
    }

    fun handleInputEvent(binding: Binding, isActionDown: Boolean, offset: Float) {
        handleInputEvent(null, binding, isActionDown, offset)
    }

    fun handleInputEvent(controller: ExternalController?, binding: Binding, isActionDown: Boolean, offset: Float) {
        handleInputEvent(controller, binding, isActionDown, offset, true)
    }

    fun handleInputEvent(
        controller: ExternalController?, binding: Binding, isActionDown: Boolean, offset: Float, sendUpdate: Boolean,
    ) {
        if (binding.isGamepad) {
            val state = controller?.remappedState ?: profile?.gamepadState ?: return
            val changed = updateGamepadBinding(state, binding, isActionDown, offset)
            val handler = xServer?.winHandler
            if (handler != null && sendUpdate && changed) {
                if (controller != null) handler.sendGamepadState(controller) else handler.sendGamepadState()
            }
        } else if (binding.isMouseMove) {
            val magnitude = when {
                !isActionDown -> 0f
                offset == 0f -> 1f
                else -> minOf(abs(offset), 1f)
            }
            setStickMouse(binding, mouseDirectionX(binding) * magnitude, mouseDirectionY(binding) * magnitude)
        } else {
            sendPointerOrKey(binding, isActionDown)
        }
    }

    private fun updateGamepadBinding(state: GamepadState, binding: Binding, pressed: Boolean, offset: Float): Boolean {
        val buttonIndex = binding.ordinal - Binding.GAMEPAD_BUTTON_A.ordinal
        val trigger = if (!pressed) 0f else if (offset == 0f) 1f else offset
        val magnitude = if (!pressed) 0f else if (offset == 0f) 1f else abs(offset)
        val changed: Boolean
        when (binding) {
            Binding.GAMEPAD_BUTTON_L2 -> {
                changed = java.lang.Float.compare(state.triggerL, trigger) != 0
                state.triggerL = trigger
            }
            Binding.GAMEPAD_BUTTON_R2 -> {
                changed = java.lang.Float.compare(state.triggerR, trigger) != 0
                state.triggerR = trigger
            }
            Binding.GAMEPAD_LEFT_THUMB_UP, Binding.GAMEPAD_LEFT_THUMB_DOWN -> {
                val value = if (pressed && binding == Binding.GAMEPAD_LEFT_THUMB_UP) -magnitude else magnitude
                changed = java.lang.Float.compare(state.thumbLY, value) != 0
                state.thumbLY = value
            }
            Binding.GAMEPAD_LEFT_THUMB_LEFT, Binding.GAMEPAD_LEFT_THUMB_RIGHT -> {
                val value = if (pressed && binding == Binding.GAMEPAD_LEFT_THUMB_LEFT) -magnitude else magnitude
                changed = java.lang.Float.compare(state.thumbLX, value) != 0
                state.thumbLX = value
            }
            Binding.GAMEPAD_RIGHT_THUMB_UP, Binding.GAMEPAD_RIGHT_THUMB_DOWN -> {
                val value = if (pressed && binding == Binding.GAMEPAD_RIGHT_THUMB_UP) -magnitude else magnitude
                changed = java.lang.Float.compare(state.thumbRY, value) != 0
                state.thumbRY = value
            }
            Binding.GAMEPAD_RIGHT_THUMB_LEFT, Binding.GAMEPAD_RIGHT_THUMB_RIGHT -> {
                val value = if (pressed && binding == Binding.GAMEPAD_RIGHT_THUMB_LEFT) -magnitude else magnitude
                changed = java.lang.Float.compare(state.thumbRX, value) != 0
                state.thumbRX = value
            }
            Binding.GAMEPAD_DPAD_UP, Binding.GAMEPAD_DPAD_RIGHT,
            Binding.GAMEPAD_DPAD_DOWN, Binding.GAMEPAD_DPAD_LEFT -> {
                val index = binding.ordinal - Binding.GAMEPAD_DPAD_UP.ordinal
                changed = state.dpad[index] != pressed
                state.dpad[index] = pressed
            }
            else -> {
                if (buttonIndex > ExternalController.IDX_BUTTON_R2) return false
                changed = state.isPressed(buttonIndex) != pressed
                if (changed) state.setPressed(buttonIndex, pressed)
            }
        }
        return changed
    }

    private fun sendPointerOrKey(binding: Binding, pressed: Boolean) {
        val server = xServer ?: return
        val button = binding.pointerButton
        if (button == null) {
            if (pressed) server.injectKeyPress(binding.keycode) else server.injectKeyRelease(binding.keycode)
        } else if (server.isRelativeMouseMovement) {
            val wheel = when {
                !pressed -> 0
                button == Pointer.Button.BUTTON_SCROLL_UP -> MOUSE_WHEEL_DELTA
                button == Pointer.Button.BUTTON_SCROLL_DOWN -> -MOUSE_WHEEL_DELTA
                else -> 0
            }
            server.winHandler?.mouseEvent(MouseEventFlags.getFlagFor(button, pressed), 0f, 0f, wheel)
        } else if (pressed) {
            server.injectPointerButtonPress(button)
        } else {
            server.injectPointerButtonRelease(button)
        }
    }

    fun invalidateIconCache() {
        icons.clear()
    }

    fun getIcon(id: Byte): Bitmap? {
        if (id < 0) return null
        val key = id.toInt()
        icons[key]?.let { return it }
        val overrideFile = File(Environment.getExternalStorageDirectory(), "winlator/custom_icons/override_$id.png")
        if (overrideFile.exists()) {
            BitmapFactory.decodeFile(overrideFile.absolutePath)?.let {
                Log.i("Icons", "Using custom override for built-in icon $id")
                icons.put(key, it)
                return it
            }
        }
        return try {
            context.assets.open("inputcontrols/icons/$id.png").use { stream ->
                BitmapFactory.decodeStream(stream).also { bitmap ->
                    if (bitmap != null) icons.put(key, bitmap)
                    else Log.w("Icons", "Built-in icon $id decoded as null")
                }
            }
        } catch (error: IOException) {
            Log.w("Icons", "Built-in icon $id not in assets: ${error.message}")
            null
        }
    }

    fun releaseSessionInput(activeControllers: Set<ExternalController>) {
        touchpadView?.resetInputState()
        resetTouchRouting()
        profile?.let { activeProfile ->
            activeProfile.elements.forEach { it.resetInput() }
            activeProfile.gamepadState.copy(GamepadState())
        }

        val controllers = LinkedHashSet(activeControllers)
        controllers.addAll(heldBindings.keys)
        for (controller in controllers) {
            releaseExternalController(controller)
            controller.resetState()
        }
        joystickAxisSides.clear()
        triggerBindingPressed.clear()
        clearStickMouseSources()
    }

    private fun releaseStaleElements() {
        resetTouchRouting()
        profile?.elements?.forEach { it.cancelTouch() }
    }

    private fun resetTouchRouting() {
        layoutCount = -1
        touchpadView?.let {
            it.setIgnoredPointerMask(0)
            it.clearButtonCameraDrags()
        }
    }

    fun playTouchHaptic(kind: Int) {
        if (!touchHapticsEnabled || kind == TouchHaptics.NONE) return
        val haptics = touchHaptics ?: TouchHaptics.shared(context).also { touchHaptics = it }
        haptics.play(kind)
    }

    private fun handleEditTouch(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> beginEditGesture(event)
            MotionEvent.ACTION_POINTER_DOWN -> beginPinch(event)
            MotionEvent.ACTION_MOVE -> moveEditGesture(event)
            MotionEvent.ACTION_POINTER_UP -> {
                val liftedId = event.getPointerId(event.actionIndex)
                if (pinching && (liftedId == pinchPointerId || liftedId == activeEditPointerId)) endPinch()
                else if (!gestureConsumed && liftedId == activeEditPointerId) endEditGesture(event, event.actionIndex)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (pinching) endPinch()
                if (gestureConsumed) {
                    gestureConsumed = false
                    activeEditPointerId = -1
                } else {
                    val index = event.findPointerIndex(activeEditPointerId)
                    endEditGesture(event, index.coerceAtLeast(0))
                }
            }
        }
    }

    private fun beginEditGesture(event: MotionEvent) {
        finishPendingAnimations()
        gestureConsumed = false
        pinching = false
        activeEditPointerId = event.getPointerId(0)
        val x = event.x
        val y = event.y
        downTouchX = x
        downTouchY = y
        draggingElement = false

        val element = intersectElement(x, y)
        moveCursor = element == null
        if (element != null) {
            offsetX = x - element.x
            offsetY = y - element.y
            dragStartX = element.x.toInt()
            dragStartY = element.y.toInt()
        } else {
            animateCursorTo(x, y)
        }
        selectElement(element)
    }

    private fun beginPinch(event: MotionEvent) {
        val element = selectedElement ?: return
        if (gestureConsumed || pinching || moveCursor) return
        if (draggingElement) {
            draggingElement = false
            settleElement(element)
            finishPendingAnimations()
        }
        val newIndex = event.actionIndex
        val firstIndex = event.findPointerIndex(activeEditPointerId)
        if (firstIndex < 0) return
        val distance = NativeInput.pinch(
            event.getX(newIndex) - event.getX(firstIndex), event.getY(newIndex) - event.getY(firstIndex),
            0f, 0f, 0f, 0f,
        )
        if (distance < touchSlop) return
        recordElementSnapshot(element)
        pinching = true
        pinchPointerId = event.getPointerId(newIndex)
        pinchStartDistance = distance
        pinchStartScale = element.scale
        updateElementGesture(true)
    }

    private fun moveEditGesture(event: MotionEvent) {
        if (gestureConsumed) return
        if (pinching) {
            updatePinch(event)
            return
        }
        val index = event.findPointerIndex(activeEditPointerId)
        if (index < 0) return
        val x = event.getX(index)
        val y = event.getY(index)

        val element = selectedElement
        if (element != null && !moveCursor) {
            if (!draggingElement) {
                if (Math.hypot((x - downTouchX).toDouble(), (y - downTouchY).toDouble()) < touchSlop) return
                // Re-anchor when the drag begins so the element does not jump by the slop distance.
                draggingElement = true
                offsetX = x - element.x
                offsetY = y - element.y
                updateElementGesture(true)
            }
            dragElementTo(x - offsetX, y - offsetY)
        } else if (moveCursor) {
            cursorAnimator?.cancel()
            cursorX = x
            cursorY = y
            invalidate()
        }
    }

    private fun endEditGesture(event: MotionEvent, pointerIndex: Int) {
        if (activeEditPointerId == -1) return
        activeEditPointerId = -1
        val element = selectedElement
        if (element != null && draggingElement) {
            draggingElement = false
            updateElementGesture(false)
            settleElement(element)
        } else if (moveCursor) {
            val targetX = Mathf.roundTo(event.getX(pointerIndex), snappingSize.toFloat())
            val targetY = Mathf.roundTo(event.getY(pointerIndex), snappingSize.toFloat())
            cursor.set(targetX.toInt(), targetY.toInt())
            animateCursorTo(targetX, targetY)
        }
        invalidate()
    }

    private fun updatePinch(event: MotionEvent) {
        val element = selectedElement ?: return
        val first = event.findPointerIndex(activeEditPointerId)
        val second = event.findPointerIndex(pinchPointerId)
        if (first < 0 || second < 0 || pinchStartDistance <= 0f) return
        val scale = NativeInput.pinch(
            event.getX(second) - event.getX(first), event.getY(second) - event.getY(first),
            pinchStartDistance, pinchStartScale, MIN_ELEMENT_SCALE, MAX_ELEMENT_SCALE,
        )
        if (scale != element.scale) {
            element.scale = scale
            keepInside(element)
        }
    }

    private fun endPinch() {
        pinching = false
        pinchPointerId = -1
        gestureConsumed = true
        draggingElement = false
        updateElementGesture(false)
        profile?.save()
        invalidate()
        notifyElementsChanged()
    }

    private fun updateElementGesture(active: Boolean) {
        if (elementGestureActive == active) return
        elementGestureActive = active
        editorListener?.onElementGestureChanged(active)
    }

    private fun dragElementTo(rawX: Float, rawY: Float) {
        val element = selectedElement ?: return
        if (snappingSize <= 0) return

        val box = element.boundingBox
        val halfWidth = box.width() * 0.5f
        val halfHeight = box.height() * 0.5f
        val previousGuideX = guideLineX
        val previousGuideY = guideLineY
        val snappedX = snapAxis(element, rawX, halfWidth, horizontal = true)
        val snappedY = snapAxis(element, rawY, halfHeight, horizontal = false)
        val insideX = clampAxis(snappedX.position, halfWidth, boundsWidth())
        val insideY = clampAxis(snappedY.position, halfHeight, boundsHeight())
        guideLineX = if (insideX == snappedX.position) snappedX.guide else Float.NaN
        guideLineY = if (insideY == snappedY.position) snappedY.guide else Float.NaN
        element.setX(Math.round(insideX))
        element.setY(Math.round(insideY))

        // Give haptic feedback when a guide is newly acquired.
        val newGuide = (!guideLineX.isNaN() && guideLineX != previousGuideX) ||
            (!guideLineY.isNaN() && guideLineY != previousGuideY)
        if (newGuide) snapHaptic()
        invalidate()
    }

    private data class AxisSnap(val position: Float, val guide: Float = Float.NaN)

    private fun snapAxis(dragged: ControlElement, value: Float, half: Float, horizontal: Boolean): AxisSnap {
        var bestDistance = snappingSize * GUIDE_MAGNET
        var bestPosition = Float.NaN
        var bestLine = Float.NaN

        fun compare(position: Float, line: Float) {
            val distance = abs(value - position)
            if (distance < bestDistance) {
                bestDistance = distance
                bestPosition = position
                bestLine = line
            }
        }

        val extent = (if (horizontal) maxWidth else maxHeight).toFloat()
        val center = Mathf.roundTo(extent * 0.5f, snappingSize.toFloat())
        val centerDistance = abs(value - center)
        if (centerDistance <= bestDistance) {
            bestDistance = centerDistance
            bestPosition = center
            bestLine = center
        }

        val edgeMargin = snappingSize.toFloat()
        compare(edgeMargin + half, edgeMargin)
        compare(extent - edgeMargin - half, extent - edgeMargin)
        val activeProfile = profile
        if (activeProfile != null) {
            for (other in activeProfile.elements) {
                if (other === dragged) continue
                val box = other.boundingBox
                val otherCenter = (if (horizontal) other.x else other.y).toFloat()
                val start = (if (horizontal) box.left else box.top).toFloat()
                val end = (if (horizontal) box.right else box.bottom).toFloat()
                compare(otherCenter, otherCenter)
                compare(start + half, start)
                compare(end - half, end)
            }
        }

        if (!bestPosition.isNaN()) return AxisSnap(bestPosition, bestLine)
        val grid = Mathf.roundTo(value, snappingSize.toFloat())
        return AxisSnap(if (abs(value - grid) <= snappingSize * GRID_MAGNET) grid else value)
    }

    private fun settleElement(element: ControlElement) {
        val editedProfile = profile
        val fromX = element.x.toFloat()
        val fromY = element.y.toFloat()
        val box = element.boundingBox
        val toX = if (guideLineX.isNaN()) {
            clampAxisToGrid(Mathf.roundTo(fromX, snappingSize.toFloat()), box.width() * 0.5f, boundsWidth())
        } else fromX
        val toY = if (guideLineY.isNaN()) {
            clampAxisToGrid(Mathf.roundTo(fromY, snappingSize.toFloat()), box.height() * 0.5f, boundsHeight())
        } else fromY
        val startX = dragStartX
        val startY = dragStartY

        elementSettleAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = SETTLE_DURATION_MS
            interpolator = DecelerateInterpolator()
            addUpdateListener { animation ->
                val t = animation.animatedValue as Float
                element.setX(Math.round(fromX + (toX - fromX) * t))
                element.setY(Math.round(fromY + (toY - fromY) * t))
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                private var done = false

                override fun onAnimationCancel(animation: Animator) = finish()
                override fun onAnimationEnd(animation: Animator) = finish()

                private fun finish() {
                    if (done) return
                    done = true
                    element.setX(Math.round(toX))
                    element.setY(Math.round(toY))
                    guideLineX = Float.NaN
                    guideLineY = Float.NaN
                    elementSettleAnimator = null
                    editedProfile?.save()
                    if (element.x.toInt() != startX || element.y.toInt() != startY) {
                        updateUndo {
                            element.setX(startX)
                            element.setY(startY)
                            editedProfile?.save()
                            selectElement(element)
                            notifyElementsChanged()
                        }
                    }
                    invalidate()
                    notifyElementsChanged()
                }
            })
        }
        elementSettleAnimator?.start()
    }

    private fun animateCursorTo(toX: Float, toY: Float) {
        cursorAnimator?.cancel()
        val fromX = cursorX
        val fromY = cursorY
        cursorAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = SETTLE_DURATION_MS
            interpolator = DecelerateInterpolator()
            addUpdateListener { animation ->
                val t = animation.animatedValue as Float
                cursorX = fromX + (toX - fromX) * t
                cursorY = fromY + (toY - fromY) * t
                invalidate()
            }
        }
        cursorAnimator?.start()
    }

    // Save the final position before the next gesture or editor command begins.
    private fun finishPendingAnimations() {
        elementSettleAnimator?.end()
        cursorAnimator?.end()
    }

    private fun snapHaptic() {
        val constant = if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.SEGMENT_TICK
        else HapticFeedbackConstants.CLOCK_TICK
        performHapticFeedback(constant)
    }

    companion object {
        const val DEFAULT_OVERLAY_OPACITY = 0.85f
        const val STICK_MOUSE_CURVE = 1.5f

        private const val MOUSE_WHEEL_DELTA = 120
        private const val OVERLAY_SCRIM = 0x55000000
        private const val OVERLAY_GRID_LINE = 0x2EFFFFFF
        private const val OVERLAY_GRID_CENTER = 0x66FFFFFF
        private const val SETTLE_DURATION_MS = 120L
        private const val GRID_MAGNET = 0.3f
        private const val GUIDE_MAGNET = 0.6f
        private const val MIN_ELEMENT_SCALE = 0.5f
        private const val MAX_ELEMENT_SCALE = 2f
        private const val AUTO_HIDE_DELAY_MS = 5000L
        private const val AUTO_HIDE_FADE_OUT_MS = 250L
        private const val AUTO_HIDE_FADE_IN_MS = 120L
        private const val PRESS = 0
        private const val MOVE = 1
        private const val RELEASE = 2
        private const val LAYOUT_FIELDS = 7
        private const val MAX_TOUCH_POINTERS = 32
        private const val ROUTE_HEADER = 1 + MAX_TOUCH_POINTERS * 3

        private val JOYSTICK_AXES = intArrayOf(
            MotionEvent.AXIS_X, MotionEvent.AXIS_Y, MotionEvent.AXIS_Z, MotionEvent.AXIS_RZ,
            MotionEvent.AXIS_HAT_X, MotionEvent.AXIS_HAT_Y,
        )
        private val TRIGGER_KEYS = intArrayOf(KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_R2)

        private fun direction(binding: Binding?): Long = when (binding) {
            Binding.MOUSE_MOVE_UP -> 1L
            Binding.MOUSE_MOVE_RIGHT -> 2L
            Binding.MOUSE_MOVE_DOWN -> 4L
            Binding.MOUSE_MOVE_LEFT -> 8L
            else -> 0L
        }

        @JvmStatic
        fun mouseDirectionX(binding: Binding?): Int = when (binding) {
            Binding.MOUSE_MOVE_LEFT -> -1
            Binding.MOUSE_MOVE_RIGHT -> 1
            else -> 0
        }

        @JvmStatic
        fun mouseDirectionY(binding: Binding?): Int = when (binding) {
            Binding.MOUSE_MOVE_UP -> -1
            Binding.MOUSE_MOVE_DOWN -> 1
            else -> 0
        }

        private fun axisBinding(controller: ExternalController, axis: Int, sign: Byte): Binding? =
            controller.getControllerBinding(ExternalControllerBinding.getKeyCodeForAxis(axis, sign))?.binding

        private fun clampAxis(value: Float, half: Float, extent: Float): Float {
            val hi = extent - half
            return if (half > hi) extent * 0.5f else value.coerceIn(half, hi)
        }
    }
}
