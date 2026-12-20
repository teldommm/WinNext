package ui.inputcontrols

import androidx.compose.foundation.lazy.LazyListScope
import ui.PortraitMainHeader
import kotlin.math.roundToInt
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ui.LandscapeScreenHeader
import ui.theme.*

@Immutable
data class InputProfileItem(val id: Int, val name: String, val template: Boolean)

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
    val controllers: List<InputControllerItem>,
    val opacity: Int
)

@Stable
interface InputControlsCallbacks {
    fun onOpacityChanged(percent: Int)
    fun onProfileSelected(profileId: Int)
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

@Composable
internal fun InputControlsScreen(model: InputControlsModel, callbacks: InputControlsCallbacks) {
    val config = LocalConfiguration.current
    val landscape = config.screenWidthDp > config.screenHeightDp
    val names = model.profileNames()
    val selected = model.profiles.find { it.id == model.selectedProfileId }
    val editable = selected != null && !selected.template
    val spacing = Arrangement.spacedBy(12.dp)
    fun LazyListScope.profiles() {
        item("profile") {
            Group("Profile") {
                Choice(TablerIcons.DeviceGamepad2, "Profile", selected?.id ?: 0,
                    linkedMapOf(0 to "Select profile") + model.profiles.associate {
                        it.id to (names.getValue(it.id) + if (it.template) " · Template" else "")
                    }, select = callbacks::onProfileSelected)
                PreferenceDivider(withIcon = false)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    IconButton(onClick = callbacks::onAddProfile) { Icon(TablerIcons.Plus, "New profile") }
                    IconButton(onClick = callbacks::onEditProfile, enabled = editable) { Icon(TablerIcons.Pencil, "Rename profile") }
                    IconButton(onClick = callbacks::onDuplicateProfile, enabled = selected != null) { Icon(TablerIcons.Copy, "Duplicate profile") }
                    IconButton(onClick = callbacks::onRemoveProfile, enabled = editable) { Icon(TablerIcons.Trash, "Delete profile") }
                }
                if (selected?.template == true) Text("Duplicate this template to edit its layout and bindings.",
                    Modifier.padding(14.dp), style = MaterialTheme.typography.bodySmall)
            }
        }
        item("opacity") {
            var opacity by remember(model.opacity) { mutableFloatStateOf(model.opacity.toFloat()) }
            PreferenceGroup {
                PreferencePercent("Controls opacity", opacity, 0f..100f, { opacity = it },
                    { callbacks.onOpacityChanged(opacity.roundToInt()) })
            }
        }
        item("transfer") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = callbacks::onImportProfile, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                    Icon(TablerIcons.Download, null)
                    Spacer(Modifier.width(6.dp))
                    Text("Import")
                }
                OutlinedButton(onClick = callbacks::onExportProfile, enabled = selected != null,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                    Icon(TablerIcons.Upload, null)
                    Spacer(Modifier.width(6.dp))
                    Text("Export")
                }
            }
        }
        item("editor") {
            Button(onClick = callbacks::onOpenEditor, enabled = editable,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = WinZShapes.Medium,
                colors = ButtonDefaults.buttonColors(containerColor = controlAccentColor())) {
                Icon(TablerIcons.DeviceGamepad2, null)
                Spacer(Modifier.width(10.dp))
                Text("Controls Editor")
            }
        }
    }
    fun LazyListScope.devices() {
        item("controllers") { WinZSectionTitle("External controllers") }
        val blocked = model.controllers.filter { it.blocked }
        val available = model.controllers.filterNot { it.blocked }
        if (available.isNotEmpty() || blocked.isEmpty()) controllerItems(available, callbacks)
        if (blocked.isNotEmpty()) {
            item("blocked") { WinZSectionTitle("Blocked devices") }
            controllerItems(blocked, callbacks)
        }
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (landscape) {
            LandscapeScreenHeader()
            Row(Modifier.fillMaxSize().padding(horizontal = 14.dp), horizontalArrangement = spacing) {
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 12.dp),
                    verticalArrangement = spacing) { profiles() }
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 12.dp),
                    verticalArrangement = spacing) { devices() }
            }
        } else {
            PortraitMainHeader("Input Controls")
            LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = spacing,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 120.dp)) {
                profiles()
                devices()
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
