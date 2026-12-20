package ui.settings

import androidx.compose.runtime.Composable
import ui.hud.OverlayOptions

@Composable
internal fun HudDefaults(
    local: Map<String, String>, parent: Map<String, String>, change: (String, String) -> Unit
) {
    val mode = OverlayOptions.resolve("hudMode", local["hudMode"], parent["hudMode"])
    LaunchField("hudMode", "HUD", mode, mapOf("0" to "Off", "1" to "Classic", "2" to "Modern"), change)
}
