package com.winlite.input.gamepad

import android.content.Context
import android.content.SharedPreferences
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.preference.PreferenceManager
import com.winlite.input.controls.Binding
import com.winlite.input.controls.ControlElement
import com.winlite.input.math.NativeInput
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.Locale

class ExternalController {
    var name: String = ""
    var id: String = ""
    var deviceId: Int = -1
        get() {
            if (field == -1) {
                for (candidate in InputDevice.getDeviceIds()) {
                    if (InputDevice.getDevice(candidate)?.descriptor == id) {
                        field = candidate
                        break
                    }
                }
            }
            return field
        }

    private val controllerBindings = ArrayList<ExternalControllerBinding>()
    val controllerBindingCount: Int
        get() = controllerBindings.size
    val isConnected: Boolean
        get() = InputDevice.getDeviceIds().any { InputDevice.getDevice(it)?.descriptor == id }

    /** Physical input after applying the stick dead zone. */
    @JvmField val state = GamepadState()

    /** Output of the profile bindings, written by InputControlsView. */
    @JvmField val remappedState = GamepadState()
    private val outputState = GamepadState()

    private var capsDeviceId = Int.MIN_VALUE
    private var hasHat = false
    private var hasAnalogTriggers = false
    private var triggerLAxis = 0f
    private var triggerRAxis = 0f
    private var triggerLKey = false
    private var triggerRKey = false
    private val stickSample = FloatArray(10)

    private fun probeCaps(device: InputDevice?) {
        if (device == null || device.id == capsDeviceId) return
        capsDeviceId = device.id
        hasHat = device.getMotionRange(MotionEvent.AXIS_HAT_X) != null ||
            device.getMotionRange(MotionEvent.AXIS_HAT_Y) != null
        hasAnalogTriggers = device.getMotionRange(MotionEvent.AXIS_LTRIGGER) != null ||
            device.getMotionRange(MotionEvent.AXIS_BRAKE) != null ||
            device.getMotionRange(MotionEvent.AXIS_RTRIGGER) != null ||
            device.getMotionRange(MotionEvent.AXIS_GAS) != null
    }

    fun hasAnalogTriggers(): Boolean {
        // Key bindings may ask before the first motion event arrives.
        val currentDeviceId = deviceId
        if (currentDeviceId != -1) probeCaps(InputDevice.getDevice(currentDeviceId))
        return hasAnalogTriggers
    }

    fun resetState() {
        val neutral = GamepadState()
        state.copy(neutral)
        remappedState.copy(neutral)
        triggerLAxis = 0f
        triggerRAxis = 0f
        triggerLKey = false
        triggerRKey = false
    }

    /** Unbound physical inputs pass through alongside the output of the profile bindings. */
    fun buildOutputState(): GamepadState {
        val out = outputState
        out.copy(state)
        if (controllerBindings.isEmpty()) return out

        for (binding in controllerBindings) {
            if (binding.binding != Binding.NONE) maskSource(out, binding.keyCode)
        }

        val remapped = remappedState
        out.buttons = (out.buttons.toInt() or remapped.buttons.toInt()).toShort()
        for (direction in out.dpad.indices) out.dpad[direction] = out.dpad[direction] || remapped.dpad[direction]
        if (remapped.thumbLX != 0f) out.thumbLX = remapped.thumbLX
        if (remapped.thumbLY != 0f) out.thumbLY = remapped.thumbLY
        if (remapped.thumbRX != 0f) out.thumbRX = remapped.thumbRX
        if (remapped.thumbRY != 0f) out.thumbRY = remapped.thumbRY
        out.triggerL = maxOf(out.triggerL, remapped.triggerL)
        out.triggerR = maxOf(out.triggerR, remapped.triggerR)
        return out
    }

