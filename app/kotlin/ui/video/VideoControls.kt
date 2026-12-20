package ui.video

import ui.components.SidebarDropdownField
import ui.components.SidebarSlider
import ui.components.SidebarInlineToggle
import ui.components.SidebarCard
import ui.components.SidebarSectionTitle
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.resources.R
import ui.settings.SettingChoice
import ui.theme.RevealSection
import ui.uiStr
import kotlin.math.roundToInt

@Composable
internal fun ScalingFilterChoice(base: Int, onSelect: (Int) -> Unit) {
    val filters = listOf(uiStr(R.string.ui_bilinear), uiStr(R.string.ui_nearest_neighbor))
    SettingChoice("Scaling Filter", filters[base], filters) { onSelect(filters.indexOf(it)) }
}

@Composable
internal fun ScalingControls(state: GraphicsPanelState, changed: () -> Unit = {}) {
    val scaling = state.scaling
    SidebarInlineToggle(uiStr(R.string.ui_super_resolution), scaling.enabled, {
        state.scaling = scaling.copy(enabled = it)
        changed()
    })
    Spacer(Modifier.height(6.dp))
    SidebarDropdownField(
        caption = if (scaling.enabled) uiStr(R.string.ui_upscaler_mode) else "Scaling Filter",
        options = if (scaling.enabled) listOf("SGSR", "SGSR+", "SGSR HQ")
            else listOf(uiStr(R.string.ui_bilinear), uiStr(R.string.ui_nearest_neighbor)),
        selectedIndex = if (scaling.enabled) scaling.mode - 2 else scaling.base,
        onSelect = {
            state.scaling = scaling.select(it)
            changed()
        }
    )
}

private const val FPS_STEP = 5
private const val FPS_SLIDER_MAX = 120
private const val FPS_CUSTOM_DEFAULT = 120
private const val FPS_CUSTOM_MAX = 1000

@Composable
internal fun LsfgCard(state: LsfgPanelState, onFieldFocus: (Boolean) -> Unit = {}, onChanged: () -> Unit = {}) {
    val focusManager = LocalFocusManager.current
    val targetIndex = LSFG_MULTIPLIER_LABELS.size
    var targetText by remember(state) { mutableStateOf(state.targetFps.toString()) }

    fun commitTarget(): Boolean {
        val fps = targetText.toIntOrNull()?.coerceIn(0, LSFG_TARGET_MAX) ?: state.targetFps
        targetText = fps.toString()
        if (fps == state.targetFps) return false
        state.targetFps = fps
        return true
    }

    fun pushSettings() {
        commitTarget()
        onChanged()
    }

    SidebarCard {
        SidebarSectionTitle(uiStr(R.string.ui_frame_generation))
        Spacer(Modifier.height(10.dp))
        SidebarInlineToggle(
            label = uiStr(R.string.ui_lsfg_frame_generator),
            checked = state.enabled,
            onCheckedChange = {
                state.enabled = it
                pushSettings()
                if (!it) focusManager.clearFocus()
            }
        )
        RevealSection(visible = state.enabled) {
            Spacer(Modifier.height(8.dp))
            SidebarDropdownField(
                caption = uiStr(R.string.ui_lsfg_motion_quality),
                options = listOf(
                    uiStr(R.string.ui_lsfg_ultra_performance),
                    uiStr(R.string.performance),
                    uiStr(R.string.ui_lsfg_balanced),
                    uiStr(R.string.ui_lsfg_quality)
                ),
                selectedIndex = LSFG_QUALITIES.indexOf(state.flowScale),
                onSelect = {
                    state.flowScale = LSFG_QUALITIES[it]
                    pushSettings()
                }
            )
            Spacer(Modifier.height(12.dp))
            SidebarDropdownField(
                caption = uiStr(R.string.ui_lsfg_mode),
                options = LSFG_MULTIPLIER_LABELS + uiStr(R.string.ui_lsfg_target),
                selectedIndex = if (state.targetMode) targetIndex else state.multiplier - 2,
                onSelect = {
                    state.targetMode = it == targetIndex
                    if (!state.targetMode) state.multiplier = it + 2
                    pushSettings()
                    if (!state.targetMode) focusManager.clearFocus()
                }
            )
            RevealSection(visible = state.targetMode) {
                Spacer(Modifier.height(10.dp))
                LsfgTargetField(
                    onFieldFocus = onFieldFocus,
                    text = targetText,
                    onTextChange = { targetText = it },
                    onCommit = { if (commitTarget()) onChanged() }
                )
            }
        }
    }
}

