package com.winlator.cmod

import android.os.Bundle
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.appcompat.app.AppCompatActivity
import com.winlator.cmod.inputcontrols.Binding
import com.winlator.cmod.inputcontrols.ControlsProfile
import com.winlator.cmod.inputcontrols.ExternalController
import com.winlator.cmod.inputcontrols.ExternalControllerBinding
import com.winlator.cmod.inputcontrols.InputControlsManager
import com.winlator.cmod.math.Mathf
import com.winlator.cmod.ui.inputcontrols.ExternalControllerBindingItem
import com.winlator.cmod.ui.inputcontrols.ExternalControllerBindingsCallbacks
import com.winlator.cmod.ui.inputcontrols.ExternalControllerBindingsComposeHost
import com.winlator.cmod.ui.inputcontrols.ExternalControllerBindingsState
import kotlin.math.abs

class ExternalControllerBindingsActivity : AppCompatActivity() {
    private lateinit var profile: ControlsProfile
    private lateinit var controller: ExternalController
    private val screenState = ExternalControllerBindingsState()
    private var l2WasPressed = false
    private var r2WasPressed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val profileId = intent.getIntExtra("profile_id", 0)
        val loadedProfile = InputControlsManager.loadProfile(this, ControlsProfile.getProfileFile(this, profileId))
        val controllerId = intent.getStringExtra("controller_id")
        if (loadedProfile == null || controllerId == null) {
            finish()
            return
        }
        profile = loadedProfile

        val configured = profile.getController(controllerId)
        if (configured != null) {
            controller = configured
        } else {
            val connected = profile.addController(controllerId)
            if (connected == null) {
                finish()
                return
            }
            controller = connected
            profile.save()
        }

        refreshBindings()
        val labels = listOf(
            Binding.keyboardBindingLabels().asList(),
            Binding.mouseBindingLabels().asList(),
            Binding.gamepadBindingLabels().asList(),
        )
        setContentView(ExternalControllerBindingsComposeHost.create(
            this, controller.name, screenState, labels,
            object : ExternalControllerBindingsCallbacks {
                override fun onBack() = finish()

                override fun onRemove(keyCode: Int) {
                    val item = controller.getControllerBinding(keyCode) ?: return
                    controller.removeControllerBinding(item)
                    profile.save()
                    refreshBindings()
                }

                override fun onBindingSelected(keyCode: Int, type: Int, position: Int) {
                    val item = controller.getControllerBinding(keyCode) ?: return
                    val values = when (type) {
                        0 -> Binding.keyboardBindingValues()
                        1 -> Binding.mouseBindingValues()
                        2 -> Binding.gamepadBindingValues()
                        else -> return
                    }
                    val selected = values.getOrNull(position) ?: return
                    if (item.binding != selected) {
                        item.binding = selected
                        profile.save()
                        refreshBindings()
                    }
                }
            },
        ))
    }

    private fun refreshBindings() {
        val items = ArrayList<ExternalControllerBindingItem>()
        for (index in 0 until controller.controllerBindingCount) {
            val item = controller.getControllerBindingAt(index)
            val binding = item.binding
            val type = when {
                binding.isMouse -> 1
                binding.isGamepad -> 2
                else -> 0
            }
            items.add(ExternalControllerBindingItem(item.keyCode, item.toString(), type, binding.toString()))
        }
        screenState.update(items)
    }

    private fun updateControllerBinding(keyCode: Int, binding: Binding) {
        if (keyCode == KeyEvent.KEYCODE_UNKNOWN) return

        if (controller.getControllerBinding(keyCode) == null) {
            val entry = ExternalControllerBinding()
            entry.keyCode = keyCode
            entry.binding = binding
            controller.addControllerBinding(entry)
            profile.save()
            refreshBindings()
        }
        screenState.activate(keyCode)
    }

    private fun processJoystickInput() {
        val axes = intArrayOf(
            MotionEvent.AXIS_X, MotionEvent.AXIS_Y, MotionEvent.AXIS_Z,
            MotionEvent.AXIS_RZ, MotionEvent.AXIS_HAT_X, MotionEvent.AXIS_HAT_Y,
        )
        val state = controller.state
        val values = floatArrayOf(state.thumbLX, state.thumbLY, state.thumbRX, state.thumbRY, state.getDPadX().toFloat(), state.getDPadY().toFloat())
        for (index in axes.indices) {
            val value = values[index]
            // Ignore small motion along the other axis during a deliberate stick push.
            if (abs(value) >= 0.5f) {
                val sign = Mathf.sign(value)
                if (sign != 0.toByte()) {
                    updateControllerBinding(ExternalControllerBinding.getKeyCodeForAxis(axes[index], sign), Binding.NONE)
                }
            }
        }
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (matchesController(event.device) && ExternalController.isJoystickDevice(event) &&
            controller.updateStateFromMotionEvent(event)
        ) {
            val l2Value = maxOf(event.getAxisValue(MotionEvent.AXIS_LTRIGGER), event.getAxisValue(MotionEvent.AXIS_BRAKE))
            val r2Value = maxOf(event.getAxisValue(MotionEvent.AXIS_RTRIGGER), event.getAxisValue(MotionEvent.AXIS_GAS))
            val l2Pressed = l2Value > 0.8f
            if (l2Pressed && !l2WasPressed) updateControllerBinding(KeyEvent.KEYCODE_BUTTON_L2, Binding.NONE)
            l2WasPressed = l2Pressed
            val r2Pressed = r2Value > 0.8f
            if (r2Pressed && !r2WasPressed) updateControllerBinding(KeyEvent.KEYCODE_BUTTON_R2, Binding.NONE)
            r2WasPressed = r2Pressed

            processJoystickInput()
            return true
        }
        return super.dispatchGenericMotionEvent(event)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (isControllerKey(keyCode, event)) {
            updateControllerBinding(keyCode, Binding.NONE)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        isControllerKey(keyCode, event) || super.onKeyUp(keyCode, event)

    private fun matchesController(device: InputDevice?): Boolean =
        ::controller.isInitialized && device != null && ExternalController.isGameController(device) &&
            device.descriptor == controller.id

    private fun isControllerKey(keyCode: Int, event: KeyEvent): Boolean =
        matchesController(event.device) && ExternalController.isControllerKeyEvent(event) && when (keyCode) {
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B,
            KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_Y,
            KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1,
            KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_R2,
            KeyEvent.KEYCODE_BUTTON_THUMBL, KeyEvent.KEYCODE_BUTTON_THUMBR,
            KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_BUTTON_SELECT, KeyEvent.KEYCODE_BUTTON_MODE,
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER -> true
            else -> false
        }

    override fun finish() {
        super.finish()
        overridePendingTransition(R.anim.shared_axis_pop_enter, R.anim.shared_axis_pop_exit)
    }
}