    private fun maskSource(out: GamepadState, keyCode: Int) {
        val direction = dpadIndex(keyCode)
        if (direction >= 0) {
            out.dpad[direction] = false
            return
        }
        when (keyCode) {
            ExternalControllerBinding.AXIS_X_NEGATIVE.toInt(),
            ExternalControllerBinding.AXIS_X_POSITIVE.toInt() -> out.thumbLX = 0f
            ExternalControllerBinding.AXIS_Y_NEGATIVE.toInt(),
            ExternalControllerBinding.AXIS_Y_POSITIVE.toInt() -> out.thumbLY = 0f
            ExternalControllerBinding.AXIS_Z_NEGATIVE.toInt(),
            ExternalControllerBinding.AXIS_Z_POSITIVE.toInt() -> out.thumbRX = 0f
            ExternalControllerBinding.AXIS_RZ_NEGATIVE.toInt(),
            ExternalControllerBinding.AXIS_RZ_POSITIVE.toInt() -> out.thumbRY = 0f
            else -> {
                val index = getButtonIdxByKeyCode(keyCode)
                if (index == IDX_BUTTON_L2.toInt()) out.triggerL = 0f
                if (index == IDX_BUTTON_R2.toInt()) out.triggerR = 0f
                if (index >= 0) out.setPressed(index, false)
            }
        }
    }

    fun getControllerBinding(keyCode: Int): ExternalControllerBinding? =
        controllerBindings.firstOrNull { it.keyCode == keyCode }

    fun getControllerBindingAt(index: Int): ExternalControllerBinding = controllerBindings[index]

    fun addControllerBinding(binding: ExternalControllerBinding) {
        if (getControllerBinding(binding.keyCode) == null) controllerBindings.add(binding)
    }

    fun removeControllerBinding(binding: ExternalControllerBinding) {
        controllerBindings.remove(binding)
    }

    fun toJSONObject(): JSONObject? {
        if (controllerBindings.isEmpty()) return null
        return try {
            val bindings = JSONArray()
            for (binding in controllerBindings) bindings.put(binding.toJSONObject())
            JSONObject().put("id", id).put("name", name).put("controllerBindings", bindings)
        } catch (_: JSONException) {
            null
        }
    }

    override fun equals(other: Any?): Boolean =
        this === other || (other is ExternalController && id.isNotEmpty() && id == other.id)

    override fun hashCode(): Int = if (id.isEmpty()) System.identityHashCode(this) else id.hashCode()

    private fun processJoystickInput(event: MotionEvent) {
        val device = event.device
        for ((index, axis) in STICK_AXES.withIndex()) {
            val range = device?.getMotionRange(axis, event.source)
            stickSample[index] = if (range == null) 0f else event.getAxisValue(axis)
            stickSample[index + STICK_AXES.size] = range?.flat ?: 0f
        }
        if (hasAnalogTriggers) {
            stickSample[8] = readTrigger(event, MotionEvent.AXIS_LTRIGGER, MotionEvent.AXIS_BRAKE)
            stickSample[9] = readTrigger(event, MotionEvent.AXIS_RTRIGGER, MotionEvent.AXIS_GAS)
        }
        NativeInput.physical(stickSample, ControlElement.STICK_DEAD_ZONE)
        if (hasAnalogTriggers) {
            triggerLAxis = stickSample[8]
            triggerRAxis = stickSample[9]
            updateTriggers()
        }
        state.thumbLX = stickSample[0]
        state.thumbLY = stickSample[1]
        state.thumbRX = stickSample[2]
        state.thumbRY = stickSample[3]

        // Without HAT axes, only real D-pad key events change the D-pad state.
        if (hasHat) {
            val axisX = event.getAxisValue(MotionEvent.AXIS_HAT_X)
            val axisY = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
            state.dpad[0] = axisY == -1f
            state.dpad[1] = axisX == 1f
            state.dpad[2] = axisY == 1f
            state.dpad[3] = axisX == -1f
        }
    }

    private fun readTrigger(event: MotionEvent, primary: Int, fallback: Int): Float {
        val value = event.getAxisValue(primary)
        return if (value == 0f) event.getAxisValue(fallback) else value
    }

    private fun updateTriggers() {
        state.triggerL = if (hasAnalogTriggers) triggerLAxis else if (triggerLKey) 1f else 0f
        state.triggerR = if (hasAnalogTriggers) triggerRAxis else if (triggerRKey) 1f else 0f
        state.setPressed(IDX_BUTTON_L2.toInt(), state.triggerL >= 0.5f)
        state.setPressed(IDX_BUTTON_R2.toInt(), state.triggerR >= 0.5f)
    }

    fun updateStateFromMotionEvent(event: MotionEvent): Boolean {
        if (!isJoystickDevice(event)) return false
        probeCaps(event.device)
        // The input is absolute, so only the newest sample in each batch matters.
        processJoystickInput(event)
        return true
    }

