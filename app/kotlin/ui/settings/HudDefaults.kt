package ui.settings

import ui.hud.HudView
import ui.hud.FrameRating
import kotlin.math.roundToInt
import androidx.compose.runtime.Composable

@Composable
internal fun HudDefaults(
    local: Map<String, String>, parent: Map<String, String>, change: (String, String?) -> Unit
) {
    @Composable fun field(key: String, label: String, fallback: String, choices: Map<String, String>? = null, range: IntRange? = null) {
        LaunchField(key, label, local[key] ?: parent[key]?.takeIf { it.isNotEmpty() } ?: fallback,
            parent.isNotEmpty() && key in local, choices, range, change)
    }
    SettingsCard {
        field("hudMode", "HUD", "0", mapOf("0" to "Off", "1" to "Classic", "2" to "Modern"))
        val mode = local["hudMode"] ?: parent["hudMode"]
        if (mode == "1" || mode == "2") {
            val scale = if (mode == "2") HudView.KEY_SCALE else FrameRating.KEY_SCALE
            val alpha = if (mode == "2") HudView.KEY_ALPHA else FrameRating.KEY_ALPHA
            val raw = (local[scale] ?: parent[scale])?.toFloatOrNull() ?: 1f
            LaunchField(scale, "HUD size", (raw * 50f).roundToInt().toString(),
                parent.isNotEmpty() && scale in local, range = 0..100) { key, percent ->
                change(key, percent?.let { (it.toInt() / 50f).toString() })
            }
            field(alpha, "HUD opacity", HudView.DEFAULT_ALPHA_PERCENT.toString(), range = 0..100)
        }
    }
    SettingsCard {
        field("panelLeft", "Panel position", "0", mapOf("0" to "Right", "1" to "Left"))
        field("panelOpacity", "Panel opacity", "96", range = 65..100)
        field("panelStats", "Show performance stats", "1")
        field("panelEdge", "Edge gesture", "1")
        field("panelRememberTab", "Remember last tab", "1")
    }
}
