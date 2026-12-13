package com.winlator.cmod.inputcontrols;

import com.winlator.cmod.math.NativeInput;
import android.graphics.Rect;

import com.winlator.cmod.widget.InputControlsView;
import com.winlator.cmod.widget.TouchpadView;

public class RangeScroller {
    private final InputControlsView inputControlsView;
    private final ControlElement element;
    private float scrollOffset;
    private float lastPosition;
    private long touchTime;
    private Binding binding = Binding.NONE;
    private boolean isActionDown = false;
    private boolean scrolling = false;
    private Binding heldBinding = Binding.NONE;
    private final Runnable hold = this::holdBinding;
    private final Runnable release = this::releaseBinding;

    public RangeScroller(InputControlsView inputControlsView, ControlElement element) {
        this.inputControlsView = inputControlsView;
        this.element = element;
    }

    public float getElementSize() {
        Rect boundingBox = element.getBoundingBox();
        return (float)Math.max(boundingBox.width(), boundingBox.height()) / element.getBindingCount();
    }

    public float getScrollSize() {
        return getElementSize() * element.getRange().max;
    }

    public float getScrollOffset() {
        return scrollOffset;
    }

    public Binding getBinding() {
        return binding;
    }

    public boolean isScrolling() {
        return scrolling;
    }

    public byte[] getRangeIndex() {
        ControlElement.Range range = element.getRange();
        byte from = (byte)NativeInput.rangeIndex(scrollOffset, getElementSize(), range.max);
        byte to = (byte)(from + element.getBindingCount() + 1);
        return new byte[]{from, to};
    }

    private Binding getBindingByPosition(float x, float y) {
        Rect boundingBox = element.getBoundingBox();
        ControlElement.Range range = element.getRange();
        float local = element.getOrientation() == 0 ? x - boundingBox.left : y - boundingBox.top;
        int index = NativeInput.rangeIndex(local + scrollOffset, getElementSize(), range.max);

        switch (range) {
            case FROM_A_TO_Z:
                return Binding.valueOf("KEY_"+((char)(65 + index)));
            case FROM_0_TO_9:
                return Binding.valueOf("KEY_"+((index + 1) % 10));
            case FROM_F1_TO_F12:
                return Binding.valueOf("KEY_F"+(index + 1));
            case FROM_NP0_TO_NP9:
                return Binding.valueOf("KEY_KP_"+((index + 1) % 10));
            default:
                return Binding.NONE;
        }
    }

    private boolean isTap() {
        return (System.currentTimeMillis() - touchTime) < TouchpadView.MAX_TAP_MILLISECONDS;
    }

    private void holdBinding() {
        if (heldBinding != Binding.NONE) return;
        heldBinding = binding;
        inputControlsView.handleInputEvent(heldBinding, true);
    }

    private void releaseBinding() {
        inputControlsView.removeCallbacks(release);
        if (heldBinding == Binding.NONE) return;
        inputControlsView.handleInputEvent(heldBinding, false);
        heldBinding = Binding.NONE;
    }

    public void cancelTouch() {
        inputControlsView.removeCallbacks(hold);
        releaseBinding();
        isActionDown = false;
        scrolling = false;
    }

    public void handleTouchDown(float x, float y) {
        cancelTouch();

        isActionDown = true;
        binding = getBindingByPosition(x, y);
        touchTime = System.currentTimeMillis();
        lastPosition = element.getOrientation() == 0 ? x : y;
        element.setBinding(Binding.NONE);

        inputControlsView.postDelayed(hold, TouchpadView.MAX_TAP_MILLISECONDS);
    }

    public void handleTouchMove(float x, float y) {
        if (isActionDown) {
            float position = element.getOrientation() == 0 ? x : y;
            float deltaPosition = position - lastPosition;

            float density = inputControlsView.getResources().getDisplayMetrics().density;
            float next = NativeInput.rangeScroll(scrollOffset, deltaPosition, getScrollSize(),
                    scrolling ? 0 : TouchpadView.TAP_TRAVEL_DP * density);
            if (!Float.isNaN(next)) {
                scrolling = true;
                inputControlsView.removeCallbacks(hold);
                releaseBinding();
                scrollOffset = next;
                lastPosition = position;
                inputControlsView.invalidate();
            }
        }
    }

    public void handleTouchUp() {
        if (isActionDown) {
            inputControlsView.removeCallbacks(hold);
            if (isTap() && !scrolling) {
                holdBinding();
                inputControlsView.postDelayed(release, 30);
            }
            else releaseBinding();
        }
        isActionDown = false;
    }
}
