package ui.shortcut

import runtime.LaunchOverrides
import runtime.EnvVars
import ui.settings.launchKeys
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import audio.AudioOutputSettings
import audio.direct.DirectAudioDriver
import container.Shortcut
import container.Container
import graphics.GpuTurbo
import graphics.VulkanPacer
import input.xinput.DirectXInput
import ui.hud.HudView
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

// Only launch options belong here. Never infer reset targets from arbitrary .desktop metadata.
internal val gameSettingKeys = setOf(
    "graphicsDriverConfig", "dxwrapperConfig", "wincomponents", "envVars", "removedEnvVars",
    "nativeFpsLimit", "nativeFpsLimiterEnabled", "graphicsFpsPreset", "graphicsSharpness",
    "graphicsPostFXMode", "graphicsEffectStrength", "lsfgEnabled", "lsfgMultiplier",
    "lsfgTargetRate", "lsfgCustomTargetFps", "lsfgFlowScale",
    "screenSize", "perfHint", VulkanPacer.EXTRA_ENABLED, "surfaceFormat", "surfaceUbwc",
    "rendererPresentMode", "rendererSwapRB", "rendererDriverId", "rendererFilterMode", "graphicsBaseFilter", "graphicsUpscalerMode",
    "graphicsDriver", "dxwrapper", "displayMode", "lc_all", "midiSoundFont",
    "audioDriver", DirectAudioDriver.EXTRA_MIC, AudioOutputSettings.API, AudioOutputSettings.BUFFER,
    AudioOutputSettings.LATENCY, "exclusiveXInput", "inputType", DirectXInput.EXTRA_ENABLED,
    "emulator", Container.EXTRA_EMULATOR64, "fexcoreVersion", "box64Version", "fexcorePreset",
    "box64Preset", "forceSsbs", "startupSelection", "syncCpuTopology", "threadPlacement",
    GameThreadHints.EXTRA_ENABLED, GpuTurbo.EXTRA_ENABLED, "cpuList", "sharpnessEffect",
    "sharpnessLevel", "sharpnessDenoise"
) + HudView.gameKeys + launchKeys

private fun optionLabel(key: String) = when (key) {
    "hudMode" -> "HUD"
    "hud_alpha_int" -> "Modern HUD opacity"
    "hud_scale" -> "Modern HUD size"
    "classic_hud_alpha_int" -> "Classic HUD opacity"
    "classic_hud_scale" -> "Classic HUD size"
    "hud_metric_${HudView.SHOW_FPS}" -> "HUD · FPS"
    "hud_metric_${HudView.SHOW_GPU_USAGE}" -> "HUD · GPU usage"
    "hud_metric_${HudView.SHOW_CPU_USAGE}" -> "HUD · CPU usage"
    "hud_metric_${HudView.SHOW_POWER}" -> "HUD · Power"
    "hud_metric_${HudView.SHOW_RENDERER}" -> "HUD · Renderer"
    "hud_metric_${HudView.SHOW_RAM}" -> "HUD · RAM"
    "hud_metric_${HudView.SHOW_GPU_NAME}" -> "HUD · GPU name"
    "hud_metric_${HudView.SHOW_CPU_TEMP}" -> "HUD · CPU temperature"
    "hud_metric_${HudView.SHOW_BATTERY_TEMP}" -> "HUD · Battery temperature"
    "hud_metric_${HudView.SHOW_CHARGE_STATE}" -> "HUD · Charge state"
    "hud_metric_${HudView.SHOW_FRAME_GRAPH}" -> "HUD · Frame graph"
    "hud_metric_${HudView.SHOW_AVG_MS}" -> "HUD · Average frame time"
    "panelLeft" -> "Panel position"
    "panelStats" -> "Show performance stats"
    "panelEdge" -> "Edge gesture"
    "panelRememberTab" -> "Remember last tab"
    "lc_all" -> "Locale"
    "controlsProfile" -> "Controls profile"
    "cursorSpeedPercent" -> "Cursor speed"
    "showControls" -> "Touch controls"
    "autoHide" -> "Auto-hide controls"
    "midiSoundFont" -> "MIDI soundfont"
    "inputType" -> "Gamepad input"
    "nativeFpsLimit" -> "FPS limit"
    "dxwrapper" -> "DX wrapper"
    "cpuList" -> "CPU affinity"
    else -> if (key.startsWith("vibration_slot_")) {
        "Vibration · Gamepad " + (key.substringAfterLast('_').toInt() + 1)
    } else key.replace('_', ' ').replace(Regex("([a-z])([A-Z])"), "$1 $2")
        .replaceFirstChar { it.uppercase() }
}

