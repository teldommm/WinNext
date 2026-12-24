package ui.session.sidebar

import ui.components.SidebarDropdownField
import ui.components.SidebarSlider
import ui.components.SidebarToggleRow
import ui.components.SidebarInlineToggle
import ui.components.SidebarActionRow
import ui.components.SidebarCard
import ui.components.SidebarGap
import ui.components.SidebarCaption
import ui.components.SidebarSectionTitle
import ui.components.SidebarPanelTitle
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.resources.R
import ui.theme.RevealSection
import ui.theme.TablerIcons
import ui.theme.controlAccentColor
import ui.uiStr
import kotlin.math.roundToInt

data class InputProfileOption(val id: Int, val name: String)

class InputPanelState(
    val profiles: List<InputProfileOption>,
    val isGame: Boolean,
    selectedProfileId: Int, // -1 = disabled
    showTouchscreenControls: Boolean,
    touchscreenTimeout: Boolean,
    touchscreenHaptics: Boolean,
    controlsOpacityPercent: Int,
    relativeMouse: Boolean,
    touchMode: Int,          // TouchpadView.MODE_TRACKPAD (0) / MODE_TOUCHSCREEN (1) / MODE_OFF (2)
    cursorSpeedPercent: Int, // Session speed, including stick mouse
    tapToClick: Boolean,
    hideCursor: Boolean   // per-game: mouse input stays, the drawn cursor overlay is hidden
) {
    var selectedProfileId by mutableStateOf(selectedProfileId)
    var showTouchscreenControls by mutableStateOf(showTouchscreenControls)
    var touchscreenHaptics by mutableStateOf(touchscreenHaptics)
    var touchscreenTimeout by mutableStateOf(touchscreenTimeout)
    var relativeMouse by mutableStateOf(relativeMouse)
    var touchMode by mutableStateOf(touchMode)
    var tapToClick by mutableStateOf(tapToClick)
    var hideCursor by mutableStateOf(hideCursor)
    var controlsOpacityPercent by mutableStateOf(controlsOpacityPercent)
    var cursorSpeedPercent by mutableStateOf(cursorSpeedPercent)
}

interface InputPanelCallbacks {
    fun onProfile(profileId: Int)
    fun onTouchControls(enabled: Boolean)
    fun onFeedback(enabled: Boolean)
    fun onTouchscreenTimeout(enabled: Boolean)

    fun onCopyForGame(profileId: Int)
    fun onEditProfiles(selectedProfileId: Int)
    /** commit = false while dragging (live preview only), true once on release (persist). */
    fun onControlsOpacity(percent: Int, commit: Boolean)
    fun onShowKeyboard()
    fun onVibration()
    /** TouchpadView.MODE_TRACKPAD / MODE_TOUCHSCREEN / MODE_OFF (touch surface off). */
    fun onTouchMode(mode: Int)
    /** commit = false while dragging (live), true once on release (persist). */
    fun onCursorSpeed(percent: Int, commit: Boolean)
    fun onTapToClick(enabled: Boolean)
    fun onRelativeMouse(enabled: Boolean)
    fun onHideCursor(enabled: Boolean)
}

object InputSidebarPanelHost {
    @JvmStatic
    fun attach(sidebar: IngameSidebarController, panelId: Int, state: InputPanelState, callbacks: InputPanelCallbacks) {
        sidebar.setPanel(panelId) {
            key(state) { InputSidebarPanel(state, callbacks) }
        }
    }
}

