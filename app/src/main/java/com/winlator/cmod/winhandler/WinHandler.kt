package com.winlator.cmod.winhandler

import android.content.Context
import android.hardware.input.InputManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import android.util.SparseArray
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.preference.PreferenceManager
import com.winlator.cmod.XServerDisplayActivity
import com.winlator.cmod.inputcontrols.DirectXInputSlots
import com.winlator.cmod.inputcontrols.ExternalController
import com.winlator.cmod.inputcontrols.FakeInputWriter
import com.winlator.cmod.widget.TouchHaptics
import java.util.concurrent.ConcurrentHashMap

class WinHandler(private val activity: XServerDisplayActivity) {
    private var runtime = nativeCreate()
    private var started = false
    @Volatile private var stopped = false
    @Volatile private var paused = false
    private var inputThread: Thread? = null
    private val feedback = IntArray(4)
    @Volatile private var onGetProcessInfoListener: OnGetProcessInfoListener? = null
    private val controllers = HashMap<Int, ExternalController>()
    private val activeControllers = SparseArray<ExternalController>()
    private val writers = arrayOfNulls<FakeInputWriter>(MAX_CONTROLLERS)
    // The input worker also reads the slot map.
    private val deviceToSlot = ConcurrentHashMap<Int, Int>()
    private val usedSlots = HashSet<Int>()
    private var fakeInputBasePath: String? = null
    @Volatile private var directXInputSlots: DirectXInputSlots? = null
    private var directXInputClosed = false
    @Volatile private var gamepadsReady = false
    @Volatile private var gamepadEnabled = true
    private var pendingSlot = -1
    private var fallbackSlot = -1
    private var mouseDisabled = false

