package ui.video

import ui.theme.WinZNumberField
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.geometry.Offset
import ui.components.SidebarDropdownField
import ui.components.SidebarSlider
import ui.components.SidebarInlineToggle
import ui.components.SidebarCard
import ui.components.SidebarSectionTitle
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.unit.dp
import app.resources.R
import ui.settings.SettingChoice
import ui.theme.RevealSection
import ui.uiStr
import kotlin.math.roundToInt

@Composable
internal fun ScalingFilterChoice(base: Int, onSelect: (Int) -> Unit) {
    val filters = listOf(uiStr(R.string.ui_bilinear), uiStr(R.string.ui_nearest_neighbor))
    SettingChoice(uiStr(R.string.ui_scaling_filter), filters[base], filters) { onSelect(filters.indexOf(it)) }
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
        caption = if (scaling.enabled) uiStr(R.string.ui_upscaler_mode) else uiStr(R.string.ui_scaling_filter),
        options = if (scaling.enabled) Scaling.names
            else listOf(uiStr(R.string.ui_bilinear), uiStr(R.string.ui_nearest_neighbor)),
        selectedIndex = scaling.selectedIndex,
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
internal fun LsfgCard(state: LsfgPanelState, input: VideoInputFocus, onChanged: () -> Unit = {}) {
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
                FpsField(
                    input = input,
                    label = uiStr(R.string.ui_lsfg_target_fps),
                    hint = uiStr(R.string.ui_lsfg_target_fps_hint),
                    text = targetText,
                    onTextChange = { targetText = it },
                    onCommit = { if (commitTarget()) onChanged() }
                )
            }
        }
    }
}

// Scoped to one game session. The Activity can dismiss the current Compose field
// even when the sidebar keeps its page composed but stops placing it.
internal class VideoInputFocus {
    internal class Field(val clear: () -> Unit, val commit: () -> Unit) {
        var coordinates: LayoutCoordinates? = null
    }

    private var current: Field? = null
    val active: Boolean get() = current != null

    fun clear() {
        current?.clear?.invoke()
    }

    fun focus(field: Field) {
        if (current === field) return
        current?.let { release(it) }
        current = field
    }

    fun release(field: Field) {
        if (current !== field) return
        current = null
        field.commit()
    }

    fun clearOutside(x: Float, y: Float) {
        val field = current ?: return
        val bounds = field.coordinates?.takeIf { it.isAttached }?.boundsInWindow()
        if (bounds == null || !bounds.contains(Offset(x, y))) field.clear()
    }
}

@Composable
private fun FpsField(
    input: VideoInputFocus,
    label: String,
    text: String,
    onTextChange: (String) -> Unit,
    hint: String? = null,
    onCommit: () -> Unit
) {
    val focusManager = LocalFocusManager.current
    val commit by rememberUpdatedState(onCommit)
    val field = remember(focusManager, input) {
        VideoInputFocus.Field(clear = { focusManager.clearFocus() }, commit = { commit() })
    }

    DisposableEffect(field) {
        onDispose { input.release(field) }
    }

    WinZNumberField(
        value = text,
        onValueChange = onTextChange,
        label = { Text(label) },
        suffix = { Text(uiStr(R.string.ui_fps_unit)) },
        supportingText = if (hint == null) null else ({ Text(hint) }),
        modifier = Modifier.fillMaxWidth()
            .onGloballyPositioned { field.coordinates = it }
            .onFocusChanged {
                if (it.isFocused) input.focus(field) else input.release(field)
            }
    )
}

@Composable
internal fun FpsLimiterCard(
    initialFps: Int,
    input: VideoInputFocus,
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

    SidebarCard {
        SidebarSlider(
            label = uiStr(R.string.ui_fps_limit),
            valueText = when {
                position <= 0 -> uiStr(R.string.ui_off)
                position == customPosition -> uiStr(R.string.ui_custom)
                else -> uiStr(R.string.ui_fps_value, presetLimit())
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
            FpsField(
                input = input,
                label = uiStr(R.string.ui_max_fps),
                text = customText,
                onTextChange = { customText = it },
                onCommit = { if (position == customPosition) apply() }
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
