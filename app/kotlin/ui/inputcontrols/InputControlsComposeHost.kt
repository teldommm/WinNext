package ui.inputcontrols

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.resources.R
import input.InputDefaults
import ui.LandscapeScreenHeader
import ui.PortraitMainHeader
import ui.theme.*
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
    fun onOpenEditor(appearance: Boolean)
    fun onOpenController(index: Int)
    fun onToggleControllerBlocked(index: Int)
    fun onRemoveController(index: Int)
}

private enum class InputPage(val title: String) {
    Profiles("Manage profiles"), Controllers("External controllers")
}

@Composable
internal fun InputControlsScreen(model: InputControlsModel, callbacks: InputControlsCallbacks, active: Boolean) {
    var page by rememberSaveable { mutableStateOf<InputPage?>(null) }
    val root = rememberLazyListState()
    val pointer = rememberLazyListState()
    val landscape = LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val padding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = if (landscape) 20.dp else 120.dp)
    val spacing = Arrangement.spacedBy(14.dp)
    BackHandler(enabled = active && page != null) { page = null }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (landscape) LandscapeScreenHeader()
        val child = page
        if (child != null) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { page = null }) {
                    Icon(TablerIcons.ArrowLeft, uiStr(R.string.ui_back), tint = MaterialTheme.colorScheme.onBackground)
                }
                Text(child.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            }
            LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = padding, verticalArrangement = spacing) {
                item { EditingProfile(model, callbacks) }
                when (child) {
                    InputPage.Profiles -> item { ProfileActions(model, callbacks) }
                    InputPage.Controllers -> controllerItems(model.controllers, callbacks)
                }
            }
        } else {
            if (!landscape) PortraitMainHeader(uiStr(R.string.ui_input_controls))
            Row(Modifier.fillMaxWidth().weight(1f)) {
                LazyColumn(Modifier.weight(1f), state = root, contentPadding = padding, verticalArrangement = spacing) {
                    item("profiles") { ProfilesAndDevices(model, callbacks) { page = it } }
                    item("overlay") { TouchOverlay(model, callbacks) { page = InputPage.Profiles } }
                    if (!landscape) item("pointer") { PointerDefaults(model.defaults, callbacks) }
                }
                if (landscape) {
                    LazyColumn(Modifier.weight(1f), state = pointer, contentPadding = padding) {
                        item { PointerDefaults(model.defaults, callbacks) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column {
        WinZSectionTitle(title, Modifier.padding(start = 3.dp, bottom = 8.dp))
        PreferenceGroup(content)
    }
}

@Composable
private fun ControlRow(
    icon: ImageVector, title: String, modifier: Modifier = Modifier,
    value: String? = null, danger: Boolean = false, trailing: @Composable () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val stacked = value != null && (maxWidth < 350.dp || LocalConfiguration.current.fontScale > 1.2f)
        Row(
            Modifier.fillMaxWidth().heightIn(min = if (ThemeManager.compact) 48.dp else 54.dp)
                .padding(horizontal = 14.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically
        ) {
            if (danger) Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = colors.error)
            } else PreferenceIcon(icon)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge,
                    color = if (danger) colors.error else colors.onSurface)
                if (stacked) Text(value, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
            if (!stacked && value != null) Text(value, Modifier.widthIn(max = this@BoxWithConstraints.maxWidth * .36f), maxLines = 2,
                textAlign = androidx.compose.ui.text.style.TextAlign.End, overflow = TextOverflow.Ellipsis,
                color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            trailing()
        }
    }
}

@Composable
private fun Link(icon: ImageVector, title: String, value: String? = null, danger: Boolean = false, click: () -> Unit) {
    ControlRow(icon, title, Modifier.clickable(onClick = click), value, danger) {
        Icon(TablerIcons.ChevronRight, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Toggle(icon: ImageVector, title: String, checked: Boolean, change: (Boolean) -> Unit) {
    ControlRow(icon, title, Modifier.toggleable(checked, role = Role.Switch, onValueChange = change)) {
        Switch(checked, onCheckedChange = null, colors = accentSwitchColors())
    }
}

@Composable
private fun <T> Choice(
    icon: ImageVector, title: String, selected: T, options: Map<T, String>,
    placeholder: String = "", select: (T) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Link(icon, title, options[selected] ?: placeholder) { expanded = true }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false },
            containerColor = MaterialTheme.colorScheme.surface, shape = WinZShapes.Medium) {
            options.forEach { (id, name) ->
                DropdownMenuItem(
                    text = { Text(name, color = if (id == selected) controlAccentColor() else MaterialTheme.colorScheme.onSurface) },
                    trailingIcon = { if (id == selected) Icon(TablerIcons.Check, null, tint = controlAccentColor()) },
                    onClick = { expanded = false; select(id) }
                )
            }
        }
    }
}

private fun InputControlsModel.profileNames(): Map<Int, String> {
    val counts = profiles.groupingBy { it.name }.eachCount()
    return profiles.associate { it.id to if (counts[it.name] == 1) it.name else "${it.name} (#${it.id})" }
}

@Composable
private fun ProfilesAndDevices(model: InputControlsModel, callbacks: InputControlsCallbacks, navigate: (InputPage) -> Unit) {
    val count = model.controllers.count { it.connected }
    val profiles = linkedMapOf("0" to "Off")
    val names = model.profileNames()
    model.playable.forEach { (id, name) -> profiles[id] = names[id.toInt()] ?: name }
    Group("Profiles & devices") {
        Choice(TablerIcons.DeviceGamepad2, "Controls profile", model.defaults.profile.toString(), profiles, "Unavailable · Off") {
            callbacks.changeDefaults { putInt(InputDefaults.PROFILE, it.toInt()) }
        }
        PreferenceDivider()
        Link(TablerIcons.StackFront, "Manage profiles") { navigate(InputPage.Profiles) }
        PreferenceDivider()
        Link(TablerIcons.DeviceGamepad, "External controllers", if (count == 0) "Not connected" else "$count connected") {
            navigate(InputPage.Controllers)
        }
    }
}

@Composable
private fun EditingProfile(model: InputControlsModel, callbacks: InputControlsCallbacks) {
    Column {
        Group("Editing profile") {
            Choice(TablerIcons.DeviceGamepad2, "Profile", model.selectedProfileId,
                linkedMapOf(0 to "Select profile") + model.profileNames(), select = callbacks::onProfileSelected)
        }
        Text("Choosing a profile here won’t change the launch profile.", Modifier.padding(start = 4.dp, top = 6.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun ProfileActions(model: InputControlsModel, callbacks: InputControlsCallbacks) {
    val selected = model.profiles.any { it.id == model.selectedProfileId }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Group("Profiles") {
            Link(TablerIcons.Plus, "Add profile", click = callbacks::onAddProfile)
            if (selected) {
                PreferenceDivider()
                Link(TablerIcons.Pencil, "Rename profile", click = callbacks::onEditProfile)
                PreferenceDivider()
                Link(TablerIcons.Copy, "Duplicate profile", click = callbacks::onDuplicateProfile)
            }
        }
        Group("Transfer") {
            Link(TablerIcons.Download, "Import profile", click = callbacks::onImportProfile)
            if (selected) {
                PreferenceDivider()
                Link(TablerIcons.Upload, "Export profile", click = callbacks::onExportProfile)
            }
        }
        if (selected) PreferenceGroup {
            Link(TablerIcons.Trash, "Remove profile", danger = true, click = callbacks::onRemoveProfile)
        }
    }
}

@Composable
private fun TouchOverlay(model: InputControlsModel, callbacks: InputControlsCallbacks, manage: () -> Unit) {
    val input = model.defaults
    val names = model.profileNames()
    Group("Touch overlay") {
        Toggle(TablerIcons.DeviceDesktop, "Touch controls", input.showControls) {
            callbacks.changeDefaults { putBoolean("show_touchscreen_controls_enabled", it) }
        }
        if (input.showControls) {
            PreferenceDivider()
            Percent(TablerIcons.Eye, "Controls opacity", model.opacityPercent, 0f..100f, callbacks::onOpacityChanged)
        }
        for (appearance in listOf(false, true)) {
            PreferenceDivider()
            val title = if (appearance) "Profile appearance" else "Controls editor"
            val icon = if (appearance) TablerIcons.Palette else TablerIcons.Pencil
            val name = names[model.selectedProfileId]
            when {
                name != null -> Link(icon, title, if (appearance) null else name) { callbacks.onOpenEditor(appearance) }
                names.isEmpty() -> Link(icon, title, "Add profile", click = manage)
                else -> Choice(icon, title, 0, names, "Select profile") { id ->
                    callbacks.onProfileSelected(id)
                    callbacks.onOpenEditor(appearance)
                }
            }
        }
        PreferenceDivider()
        Toggle(TablerIcons.Bell, "Touch feedback", input.feedback) {
            callbacks.changeDefaults { putBoolean("touchscreen_haptics_enabled", it) }
        }
        PreferenceDivider()
        Toggle(TablerIcons.Clock, "Auto-hide controls", input.autoHide) {
            callbacks.changeDefaults { putBoolean("touchscreen_timeout_enabled", it) }
        }
    }
}

@Composable
private fun PointerDefaults(input: InputDefaults, callbacks: InputControlsCallbacks) {
    Group("Pointer") {
        Choice(TablerIcons.Mouse, "Touch mode", input.mode, mapOf(0 to "Trackpad", 1 to "Touchscreen", 2 to "Off")) {
            callbacks.changeDefaults { putInt(InputDefaults.MODE, it) }
        }
        PreferenceDivider()
        Percent(TablerIcons.Gauge, "Cursor speed", input.speed, 10f..200f) {
            callbacks.changeDefaults { putFloat("cursor_speed", it / 100f) }
        }
        PreferenceDivider()
        Toggle(TablerIcons.DeviceMobile, "Tap to click", input.tap) {
            callbacks.changeDefaults { putBoolean("tapToClick", it) }
        }
        PreferenceDivider()
        Toggle(TablerIcons.ArrowsMove, "Relative mouse", input.relative) {
            callbacks.changeDefaults { putBoolean(InputDefaults.RELATIVE, it) }
        }
        PreferenceDivider()
        Toggle(TablerIcons.EyeOff, "Hide cursor", input.hideCursor) {
            callbacks.changeDefaults { putBoolean("hideCursor", it) }
        }
        PreferenceDivider()
        Choice(TablerIcons.Adjustments, "Mouse warp override", input.warp,
            mapOf("disable" to "Disable", "enable" to "Enable", "force" to "Force"), input.warp) {
            callbacks.changeDefaults { putString(InputDefaults.WARP, it) }
        }
    }
}

@Composable
private fun Percent(icon: ImageVector, title: String, value: Int, range: ClosedFloatingPointRange<Float>, save: (Int) -> Unit) {
    var draft by remember(value) { mutableFloatStateOf(value.toFloat()) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PreferenceIcon(icon)
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Text("${draft.roundToInt()}%", color = controlAccentColor(), style = MaterialTheme.typography.bodyMedium.tabularNumbers())
        }
        Slider(
            value = draft, valueRange = range, colors = accentSliderColors(),
            modifier = Modifier.fillMaxWidth().padding(start = 44.dp),
            onValueChange = { draft = it },
            onValueChangeFinished = {
                save(draft.roundToInt())
                draft = value.toFloat()
            }
        )
    }
}
