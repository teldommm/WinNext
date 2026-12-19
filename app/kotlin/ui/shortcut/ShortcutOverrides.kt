package ui.shortcut

import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import audio.AudioOutputSettings
import audio.direct.DirectAudioDriver
import container.Container
import container.Shortcut
import graphics.GpuTurbo
import graphics.VulkanPacer
import input.InputDefaults
import input.xinput.DirectXInput
import runtime.EnvVars
import runtime.LaunchOverrides
import runtime.cpu.GameThreadHints
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import ui.theme.DialogButtonTone
import ui.theme.ThemedDialog
import ui.theme.ThemedDialogActionRow
import ui.theme.ThemedDialogButton
import ui.theme.ThemedDialogMessage
import ui.theme.ThemedDialogScrollBody
import ui.theme.ThemedDialogTitle
import ui.settings.SettingsCard
import ui.settings.SettingsDivider

private val globalKeys = setOf(InputDefaults.PROFILE, InputDefaults.MODE, InputDefaults.RELATIVE, InputDefaults.SPEED)

// Only launch options belong here. Never infer reset targets from arbitrary .desktop metadata.
private val launchKeys = globalKeys + setOf(
    "screenSize", "perfHint", VulkanPacer.EXTRA_ENABLED, "surfaceFormat", "surfaceUbwc",
    "rendererPresentMode", "rendererSwapRB", "rendererDriverId", "rendererFilterMode",
    "graphicsDriver", "dxwrapper", "displayMode", "hudMode", "lc_all", "midiSoundFont",
    "audioDriver", DirectAudioDriver.EXTRA_MIC, AudioOutputSettings.API, AudioOutputSettings.BUFFER,
    AudioOutputSettings.LATENCY, "exclusiveXInput", "inputType", DirectXInput.EXTRA_ENABLED,
    "emulator", Container.EXTRA_EMULATOR64, "fexcoreVersion", "box64Version", "fexcorePreset",
    "box64Preset", "forceSsbs", "startupSelection", "syncCpuTopology", "threadPlacement",
    GameThreadHints.EXTRA_ENABLED, GpuTurbo.EXTRA_ENABLED, "cpuList", "sharpnessEffect",
    "sharpnessLevel", "sharpnessDenoise"
)
private val configs = mapOf("graphicsDriverConfig" to ';', "dxwrapperConfig" to ',', "wincomponents" to ',')
private val words = Regex("([a-z0-9])([A-Z])")

internal data class GameOverride(val key: String, val field: String?, val value: String) {
    fun label(): String = when (key) {
        "envVars", "removedEnvVars" -> field ?: "Environment variables"
        "graphicsDriverConfig" -> "Graphics · " + if (field == "version") "Driver version" else title()
        "dxwrapperConfig" -> if (field == "version") "DXVK version" else "DirectX · " + title()
        "wincomponents" -> shortcutComponentRows.firstOrNull { it.first == field }?.second ?: title()
        "lc_all" -> "Locale"
        "inputType" -> "Gamepad API"
        InputDefaults.SPEED -> "Cursor speed"
        else -> title()
    }

    private fun title() = (field ?: key).replace(words, "$1 $2").replace('_', ' ').replaceFirstChar { it.uppercase() }

    fun resetChange(shortcut: Shortcut): Pair<String, String?> {
        if (field == null) return key to null
        val raw = shortcut.getExtra(key)
        val separator = configs[key]
        val remaining = if (separator == null) {
            EnvVars(raw).apply { remove(field) }.toString()
        } else {
            LaunchOverrides.fields(raw, separator).apply { remove(field) }
                .entries.joinToString(separator.toString()) { (k, v) -> "$k=$v" }
        }
        return key to remaining.ifEmpty { null }
    }
}

internal fun Shortcut.gameOverrides(): List<GameOverride> = buildList {
    for (key in launchKeys) getExtra(key, null)?.let { add(GameOverride(key, null, it)) }
    for ((key, separator) in configs) {
        for ((field, value) in LaunchOverrides.fields(getExtra(key), separator)) {
            add(GameOverride(key, field, value))
        }
    }
    for (key in listOf("envVars", "removedEnvVars")) {
        val raw = getExtra(key, null) ?: continue
        if (raw.isEmpty() && key == "envVars") add(GameOverride(key, null, "Empty"))
        val vars = EnvVars(raw)
        for (name in vars) add(GameOverride(key, name, if (key == "removedEnvVars") "Removed" else vars[name]))
    }
}

@Composable
internal fun ShortcutEditorState.Source(key: String, field: String? = null, detail: String = "") {
    val item = overrides.firstOrNull { it.key == key && it.field == field }
    val parent = when {
        key == "hudMode" -> "In-game"
        key in globalKeys -> "Input Controls"
        key.startsWith("sharpness") -> "Default"
        else -> "Container"
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        val source = if (item == null) parent else "This game"
        Text(listOf(detail, source).filter { it.isNotBlank() }.joinToString(" · "),
            modifier = Modifier.weight(1f).padding(bottom = 6.dp),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (item != null) {
            TextButton(enabled = installing.isEmpty(), onClick = { reset(item) },
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)) {
                Text(when (parent) {
                    "Input Controls", "In-game" -> "Use global"
                    "Default" -> "Reset"
                    else -> "Use container"
                })
            }
        }
    }
}

@Composable
internal fun OverridesPage(state: ShortcutEditorState) {
    var confirming by remember { mutableStateOf(false) }
    if (confirming) {
        ThemedDialog(onDismissRequest = { confirming = false }) {
            ThemedDialogTitle("Reset overrides?")
            ThemedDialogScrollBody {
                ThemedDialogMessage("Remove all ${state.overrides.size} overrides for this game? " +
                    "The executable, arguments, companion program and saves will stay unchanged.")
            }
            ThemedDialogActionRow { button ->
                ThemedDialogButton("Cancel", button) { confirming = false }
                ThemedDialogButton("Reset overrides", button, DialogButtonTone.Destructive) {
                    confirming = false
                    state.reset(null)
                }
            }
        }
    }
    SettingsCard {
        if (state.overrides.isEmpty()) {
            Text("No overrides. This game follows its container and global settings.", Modifier.padding(16.dp))
        } else {
            state.overrides.forEach { item ->
                Column {
                    Text(item.label(), Modifier.padding(start = 14.dp, end = 14.dp, top = 10.dp))
                    state.Source(item.key, item.field, item.value.ifEmpty { "Empty" })
                }
                SettingsDivider()
            }
            TextButton(enabled = state.installing.isEmpty(), onClick = { confirming = true }) {
                Text("Reset overrides", color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
internal fun ShortcutEditorState.VariableSource(name: String) {
    val item = overrides.firstOrNull { (it.key == "envVars" || it.key == "removedEnvVars") &&
        (it.field == name || it.field == null) }
    if (item == null) Source("envVars", name, name)
    else Source(item.key, item.field, item.field ?: "Empty environment")
}

@Composable
internal fun ShortcutEditorState.SpoofSources() {
    val fields = overrides.filter { it.key == "graphicsDriverConfig" && it.field?.startsWith("spoof") == true }
    if (fields.isEmpty()) Source("graphicsDriverConfig")
    else fields.forEach { Source(it.key, it.field, it.label()) }
}
