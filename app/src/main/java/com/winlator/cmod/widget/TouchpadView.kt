package com.winlator.cmod.widget

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.util.SparseArray
import android.view.InputDevice
import android.view.MotionEvent
import android.view.PointerIcon
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import com.winlator.cmod.R
import com.winlator.cmod.core.AppUtils
import com.winlator.cmod.math.MotionAccumulator
import com.winlator.cmod.math.NativeInput
import com.winlator.cmod.math.PointerAccel
import com.winlator.cmod.math.XForm
import com.winlator.cmod.renderer.ViewTransformation
import com.winlator.cmod.winhandler.MouseEventFlags
import com.winlator.cmod.xserver.Pointer.Button
import com.winlator.cmod.xserver.XServer
import kotlin.math.abs

class TouchpadView @SuppressLint("ResourceType") constructor(context: Context, private val xServer: XServer) : View(context) {
    // Pointer IDs include those owned by on-screen controls.
    private val fingers = arrayOfNulls<Finger>(MAX_FINGERS)
    private var numFingers = 0

    /** Shared with the controller bindings and their mouse timer. */
    @Volatile var sensitivity = 1f
    private var fingerPointerButtonLeft: Finger? = null
    private var fingerPointerButtonRight: Finger? = null
    private var touchscreenLeftDown = false
    private var rightClickDown = false
    private var stylusButton: Button? = null
    private val releaseLeftClick = Runnable(::releaseTrackpadLeft)
    private val releaseRightClick = Runnable(::releaseTouchpadRight)
    private val scrollState = FloatArray(2)
    private var scrolling = false
    private var fourFingersTapCallback: Runnable? = null
    private val xform = XForm.getInstance()
    private val transformed = FloatArray(2)
    private var desktopSize = 0
    private var mouseEnabled = true
    private var pointerCaptured = false
    private val density = context.resources.displayMetrics.density
    private var cursorFinger: Finger? = null
    private var touchMode = MODE_TRACKPAD
    // Keep the mode from the first finger down until the last finger is lifted.
    private var gestureMode = -1
    private var tapToClickEnabled = true
    private var ignoredPointerMask = 0
    private val longPressHandler = Handler(Looper.getMainLooper())
    private var longPressActive = false
    private val longPressRunnable = Runnable(::onLongPress)
    private val screenGesture = LongArray(6)
    private val screenY = FloatArray(MAX_FINGERS)
    private var lastTapDownTime = 0L
    private var lastTapRawX = 0f
    private var lastTapRawY = 0f
    private var lastTapX = 0
    private var lastTapY = 0
    private var relativeMouseDrag: MouseDrag? = null
    private val buttonCameraDrags = SparseArray<MouseDrag>()
    private var externalMouseAnchored = false
    private var externalMouseLastX = 0f
    private var externalMouseLastY = 0f
    private val externalMouseMotion = MotionAccumulator()

