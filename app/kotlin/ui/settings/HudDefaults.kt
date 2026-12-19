package ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import ui.hud.FrameRating
import ui.hud.HudSettings
import ui.hud.HudView
import ui.session.sidebar.HudMetricsGrid
import ui.theme.PreferenceValue
import ui.theme.TablerIcons
import ui.theme.PreferencePercent
import ui.theme.PreferenceToggle
import kotlin.math.roundToInt

@Composable
internal fun HudDefaults() {
    val context = LocalContext.current
    val prefs = remember(context) { HudSettings(context, null, global = true) }
    var enabled by remember(prefs) { mutableStateOf(prefs.mode != 0) }
    var modern by remember(prefs) { mutableStateOf(prefs.modern) }
    PreferenceToggle("Show HUD", enabled) {
        enabled = it
        prefs.put("hudEnabled" to it)
    }
    SettingChoice("HUD style", if (modern) "Modern" else "Classic", listOf("Classic", "Modern")) {
        modern = it == "Modern"
        prefs.put("hudModern" to modern)
    }
    val scaleKey = if (modern) HudView.KEY_SCALE else FrameRating.KEY_SCALE
    val alphaKey = if (modern) HudView.KEY_ALPHA else FrameRating.KEY_ALPHA
    var size by remember(prefs, modern) { mutableFloatStateOf(prefs.getFloat(scaleKey, 1f) * 50f) }
    var alpha by remember(prefs, modern) { mutableFloatStateOf(prefs.getInt(alphaKey, HudView.DEFAULT_ALPHA_PERCENT).toFloat()) }
    PreferencePercent("HUD size", size, 0f..100f, { size = it }, { prefs.put(scaleKey to size.roundToInt() / 50f) })
    PreferencePercent("HUD opacity", alpha, 0f..100f, { alpha = it }, { prefs.put(alphaKey to alpha.roundToInt()) })
    if (modern) {
        var expanded by remember { mutableStateOf(false) }
        PreferenceValue("Visible metrics", indicator = if (expanded) TablerIcons.ChevronDown else TablerIcons.ChevronRight) { expanded = !expanded }
        if (expanded) Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
            HudMetricsGrid(prefs, showBatteryOption = false)
        }
    }
}
