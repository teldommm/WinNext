package com.winlite.input.fakeinput

import android.util.Log
import com.winlite.input.controls.ControlElement
import com.winlite.input.gamepad.GamepadState
import com.winlite.input.xinput.DirectXInputSlots
import java.io.File

/** One owner per slot. Both readers receive the same native snapshot. */
class FakeInputWriter(directory: String, private val slot: Int, private val direct: DirectXInputSlots?) {
    private val neutral = GamepadState()
    private var writer: Long
    private var failed = false

    init {
        val dir = File(directory)
        dir.mkdirs()
        writer = nativeCreate(File(dir, "event$slot").absolutePath.toByteArray())
        if (writer == 0L) throw OutOfMemoryError("Gamepad writer")
        reset()
    }

    @Synchronized
    fun reset() = writeGamepadState(neutral)

    @Synchronized
    fun destroy() {
        if (writer == 0L) return
        synchronized(direct ?: this) {
            nativeDestroy(writer, direct?.handleLocked() ?: 0L, slot)
        }
        writer = 0L
    }

    fun writeGamepadState(state: GamepadState) = writeGamepadState(state, 1f)

    @Synchronized
    fun writeGamepadState(state: GamepadState, speed: Float) {
        if (writer == 0L) return
        val x = when {
            state.dpad[3] -> -1
            state.dpad[1] -> 1
            else -> 0
        }
        val y = when {
            state.dpad[0] -> -1
            state.dpad[2] -> 1
            else -> 0
        }
        val ok = synchronized(direct ?: this) {
            nativeWrite(
                writer, direct?.handleLocked() ?: 0L, slot, state.buttons.toInt(),
                state.thumbLX, state.thumbLY, state.thumbRX, state.thumbRY,
                state.triggerL, state.triggerR, x, y, speed, ControlElement.STICK_DEAD_ZONE,
            )
        }
        if (!ok && !failed) Log.w("FakeInputWriter", "Cannot write event$slot")
        failed = !ok
    }

    companion object {
        init {
            System.loadLibrary("winlite_platform")
        }

        @JvmStatic private external fun nativeCreate(path: ByteArray): Long

        @JvmStatic
        private external fun nativeWrite(
            writer: Long, direct: Long, slot: Int, buttons: Int,
            lx: Float, ly: Float, rx: Float, ry: Float, lt: Float, rt: Float,
            x: Int, y: Int, speed: Float, deadZone: Float,
        ): Boolean

        @JvmStatic private external fun nativeDestroy(writer: Long, direct: Long, slot: Int)
    }
}
