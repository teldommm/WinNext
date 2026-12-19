package ui.inputcontrols

import ui.settings.SpeedRow
import ui.settings.SettingToggle
import ui.settings.SettingMappedChoice
import ui.settings.SettingChoice
import input.InputDefaults
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.resources.R
import ui.LandscapeScreenHeader
import ui.PortraitMainHeader
import ui.theme.TablerIcons
import ui.theme.WinZShapes
import ui.theme.accentSliderColors
import ui.theme.controlAccentColor
import ui.theme.hairlineColor
import ui.theme.tabularNumbers
import ui.uiStr
import kotlin.math.roundToInt

@Immutable
data class InputProfileItem(val id: Int, val name: String)

@Immutable
data class InputControllerItem(
    val index: Int,
    val name: String,
    val bindings: Int,
    val connected: Boolean,
    val blocked: Boolean
)

@Immutable
internal data class InputControlsModel(
    val profiles: List<InputProfileItem>,
    val selectedProfileId: Int,
    val opacityPercent: Int,
    val controllers: List<InputControllerItem>,
    val defaults: InputDefaults,
    val playable: Map<String, String>
)

@Stable
interface InputControlsCallbacks {
    fun changeDefaults(change: android.content.SharedPreferences.Editor.() -> Unit)
    fun onProfileSelected(profileId: Int)
    fun onOpacityChanged(percent: Int)
    fun onAddProfile()
    fun onEditProfile()
    fun onDuplicateProfile()
    fun onRemoveProfile()
    fun onImportProfile()
    fun onExportProfile()
    fun onOpenEditor()
    fun onOpenController(index: Int)
    fun onToggleControllerBlocked(index: Int)
    fun onRemoveController(index: Int)
}

// The screen itself. Hosted directly by MainShell through InputControlsRoute
// (InputControlsRoute.kt), which owns the state and actions that InputControlsFragment used to.
// There is no view/fragment bridge for this screen anymore.
@Composable
internal fun InputControlsScreen(model: InputControlsModel, callbacks: InputControlsCallbacks) {
    val selectedName = model.profiles.firstOrNull { it.id == model.selectedProfileId }?.name ?: uiStr(R.string.ui_select_profile)
    val configuration = LocalConfiguration.current
    val landscape = configuration.screenWidthDp > configuration.screenHeightDp
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (landscape) {
            LandscapeScreenHeader()
        } else {
            PortraitMainHeader(uiStr(R.string.ui_input_controls))
        }
        if (landscape) {
            Row(
                modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    contentPadding = PaddingValues(bottom = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item { LaunchControls(model, callbacks) }
                    item { ProfileSection(model, selectedName, callbacks) }
                    item { OpacityCard(model.opacityPercent, callbacks::onOpacityChanged) }
                    item { TransferActions(callbacks) }
                    item { EditorButton(callbacks) }
                    item { PointerDefaults(model.defaults, callbacks) }
                }
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    contentPadding = PaddingValues(bottom = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    controllerItems(model.controllers, callbacks)
                }
            }
        } else {
            PortraitContent(model, selectedName, callbacks)
        }
    }
}

@Composable
private fun PortraitContent(model: InputControlsModel, selectedName: String, callbacks: InputControlsCallbacks) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        // BottomNavigation floats over this list (64dp + 12dp margin) instead of sitting in
        // its own row, so it needs room to scroll its last item clear of the nav.
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 28.dp + 88.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { LaunchControls(model, callbacks) }
        item { ProfileSection(model, selectedName, callbacks) }
        item { OpacityCard(model.opacityPercent, callbacks::onOpacityChanged) }
        item { TransferActions(callbacks) }
        item { EditorButton(callbacks) }
        item { PointerDefaults(model.defaults, callbacks) }
        controllerItems(model.controllers, callbacks)
    }
}

