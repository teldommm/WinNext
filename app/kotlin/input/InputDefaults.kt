package input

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
    val autoHide: Boolean,
    val opacity: Int
) {
    private fun overlay(extra: (String) -> String): InputDefaults {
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
            autoHide = flag("autoHide", autoHide),
            opacity = extra("controlsOpacity").toIntOrNull()?.coerceIn(0, 100) ?: opacity,
            warp = extra(WARP).takeIf { it == "enable" || it == "disable" || it == "force" } ?: warp
        )
    }

    companion object {
        const val PROFILE = "controlsProfile"
        const val SPEED = "cursorSpeedPercent"
        const val MODE = "touchMode"
        const val RELATIVE = "enableRelativeMouse"
        const val WARP = "mouseWarpOverride"

        val fields = mapOf(
            PROFILE to "0", SPEED to "100", MODE to "0", RELATIVE to "0", WARP to "disable",
            "cursorLock" to "1", "tapToClick" to "1", "hideCursor" to "0",
            "showControls" to "1", "touchFeedback" to "0", "autoHide" to "0", "controlsOpacity" to "85"
        )

        private val base = InputDefaults(
            profile = 0, speed = 100, mode = 0, relative = false, tap = true,
            hideCursor = false, warp = "disable", showControls = true,
            feedback = false, capture = true, autoHide = false, opacity = 85
        )

        fun resolve(container: (String) -> String, game: (String) -> String): InputDefaults =
            base.overlay(container).overlay(game)
    }
}