@Composable
private fun InputSidebarPanel(state: InputPanelState, callbacks: InputPanelCallbacks) {
    fun choose(id: Int) {
        state.selectedProfileId = id
        callbacks.onProfile(id)
    }
    fun touch(enabled: Boolean) {
        state.showTouchscreenControls = enabled
        callbacks.onTouchControls(enabled)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        SidebarPanelTitle(if (state.isGame) "Controls · This game" else "Controls · This container")

        SidebarCard {
            ProfileRow(
                profiles = state.profiles,
                selectedProfileId = state.selectedProfileId,
                onSelect = ::choose,
                onEditClick = { callbacks.onEditProfiles(state.selectedProfileId) }
            )
            if (state.isGame && state.selectedProfileId > 0) {
                SidebarActionRow(label = "Duplicate for this game", onClick = { callbacks.onCopyForGame(state.selectedProfileId) })
            }
            RevealSection(visible = state.selectedProfileId > 0 && state.showTouchscreenControls) {
                Spacer(Modifier.height(6.dp))
                var opacityDraft by remember {
                    mutableStateOf(state.controlsOpacityPercent.coerceIn(0, 100).toFloat())
                }
                SidebarSlider(
                    label = uiStr(R.string.ui_controls_opacity),
                    valueText = "${opacityDraft.roundToInt()}%",
                    value = opacityDraft,
                    onValueChange = {
                        opacityDraft = it
                        state.controlsOpacityPercent = it.roundToInt()
                        callbacks.onControlsOpacity(it.roundToInt(), false)
                    },
                    onValueChangeFinished = { callbacks.onControlsOpacity(opacityDraft.roundToInt(), true) },
                    valueRange = 0f..100f
                )
            }
            if (state.selectedProfileId > 0) {
                Spacer(Modifier.height(6.dp))
                SidebarInlineToggle(
                    label = stringResource(R.string.show_touchscreen_controls),
                    checked = state.showTouchscreenControls,
                    onCheckedChange = ::touch
                )
                if (state.showTouchscreenControls) {
                    // Fades the controls out after 5 s idle; the next touch only brings them back.
                    SidebarInlineToggle(
                        label = stringResource(R.string.enable_touchscreen_timeout),
                        checked = state.touchscreenTimeout,
                        onCheckedChange = {
                            state.touchscreenTimeout = it
                            callbacks.onTouchscreenTimeout(it)
                        }
                    )
                    SidebarInlineToggle(
                        label = stringResource(R.string.enable_touchscreen_haptics),
                        checked = state.touchscreenHaptics,
                        onCheckedChange = {
                            state.touchscreenHaptics = it
                            callbacks.onFeedback(it)
                        }
                    )
                }
            }
        }

        // Touch Mode: how the finger on the free area drives the mouse — Trackpad, Touchscreen,
        // or Off (the touch surface does nothing; what used to be "Disable Mouse").
        // Cursor Speed stays in all three: Trackpad elements, mouse-move buttons, stick / D-pad /
        // gamepad mouse moves and a captured physical mouse follow it too, and none of those
        // depend on the touch surface.
        SidebarGap()
        SidebarSectionTitle("Pointer")
        SidebarCard {
            SidebarDropdownField(
                caption = uiStr(R.string.ui_touch_mode),
                options = listOf(uiStr(R.string.ui_trackpad), uiStr(R.string.ui_touchscreen), uiStr(R.string.ui_off)),
                selectedIndex = state.touchMode.coerceIn(0, 2),
                onSelect = { index ->
                    state.touchMode = index
                    callbacks.onTouchMode(index)
                }
            )
            Spacer(Modifier.height(6.dp))
            var cursorSpeedDraft by remember {
                mutableStateOf(state.cursorSpeedPercent.coerceIn(10, 200).toFloat())
            }
            SidebarSlider(
                label = uiStr(R.string.cursor_speed),
                valueText = "${cursorSpeedDraft.roundToInt()}%",
                value = cursorSpeedDraft,
                onValueChange = {
                    cursorSpeedDraft = it
                    state.cursorSpeedPercent = it.roundToInt()
                    callbacks.onCursorSpeed(it.roundToInt(), false)
                },
                onValueChangeFinished = { callbacks.onCursorSpeed(cursorSpeedDraft.roundToInt(), true) },
                valueRange = 10f..200f
            )
        }

        SidebarGap()
        SidebarActionRow(label = uiStr(R.string.ui_show_keyboard), onClick = callbacks::onShowKeyboard)
        SidebarGap()
        SidebarToggleRow(
            label = uiStr(R.string.ui_relative_mouse),
            checked = state.relativeMouse,
            onCheckedChange = {
                state.relativeMouse = it
                callbacks.onRelativeMouse(it)
            }
        )
        // Tap to Click only concerns the touch surface (Trackpad: taps click; Touchscreen: touching
        // presses the button), so it is hidden while Touch Mode is Off. Its value is kept as is and
        // applies again when a mode is picked. Relative Mouse stays: it also drives Trackpad
        // elements, stick/button mouse and a physical mouse.
        RevealSection(visible = state.touchMode != 2) {
            // No-op in Touchscreen mode (the cursor is already hidden there); the switch stays
            // visible so the value carries over when the user switches back to Trackpad.
            SidebarGap()
            SidebarToggleRow(
                label = uiStr(R.string.ui_hide_cursor),
                checked = state.hideCursor,
                onCheckedChange = {
                    state.hideCursor = it
                    callbacks.onHideCursor(it)
                }
            )
            SidebarGap()
            SidebarToggleRow(
                label = uiStr(R.string.ui_tap_to_click),
                checked = state.tapToClick,
                onCheckedChange = {
                    state.tapToClick = it
                    callbacks.onTapToClick(it)
                }
            )
        }
        SidebarGap()
        SidebarSectionTitle("Gamepad")
        SidebarActionRow(label = uiStr(R.string.vibration), onClick = callbacks::onVibration)
    }
}

@Composable
private fun ProfileRow(
    profiles: List<InputProfileOption>,
    selectedProfileId: Int,
    onSelect: (Int) -> Unit,
    onEditClick: () -> Unit
) {
    val disabledLabel = "Off"
    // Index 0 is always "Disabled" (id -1); profiles follow in order. An id that no longer
    // exists (profile deleted in the editor) falls back to Disabled, as before.
    val counts = profiles.groupingBy { it.name }.eachCount()
    val options = listOf(disabledLabel) + profiles.map {
        if (counts[it.name] == 1 && it.name != disabledLabel) it.name else it.name + " (#" + it.id + ")"
    }
    val selectedIndex = if (selectedProfileId < 0) 0
        else profiles.indexOfFirst { it.id == selectedProfileId }.let { if (it < 0) 0 else it + 1 }

    SidebarCaption(uiStr(R.string.ui_controls_profile))
    Spacer(Modifier.height(6.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SidebarDropdownField(
            caption = null,
            options = options,
            selectedIndex = selectedIndex,
            onSelect = { index -> onSelect(if (index == 0) -1 else profiles[index - 1].id) },
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(4.dp))
        IconButton(onClick = onEditClick) {
            Icon(
                imageVector = TablerIcons.Settings,
                contentDescription = uiStr(R.string.ui_edit_profiles),
                tint = controlAccentColor()
            )
        }
    }
}
