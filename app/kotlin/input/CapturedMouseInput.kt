package com.winlator.cmod

import android.view.MotionEvent
import com.winlator.cmod.math.MotionAccumulator
import com.winlator.cmod.math.XForm
import com.winlator.cmod.widget.TouchpadView
import com.winlator.cmod.winhandler.MouseEventFlags
import com.winlator.cmod.winhandler.WinHandler
import com.winlator.cmod.xserver.Pointer.Button
import com.winlator.cmod.xserver.XServer

internal class CapturedMouseInput(
    private val xServer: XServer,
    private val winHandler: WinHandler,
    private val touchpad: TouchpadView
) {
    private val transform = XForm.getInstance()
    private val point = FloatArray(2)
    private val motion = MotionAccumulator()

    fun dispatch(event: MotionEvent, speed: Float) {
        when (event.action) {
            MotionEvent.ACTION_BUTTON_PRESS -> sendButton(event.actionButton, pressed = true)
            MotionEvent.ACTION_BUTTON_RELEASE -> sendButton(event.actionButton, pressed = false)
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_HOVER_MOVE -> move(event, speed)
            MotionEvent.ACTION_SCROLL -> touchpad.injectWheel(event.getAxisValue(MotionEvent.AXIS_VSCROLL))
        }
    }

    fun reset() = motion.reset()

    private fun sendButton(actionButton: Int, pressed: Boolean) {
        val button = when (actionButton) {
            MotionEvent.BUTTON_PRIMARY -> Button.BUTTON_LEFT
            MotionEvent.BUTTON_SECONDARY -> Button.BUTTON_RIGHT
            MotionEvent.BUTTON_TERTIARY -> Button.BUTTON_MIDDLE
            else -> return
        }
        if (xServer.isRelativeMouseMovement) {
            winHandler.mouseEvent(MouseEventFlags.getFlagFor(button, pressed), 0f, 0f, 0)
        } else if (pressed) {
            xServer.injectPointerButtonPress(button)
        } else {
            xServer.injectPointerButtonRelease(button)
        }
    }

    private fun move(event: MotionEvent, speed: Float) {
        // Every sample in the batch represents a relative movement.
        var rawX = event.x
        var rawY = event.y
        for (index in 0 until event.historySize) {
            rawX += event.getHistoricalX(index)
            rawY += event.getHistoricalY(index)
        }
        XForm.transformPoint(transform, rawX, rawY, point)
        val dx = point[0] * speed
        val dy = point[1] * speed
        if (xServer.isRelativeMouseMovement) {
            winHandler.mouseEvent(MouseEventFlags.MOVE, dx, dy, 0)
        } else {
            motion.add(dx, dy)
            if (motion.x() != 0 || motion.y() != 0) xServer.injectPointerMoveDelta(motion.x(), motion.y())
        }
    }
}
