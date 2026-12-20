package ui.settings

import ui.hud.HudView
import ui.hud.OverlayOptions
import ui.hud.FrameRating
import kotlin.math.roundToInt
import androidx.compose.runtime.Composable

@Composable
internal fun HudDefaults(
    local: Map<String, String>, parent: Map<String, String>, change: (String, String?) -> Unit
) {
    fun value(key: String) = OverlayOptions.resolve(key, local[key], parent[key])
    @Composable fun field(key: String, label: String, choices: Map<String, String>? = null, range: IntRange? = null) {
        LaunchField(key, label, value(key),
            parent.isNotEmpty() && key in local, choices, range, change)
    }
    SettingsCard {
        field("hudMode", "HUD", mapOf("0" to "Off", "1" to "Classic", "2" to "Modern"))
        val mode = value("hudMode")
        if (mode == "1" || mode == "2") {
            val scale = if (mode == "2") HudView.KEY_SCALE else FrameRating.KEY_SCALE
            val alpha = if (mode == "2") HudView.KEY_ALPHA else FrameRating.KEY_ALPHA
            val raw = value(scale).toFloat()
            LaunchField(scale, "HUD size", (raw * 50f).roundToInt().toString(),
                parent.isNotEmpty() && scale in local, range = 0..100) { key, percent ->
                change(key, percent?.let { (it.toInt() / 50f).toString() })
            }
            field(alpha, "HUD opacity", range = 0..100)
        }
    }
    SettingsCard {
        field("panelLeft", "Panel position", mapOf("0" to "Right", "1" to "Left"))
        field("panelOpacity", "Panel opacity", range = 65..100)
        field("panelStats", "Show performance stats")
        field("panelEdge", "Edge gesture")
        field("panelRememberTab", "Remember last tab")
    }
}
