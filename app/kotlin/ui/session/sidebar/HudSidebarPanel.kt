package ui.session.sidebar

import ui.theme.shortWindow

import ui.components.SidebarDropdownField
import ui.components.SidebarSlider
import ui.components.SidebarToggleRow
import ui.components.SidebarInlineToggle
import ui.components.SidebarActionRow
import ui.components.SidebarCard
import ui.components.SidebarGap
import ui.components.SidebarSectionTitle
import ui.components.SidebarPanelTitle
import ui.components.SidebarText
import ui.components.sidebarFieldShape
import ui.hud.HudSettings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.resources.R
import ui.hud.HudView
import ui.theme.RevealSection
import ui.theme.accentCheckboxColors
import ui.uiStr
import kotlin.math.roundToInt

class HudPanelState(
    val preferences: HudSettings,
    hudOn: Boolean,
    isModernStyle: Boolean,
    hudScalePercent: Int,
    hudAlphaPercent: Int,
    classicScalePercent: Int,
    classicAlphaPercent: Int,
    val showLogsRow: Boolean
) {
    var hudOn by mutableStateOf(hudOn)
    var isModernStyle by mutableStateOf(isModernStyle)
    var hudScalePercent by mutableStateOf(hudScalePercent)
    var hudAlphaPercent by mutableStateOf(hudAlphaPercent)
    var classicScalePercent by mutableStateOf(classicScalePercent)
    var classicAlphaPercent by mutableStateOf(classicAlphaPercent)
}

interface HudPanelCallbacks {
    fun onHudMasterToggled(enabled: Boolean, styleIsModern: Boolean)
    fun onStyleChanged(isModern: Boolean)
    /** commit = false while dragging (live preview only), true once on release (persist). */
    fun onHudScale(percent: Int, commit: Boolean, isModern: Boolean)
    fun onHudAlpha(percent: Int, commit: Boolean, isModern: Boolean)
    fun onShowLogs()
}

object HudSidebarPanelHost {
    @JvmStatic
    fun attach(sidebar: IngameSidebarController, panelId: Int, state: HudPanelState, callbacks: HudPanelCallbacks) {
        sidebar.setPanel(panelId) { HudSidebarPanel(state, callbacks) }
    }
}

private val HUD_STYLE_LABELS = listOf(uiStr(R.string.ui_classic), uiStr(R.string.ui_modern))

@Composable
private fun HudSidebarPanel(state: HudPanelState, callbacks: HudPanelCallbacks) {
    val prefs = state.preferences
    var modernOutline by remember(prefs) { mutableStateOf(prefs.getBoolean(HudView.KEY_OUTLINE, true)) }
    val scale = (if (state.isModernStyle) state.hudScalePercent else state.classicScalePercent).toFloat()
    val alpha = (if (state.isModernStyle) state.hudAlphaPercent else state.classicAlphaPercent).toFloat()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        if (!shortWindow()) SidebarPanelTitle(uiStr(R.string.ui_hud))

        SidebarToggleRow(
            label = uiStr(R.string.ui_enable_hud),
            checked = state.hudOn,
            onCheckedChange = {
                state.hudOn = it
                callbacks.onHudMasterToggled(it, state.isModernStyle)
            }
        )

        RevealSection(visible = state.hudOn) {
            SidebarGap()
            SidebarCard {
                SidebarDropdownField(
                    caption = uiStr(R.string.ui_style),
                    options = HUD_STYLE_LABELS,
                    selectedIndex = if (state.isModernStyle) 1 else 0,
                    onSelect = { index ->
                        val modern = index == 1
                        state.isModernStyle = modern
                        callbacks.onStyleChanged(modern)
                    }
                )
            }
        }

        RevealSection(visible = state.hudOn && state.isModernStyle) {
            SidebarGap()
            SidebarCard {
                SidebarSectionTitle(uiStr(R.string.ui_hud_metrics))
                Spacer(Modifier.height(4.dp))
                HudMetricsGrid(prefs)
            }
        }

        // Size and opacity: both styles, each with its own saved values.
        RevealSection(visible = state.hudOn) {
            SidebarGap()
            SidebarCard {
                SidebarSlider(
                    label = uiStr(R.string.ui_hud_size),
                    valueText = uiStr(R.string.ui_percent_value, scale.roundToInt()),
                    value = scale,
                    onValueChange = {
                        if (state.isModernStyle) state.hudScalePercent = it.roundToInt() else state.classicScalePercent = it.roundToInt()
                        callbacks.onHudScale(it.roundToInt(), false, state.isModernStyle)
                    },
                    onValueChangeFinished = { callbacks.onHudScale(if (state.isModernStyle) state.hudScalePercent else state.classicScalePercent, true, state.isModernStyle) },
                    valueRange = 0f..100f
                )
                Spacer(Modifier.height(6.dp))
                SidebarSlider(
                    label = uiStr(R.string.ui_hud_opacity),
                    valueText = uiStr(R.string.ui_percent_value, alpha.roundToInt()),
                    value = alpha,
                    onValueChange = {
                        if (state.isModernStyle) state.hudAlphaPercent = it.roundToInt() else state.classicAlphaPercent = it.roundToInt()
                        callbacks.onHudAlpha(it.roundToInt(), false, state.isModernStyle)
                    },
                    onValueChangeFinished = { callbacks.onHudAlpha(if (state.isModernStyle) state.hudAlphaPercent else state.classicAlphaPercent, true, state.isModernStyle) },
                    valueRange = 0f..100f
                )
                RevealSection(visible = state.isModernStyle) {
                    SidebarInlineToggle(
                        label = uiStr(R.string.ui_hud_outline),
                        checked = modernOutline,
                        onCheckedChange = {
                            if (prefs.put(HudView.KEY_OUTLINE to it)) modernOutline = it
                        }
                    )
                }
            }

        }

        if (state.showLogsRow) {
            SidebarGap()
            SidebarActionRow(label = uiStr(R.string.ui_show_logs), onClick = callbacks::onShowLogs)
        }
    }
}

