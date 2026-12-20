package ui.inputcontrols

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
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
    val controllers: List<InputControllerItem>
)

@Stable
interface InputControlsCallbacks {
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
internal fun InputControlsScreen(model: InputControlsModel, callbacks: InputControlsCallbacks, active: Boolean) {
    var devices by remember { mutableStateOf(false) }
    val rootList = rememberLazyListState()
    val deviceList = rememberLazyListState()
    val landscape = LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val names = model.profileNames()
    val playable = model.profiles.filterNot { it.template }
    val templates = model.profiles.filter { it.template }
    val selected = playable.find { it.id == model.selectedProfileId }
    BackHandler(enabled = active && devices) { devices = false }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (landscape) LandscapeScreenHeader()
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (devices) IconButton(onClick = { devices = false }) {
                Icon(TablerIcons.ArrowLeft, "Back")
            }
            Text(if (devices) "External controllers" else "Input Controls",
                Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            if (!devices) {
                IconButton(onClick = callbacks::onImportProfile) { Icon(TablerIcons.Download, "Import profile") }
                IconButton(onClick = callbacks::onAddProfile) { Icon(TablerIcons.Plus, "New profile") }
            }
        }
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f), state = if (devices) deviceList else rootList,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = if (landscape) 20.dp else 120.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (devices) {
                item {
                    Group("Controller bindings") {
                        Choice(TablerIcons.DeviceGamepad2, "Profile", selected?.id ?: 0,
                            linkedMapOf(0 to "Select profile") + playable.associate { it.id to names.getValue(it.id) },
                            select = callbacks::onProfileSelected)
                    }
                    Text("Bindings belong to the selected profile. Blocking applies to all games.",
                        Modifier.padding(8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val available = model.controllers.filterNot { it.blocked }
                val blocked = model.controllers.filter { it.blocked }
                if (available.isNotEmpty() || blocked.isEmpty()) controllerItems(available, callbacks)
                if (blocked.isNotEmpty()) {
                    item { WinZSectionTitle("Blocked devices") }
                    controllerItems(blocked, callbacks)
                }
            } else {
                item { WinZSectionTitle("Profiles") }
                if (playable.isEmpty()) item {
                    PreferenceGroup { Link(TablerIcons.Plus, "Create profile", click = callbacks::onAddProfile) }
                }
                items(playable.size, key = { playable[it].id }) { index ->
                    val profile = playable[index]
                    val name = names.getValue(profile.id)
                    var menu by remember { mutableStateOf(false) }
                    fun select() = callbacks.onProfileSelected(profile.id)
                    fun edit() { select(); callbacks.onOpenEditor() }
                    PreferenceGroup {
                        ControlRow(TablerIcons.DeviceGamepad2, name, Modifier.clickable { edit() }) {
                            IconButton(onClick = { edit() }) { Icon(TablerIcons.Pencil, "Edit layout") }
                            Box {
                                IconButton(onClick = { menu = true }) { Icon(TablerIcons.DotsVertical, "Profile actions") }
                                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                    for ((title, action) in listOf(
                                        "Rename" to callbacks::onEditProfile,
                                        "Duplicate" to callbacks::onDuplicateProfile,
                                        "Export" to callbacks::onExportProfile,
                                        "Delete" to callbacks::onRemoveProfile
                                    )) DropdownMenuItem(text = { Text(title) }, onClick = {
                                        menu = false
                                        select()
                                        action()
                                    })
                                }
                            }
                        }
                    }
                }
                if (templates.isNotEmpty()) item {
                    Group("Templates") {
                        templates.forEach { profile ->
                            Link(TablerIcons.Copy, names.getValue(profile.id), "Create copy") {
                                callbacks.onProfileSelected(profile.id)
                                callbacks.onDuplicateProfile()
                            }
                        }
                    }
                }
                item {
                    val count = model.controllers.count { it.connected && !it.blocked }
                    Group("Controllers") {
                        Link(TablerIcons.DeviceGamepad, "External controllers", "$count connected") {
                            if (selected == null) callbacks.onProfileSelected(playable.firstOrNull()?.id ?: 0)
                            devices = true
                        }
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