@Composable
private fun LaunchControls(model: InputControlsModel, callbacks: InputControlsCallbacks) {
    val input = model.defaults
    SettingsCard(title = "Game defaults", contentSpacing = 0.dp) {
        val profiles = linkedMapOf("0" to "Off")
        model.playable.forEach { (id, name) -> profiles[id] = "$name (#$id)" }
        val selected = input.profile.toString()
        if (selected !in profiles) profiles[selected] = "Unavailable · Off"
        SettingMappedChoice("Controls profile", selected, profiles) { id ->
            callbacks.changeDefaults { putInt(InputDefaults.PROFILE, id.toInt()) }
        }
        SettingToggle("Touch controls", input.showControls) {
            callbacks.changeDefaults { putBoolean("show_touchscreen_controls_enabled", it) }
        }
        SettingToggle("Touch feedback", input.feedback) {
            callbacks.changeDefaults { putBoolean("touchscreen_haptics_enabled", it) }
        }
        SettingToggle("Auto-hide controls", input.autoHide) {
            callbacks.changeDefaults { putBoolean("touchscreen_timeout_enabled", it) }
        }
    }
}

@Composable
private fun PointerDefaults(input: InputDefaults, callbacks: InputControlsCallbacks) {
    SettingsCard(title = "Pointer", contentSpacing = 0.dp) {
        val modes = listOf("Trackpad", "Touchscreen", "Off")
        SettingChoice(uiStr(R.string.ui_touch_mode), modes[input.mode], modes) { mode ->
            callbacks.changeDefaults { putInt(InputDefaults.MODE, modes.indexOf(mode)) }
        }
        SpeedRow(uiStr(R.string.ui_cursor_speed), input.speed) {
            callbacks.changeDefaults { putFloat("cursor_speed", it / 100f) }
        }
        SettingToggle(uiStr(R.string.ui_relative_mouse), input.relative) {
            callbacks.changeDefaults { putBoolean(InputDefaults.RELATIVE, it) }
        }
        SettingToggle(uiStr(R.string.ui_tap_to_click), input.tap) {
            callbacks.changeDefaults { putBoolean("tapToClick", it) }
        }
        SettingToggle(uiStr(R.string.ui_hide_cursor), input.hideCursor) {
            callbacks.changeDefaults { putBoolean("hideCursor", it) }
        }
        SettingChoice(uiStr(R.string.ui_mouse_warp_override), input.warp, listOf("disable", "enable", "force")) {
            callbacks.changeDefaults { putString(InputDefaults.WARP, it) }
        }
    }
}

@Composable
private fun ProfileSection(model: InputControlsModel, selectedName: String, callbacks: InputControlsCallbacks) {
    SettingsCard(title = "Profile editor") {
        ProfilePicker(model, selectedName, callbacks)
        Spacer(Modifier.height(10.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            RoundAction(TablerIcons.Plus, uiStr(R.string.ui_add_profile), callbacks::onAddProfile)
            Spacer(Modifier.width(10.dp))
            RoundAction(TablerIcons.Pencil, uiStr(R.string.ui_edit_profile), callbacks::onEditProfile)
            Spacer(Modifier.width(10.dp))
            RoundAction(TablerIcons.Copy, uiStr(R.string.ui_duplicate_profile), callbacks::onDuplicateProfile)
            Spacer(Modifier.width(10.dp))
            RoundAction(TablerIcons.Trash, uiStr(R.string.ui_remove_profile), callbacks::onRemoveProfile)
        }
    }
}

@Composable
private fun TransferActions(callbacks: InputControlsCallbacks) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedButton(
            onClick = callbacks::onImportProfile,
            modifier = Modifier.weight(1f).height(48.dp),
            shape = WinZShapes.Medium,
            colors = ButtonDefaults.outlinedButtonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onSurface),
            border = BorderStroke(1.dp, hairlineColor())
        ) { Icon(TablerIcons.Download, null); Spacer(Modifier.width(8.dp)); Text(uiStr(R.string.ui_import)) }
        OutlinedButton(
            onClick = callbacks::onExportProfile,
            modifier = Modifier.weight(1f).height(48.dp),
            shape = WinZShapes.Medium,
            colors = ButtonDefaults.outlinedButtonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onSurface),
            border = BorderStroke(1.dp, hairlineColor())
        ) { Icon(TablerIcons.Upload, null); Spacer(Modifier.width(8.dp)); Text(uiStr(R.string.export)) }
    }
}