private data class ResetOption(val title: String, val changes: Map<String, String?>)

private fun individualOptions(game: Shortcut): List<ResetOption> = buildList {
    val scaling = setOf("rendererFilterMode", "graphicsBaseFilter", "graphicsUpscalerMode")
    val fps = setOf("nativeFpsLimit", "nativeFpsLimiterEnabled", "graphicsFpsPreset")
    for ((title, keys) in listOf("Scaling" to scaling, "FPS limit" to fps)) {
        if (keys.any { game.getExtra(it, null) != null }) add(ResetOption(title, keys.associateWith { null }))
    }
    for (key in gameSettingKeys - scaling - fps) {
        val value = game.getExtra(key, null) ?: continue
        when (key) {
            "graphicsDriverConfig", "dxwrapperConfig", "wincomponents" -> {
                val separator = if (key == "graphicsDriverConfig") ';' else ','
                val group = when (key) {
                    "wincomponents" -> "Components"
                    "dxwrapperConfig" -> "DX wrapper"
                    else -> "Graphics"
                }
                for (field in LaunchOverrides.fields(value, separator).keys) {
                    add(ResetOption("$group · ${optionLabel(field)}",
                        mapOf(key to LaunchOverrides.resetField(value, field, separator))))
                }
            }
            "envVars", "removedEnvVars" -> {
                if (value.isEmpty()) add(ResetOption("Environment", mapOf("envVars" to null, "removedEnvVars" to null)))
                for (name in EnvVars(value)) {
                    val remaining = EnvVars(value).apply { remove(name) }.toString().ifEmpty { null }
                    add(ResetOption("Environment · $name", mapOf(key to remaining)))
                }
            }
            else -> add(ResetOption(optionLabel(key), mapOf(key to null)))
        }
    }
}.sortedBy { it.title }

@Composable
internal fun ResetGameSettings(state: ShortcutEditorState) {
    var options by remember(state) { mutableStateOf<List<ResetOption>?>(null) }
    options?.let { items ->
        ThemedDialog(onDismissRequest = { options = null }) {
            ThemedDialogTitle("Use container settings")
            ThemedDialogScrollBody {
                if (items.isEmpty()) ThemedDialogMessage("This game already uses container settings.")
                else ThemedDialogMessage("Choose one setting to inherit from the container.")
                for (item in items) {
                    TextButton(onClick = {
                        options = null
                        state.resetOptions(item.changes)
                    }) { Text("↶  ${item.title}") }
                }
            }
            ThemedDialogActionRow { button ->
                ThemedDialogButton("Close", button) { options = null }
            }
        }
    }
    var confirming by remember { mutableStateOf(false) }
    if (confirming) {
        ThemedDialog(onDismissRequest = { confirming = false }) {
            ThemedDialogTitle("Reset game settings?")
            ThemedDialogScrollBody {
                ThemedDialogMessage("Restore inherited settings for this game, including controls, graphics, HUD, panel and environment variables? " +
                    "The executable, arguments, companion program and saves will stay unchanged.")
            }
            ThemedDialogActionRow { button ->
                ThemedDialogButton("Cancel", button) { confirming = false }
                ThemedDialogButton("Reset", button, DialogButtonTone.Destructive) {
                    confirming = false
                    state.resetGameSettings()
                }
            }
        }
    }
    SettingsCard {
        TextButton(enabled = state.installing.isEmpty(), onClick = {
            if (state.flushEnvironmentSave()) options = individualOptions(state.shortcut)
        }) { Text("Use container settings…") }
        TextButton(enabled = state.installing.isEmpty(), onClick = { confirming = true }) {
            Text("Reset game settings", color = MaterialTheme.colorScheme.error)
        }
    }
}
