package ui.settings

import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import input.InputDefaults
import runtime.guest.WinHandler
import ui.theme.PreferenceToggle
import ui.theme.RevealSection

internal val gamepadApis = mapOf(
    "0" to "Off",
    WinHandler.FLAG_INPUT_TYPE_XINPUT.toString() to "XInput",
    WinHandler.FLAG_INPUT_TYPE_DINPUT.toString() to "DInput",
    (WinHandler.FLAG_INPUT_TYPE_XINPUT.toInt() or WinHandler.FLAG_INPUT_TYPE_DINPUT.toInt()).toString() to "Both"
)

@Composable
internal fun LaunchInputFields(
    local: Map<String, String>, parent: Map<String, String>, profiles: Map<String, String>,
    change: (String, String) -> Unit,
    gamepad: @Composable () -> Unit
) {
    val names = profiles.values.groupingBy { it }.eachCount()
    val choices = linkedMapOf("0" to "Off")
    profiles.filterKeys { it != "0" }.forEach { (id, name) ->
        choices[id] = if (names[name] == 1 && name != "Off") name else "$name (#$id)"
    }
    val resolved = InputDefaults.resolve({ parent[it].orEmpty() }, { local[it].orEmpty() })
    val values = resolved.options()
    @Composable fun field(key: String, title: String, options: Map<String, String>? = null) {
        LaunchField(key, title, values.getValue(key), options, change)
    }
    SettingsCard {
        field(InputDefaults.PROFILE, "Controls profile", choices)
        RevealSection(visible = values.getValue(InputDefaults.PROFILE) !in choices || values.getValue(InputDefaults.PROFILE) == "0") {
            Text("Select a profile to display touch controls.", Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    gamepad()
    SettingsCard {
        field(InputDefaults.MODE, "Touch mode", mapOf("0" to "Trackpad", "1" to "Touchscreen", "2" to "Off"))
        field(InputDefaults.RELATIVE, "Relative mouse")
        RevealSection(visible = resolved.mode != 2) {
            field("hideCursor", "Hide cursor")
            field("tapToClick", "Tap to click")
        }
    }
    SettingsCard {
        field(InputDefaults.WARP, "Mouse warp override", mapOf("disable" to "Disable", "enable" to "Enable", "force" to "Force"))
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
            val entries = if (value in options) options else options + (value to "Unavailable · Off")
            SettingMappedChoice(title, value, entries) { change(key, it) }
        }
        else -> PreferenceToggle(title, value == "1") { change(key, if (it) "1" else "0") }
    }
}