@Composable
private fun EditorButton(callbacks: InputControlsCallbacks) {
    Button(
        onClick = callbacks::onOpenEditor,
        modifier = Modifier.fillMaxWidth().height(52.dp),
        shape = WinZShapes.Medium,
        colors = ButtonDefaults.buttonColors(containerColor = controlAccentColor(), contentColor = MaterialTheme.colorScheme.onPrimary)
    ) {
        Icon(TablerIcons.DeviceGamepad2, null)
        Spacer(Modifier.width(10.dp))
        Text(uiStr(R.string.ui_controls_editor), style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun SettingsCard(
    title: String,
    trailing: (@Composable () -> Unit)? = null,
    contentSpacing: androidx.compose.ui.unit.Dp = 12.dp,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = WinZShapes.Medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, hairlineColor())
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                trailing?.invoke()
            }
            Spacer(Modifier.height(contentSpacing))
            content()
        }
    }
}

@Composable
private fun ProfilePicker(model: InputControlsModel, selectedName: String, callbacks: InputControlsCallbacks) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Surface(
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth().height(50.dp),
            shape = WinZShapes.Medium,
            color = MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(1.dp, hairlineColor())
        ) {
            Row(modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(selectedName, color = controlAccentColor(), modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(TablerIcons.ChevronDown, null)
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.fillMaxWidth(0.82f),
            shape = WinZShapes.Medium,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            val accent = controlAccentColor()
            val nonePicked = selectedName.isBlank() || model.profiles.none { it.name == selectedName }
            DropdownMenuItem(
                text = {
                    Text(
                        uiStr(R.string.ui_select_profile),
                        color = if (nonePicked) accent else MaterialTheme.colorScheme.onSurface,
                        fontWeight = if (nonePicked) FontWeight.SemiBold else FontWeight.Normal
                    )
                },
                trailingIcon = { if (nonePicked) Icon(TablerIcons.Check, null, tint = accent) },
                onClick = { expanded = false; callbacks.onProfileSelected(0) }
            )
            model.profiles.forEach { profile ->
                val isSelected = profile.name == selectedName
                DropdownMenuItem(
                    text = {
                        Text(
                            profile.name,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = if (isSelected) accent else MaterialTheme.colorScheme.onSurface,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                        )
                    },
                    trailingIcon = { if (isSelected) Icon(TablerIcons.Check, null, tint = accent) },
                    onClick = { expanded = false; callbacks.onProfileSelected(profile.id) }
                )
            }
        }
    }
}

@Composable
private fun RoundAction(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.size(44.dp),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, hairlineColor())
    ) {
        IconButton(onClick = onClick) { Icon(icon, description, tint = controlAccentColor()) }
    }
}

@Composable
private fun OpacityCard(initialPercent: Int, onOpacityChanged: (Int) -> Unit) {
    var opacity by remember(initialPercent) { mutableFloatStateOf(initialPercent.toFloat()) }
    SettingsCard(
        title = uiStr(R.string.overlay_opacity),
        trailing = { Text("${opacity.roundToInt()}%", style = MaterialTheme.typography.titleMedium.tabularNumbers(), color = controlAccentColor()) },
        contentSpacing = 2.dp
    ) {
        Slider(
            value = opacity,
            onValueChange = { opacity = it },
            onValueChangeFinished = { onOpacityChanged(opacity.roundToInt()) },
            modifier = Modifier.fillMaxWidth(), valueRange = 0f..100f,
            colors = accentSliderColors()
        )
    }
}