@Composable
internal fun HudMetricsGrid(prefs: HudSettings, showBatteryOption: Boolean = true) {
    MetricCheckboxRow(prefs, uiStr(R.string.ui_fps_unit), HudView.SHOW_FPS, uiStr(R.string.ui_renderer), HudView.SHOW_RENDERER)
    MetricCheckboxRow(prefs, uiStr(R.string.ui_avg_ms), HudView.SHOW_AVG_MS, uiStr(R.string.ui_fps_plot), HudView.SHOW_FRAME_GRAPH)
    MetricCheckboxRow(prefs, uiStr(R.string.ui_gpu_usage), HudView.SHOW_GPU_USAGE, uiStr(R.string.ui_gpu_name), HudView.SHOW_GPU_NAME)
    MetricCheckboxRow(prefs, uiStr(R.string.ui_cpu_usage), HudView.SHOW_CPU_USAGE, uiStr(R.string.ui_cpu_temp), HudView.SHOW_CPU_TEMP)
    MetricCheckboxRow(prefs, uiStr(R.string.ui_ram_label), HudView.SHOW_RAM, uiStr(R.string.ui_power), HudView.SHOW_POWER)
    MetricCheckboxRow(prefs, uiStr(R.string.ui_battery_temp), HudView.SHOW_BATTERY_TEMP, uiStr(R.string.ui_charge_state), HudView.SHOW_CHARGE_STATE)
    if (showBatteryOption) {
        Spacer(Modifier.height(6.dp))
        DualCellRow(prefs)
    }
}

@Composable
private fun MetricCheckboxRow(prefs: HudSettings, leftLabel: String, leftBit: Int, rightLabel: String, rightBit: Int) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        MetricCheckbox(prefs, leftLabel, leftBit, Modifier.weight(1f))
        MetricCheckbox(prefs, rightLabel, rightBit, Modifier.weight(1f))
    }
}

@Composable
private fun MetricCheckbox(prefs: HudSettings, label: String, bit: Int, modifier: Modifier) {
    var checked by remember { mutableStateOf(HudView.isOptionEnabled(prefs, bit)) }
    // The whole cell is the touch target, so the Checkbox itself takes no click handler: that
    // drops Material's forced 48dp touch box around it (it drew only ~20dp but reserved 48),
    // which is what squeezed "Battery Temp" / "CPU Usage" into "…" in half the sidebar width.
    Row(
        modifier = modifier
            .heightIn(min = 40.dp)
            .clip(sidebarFieldShape())
            .toggleable(value = checked, role = Role.Checkbox) {
                if (HudView.setOptionPreference(prefs, bit, it)) checked = it
            }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = null,
            colors = accentCheckboxColors()
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = label,
            modifier = Modifier.padding(end = 4.dp),
            style = SidebarText.small(),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2
        )
    }
}

@Composable
private fun DualCellRow(prefs: HudSettings) {
    var checked by remember { mutableStateOf(prefs.getBoolean(HudView.KEY_DUAL_CELL, false)) }
    SidebarInlineToggle(
        label = uiStr(R.string.ui_dual_cell_correction),
        checked = checked,
        onCheckedChange = {
            if (prefs.put(HudView.KEY_DUAL_CELL to it)) checked = it
        }
    )
}