    fun updateStateFromKeyEvent(event: KeyEvent): Boolean {
        val pressed = event.action == KeyEvent.ACTION_DOWN
        val keyCode = event.keyCode
        probeCaps(event.device)
        when (val index = getButtonIdxByKeyCode(keyCode)) {
            IDX_BUTTON_L2.toInt() -> {
                triggerLKey = pressed
                updateTriggers()
            }
            IDX_BUTTON_R2.toInt() -> {
                triggerRKey = pressed
                updateTriggers()
            }
            -1 -> {
                val direction = dpadIndex(keyCode)
                if (direction < 0) return false
                // Consume stick-generated fallback keys without changing the physical D-pad.
                if (event.flags and KeyEvent.FLAG_FALLBACK == 0) state.dpad[direction] = pressed
            }
            else -> state.setPressed(index, pressed)
        }
        return true
    }

    companion object {
        const val IDX_BUTTON_A: Byte = 0
        const val IDX_BUTTON_B: Byte = 1
        const val IDX_BUTTON_X: Byte = 2
        const val IDX_BUTTON_Y: Byte = 3
        const val IDX_BUTTON_L1: Byte = 4
        const val IDX_BUTTON_R1: Byte = 5
        const val IDX_BUTTON_SELECT: Byte = 6
        const val IDX_BUTTON_START: Byte = 7
        const val IDX_BUTTON_L3: Byte = 8
        const val IDX_BUTTON_R3: Byte = 9
        const val IDX_BUTTON_L2: Byte = 10
        const val IDX_BUTTON_R2: Byte = 11

        private const val BLOCKED_DEVICES = "blocked_controller_descriptors"
        @Volatile private var devicePreferences: SharedPreferences? = null
        private val STICK_AXES = intArrayOf(MotionEvent.AXIS_X, MotionEvent.AXIS_Y, MotionEvent.AXIS_Z, MotionEvent.AXIS_RZ)
        private val GAMEPAD_KEYS = intArrayOf(
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BUTTON_X,
            KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_BUTTON_SELECT,
            KeyEvent.KEYCODE_BUTTON_MODE, KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1,
            KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_R2, KeyEvent.KEYCODE_BUTTON_THUMBL,
            KeyEvent.KEYCODE_BUTTON_THUMBR, KeyEvent.KEYCODE_BUTTON_1, KeyEvent.KEYCODE_BUTTON_2,
        )

        @JvmStatic
        fun initializeDevicePreferences(context: Context) {
            devicePreferences = PreferenceManager.getDefaultSharedPreferences(context.applicationContext)
        }

        @JvmStatic
        fun isBlocked(descriptor: String?): Boolean =
            descriptor != null && devicePreferences?.getStringSet(BLOCKED_DEVICES, emptySet())?.contains(descriptor) == true

        @JvmStatic
        @Synchronized
        fun setBlocked(descriptor: String, blocked: Boolean) {
            val preferences = devicePreferences ?: return
            val descriptors = preferences.getStringSet(BLOCKED_DEVICES, emptySet()).orEmpty().toMutableSet()
            if (blocked) descriptors.add(descriptor) else descriptors.remove(descriptor)
            preferences.edit().putStringSet(BLOCKED_DEVICES, descriptors).apply()
        }

        @JvmStatic
        fun getControllers(): ArrayList<ExternalController> = getControllers(false)

        @JvmStatic
        fun getControllers(includeBlocked: Boolean): ArrayList<ExternalController> {
            val controllers = ArrayList<ExternalController>()
            val ids = InputDevice.getDeviceIds()
            for (index in ids.indices.reversed()) {
                val device = InputDevice.getDevice(ids[index]) ?: continue
                if (isControllerCandidate(device) && (includeBlocked || !isBlocked(device.descriptor))) {
                    controllers.add(fromDevice(device))
                }
            }
            return controllers
        }

        @JvmStatic
        fun getController(id: String?): ExternalController? = getControllers().firstOrNull { it.id == id }

        @JvmStatic
        fun getController(deviceId: Int): ExternalController? {
            val device = InputDevice.getDevice(deviceId) ?: return null
            return if (isGameController(device)) fromDevice(device).apply { this.deviceId = deviceId } else null
        }

        private fun fromDevice(device: InputDevice): ExternalController =
            ExternalController().apply {
                id = device.descriptor.orEmpty()
                name = device.name.orEmpty()
            }

        @JvmStatic
        fun isGameController(device: InputDevice?): Boolean =
            device != null && isControllerCandidate(device) && !isBlocked(device.descriptor)

        private fun isControllerCandidate(device: InputDevice): Boolean {
            if (device.isVirtual || device.name?.lowercase(Locale.ROOT)?.contains("uinput-fpc") == true) return false
            val gamepad = device.supportsSource(InputDevice.SOURCE_GAMEPAD)
            val joystick = device.supportsSource(InputDevice.SOURCE_JOYSTICK) &&
                !device.supportsSource(InputDevice.SOURCE_MOUSE)
            if (!gamepad && !joystick) return false
            if (device.keyboardType != InputDevice.KEYBOARD_TYPE_ALPHABETIC) return true
            return device.motionRanges.any { it.source and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK } ||
                device.hasKeys(*GAMEPAD_KEYS).any { it }
        }

        @JvmStatic
        fun isControllerKeyEvent(event: KeyEvent): Boolean {
            val device = event.device
            return !isBlocked(device?.descriptor) && isGamepadEvent(event, device)
        }

        @JvmStatic
        fun isBlockedControllerKeyEvent(event: KeyEvent): Boolean {
            val device = event.device
            return isBlocked(device?.descriptor) && isGamepadEvent(event, device)
        }

        @JvmStatic
        fun isBlockedControllerMotionEvent(event: MotionEvent): Boolean =
            event.isFromSource(InputDevice.SOURCE_JOYSTICK) && isBlocked(event.device?.descriptor)

        private fun isGamepadEvent(event: KeyEvent, device: InputDevice?): Boolean {
            val key = event.keyCode
            if (KeyEvent.isGamepadButton(key)) return true
            val keyboard = event.isFromSource(InputDevice.SOURCE_KEYBOARD)
            if (!keyboard && (event.isFromSource(InputDevice.SOURCE_GAMEPAD) ||
                    event.isFromSource(InputDevice.SOURCE_JOYSTICK))
            ) return true

            val navigationKey = key == KeyEvent.KEYCODE_BACK || key == KeyEvent.KEYCODE_HOME ||
                key in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_CENTER
            return navigationKey && event.flags and KeyEvent.FLAG_FALLBACK == 0 &&
                device != null && isControllerCandidate(device) &&
                (device.keyboardType != InputDevice.KEYBOARD_TYPE_ALPHABETIC ||
                    (!keyboard && event.isFromSource(InputDevice.SOURCE_DPAD)))
        }

        @JvmStatic
        fun isJoystickDevice(event: MotionEvent): Boolean =
            event.isFromSource(InputDevice.SOURCE_JOYSTICK) && event.action == MotionEvent.ACTION_MOVE &&
                isGameController(event.device)

        @JvmStatic
        fun getButtonIdxByKeyCode(keyCode: Int): Int = when (keyCode) {
            KeyEvent.KEYCODE_BUTTON_A -> IDX_BUTTON_A.toInt()
            KeyEvent.KEYCODE_BUTTON_B -> IDX_BUTTON_B.toInt()
            KeyEvent.KEYCODE_BUTTON_X -> IDX_BUTTON_X.toInt()
            KeyEvent.KEYCODE_BUTTON_Y -> IDX_BUTTON_Y.toInt()
            KeyEvent.KEYCODE_BUTTON_L1 -> IDX_BUTTON_L1.toInt()
            KeyEvent.KEYCODE_BUTTON_R1 -> IDX_BUTTON_R1.toInt()
            KeyEvent.KEYCODE_BUTTON_SELECT -> IDX_BUTTON_SELECT.toInt()
            KeyEvent.KEYCODE_BUTTON_START -> IDX_BUTTON_START.toInt()
            KeyEvent.KEYCODE_BUTTON_THUMBL -> IDX_BUTTON_L3.toInt()
            KeyEvent.KEYCODE_BUTTON_THUMBR -> IDX_BUTTON_R3.toInt()
            KeyEvent.KEYCODE_BUTTON_L2 -> IDX_BUTTON_L2.toInt()
            KeyEvent.KEYCODE_BUTTON_R2 -> IDX_BUTTON_R2.toInt()
            else -> -1
        }

        private fun dpadIndex(keyCode: Int): Int = when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> 0
            KeyEvent.KEYCODE_DPAD_RIGHT -> 1
            KeyEvent.KEYCODE_DPAD_DOWN -> 2
            KeyEvent.KEYCODE_DPAD_LEFT -> 3
            else -> -1
        }
    }
}
