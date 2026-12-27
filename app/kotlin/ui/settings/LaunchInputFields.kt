package ui.settings

import app.resources.R
import ui.uiStr
import androidx.compose.runtime.*
import input.InputDefaults
import runtime.guest.WinHandler
import ui.theme.PreferenceToggle
import ui.theme.RevealSection

internal val gamepadApis = mapOf(
    "0" to uiStr(R.string.ui_off),
    WinHandler.FLAG_INPUT_TYPE_XINPUT.toString() to uiStr(R.string.ui_xinput),
    WinHandler.FLAG_INPUT_TYPE_DINPUT.toString() to uiStr(R.string.ui_dinput),
    (WinHandler.FLAG_INPUT_TYPE_XINPUT.toInt() or WinHandler.FLAG_INPUT_TYPE_DINPUT.toInt()).toString() to uiStr(R.string.ui_both)
)

@Composable
internal fun LaunchInputFields(
    local: Map<String, String>, parent: Map<String, String>, profiles: Map<String, String>,
    change: (String, String) -> Unit,
    gamepad: @Composable () -> Unit
) {
    val names = profiles.values.groupingBy { it }.eachCount()
    val choices = linkedMapOf("0" to uiStr(R.string.ui_off))
    profiles.filterKeys { it != "0" }.forEach { (id, name) ->
        choices[id] = if (names[name] == 1 && name != uiStr(R.string.ui_off)) name else uiStr(R.string.ui_profile_with_id, name, id)
    }
    val resolved = InputDefaults.resolve({ parent[it].orEmpty() }, { local[it].orEmpty() })
    val values = resolved.options()
    @Composable fun field(key: String, title: String, options: Map<String, String>? = null) {
        LaunchField(key, title, values.getValue(key), options, change)
    }
    SettingsCard {
        field(InputDefaults.PROFILE, uiStr(R.string.ui_launch_controls_profile), choices)
    }
    gamepad()
    SettingsCard {
        field(InputDefaults.MODE, uiStr(R.string.ui_launch_touch_mode), mapOf("0" to uiStr(R.string.ui_trackpad), "1" to uiStr(R.string.ui_touchscreen), "2" to uiStr(R.string.ui_off)))
        field(InputDefaults.RELATIVE, uiStr(R.string.ui_launch_relative_mouse))
        RevealSection(visible = resolved.mode != 2) {
            field("hideCursor", uiStr(R.string.ui_hide_cursor))
            field("tapToClick", uiStr(R.string.ui_launch_tap_to_click))
        }
    }
    SettingsCard {
        field(InputDefaults.WARP, uiStr(R.string.ui_launch_mouse_warp), mapOf("disable" to uiStr(R.string.disable), "enable" to uiStr(R.string.enable), "force" to uiStr(R.string.ui_force)))
    }
}

@Composable
internal fun LaunchField(
    key: String, title: String, value: String,
    options: Map<String, String>? = null,
    change: (String, String) -> Unit
) {
    when {
        options != null -> {
            val entries = if (value in options) options else options + (value to uiStr(R.string.ui_unavailable_off))
            SettingMappedChoice(title, value, entries) { change(key, it) }
        }
        else -> PreferenceToggle(title, value == "1") { change(key, if (it) "1" else "0") }
    }
}
