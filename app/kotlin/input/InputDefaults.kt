package input

import android.content.SharedPreferences
import kotlin.math.roundToInt

internal data class InputDefaults(
    val profile: Int,
    val speed: Int,
    val mode: Int,
    val relative: Boolean,
    val tap: Boolean,
    val hideCursor: Boolean,
    val warp: String,
    val showControls: Boolean,
    val feedback: Boolean,
    val capture: Boolean,
    val autoHide: Boolean
) {
    private fun Boolean.flag() = if (this) "1" else "0"

    fun valueFor(key: String): String? = when (key) {
        PROFILE -> profile.toString()
        SPEED -> speed.toString()
        MODE -> mode.toString()
        RELATIVE -> relative.flag()
        "cursorLock" -> capture.flag()
        "tapToClick" -> tap.flag()
        "hideCursor" -> hideCursor.flag()
        "showControls" -> showControls.flag()
        "touchFeedback" -> feedback.flag()
        "autoHide" -> autoHide.flag()
        else -> null
    }

    fun forGame(extra: (String) -> String): InputDefaults {
        fun flag(key: String, inherited: Boolean) = when (extra(key)) {
            "1" -> true
            "0" -> false
            else -> inherited
        }
        return copy(
            profile = extra(PROFILE).toIntOrNull()?.takeIf { it >= 0 } ?: profile,
            speed = extra(SPEED).toIntOrNull()?.coerceIn(10, 200) ?: speed,
            mode = extra(MODE).toIntOrNull()?.takeIf { it in 0..2 } ?: mode,
            relative = flag(RELATIVE, relative),
            capture = flag("cursorLock", capture),
            tap = flag("tapToClick", tap),
            hideCursor = flag("hideCursor", hideCursor),
            showControls = flag("showControls", showControls),
            feedback = flag("touchFeedback", feedback),
            autoHide = flag("autoHide", autoHide)
        )
    }

    fun profileId(requested: Int, available: (Int) -> Boolean): Int = when {
        requested == 0 -> 0
        available(requested) -> requested
        profile > 0 && available(profile) -> profile
        else -> 0
    }

    companion object {
        const val PROFILE = "controlsProfile"
        const val SPEED = "cursorSpeedPercent"
        const val MODE = "touchMode"
        const val RELATIVE = "enableRelativeMouse"
        const val WARP = "mouseWarpOverride"

        fun read(p: SharedPreferences) = InputDefaults(
            p.getInt(PROFILE, 0),
            (p.getFloat("cursor_speed", 1f) * 100).roundToInt().coerceIn(10, 200),
            p.getInt(MODE, 0).coerceIn(0, 2),
            p.getBoolean(RELATIVE, false),
            p.getBoolean("tapToClick", true),
            p.getBoolean("hideCursor", false),
            p.getString(WARP, null) ?: "disable",
            p.getBoolean("show_touchscreen_controls_enabled", false),
            p.getBoolean("touchscreen_haptics_enabled", false),
            p.getBoolean("cursor_lock", true),
            p.getBoolean("touchscreen_timeout_enabled", false)
        )
    }
}
