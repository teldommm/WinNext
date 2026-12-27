package input.gamepad

import ui.uiStr
import app.resources.R
import android.view.KeyEvent
import android.view.MotionEvent
import input.controls.Binding
import org.json.JSONException
import org.json.JSONObject

/** A saved mapping from a physical controller input to a guest binding. */
class ExternalControllerBinding {
    var keyCode = 0
        set(value) {
            field = value.toShort().toInt()
        }

    var binding = Binding.NONE

    fun toJSONObject(): JSONObject? = try {
        JSONObject().put("keyCode", keyCode).put("binding", binding.name)
    } catch (_: JSONException) {
        null
    }

    override fun toString(): String = when (keyCode) {
        AXIS_X_NEGATIVE.toInt() -> uiStr(R.string.ui_axis_x_negative)
        AXIS_X_POSITIVE.toInt() -> uiStr(R.string.ui_axis_x_positive)
        AXIS_Y_NEGATIVE.toInt() -> uiStr(R.string.ui_axis_y_negative)
        AXIS_Y_POSITIVE.toInt() -> uiStr(R.string.ui_axis_y_positive)
        AXIS_Z_NEGATIVE.toInt() -> uiStr(R.string.ui_axis_z_negative)
        AXIS_Z_POSITIVE.toInt() -> uiStr(R.string.ui_axis_z_positive)
        AXIS_RZ_NEGATIVE.toInt() -> uiStr(R.string.ui_axis_rz_negative)
        AXIS_RZ_POSITIVE.toInt() -> uiStr(R.string.ui_axis_rz_positive)
        else -> KeyEvent.keyCodeToString(keyCode).replace("KEYCODE_", "").replace('_', ' ')
    }

    companion object {
        const val AXIS_X_NEGATIVE: Byte = -1
        const val AXIS_X_POSITIVE: Byte = -2
        const val AXIS_Y_NEGATIVE: Byte = -3
        const val AXIS_Y_POSITIVE: Byte = -4
        const val AXIS_Z_NEGATIVE: Byte = -5
        const val AXIS_Z_POSITIVE: Byte = -6
        const val AXIS_RZ_NEGATIVE: Byte = -7
        const val AXIS_RZ_POSITIVE: Byte = -8

        @JvmStatic
        fun getKeyCodeForAxis(axis: Int, sign: Byte): Int = when (axis) {
            MotionEvent.AXIS_X -> (if (sign > 0) AXIS_X_POSITIVE else AXIS_X_NEGATIVE).toInt()
            MotionEvent.AXIS_Y -> (if (sign > 0) AXIS_Y_POSITIVE else AXIS_Y_NEGATIVE).toInt()
            MotionEvent.AXIS_Z -> (if (sign > 0) AXIS_Z_POSITIVE else AXIS_Z_NEGATIVE).toInt()
            MotionEvent.AXIS_RZ -> (if (sign > 0) AXIS_RZ_POSITIVE else AXIS_RZ_NEGATIVE).toInt()
            MotionEvent.AXIS_HAT_X -> if (sign > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
            MotionEvent.AXIS_HAT_Y -> if (sign > 0) KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_UP
            else -> KeyEvent.KEYCODE_UNKNOWN
        }
    }
}
