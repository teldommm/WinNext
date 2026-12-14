package com.winlator.cmod.widget

import android.app.Activity
import android.os.Build
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View

/** Requests input samples as they arrive, without waiting for the next display frame. */
object UnbufferedInput {
    private val sources = InputDevice.SOURCE_CLASS_POINTER or
        InputDevice.SOURCE_CLASS_TRACKBALL or // Captured mouse.
        InputDevice.SOURCE_CLASS_POSITION or // Touchpads.
        InputDevice.SOURCE_CLASS_JOYSTICK

    @JvmStatic
    fun request(view: View?) {
        if (view != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            view.requestUnbufferedDispatch(sources)
        }
    }

    /** Android 9 and 10 can request unbuffered delivery for the current touch gesture. */
    @JvmStatic
    fun onTouchEvent(view: View, event: MotionEvent) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R && event.actionMasked == MotionEvent.ACTION_DOWN) {
            view.requestUnbufferedDispatch(event)
        }
    }

    /** Non-pointer sources follow focus, so register new focused views as well. */
    @JvmStatic
    fun install(activity: Activity, vararg views: View?) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        views.forEach(::request)
        val decor = activity.window.decorView
        request(decor.findFocus())
        decor.viewTreeObserver.addOnGlobalFocusChangeListener { _, newFocus -> request(newFocus) }
    }
}
