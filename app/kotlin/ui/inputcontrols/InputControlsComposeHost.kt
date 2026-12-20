package ui.inputcontrols

import androidx.compose.foundation.lazy.LazyListScope
import ui.PortraitMainHeader
import kotlin.math.roundToInt
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.semantics.Role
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
    var managing by remember(selected?.id) { mutableStateOf(false) }
    if (managing && selected != null) {
        ProfileActionsSheet(selected, names.getValue(selected.id), callbacks) { managing = false }
    }
    val spacing = Arrangement.spacedBy(12.dp)
    fun LazyListScope.profiles() {
        item("profile") {
            Group("Profile") {
                ProfileChoice(selected?.id ?: 0,
                    linkedMapOf(0 to "Select profile") + model.profiles.associate {
                        it.id to (names.getValue(it.id) + if (it.template) " · Template" else "")
                    }, select = callbacks::onProfileSelected)
                PreferenceDivider(withIcon = false)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    ProfileAction(TablerIcons.Plus, "New", onClick = callbacks::onAddProfile)
                    VerticalDivider(Modifier.height(24.dp))
                    ProfileAction(TablerIcons.Adjustments, "Manage", enabled = selected != null) {
                        managing = true
                    }
                }
                if (selected?.template == true) Text("Choose Manage → Duplicate to edit a copy of this template.",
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
private fun RowScope.ProfileAction(
    icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit
) {
    val tint = if (enabled) controlAccentColor() else MaterialTheme.colorScheme.onSurface.copy(alpha = .38f)
    Row(
        Modifier.weight(1f).heightIn(min = 48.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = tint)
        Text(label, color = tint, style = MaterialTheme.typography.titleSmall)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProfileActionsSheet(
    profile: InputProfileItem, name: String, callbacks: InputControlsCallbacks, dismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = dismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        DialogSystemBarsPolicy()
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Text(name, Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!profile.template) {
                ProfileMenuItem(TablerIcons.Pencil, "Rename") { dismiss(); callbacks.onEditProfile() }
            }
            ProfileMenuItem(TablerIcons.Copy, "Duplicate") { dismiss(); callbacks.onDuplicateProfile() }
            if (!profile.template) {
                HorizontalDivider(Modifier.padding(horizontal = 20.dp))
                ProfileMenuItem(TablerIcons.Trash, "Delete", danger = true) { dismiss(); callbacks.onRemoveProfile() }
            }
        }
    }
}

@Composable
private fun ProfileMenuItem(icon: ImageVector, label: String, danger: Boolean = false, onClick: () -> Unit) {
    val tint = if (danger) destructiveColor() else MaterialTheme.colorScheme.onSurface
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Button, onClick = onClick)
        .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Icon(icon, null, Modifier.size(22.dp), tint = tint)
        Text(label, color = tint, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun ProfileChoice(selected: Int, options: Map<Int, String>, select: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.fillMaxWidth().heightIn(min = if (ThemeManager.compact) 48.dp else 56.dp)
                .clickable(role = Role.DropdownList) { expanded = true }
                .padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically
        ) {
            PreferenceIcon(TablerIcons.DeviceGamepad2)
            Text(options[selected] ?: options.getValue(0), Modifier.weight(1f), maxLines = 2,
                overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
            Icon(TablerIcons.ChevronDown, null, Modifier.size(20.dp))
        }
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
