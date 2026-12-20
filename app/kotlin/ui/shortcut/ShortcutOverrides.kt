package ui.shortcut

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import audio.AudioOutputSettings
import audio.direct.DirectAudioDriver
import container.Container
import graphics.GpuTurbo
import graphics.VulkanPacer
import input.InputDefaults
import input.xinput.DirectXInput
import runtime.guest.WinHandler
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
    InputDefaults.PROFILE, InputDefaults.MODE, InputDefaults.RELATIVE, InputDefaults.SPEED,
    "cursorLock", "tapToClick", "hideCursor", "showControls", "touchFeedback", "autoHide", "controlsOpacity",
    "panelLeft", "panelOpacity", "panelStats", "panelEdge", "panelRememberTab",
    "graphicsDriverConfig", "dxwrapperConfig", "wincomponents", "envVars", "removedEnvVars",
    "nativeFpsLimit", "nativeFpsLimiterEnabled", "graphicsFpsPreset", "graphicsSharpness",
    "graphicsPostFXMode", "graphicsEffectStrength", "lsfgEnabled", "lsfgMultiplier",
    "lsfgTargetRate", "lsfgCustomTargetFps", "lsfgFlowScale",
    "screenSize", "perfHint", VulkanPacer.EXTRA_ENABLED, "surfaceFormat", "surfaceUbwc",
    "rendererPresentMode", "rendererSwapRB", "rendererDriverId", "rendererFilterMode", "graphicsBaseFilter", "graphicsUpscalerMode",
    "graphicsDriver", "dxwrapper", "displayMode", "hudMode", "lc_all", "midiSoundFont",
    "audioDriver", DirectAudioDriver.EXTRA_MIC, AudioOutputSettings.API, AudioOutputSettings.BUFFER,
    AudioOutputSettings.LATENCY, "exclusiveXInput", "inputType", DirectXInput.EXTRA_ENABLED,
    "emulator", Container.EXTRA_EMULATOR64, "fexcoreVersion", "box64Version", "fexcorePreset",
    "box64Preset", "forceSsbs", "startupSelection", "syncCpuTopology", "threadPlacement",
    GameThreadHints.EXTRA_ENABLED, GpuTurbo.EXTRA_ENABLED, "cpuList", "sharpnessEffect",
    "sharpnessLevel", "sharpnessDenoise"
) + HudView.gameKeys + (0 until WinHandler.MAX_CONTROLLERS).map { "vibration_slot_$it" }

@Composable
internal fun ResetGameSettings(state: ShortcutEditorState) {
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
        TextButton(enabled = state.installing.isEmpty(), onClick = { confirming = true }) {
            Text("Reset game settings", color = MaterialTheme.colorScheme.error)
        }
    }
}