    private val inputManager = activity.getSystemService(Context.INPUT_SERVICE) as InputManager
    private val inputDeviceListener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) = Unit
        override fun onInputDeviceChanged(deviceId: Int) = Unit

        override fun onInputDeviceRemoved(deviceId: Int) {
            if (stopped) return
            // Release controller bindings before dropping the slot.
            findKnownController(deviceId)?.let { controller ->
                activity.inputControlsView?.releaseExternalController(controller)
                controller.resetState()
            }
            releaseSlot(deviceId)
        }
    }

    private val preferences = PreferenceManager.getDefaultSharedPreferences(activity.baseContext)
    private val vibrationEnabledSlots = BooleanArray(MAX_CONTROLLERS) { slot ->
        preferences.getBoolean("vibration_slot_$slot", true)
    }

    init {
        inputManager.registerInputDeviceListener(inputDeviceListener, null)
    }

    @Synchronized
    private fun sendCommand(code: Int, text: String?, pid: Int, mask: Int, window: Long) {
        if (runtime == 0L || !nativeCommand(runtime, code, text?.toByteArray(), pid, mask, window)) {
            Log.w(TAG, "Guest command rejected: $code")
        }
    }

    fun exec(command: String) {
        val trimmed = command.trim { it <= ' ' }
        if (trimmed.isNotEmpty()) sendCommand(RequestCodes.EXEC.toInt(), trimmed, 0, 0, 0)
    }

    fun killProcess(processName: String?) = sendCommand(RequestCodes.KILL_PROCESS.toInt(), processName, 0, 0, 0)

    @Synchronized
    @JvmName("listProcesses")
    internal fun listProcesses(owner: OnGetProcessInfoListener?) {
        if (owner == null || onGetProcessInfoListener !== owner || runtime == 0L) return
        // The native inbox coalesces requests while a snapshot is outstanding.
        nativeCommand(runtime, RequestCodes.LIST_PROCESSES.toInt(), null, 0, 0, 0)
    }

    fun setProcessAffinity(processName: String?, affinityMask: Int) =
        sendCommand(RequestCodes.SET_PROCESS_AFFINITY.toInt(), processName, 0, affinityMask, 0)

    fun setProcessAffinity(pid: Int, affinityMask: Int) =
        sendCommand(RequestCodes.SET_PROCESS_AFFINITY.toInt(), null, pid, affinityMask, 0)

    @Synchronized
    fun setMouseDisabled(disabled: Boolean) {
        mouseDisabled = disabled
        if (runtime != 0L) nativeEnable(runtime, !paused && !disabled)
    }

    @Synchronized
    fun mouseEvent(flags: Int, dx: Float, dy: Float, wheelDelta: Int) {
        if (runtime != 0L && !paused && !mouseDisabled) nativeMouse(runtime, flags, dx, dy, wheelDelta)
    }

    @Synchronized
    fun releaseMouse() {
        if (runtime != 0L && !paused) nativeReleaseMouse(runtime)
    }

    @JvmOverloads
    fun bringToFront(processName: String?, handle: Long = 0) =
        sendCommand(RequestCodes.BRING_TO_FRONT.toInt(), processName, 0, 0, handle)

    @Synchronized
    @JvmName("setOnGetProcessInfoListener")
    internal fun setOnGetProcessInfoListener(listener: OnGetProcessInfoListener?) {
        if (runtime != 0L) nativeCancelProcesses(runtime)
        onGetProcessInfoListener = listener
    }

    fun setPaused(value: Boolean) {
        synchronized(this) {
            if (stopped || paused == value) return
            paused = value
            if (runtime != 0L) nativeEnable(runtime, !paused && !mouseDisabled)
        }
        activity.xServer?.isLocalInputEnabled = !value
        if (!value) return

        val heldControllers = HashSet<ExternalController>()
        for (index in 0 until activeControllers.size()) heldControllers.add(activeControllers.valueAt(index))
        val controls = activity.inputControlsView
        if (controls != null) controls.releaseSessionInput(heldControllers)
        else heldControllers.forEach { it.resetState() }
        activeControllers.clear()
        for (slot in 0 until MAX_CONTROLLERS) {
            writers[slot]?.reset()
            triggerVibration(0, 0, 0, slot)
        }
        TouchHaptics.shared(activity).stopAllRumble()
    }

    fun stop() {
        setPaused(true)
        synchronized(this) {
            if (stopped) return
            stopped = true
            gamepadsReady = false
            if (runtime != 0L) {
                if (started) nativeStop(runtime) else nativeDestroy(runtime)
                runtime = 0L
            }
        }
        inputManager.unregisterInputDeviceListener(inputDeviceListener)
    }

    fun closeAfterStop() {
        val thread = synchronized(this) { inputThread }
        var interrupted = false
        if (thread != null && thread !== Thread.currentThread()) {
            while (true) {
                try {
                    thread.join()
                    break
                } catch (_: InterruptedException) {
                    interrupted = true
                }
            }
        }
        synchronized(this) {
            inputThread = null
            closeFakeInputWriter()
        }
        if (interrupted) Thread.currentThread().interrupt()
    }

    @Synchronized
    private fun triggerVibration(strong: Int, weak: Int, durationMs: Int, slot: Int) {
        if (!isValidSlot(slot)) return
        val stop = strong <= 0 && weak <= 0
        if (!stop && (paused || stopped || !vibrationEnabledSlots[slot])) return
        val deviceId = deviceToSlot.entries.firstOrNull { it.value == slot }?.key ?: return
        if (deviceId == OSC_DEVICE_ID) {
            rumbleOnPhone(slot, strong, weak, durationMs)
            return
        }

        val device = InputDevice.getDevice(deviceId) ?: return
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = device.vibratorManager
            val ids = manager?.vibratorIds
            if (ids != null && ids.size > 1) {
                vibrateMotor(manager.getVibrator(ids[0]), if (stop) 0 else strong, durationMs)
                vibrateMotor(manager.getVibrator(ids[1]), if (stop) 0 else weak, durationMs)
                return
            }
            if (ids?.size == 1) manager.getVibrator(ids[0]) else null
        } else {
            device.vibrator
        }
        if (vibrator != null && vibrator.hasVibrator()) {
            vibrateMotor(vibrator, if (stop) 0 else maxOf(strong, weak), durationMs)
            return
        }

        // A single controller without a motor can use the phone if the on-screen pad is idle.
        if (!deviceToSlot.containsKey(OSC_DEVICE_ID) && (fallbackSlot == -1 || fallbackSlot == slot)) {
            fallbackSlot = slot
            rumbleOnPhone(slot, strong, weak, durationMs)
        }
    }

    private fun rumbleOnPhone(slot: Int, strong: Int, weak: Int, durationMs: Int) {
        TouchHaptics.shared(activity).rumble(slot, strong, weak, durationMs)
    }

    private fun vibrateMotor(motor: Vibrator?, magnitude: Int, durationMs: Int) {
        if (motor == null) return
        if (magnitude <= 0) {
            motor.cancel()
            return
        }
        val duration = if (durationMs > 0) durationMs else 10_000
        val amplitude = ((magnitude / 65535f) * 255).toInt().coerceIn(1, 255)
        motor.vibrate(VibrationEffect.createOneShot(duration.toLong(), amplitude))
    }

    private fun isValidSlot(slot: Int): Boolean = slot in 0 until MAX_CONTROLLERS

    fun isVibrationEnabledForSlot(slot: Int): Boolean = isValidSlot(slot) && vibrationEnabledSlots[slot]

    @Synchronized
    fun setVibrationEnabledForSlot(slot: Int, enabled: Boolean) {
        if (!isValidSlot(slot)) return
        if (!enabled) triggerVibration(0, 0, 0, slot)
        vibrationEnabledSlots[slot] = enabled
        preferences.edit().putBoolean("vibration_slot_$slot", enabled).apply()
    }

    fun getMaxControllers(): Int = MAX_CONTROLLERS

    private fun handleRequest(requestCode: Int) {
        when (requestCode) {
            RequestCodes.GET_PROCESS.toInt() -> {
                val listener: OnGetProcessInfoListener?
                val snapshot: ByteArray?
                synchronized(this) {
                    listener = onGetProcessInfoListener
                    snapshot = if (runtime == 0L) null else nativeTakeProcesses(runtime)
                }
                if (listener != null && snapshot != null) listener.onProcesses(snapshot)
            }
            EVDEV_RUMBLE, DIRECT_XINPUT_RUMBLE -> {
                if (requestCode == EVDEV_RUMBLE || directXInputSlots != null) {
                    triggerVibration(feedback[0], feedback[1], feedback[2], feedback[3])
                }
            }
        }
    }

    @Synchronized
    fun start(display: Long) {
        if (started || stopped) return
        val handle = runtime
        val status = if (handle == 0L) 0 else nativeStart(handle, display, fakeInputBasePath != null)
        if (status == 2) Log.w(TAG, "Vibration socket unavailable")
        if (status == 0) {
            nativeDestroy(handle)
            runtime = 0L
            Log.e(TAG, "Unable to start loopback transport")
            return
        }
        try {
            val thread = Thread({ pollInput(handle) }, "WinLite-input")
            inputThread = thread
            thread.start()
            started = true
        } catch (failure: Throwable) {
            inputThread = null
            runtime = 0L
            nativeDestroy(handle)
            throw failure
        }
    }

    private fun pollInput(handle: Long) {
        try {
            while (!stopped) {
                val event = nativePoll(handle, feedback)
                if (event == 0 || stopped) break
                try {
                    handleRequest(event)
                } catch (e: RuntimeException) {
                    Log.w(TAG, "Guest callback failed", e)
                }
            }
        } finally {
            synchronized(this) {
                if (runtime == handle) runtime = 0L
                nativeDestroy(handle)
            }
        }
    }

    fun sendGamepadState() {
        if (paused || !gamepadsReady) return
        val controls = activity.inputControlsView
        val profile = controls?.profile
        if (controls == null || profile == null) {
            releaseSlot(OSC_DEVICE_ID)
            return
        }

        val state = profile.gamepadState
        if (profile.isVirtualGamepad && controls.isShowTouchscreenControls) {
            // An idle on-screen pad leaves the first slot free for the pad being played.
            if (!deviceToSlot.containsKey(OSC_DEVICE_ID) && state.isNeutral) return
            val slot = assignSlot(OSC_DEVICE_ID)
            if (slot >= 0) writers[slot]?.writeGamepadState(state)
        } else {
            releaseSlot(OSC_DEVICE_ID)
        }
    }

    fun sendGamepadState(controller: ExternalController?) {
        if (controller == null || stopped || paused || !gamepadsReady) return

        val deviceId = controller.deviceId
        activeControllers.put(deviceId, controller)
        val output = controller.buildOutputState()
        // Duplicate idle input nodes should leave the available slots free.
        if (!deviceToSlot.containsKey(deviceId) && output.isNeutral) return

        val slot = assignSlot(deviceId)
        if (slot >= 0) {
            val writer = writers[slot] ?: return
            val speed = activity.inputControlsView?.touchpadView?.sensitivity ?: 1f
            writer.writeGamepadState(output, speed)
        }
    }

    /** Reserve one pad for Wine's initial enumeration; the first active device takes ownership. */
    fun prepareGamepadsForWine() {
        if (stopped) return
        try {
            if (gamepadEnabled && hasGamepadSource()) reservePendingSlot()
        } finally {
            gamepadsReady = !stopped
        }
    }

    private fun hasGamepadSource(): Boolean {
        for (id in InputDevice.getDeviceIds()) {
            val device = InputDevice.getDevice(id)
            if (device != null && ExternalController.isGameController(device)) return true
        }
        val controls = activity.inputControlsView ?: return false
        val profile = controls.profile ?: return false
        profile.prepareGamepad()
        return profile.isVirtualGamepad && controls.isShowTouchscreenControls
    }

    private fun reservePendingSlot() {
        if (pendingSlot >= 0) return
        for (slot in 0 until MAX_CONTROLLERS) {
            if (!usedSlots.add(slot)) continue
            pendingSlot = slot
            ensureWriter(slot)
            Log.d(TAG, "Reserved slot $slot for the first active pad")
            return
        }
    }

    private fun ensureWriter(slot: Int) {
        val path = fakeInputBasePath ?: return
        if (writers[slot] == null) writers[slot] = FakeInputWriter(path, slot, directXInputSlots)
    }

    private fun assignSlot(deviceId: Int): Int {
        if (!gamepadEnabled) return -1
        deviceToSlot[deviceId]?.let { return it }

        if (pendingSlot >= 0) {
            val slot = pendingSlot
            pendingSlot = -1
            deviceToSlot[deviceId] = slot
            ensureWriter(slot)
            Log.d(TAG, "Assigned device $deviceId to reserved slot $slot")
            return slot
        }

        for (slot in 0 until MAX_CONTROLLERS) {
            if (!usedSlots.add(slot)) continue
            deviceToSlot[deviceId] = slot
            ensureWriter(slot)
            Log.d(TAG, "Assigned device $deviceId to slot $slot")
            return slot
        }
        Log.w(TAG, "No slots available for device $deviceId")
        return -1
    }

    @Synchronized
    private fun releaseSlot(deviceId: Int) {
        controllers.remove(deviceId)
        activeControllers.remove(deviceId)
        deviceToSlot[deviceId]?.let { triggerVibration(0, 0, 0, it) }
        val slot = deviceToSlot.remove(deviceId) ?: return
        TouchHaptics.shared(activity).stopRumble(slot)
        if (fallbackSlot == slot) fallbackSlot = -1
        writers[slot]?.destroy()
        writers[slot] = null
        usedSlots.remove(slot)
        Log.d(TAG, "Device $deviceId disconnected (or OSC disabled). Slot released: $slot")
    }

    /** False for GamepadMode.NONE. Set before the guest starts. */
    fun setGamepadEnabled(enabled: Boolean) {
        gamepadEnabled = enabled
        val state = if (enabled) "enabled" else "disabled (Gamepad API: none)"
        Log.d(TAG, "Gamepad output $state")
    }

    @Synchronized
    fun setDirectXInputSlots(slots: DirectXInputSlots?) {
        if (stopped || directXInputClosed) {
            slots?.close()
            return
        }
        directXInputSlots = slots
    }

    private fun closeDirectXInputSlots() {
        directXInputClosed = true
        val slots = directXInputSlots
        directXInputSlots = null
        slots?.close()
    }

    fun setFakeInputPath(fakeInputPath: String?) {
        if (fakeInputPath.isNullOrEmpty()) return
        fakeInputBasePath = fakeInputPath
        Log.d(TAG, "FakeInputWriter base path set: $fakeInputPath")
    }

    private fun closeFakeInputWriter() {
        if (directXInputClosed) return
        for (slot in writers.indices) {
            writers[slot]?.destroy()
            writers[slot] = null
        }
        closeDirectXInputSlots()
        deviceToSlot.clear()
        usedSlots.clear()
        pendingSlot = -1
        controllers.clear()
        activeControllers.clear()
        fallbackSlot = -1
    }

    /** Use the active profile's controller so raw and remapped state share one owner. */
    private fun getController(deviceId: Int): ExternalController? {
        val configured = activity.inputControlsView?.profile?.getController(deviceId)
        val controller = configured ?: controllers[deviceId] ?: ExternalController.getController(deviceId)?.also {
            controllers[deviceId] = it
        }
        if (controller != null) activeControllers.put(deviceId, controller)
        return controller
    }

    /** Lookup without creating a device that may already be gone. */
    private fun findKnownController(deviceId: Int): ExternalController? =
        activity.inputControlsView?.profile?.getController(deviceId) ?: controllers[deviceId]

    fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (paused || stopped || !ExternalController.isJoystickDevice(event)) return false
        val controller = getController(event.deviceId) ?: return false
        if (!controller.updateStateFromMotionEvent(event)) return false
        // Bindings update remapped state and keys before the slot is written.
        activity.inputControlsView?.processExternalControllerMotion(controller)
        sendGamepadState(controller)
        return true
    }

    fun onKeyEvent(event: KeyEvent): Boolean {
        if (paused || stopped || !ExternalController.isControllerKeyEvent(event)) return false
        val controller = getController(event.deviceId) ?: return false
        if (event.repeatCount != 0) return false
        val handled = when (event.action) {
            KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP -> controller.updateStateFromKeyEvent(event)
            else -> false
        }
        if (handled) sendGamepadState(controller)
        return handled
    }

    companion object {
        init {
            System.loadLibrary("ludashix11")
        }

        const val FLAG_INPUT_TYPE_XINPUT: Byte = 0x04
        const val FLAG_INPUT_TYPE_DINPUT: Byte = 0x08
        const val DEFAULT_INPUT_TYPE: Byte = FLAG_INPUT_TYPE_XINPUT
        private const val TAG = "WinHandler"
        private const val MAX_CONTROLLERS = 4
        private const val OSC_DEVICE_ID = -1
        private const val DIRECT_XINPUT_RUMBLE = 14
        private const val EVDEV_RUMBLE = 15

        @JvmStatic private external fun nativeCreate(): Long
        @JvmStatic private external fun nativeStart(handle: Long, display: Long, rumble: Boolean): Int
        @JvmStatic private external fun nativeCommand(handle: Long, code: Int, text: ByteArray?, pid: Int, mask: Int, window: Long): Boolean
        @JvmStatic private external fun nativeMouse(handle: Long, flags: Int, x: Float, y: Float, wheel: Int)
        @JvmStatic private external fun nativeEnable(handle: Long, enabled: Boolean)
        @JvmStatic private external fun nativeReleaseMouse(handle: Long)
        @JvmStatic private external fun nativeTakeProcesses(handle: Long): ByteArray?
        @JvmStatic private external fun nativeCancelProcesses(handle: Long)
        @JvmStatic private external fun nativePoll(handle: Long, feedback: IntArray): Int
        @JvmStatic private external fun nativeStop(handle: Long)
        @JvmStatic private external fun nativeDestroy(handle: Long)
    }
}
