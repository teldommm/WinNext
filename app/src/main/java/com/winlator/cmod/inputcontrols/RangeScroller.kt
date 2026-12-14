package com.winlator.cmod.inputcontrols

import android.os.SystemClock
import com.winlator.cmod.math.NativeInput
import com.winlator.cmod.widget.InputControlsView
import com.winlator.cmod.widget.TouchpadView

class RangeScroller(private val controls: InputControlsView, private val element: ControlElement) {
    var scrollOffset = 0f
        private set
    var binding = Binding.NONE
        private set
    var isScrolling = false
        private set

    private var lastPosition = 0f
    private var touchTime = 0L
    private var actionDown = false
    private var heldBinding = Binding.NONE
    private val hold = Runnable(::holdBinding)
    private val release = Runnable(::releaseBinding)

    val elementSize: Float
        get() {
            val box = element.boundingBox
            return maxOf(box.width(), box.height()).toFloat() / element.bindingCount
        }

    fun getRangeIndex(): ByteArray {
        val from = NativeInput.rangeIndex(scrollOffset, elementSize, element.range.max.toInt()).toByte()
        return byteArrayOf(from, (from + element.bindingCount + 1).toByte())
    }

    private fun bindingAt(x: Float, y: Float): Binding {
        val box = element.boundingBox
        val local = if (element.orientation.toInt() == 0) x - box.left else y - box.top
        val range = element.range
        val index = NativeInput.rangeIndex(local + scrollOffset, elementSize, range.max.toInt())
        val key = when (range) {
            ControlElement.Range.FROM_A_TO_Z -> "KEY_${'A' + index}"
            ControlElement.Range.FROM_0_TO_9 -> "KEY_${(index + 1) % 10}"
            ControlElement.Range.FROM_F1_TO_F12 -> "KEY_F${index + 1}"
            ControlElement.Range.FROM_NP0_TO_NP9 -> "KEY_KP_${(index + 1) % 10}"
            else -> return Binding.NONE
        }
        return Binding.valueOf(key)
    }

    private fun holdBinding() {
        if (heldBinding != Binding.NONE) return
        heldBinding = binding
        controls.handleInputEvent(heldBinding, true)
    }

    private fun releaseBinding() {
        controls.removeCallbacks(release)
        if (heldBinding == Binding.NONE) return
        controls.handleInputEvent(heldBinding, false)
        heldBinding = Binding.NONE
    }

    fun cancelTouch() {
        controls.removeCallbacks(hold)
        releaseBinding()
        actionDown = false
        isScrolling = false
    }

    fun handleTouchDown(x: Float, y: Float) {
        cancelTouch()
        actionDown = true
        binding = bindingAt(x, y)
        touchTime = SystemClock.uptimeMillis()
        lastPosition = position(x, y)
        element.setBinding(Binding.NONE)
        controls.postDelayed(hold, TouchpadView.MAX_TAP_MILLISECONDS.toLong())
    }

    fun handleTouchMove(x: Float, y: Float) {
        if (!actionDown) return
        val position = position(x, y)
        val slop = if (isScrolling) 0f else TouchpadView.TAP_TRAVEL_DP * controls.resources.displayMetrics.density
        val next = NativeInput.rangeScroll(scrollOffset, position - lastPosition, elementSize * element.range.max, slop)
        if (next.isNaN()) return
        isScrolling = true
        controls.removeCallbacks(hold)
        releaseBinding()
        scrollOffset = next
        lastPosition = position
        controls.invalidate()
    }

    fun handleTouchUp() {
        if (!actionDown) return
        controls.removeCallbacks(hold)
        if (!isScrolling && SystemClock.uptimeMillis() - touchTime < TouchpadView.MAX_TAP_MILLISECONDS) {
            holdBinding()
            controls.postDelayed(release, 30L)
        } else {
            releaseBinding()
        }
        actionDown = false
    }

    private fun position(x: Float, y: Float): Float = if (element.orientation.toInt() == 0) x else y
}
