package ui.inputcontrols

import ui.theme.keepInViewWhen
import ui.theme.actionPadding

import ui.theme.rowDp

import ui.components.scrollEdgeFade
import androidx.compose.ui.text.font.FontWeight
import app.resources.R
import ui.uiStr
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
import androidx.compose.foundation.lazy.rememberLazyListState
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
    var managing by remember(selected?.id) { mutableStateOf(false) }
    if (managing && selected != null) {
        ProfileActionsSheet(names.getValue(selected.id), callbacks) { managing = false }
    }
    val spacing = Arrangement.spacedBy(rowDp(12, 6))
    fun LazyListScope.profiles() {
        item("profile") {
            Group(uiStr(R.string.profile)) {
                ProfileChoice(selected?.id ?: 0,
                    linkedMapOf(0 to uiStr(R.string.ui_profile_prompt)) + names, select = callbacks::onProfileSelected)
                PreferenceDivider(withIcon = false)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    ProfileAction(TablerIcons.Plus, uiStr(R.string.ui_new), onClick = callbacks::onAddProfile)
                    VerticalDivider(Modifier.height(24.dp))
                    ProfileAction(TablerIcons.Adjustments, uiStr(R.string.ui_windows_components_manage), enabled = selected != null) {
                        managing = true
                    }
                }
            }
        }
        item("opacity") {
            var opacity by remember(model.opacity) { mutableFloatStateOf(model.opacity.toFloat()) }
            PreferenceGroup {
                PreferencePercent(uiStr(R.string.ui_profile_opacity), opacity, 0f..100f, { opacity = it },
                    { callbacks.onOpacityChanged(opacity.roundToInt()) })
            }
        }
        item("transfer") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val transferBorder = panelEdge()
                val transferColors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = controlAccentColor()
                )
                Button(contentPadding = actionPadding(), colors = transferColors, border = transferBorder, onClick = callbacks::onImportProfile,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                    Icon(TablerIcons.Download, null)
                    Spacer(Modifier.width(6.dp))
                    Text(uiStr(R.string.ui_import))
                }
                Button(contentPadding = actionPadding(), colors = transferColors, border = transferBorder, onClick = callbacks::onExportProfile,
                    enabled = selected != null, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                    Icon(TablerIcons.Upload, null)
                    Spacer(Modifier.width(6.dp))
                    Text(uiStr(R.string.export))
                }
            }
        }
        item("editor") {
            Button(onClick = callbacks::onOpenEditor, enabled = selected != null,
                modifier = Modifier.fillMaxWidth().heightIn(min = rowDp(52, 48)), shape = WinZShapes.Medium,
                colors = ButtonDefaults.buttonColors(containerColor = controlAccentColor(), contentColor = MaterialTheme.colorScheme.onPrimary)) {
                Icon(TablerIcons.DeviceGamepad2, null)
                Spacer(Modifier.width(10.dp))
                Text(uiStr(R.string.ui_controls_editor), fontWeight = FontWeight.SemiBold)
            }
        }
    }
    fun LazyListScope.devices() {
        item("controllers") { WinZSectionTitle(uiStr(R.string.ui_external_controllers_title)) }
        val blocked = model.controllers.filter { it.blocked }
        val available = model.controllers.filterNot { it.blocked }
        if (available.isNotEmpty() || blocked.isEmpty()) controllerItems(available, callbacks)
        if (blocked.isNotEmpty()) {
            item("blocked") { WinZSectionTitle(uiStr(R.string.ui_blocked_devices)) }
            controllerItems(blocked, callbacks)
        }
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (landscape) LandscapeScreenHeader() else PortraitMainHeader(uiStr(R.string.ui_input_controls))
        if (landscape && config.screenWidthDp / config.fontScale.coerceAtLeast(1f) >= 640f) {
            Row(Modifier.fillMaxSize().padding(horizontal = 14.dp), horizontalArrangement = spacing) {
                val profilesState = rememberLazyListState()
                LazyColumn(Modifier.weight(1f).scrollEdgeFade(profilesState), state = profilesState,
                    contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = spacing) { profiles() }
                val devicesState = rememberLazyListState()
                LazyColumn(Modifier.weight(1f).scrollEdgeFade(devicesState), state = devicesState,
                    contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = spacing) { devices() }
            }
        } else {
            val listState = rememberLazyListState()
            LazyColumn(Modifier.fillMaxWidth().weight(1f).scrollEdgeFade(listState), state = listState,
                verticalArrangement = spacing,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = rowDp(12, 6), bottom = if (landscape) 12.dp else 120.dp)) {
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
    name: String, callbacks: InputControlsCallbacks, dismiss: () -> Unit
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
            ProfileMenuItem(TablerIcons.Pencil, uiStr(R.string.ui_rename)) { dismiss(); callbacks.onEditProfile() }
            ProfileMenuItem(TablerIcons.Copy, uiStr(R.string.duplicate)) { dismiss(); callbacks.onDuplicateProfile() }
            HorizontalDivider(Modifier.padding(horizontal = 20.dp))
            ProfileMenuItem(TablerIcons.Trash, uiStr(R.string.ui_delete), danger = true) { dismiss(); callbacks.onRemoveProfile() }
        }
    }
}

@Composable
private fun ProfileMenuItem(icon: ImageVector, label: String, danger: Boolean = false, onClick: () -> Unit) {
    val tint = if (danger) destructiveColor() else MaterialTheme.colorScheme.onSurface
    Row(Modifier.fillMaxWidth().heightIn(min = rowDp(52, 48)).clickable(role = Role.Button, onClick = onClick)
        .padding(horizontal = 20.dp, vertical = rowDp(10, 5)),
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
            Modifier.fillMaxWidth().heightIn(min = rowDp(56, 48))
                .clickable(role = Role.DropdownList) { expanded = true }
                .padding(horizontal = 14.dp, vertical = rowDp(8, 4)),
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
                    modifier = Modifier.keepInViewWhen(id == selected),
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
    return profiles.associate { it.id to if (counts[it.name] == 1) it.name else uiStr(R.string.ui_profile_with_id, it.name, it.id) }
}