@Composable
private fun LsfgTargetField(onFieldFocus: (Boolean) -> Unit, text: String, onTextChange: (String) -> Unit, onCommit: () -> Unit) {
    val focusManager = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose { if (focused) onFieldFocus(false) }
    }

    OutlinedTextField(
        value = text,
        onValueChange = { onTextChange(it.filter(Char::isDigit).take(4)) },
        singleLine = true,
        label = { Text(uiStr(R.string.ui_lsfg_target_fps)) },
        suffix = { Text("FPS") },
        supportingText = { Text(uiStr(R.string.ui_lsfg_target_fps_hint)) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = {
            onCommit()
            focusManager.clearFocus()
        }),
        modifier = Modifier.fillMaxWidth().onFocusChanged { focus ->
            if (focus.isFocused != focused) {
                focused = focus.isFocused
                onFieldFocus(focused)
                if (!focused) onCommit()
            }
        }
    )
}

@Composable
internal fun FpsLimiterCard(
    initialFps: Int,
    onFieldFocus: (Boolean) -> Unit = {},
    onFpsChanged: (Int) -> Unit
) {
    val customPosition = FPS_SLIDER_MAX / FPS_STEP + 1
    val initialPosition = when {
        initialFps <= 0 -> 0
        initialFps > FPS_SLIDER_MAX || initialFps % FPS_STEP != 0 -> customPosition
        else -> initialFps / FPS_STEP
    }
    var position by remember { mutableStateOf(initialPosition) }
    var customText by remember {
        mutableStateOf((if (initialPosition == customPosition) initialFps else FPS_CUSTOM_DEFAULT).toString())
    }
    // Last value handed to onFpsChanged, so the same limit isn't re-saved (shortcut.saveData()
    // writes to disk) on every slider release or keystroke that doesn't change it.
    var applied by remember { mutableStateOf(initialFps.coerceAtLeast(0)) }
    val focusManager = LocalFocusManager.current

    fun presetLimit() = position * FPS_STEP

    fun commitCustomValue(): Int {
        val limit = customText.toIntOrNull()?.takeIf { it > 0 }?.coerceAtMost(FPS_CUSTOM_MAX)
            ?: applied.takeIf { it > 0 }
            ?: FPS_CUSTOM_DEFAULT
        customText = limit.toString()
        return limit
    }

    fun apply() {
        val limit = if (position == customPosition) commitCustomValue() else presetLimit()
        if (limit != applied) {
            applied = limit
            onFpsChanged(limit)
        }
    }

    // While the field has focus the Activity must hand key events to the IME/text field instead
    // of the X server keyboard; reset on dispose so a torn-down panel can't leave it stuck.
    var focused by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        onDispose { if (focused) onFieldFocus(false) }
    }

    SidebarCard {
        SidebarSlider(
            label = uiStr(R.string.ui_fps_limit),
            valueText = when {
                position <= 0 -> uiStr(R.string.ui_off)
                position == customPosition -> uiStr(R.string.ui_custom)
                else -> "${presetLimit()} FPS"
            },
            value = position.toFloat(),
            onValueChange = {
                val nextPosition = it.roundToInt().coerceIn(0, customPosition)
                if (position == customPosition && nextPosition != position) commitCustomValue()
                position = nextPosition
            },
            onValueChangeFinished = { apply() },
            valueRange = 0f..customPosition.toFloat()
        )
        RevealSection(visible = position == customPosition) {
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = customText,
                // Only edit the text here. Applying per keystroke would briefly cap the game at
                // 1 FPS, then 12, ... while typing "120", and save to disk each time.
                onValueChange = { text -> customText = text.filter(Char::isDigit).take(4) },
                singleLine = true,
                label = { Text(uiStr(R.string.ui_max_fps)) },
                suffix = { Text("FPS") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { focus ->
                        val wasActive = focused
                        focused = focus.isFocused
                        onFieldFocus(focused)
                        if (wasActive && !focus.isFocused && position == customPosition) apply()
                    }
            )
        }
    }
}


@Composable
internal fun displayModeLabels(): List<String> = listOf(
    uiStr(R.string.ui_aspect_fit),
    uiStr(R.string.ui_fullscreen_stretched),
    uiStr(R.string.ui_soft_stretch),
    uiStr(R.string.ui_integer_scaling)
)