    init {
        layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), ColorDrawable(Color.TRANSPARENT))
            addState(intArrayOf(), ColorDrawable(Color.TRANSPARENT))
        }
        isClickable = true
        isFocusable = true
        isFocusableInTouchMode = false
        pointerIcon = PointerIcon.load(resources, R.drawable.hidden_pointer_arrow)
        val screen = xServer.screenInfo
        updateXform(AppUtils.getScreenWidth(), AppUtils.getScreenHeight(), screen.width.toInt(), screen.height.toInt())
        setOnGenericMotionListener { _, event ->
            event.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS && handleStylusHoverEvent(event)
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        refreshTransform()
    }

    fun refreshTransform() {
        if (width <= 0 || height <= 0) return
        val renderer = xServer.xServerView as NativeX11View
        desktopSize = renderer.getEffectiveDesktopSize()
        updateXform(width, height, desktopSize ushr 16, desktopSize and 0xffff)
    }

    private fun updateXform(outerWidth: Int, outerHeight: Int, innerWidth: Int, innerHeight: Int) {
        if (outerWidth <= 0 || outerHeight <= 0) return
        val renderer = xServer.xServerView as NativeX11View
        val transform = ViewTransformation()
        transform.update(outerWidth, outerHeight, innerWidth, innerHeight, renderer.isIntegerScaling())

        if (!renderer.isFullscreen() || renderer.isIntegerScaling()) {
            XForm.makeTranslation(xform, -transform.viewOffsetX.toFloat(), -transform.viewOffsetY.toFloat())
            XForm.scale(xform, innerWidth.toFloat() / transform.viewWidth, innerHeight.toFloat() / transform.viewHeight)
        } else {
            XForm.makeScale(xform, innerWidth.toFloat() / outerWidth, innerHeight.toFloat() / outerHeight)
        }
    }

    private fun refreshDesktopTransform() {
        val renderer = xServer.xServerView as NativeX11View
        if (width <= 0 || height <= 0) return
        val size = renderer.getEffectiveDesktopSize()
        if (size == desktopSize) return
        desktopSize = size
        updateXform(width, height, size ushr 16, size and 0xffff)
        externalMouseAnchored = false
    }

    private fun transformAbsolutePoint(x: Float, y: Float): FloatArray {
        refreshDesktopTransform()
        val point = XForm.transformPoint(xform, x, y, transformed)
        point[1] += (xServer.xServerView as NativeX11View).getKeyboardShift(desktopSize and 0xffff)
        return point
    }

    private inner class Finger(startX: Float, startY: Float, eventTimeMs: Long) {
        val motion = PointerAccel()
        private val touchTime: Long
        private val startRawX = startX
        private val startRawY = startY
        private var rawX = startX
        var rawY = startY
            private set
        private var lastRawX = startX
        var lastRawY = startY
            private set
        private var fx: Float
        private var fy: Float
        private var lastFx: Float
        private var lastFy: Float

        // Preserve sub-pixel deltas and use whole pixels only for absolute positions.
        val x: Int get() = fx.toInt()
        val y: Int get() = fy.toInt()

        init {
            motion.begin(eventTimeMs)
            val point = XForm.transformPoint(xform, startX, startY, transformed)
            fx = point[0]
            fy = point[1]
            lastFx = fx
            lastFy = fy
            touchTime = System.currentTimeMillis()
        }

        fun update(x: Float, y: Float) {
            lastFx = fx
            lastFy = fy
            lastRawX = rawX
            lastRawY = rawY
            rawX = x
            rawY = y
            val point = XForm.transformPoint(xform, x, y, transformed)
            fx = point[0]
            fy = point[1]
        }

        fun accumulateDelta(eventTimeMs: Long) {
            motion.add(
                (fx - lastFx) * sensitivity, (fy - lastFy) * sensitivity,
                rawX - lastRawX, rawY - lastRawY, eventTimeMs, density,
            )
        }

        fun isTap(): Boolean = NativeInput.tap(
            rawX - startRawX, rawY - startRawY, density, TAP_TRAVEL_DP,
            System.currentTimeMillis() - touchTime, MAX_TAP_MILLISECONDS.toLong(),
        )

        fun moved(): Boolean =
            !NativeInput.tap(rawX - startRawX, rawY - startRawY, density, TAP_TRAVEL_DP, 0, 1)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        UnbufferedInput.onTouchEvent(this, event)
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_CANCEL) {
            resetInputState()
            return true
        }
        if (!xServer.isLocalInputEnabled) return true
        // Android delivers physical mouse drags here even when the touch surface is off.
        if (event.isFromSource(InputDevice.SOURCE_MOUSE) && event.getToolType(0) != MotionEvent.TOOL_TYPE_STYLUS) {
            if (action == MotionEvent.ACTION_MOVE) externalMouseMoveTo(event.x, event.y)
            return true
        }
        if (!mouseEnabled) return true
        if (event.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS) return handleStylusEvent(event)

        if (action == MotionEvent.ACTION_DOWN || (action == MotionEvent.ACTION_POINTER_DOWN && gestureMode == -1)) {
            gestureMode = touchMode
        }
        if (gestureMode == -1) return true

        val handled = if (gestureMode == MODE_TOUCHSCREEN) handleTouchscreenEvent(event) else handleTouchpadEvent(event)
        if (action == MotionEvent.ACTION_UP) gestureMode = -1
        return handled
    }

    private fun handleStylusHoverEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER -> Log.d("StylusEvent", "Hover Enter")
            MotionEvent.ACTION_HOVER_MOVE -> moveAbsolute(event.x, event.y)
            MotionEvent.ACTION_HOVER_EXIT -> Log.d("StylusEvent", "Hover Exit")
            else -> return false
        }
        return true
    }

    private fun handleStylusEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val button = if (event.buttonState and MotionEvent.BUTTON_SECONDARY != 0) Button.BUTTON_RIGHT else Button.BUTTON_LEFT
                val point = transformAbsolutePoint(event.x, event.y)
                xServer.injectPointerWarp(point[0].toInt(), point[1].toInt())
                if (!xServer.pointer.isButtonPressed(button)) {
                    stylusButton = button
                    xServer.injectPointerButtonPress(button)
                }
            }
            MotionEvent.ACTION_MOVE -> moveAbsolute(event.x, event.y)
            MotionEvent.ACTION_UP -> releaseStylusButton()
        }
        return true
    }

    private fun moveAbsolute(x: Float, y: Float) {
        val point = transformAbsolutePoint(x, y)
        xServer.injectPointerMove(point[0].toInt(), point[1].toInt())
    }

    private fun releaseStylusButton() {
        val button = stylusButton ?: return
        xServer.injectPointerButtonRelease(button)
        stylusButton = null
    }

    private fun handleTouchpadEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN) refreshDesktopTransform()
        val actionIndex = event.actionIndex
        val pointerId = event.getPointerId(actionIndex)
        if (action != MotionEvent.ACTION_MOVE && (pointerId >= MAX_FINGERS || ignoresPointer(pointerId))) return true

        when (action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.isFromSource(InputDevice.SOURCE_MOUSE)) return true
                scrollState[NativeInput.PAD] = 0f
                scrolling = false
                fingers[pointerId] = Finger(event.getX(actionIndex), event.getY(actionIndex), event.eventTime)
                numFingers++
                if (numFingers == 1) longPressActive = false
                longPressHandler.removeCallbacks(longPressRunnable)
                if (numFingers == 1) longPressHandler.postDelayed(longPressRunnable, LONG_PRESS_RIGHT_CLICK_MS)
            }
            MotionEvent.ACTION_MOVE -> {
                if (event.isFromSource(InputDevice.SOURCE_MOUSE)) {
                    externalMouseMoveTo(event.x, event.y)
                } else {
                    moveFingers(event)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                longPressHandler.removeCallbacks(longPressRunnable)
                fingers[pointerId]?.let { finger ->
                    finger.update(event.getX(actionIndex), event.getY(actionIndex))
                    if (longPressActive) releaseFingerButtons(finger) else handleFingerUp(finger)
                    fingers[pointerId] = null
                    numFingers--
                }
                if (numFingers <= 0) longPressActive = false
            }
        }
        return true
    }

    private fun moveFingers(event: MotionEvent) {
        for (id in fingers.indices) {
            val finger = fingers[id] ?: continue
            if (ignoresPointer(id)) {
                // An on-screen control took ownership of this finger.
                releaseFingerButtons(finger)
            } else {
                val index = event.findPointerIndex(id)
                if (index >= 0) {
                    finger.update(event.getX(index), event.getY(index))
                    handleFingerMove(finger, event.eventTime)
                    continue
                }
                handleFingerUp(finger)
            }
            fingers[id] = null
            numFingers--
        }
    }

    private fun handleTouchscreenEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked
        val index = event.actionIndex
        val id = event.getPointerId(index)
        if ((action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) &&
            (event.isFromSource(InputDevice.SOURCE_MOUSE) || ignoresPointer(id))
        ) return true
        var present = 0
        for (i in 0 until event.pointerCount) {
            val pointer = event.getPointerId(i)
            if (pointer >= screenY.size || ignoresPointer(pointer)) continue
            present = present or (1 shl pointer)
            screenY[pointer] = event.getY(i)
        }
        val command = NativeInput.screenGesture(screenGesture, action, id, event.eventTime, screenY, present, density)
        when {
            command == NativeInput.PRESS -> touchscreenPrimaryDown(event.getX(index), event.getY(index))
            command >= NativeInput.MOVE_BASE -> {
                val primary = event.findPointerIndex(command - NativeInput.MOVE_BASE)
                if (primary >= 0) moveAbsolute(event.getX(primary), event.getY(primary))
            }
            command != 0 && (command != NativeInput.RIGHT_TAP || tapToClickEnabled) -> {
                releaseTouchscreenLeft()
                when (command) {
                    NativeInput.RIGHT_TAP -> clickRightHeld()
                    NativeInput.SCROLL_UP -> clickScrollButton(Button.BUTTON_SCROLL_UP)
                    NativeInput.SCROLL_DOWN -> clickScrollButton(Button.BUTTON_SCROLL_DOWN)
                }
            }
        }
        return true
    }

    private fun touchscreenPrimaryDown(rawX: Float, rawY: Float) {
        val point = transformAbsolutePoint(rawX, rawY)
        var x = point[0].toInt()
        var y = point[1].toInt()
        val now = System.currentTimeMillis()
        if (NativeInput.tap(
                rawX - lastTapRawX, rawY - lastTapRawY, density,
                TOUCHSCREEN_DOUBLE_TAP_DISTANCE_DP, now - lastTapDownTime, TOUCHSCREEN_DOUBLE_TAP_MS,
            )
        ) {
            x = lastTapX
            y = lastTapY
        }
        lastTapDownTime = now
        lastTapRawX = rawX
        lastTapRawY = rawY
        lastTapX = x
        lastTapY = y

        xServer.injectPointerWarp(x, y)
        if (tapToClickEnabled && !xServer.pointer.isButtonPressed(Button.BUTTON_LEFT)) {
            xServer.injectPointerButtonPress(Button.BUTTON_LEFT)
            touchscreenLeftDown = true
        }
    }

    private fun releaseTouchscreenLeft() {
        if (!touchscreenLeftDown) return
        touchscreenLeftDown = false
        xServer.injectPointerButtonRelease(Button.BUTTON_LEFT)
    }

    private fun onLongPress() {
        if (!tapToClickEnabled || numFingers != 1) return
        val finger = fingers.firstOrNull { it != null } ?: return
        if (finger.moved()) return
        longPressActive = true
        releaseTrackpadLeft()
        clickRightHeld()
    }

    // Keep the button pressed long enough for games that sample input once per frame.
    private fun clickRightHeld() {
        if (xServer.pointer.isButtonPressed(Button.BUTTON_RIGHT)) return
        xServer.injectPointerButtonPress(Button.BUTTON_RIGHT)
        rightClickDown = true
        postDelayed(releaseRightClick, CLICK_HOLD_MS)
    }

    private fun handleFingerUp(finger: Finger) {
        val firstTap = finger.isTap()
        val allTap = firstTap && (numFingers != 4 || fingers.all { it == null || it.isTap() })
        when (NativeInput.tapAction(numFingers, firstTap, allTap, tapToClickEnabled)) {
            1 -> pressPointerButtonLeft(finger)
            2 -> if (findSecondFinger(finger) != null) pressPointerButtonRight(finger)
            4 -> fourFingersTapCallback?.run()
        }
        releaseFingerButtons(finger)
    }

    private fun handleFingerMove(finger: Finger, eventTimeMs: Long) {
        val moved = finger.moved()
        if (moved) longPressHandler.removeCallbacks(longPressRunnable)
        var skipPointerMove = false

        val second = if (numFingers == 2) findSecondFinger(finger) else null
        if (second != null) {
            val steps = NativeInput.scroll(
                scrollState, NativeInput.PAD, finger.rawY - finger.lastRawY,
                (finger.x - second.x).toFloat(), (finger.y - second.y).toFloat(),
                minOf(xServer.screenInfo.width.toInt(), xServer.screenInfo.height.toInt()).toFloat(), density,
            )
            if (steps != NativeInput.DRAG) {
                if (steps != 0) clickScrollButton(if (steps > 0) Button.BUTTON_SCROLL_UP else Button.BUTTON_SCROLL_DOWN)
                scrolling = true
            } else if (tapToClickEnabled && !xServer.pointer.isButtonPressed(Button.BUTTON_LEFT) && !second.moved()) {
                pressPointerButtonLeft(finger)
                skipPointerMove = true
            }
        }

        val previous = cursorFinger
        if (previous != null && fingers.none { it === previous }) cursorFinger = null
        val drivesCursor = if (numFingers <= 1) {
            if (moved) cursorFinger = finger
            true
        } else {
            if (cursorFinger == null && moved) cursorFinger = finger
            cursorFinger === finger
        }
        if (!scrolling && numFingers <= 2 && !skipPointerMove && drivesCursor) {
            finger.accumulateDelta(eventTimeMs)
            moveDelta(finger.motion.x(), finger.motion.y())
        }
    }

    private fun findSecondFinger(finger: Finger): Finger? = fingers.firstOrNull { it != null && it !== finger }

    private fun pressPointerButtonLeft(finger: Finger) {
        if (!xServer.pointer.isButtonPressed(Button.BUTTON_LEFT)) {
            xServer.injectPointerButtonPress(Button.BUTTON_LEFT)
            fingerPointerButtonLeft = finger
        }
    }

    private fun pressPointerButtonRight(finger: Finger) {
        if (!xServer.pointer.isButtonPressed(Button.BUTTON_RIGHT)) {
            xServer.injectPointerButtonPress(Button.BUTTON_RIGHT)
            fingerPointerButtonRight = finger
        }
    }

    private fun releaseFingerButtons(finger: Finger) {
        if (finger === fingerPointerButtonLeft) postDelayed(releaseLeftClick, CLICK_HOLD_MS)
        if (finger === fingerPointerButtonRight) postDelayed(releaseRightClick, CLICK_HOLD_MS)
    }

    private fun releaseTrackpadLeft() {
        removeCallbacks(releaseLeftClick)
        if (fingerPointerButtonLeft == null) return
        fingerPointerButtonLeft = null
        xServer.injectPointerButtonRelease(Button.BUTTON_LEFT)
    }

    private fun releaseTouchpadRight() {
        removeCallbacks(releaseRightClick)
        if (fingerPointerButtonRight == null && !rightClickDown) return
        fingerPointerButtonRight = null
        rightClickDown = false
        xServer.injectPointerButtonRelease(Button.BUTTON_RIGHT)
    }

    private fun moveDelta(dx: Int, dy: Int) {
        if (xServer.isRelativeMouseMovement) {
            xServer.winHandler.mouseEvent(MouseEventFlags.MOVE, dx.toFloat(), dy.toFloat(), 0)
        } else {
            xServer.injectPointerMoveDelta(dx, dy)
        }
    }

    fun mouseMove(x: Float, y: Float, action: Int) {
        when (action) {
            MotionEvent.ACTION_DOWN -> relativeMouseDrag = MouseDrag(x, y)
            MotionEvent.ACTION_MOVE -> relativeMouseDrag?.move(x, y)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> relativeMouseDrag = null
        }
    }

    // The control retains pointer ownership. Only movement is forwarded to the game.
    fun beginButtonCameraDrag(pointerId: Int, x: Float, y: Float) {
        buttonCameraDrags.put(pointerId, MouseDrag(x, y))
    }

    fun moveButtonCameraDrag(pointerId: Int, x: Float, y: Float): Boolean {
        val drag = buttonCameraDrags.get(pointerId) ?: return false
        drag.move(x, y)
        return true
    }

    fun endButtonCameraDrag(pointerId: Int) {
        buttonCameraDrags.remove(pointerId)
    }

    fun clearButtonCameraDrags() {
        buttonCameraDrags.clear()
    }

    private inner class MouseDrag(x: Float, y: Float) {
        private var lastX: Float
        private var lastY: Float
        private var lastRawX = x
        private var lastRawY = y
        private val motion = PointerAccel()

        init {
            val point = XForm.transformPoint(xform, x, y, transformed)
            lastX = point[0]
            lastY = point[1]
            motion.begin(SystemClock.uptimeMillis())
        }

        fun move(x: Float, y: Float) {
            val point = XForm.transformPoint(xform, x, y, transformed)
            motion.add(
                (point[0] - lastX) * sensitivity, (point[1] - lastY) * sensitivity,
                x - lastRawX, y - lastRawY, SystemClock.uptimeMillis(), density,
            )
            lastRawX = x
            lastRawY = y
            val dx = motion.x()
            val dy = motion.y()
            lastX = point[0]
            lastY = point[1]
            if (dx != 0 || dy != 0) moveDelta(dx, dy)
        }
    }

    fun setFourFingersTapCallback(callback: Runnable?) {
        fourFingersTapCallback = callback
    }

    private fun externalMouseMoveTo(x: Float, y: Float) {
        if (!xServer.isRelativeMouseMovement) {
            externalMouseAnchored = false
            moveAbsolute(x, y)
            return
        }
        if (!externalMouseAnchored) refreshDesktopTransform()
        val point = XForm.transformPoint(xform, x, y, transformed)
        if (!externalMouseAnchored) {
            externalMouseAnchored = true
            externalMouseLastX = point[0]
            externalMouseLastY = point[1]
            externalMouseMotion.reset()
            return
        }
        externalMouseMotion.add((point[0] - externalMouseLastX) * sensitivity, (point[1] - externalMouseLastY) * sensitivity)
        externalMouseLastX = point[0]
        externalMouseLastY = point[1]
        val dx = externalMouseMotion.x()
        val dy = externalMouseMotion.y()
        if (dx != 0 || dy != 0) xServer.winHandler.mouseEvent(MouseEventFlags.MOVE, dx.toFloat(), dy.toFloat(), 0)
    }

    private fun clickScrollButton(button: Button) {
        xServer.injectPointerButtonPress(button)
        xServer.injectPointerButtonRelease(button)
    }

    /** Vertical wheel movement in notches, with fractional motion carried between events. */
    fun injectWheel(scrollY: Float) {
        val notches = NativeInput.scroll(scrollState, NativeInput.WHEEL, scrollY, 0f, 0f, 0f, density)
        if (notches == 0) return
        if (xServer.isRelativeMouseMovement) {
            xServer.winHandler?.mouseEvent(MouseEventFlags.WHEEL, 0f, 0f, notches * WHEEL_DELTA)
        } else {
            val button = if (notches > 0) Button.BUTTON_SCROLL_UP else Button.BUTTON_SCROLL_DOWN
            repeat(abs(notches)) { clickScrollButton(button) }
        }
    }

    fun onExternalMouseEvent(event: MotionEvent): Boolean {
        if (!xServer.isLocalInputEnabled || !event.isFromSource(InputDevice.SOURCE_MOUSE)) return false
        when (event.action) {
            MotionEvent.ACTION_BUTTON_PRESS, MotionEvent.ACTION_BUTTON_RELEASE ->
                dispatchMouseButton(event.actionButton, event.action == MotionEvent.ACTION_BUTTON_PRESS)
            MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_EXIT -> externalMouseAnchored = false
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_HOVER_MOVE -> externalMouseMoveTo(event.x, event.y)
            MotionEvent.ACTION_SCROLL -> injectWheel(event.getAxisValue(MotionEvent.AXIS_VSCROLL))
            else -> return false
        }
        return true
    }

    private fun dispatchMouseButton(actionButton: Int, pressed: Boolean) {
        val button = when (actionButton) {
            MotionEvent.BUTTON_PRIMARY -> Button.BUTTON_LEFT
            MotionEvent.BUTTON_SECONDARY -> Button.BUTTON_RIGHT
            MotionEvent.BUTTON_TERTIARY -> Button.BUTTON_MIDDLE
            else -> return
        }
        if (xServer.isRelativeMouseMovement) {
            val flags = when (button) {
                Button.BUTTON_LEFT -> if (pressed) MouseEventFlags.LEFTDOWN else MouseEventFlags.LEFTUP
                Button.BUTTON_RIGHT -> if (pressed) MouseEventFlags.RIGHTDOWN else MouseEventFlags.RIGHTUP
                else -> if (pressed) MouseEventFlags.MIDDLEDOWN else MouseEventFlags.MIDDLEUP
            }
            xServer.winHandler.mouseEvent(flags, 0f, 0f, 0)
        } else if (pressed) {
            xServer.injectPointerButtonPress(button)
        } else {
            xServer.injectPointerButtonRelease(button)
        }
    }

    fun computeDeltaPoint(lastX: Float, lastY: Float, x: Float, y: Float, result: FloatArray) {
        XForm.transformPoint(xform, lastX, lastY, result)
        val previousX = result[0]
        val previousY = result[1]
        XForm.transformPoint(xform, x, y, result)
        result[0] -= previousX
        result[1] -= previousY
    }

    fun setTouchMode(mode: Int) {
        val selected = if (mode == MODE_TOUCHSCREEN) MODE_TOUCHSCREEN else MODE_TRACKPAD
        xServer.setSimulateTouchScreen(selected == MODE_TOUCHSCREEN)
        if (touchMode == selected) return
        touchMode = selected
        resetInputState()
    }

    fun setTapToClickEnabled(enabled: Boolean) {
        tapToClickEnabled = enabled
        if (!enabled) resetInputState()
    }

    fun isTapToClickEnabled(): Boolean = tapToClickEnabled

    fun setIgnoredPointerMask(mask: Int) {
        ignoredPointerMask = mask
    }

    private fun ignoresPointer(id: Int): Boolean =
        id in 0 until MAX_FINGERS && ignoredPointerMask and (1 shl id) != 0

    /** Releases every button owned by the view and discards all tracked pointers. */
    fun resetInputState() {
        longPressHandler.removeCallbacks(longPressRunnable)
        releaseTrackpadLeft()
        releaseTouchpadRight()
        releaseTouchscreenLeft()
        releaseStylusButton()
        longPressActive = false
        scrolling = false
        scrollState[NativeInput.PAD] = 0f
        fingers.fill(null)
        numFingers = 0
        cursorFinger = null
        externalMouseAnchored = false
        scrollState[NativeInput.WHEEL] = 0f
        ignoredPointerMask = 0
        relativeMouseDrag = null
        clearButtonCameraDrags()
        externalMouseMotion.reset()
        lastTapDownTime = 0
        screenGesture.fill(0L)
        gestureMode = -1
    }

    override fun onDetachedFromWindow() {
        resetInputState()
        super.onDetachedFromWindow()
    }

    override fun onPointerCaptureChange(hasCapture: Boolean) {
        super.onPointerCaptureChange(hasCapture)
        if (pointerCaptured && !hasCapture) {
            xServer.releasePointerButtons()
            xServer.winHandler?.releaseMouse()
            externalMouseAnchored = false
        }
        pointerCaptured = hasCapture
    }

    fun toggleFullscreen() {
        Handler().postDelayed(::refreshTransform, UPDATE_FORM_DELAYED_TIME)
    }

    fun setMouseEnabled(enabled: Boolean) {
        mouseEnabled = enabled
        if (!enabled) resetInputState()
    }

    companion object {
        const val MAX_TAP_MILLISECONDS: Short = 200
        const val TAP_TRAVEL_DP = 8f
        const val MODE_TRACKPAD = 0
        const val MODE_TOUCHSCREEN = 1
        const val MODE_OFF = 2

        private const val MAX_FINGERS = 32
        private const val CLICK_HOLD_MS = 30L
        private const val UPDATE_FORM_DELAYED_TIME = 50L
        private const val LONG_PRESS_RIGHT_CLICK_MS = 1000L
        private const val TOUCHSCREEN_DOUBLE_TAP_MS = 500L
        private const val TOUCHSCREEN_DOUBLE_TAP_DISTANCE_DP = 36f
        private const val WHEEL_DELTA = 120
    }
}
