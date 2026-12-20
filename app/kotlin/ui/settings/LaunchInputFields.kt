package ui.settings

import ui.hud.OverlayOptions
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import input.InputDefaults
import runtime.guest.WinHandler
import ui.theme.PreferencePercent
import ui.theme.PreferenceToggle
import ui.theme.TablerIcons
import kotlin.math.roundToInt

internal val controlKeys = InputDefaults.fields.keys + (0 until WinHandler.MAX_CONTROLLERS).map { "vibration_slot_$it" }
internal val launchKeys = controlKeys + OverlayOptions.keys

@Composable
internal fun LaunchInputFields(
    local: Map<String, String>, parent: Map<String, String>, profiles: Map<String, String>,
    change: (String, String?) -> Unit
) {
    val game = parent.isNotEmpty()
    val names = profiles.values.groupingBy { it }.eachCount()
    val choices = linkedMapOf("0" to "Off")
    profiles.filterKeys { it != "0" }.forEach { (id, name) ->
        choices[id] = if (names[name] == 1 && name != "Off") name else "$name (#$id)"
    }
    val resolved = InputDefaults.resolve({ parent[it].orEmpty() }, { local[it].orEmpty() })
    val options = resolved.options()
    fun value(key: String) = options[key] ?: sequenceOf(local[key], parent[key]).firstOrNull { it == "0" || it == "1" } ?: "1"
    @Composable fun field(key: String, title: String, options: Map<String, String>? = null, range: IntRange? = null) {
        LaunchField(key, title, value(key), game && key in local, options, range, change)
    }
    if (game) Text("Uses container settings. Tap ↶ to reset a change.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    SettingsCard {
        field(InputDefaults.PROFILE, "Controls profile", choices)
        if (value(InputDefaults.PROFILE) !in choices || value(InputDefaults.PROFILE) == "0") {
            Text("Select a profile to display touch controls.", Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (resolved.profile > 0 && resolved.profile.toString() in choices) {
            field("showControls", "Touch controls")
            if (resolved.showControls) {
                field("controlsOpacity", "Controls opacity", range = 0..100)
                field("touchFeedback", "Touch feedback")
                field("autoHide", "Auto-hide controls")
            }
        }
    }
    SettingsCard {
        field(InputDefaults.MODE, "Touch mode", mapOf("0" to "Trackpad", "1" to "Touchscreen", "2" to "Off"))
        field(InputDefaults.SPEED, "Cursor speed", range = 10..200)
        if (resolved.mode != 2) field("tapToClick", "Tap to click")
        field(InputDefaults.RELATIVE, "Relative mouse")
        field("cursorLock", "Mouse capture")
        if (resolved.mode != 2) field("hideCursor", "Hide cursor")
        field(InputDefaults.WARP, "Mouse warp override", mapOf("disable" to "Disable", "enable" to "Enable", "force" to "Force"))
    }
    SettingsCard {
        for (slot in 0 until WinHandler.MAX_CONTROLLERS) field("vibration_slot_$slot", "Vibration · Gamepad " + (slot + 1))
    }
}

@Composable
internal fun LaunchField(
    key: String, title: String, value: String, overridden: Boolean,
    options: Map<String, String>? = null, range: IntRange? = null,
    change: (String, String?) -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            when {
                options != null -> {
                    val entries = if (value in options) options else options + (value to "Unavailable · Off")
                    SettingMappedChoice(title, value, entries) { change(key, it) }
                }
                range != null -> {
                    val current = (value.toIntOrNull() ?: range.first).coerceIn(range).toFloat()
                    var draft by remember(key, current) { mutableFloatStateOf(current) }
                    PreferencePercent(title, draft, range.first.toFloat()..range.last.toFloat(),
                        { draft = it }, { change(key, draft.roundToInt().toString()); draft = current })
                }
                else -> PreferenceToggle(title, value == "1") { change(key, if (it) "1" else "0") }
            }
        }
        if (overridden) IconButton(onClick = { change(key, null) }) {
            Icon(TablerIcons.ArrowBackUp, "Use container for $title", tint = MaterialTheme.colorScheme.primary)
        }
    }
}
