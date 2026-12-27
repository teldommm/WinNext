package ui.settings

import app.resources.R
import ui.uiStr
import androidx.compose.runtime.Composable
import ui.hud.OverlayOptions

@Composable
internal fun HudDefaults(
    local: Map<String, String>, parent: Map<String, String>, change: (String, String) -> Unit
) {
    val mode = OverlayOptions.resolve("hudMode", local["hudMode"], parent["hudMode"])
    LaunchField("hudMode", uiStr(R.string.ui_hud), mode, mapOf("0" to uiStr(R.string.ui_off), "1" to uiStr(R.string.ui_classic), "2" to uiStr(R.string.ui_modern)), change)
}
