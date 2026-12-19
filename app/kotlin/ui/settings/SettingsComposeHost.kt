package ui.settings

import ui.theme.findActivity
import platform.util.StringUtils
import androidx.preference.PreferenceManager
import container.Container
import ui.theme.ThemeManager
import ui.theme.Accent
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.resources.R
import graphics.LosslessScaling
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import steam.SteamActivity
import ui.LandscapeScreenHeader
import ui.PortraitMainHeader
import ui.shell.MainActivity
import ui.theme.RevealSection
import ui.theme.TablerIcons
import ui.theme.ThemePreferenceCard
import ui.theme.ThemedDialog
import ui.theme.ThemedDialogActionRow
import ui.theme.ThemedDialogMessage
import ui.theme.ThemedDialogScrollBody
import ui.theme.ThemedDialogTitle
import ui.theme.WinZSectionTitle
import ui.theme.WinZShapes
import ui.theme.accentSliderColors
import ui.theme.accentSwitchColors
import ui.theme.controlAccentColor
import ui.theme.dividerColor
import ui.theme.hairlineColor
import ui.theme.tabularNumbers
import ui.toast.WinToast
import ui.uiStr
import kotlin.math.roundToInt

@Immutable
data class SettingChoice(val id: String, val name: String)

@Immutable
data class SettingsModel(
    val box64Presets: List<SettingChoice>,
    val selectedBox64Preset: String,
    val fexPresets: List<SettingChoice>,
    val selectedFexPreset: String,
    val soundFonts: List<SettingChoice>,
    val userDataPath: String,
    val shortcutPath: String,
    val cursorLock: Boolean,
    val useDri3: Boolean,
    val highRefreshRate: Boolean,
    val fileProvider: Boolean,
    val openInBrowser: Boolean,
    val shareClipboard: Boolean,
    val pauseWine: Boolean,
    val autoDownloadArtwork: Boolean,
    val animatedArtwork: Boolean,
    val removeLoadingBar: Boolean,
    val wineDebug: Boolean,
    val wineDebugChannels: String,
    val captureAppLogs: Boolean,
    val box64Logs: Boolean,
    val customArtworkSources: Boolean,
    val steamGridApiKey: String,
    val steamGridUrl: String,
    val gamesDbSearchUrl: String,
    val gamesDbCdnUrl: String,
    val wineDebugOptions: List<String>
)

@Stable
interface SettingsCallbacks {
    fun onOpenComponents()
    fun onOpenContainers()
    fun onOpenFileManager()
    fun onBox64PresetSelected(id: String)
    fun onFexPresetSelected(id: String)
    fun onInstallSoundFont()
    fun onRemoveSoundFont(name: String)
    fun onChooseUserDataPath()
    fun onChooseShortcutPath()
    fun onBooleanChanged(key: String, value: Boolean)
    fun onArtworkSourcesSaved(steamGridApiKey: String, steamGridUrl: String, gamesDbSearchUrl: String, gamesDbCdnUrl: String)
    fun onWineDebugChannelsChanged(value: String)
    fun onReinstallImageFs()
    fun onPresetAction(kind: String, id: String, action: String)
}

// The Settings screen. Hosted directly by MainShell through SettingsRoute (SettingsRoute.kt),
// which owns the state and actions SettingsFragment used to.
@Composable
internal fun SettingsScreen(model: SettingsModel, callbacks: SettingsCallbacks, active: Boolean) {
    var page by rememberSaveable { mutableStateOf<PreferencePage?>(null) }
    val rootScroll = rememberLazyListState()
    val childScroll = rememberLazyListState()
    BackHandler(enabled = active && page != null) { page = null }
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val landscape = configuration.screenWidthDp > configuration.screenHeightDp
    val activity = context.findActivity() as? MainActivity
    var confirmReinstallImageFs by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var importing by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf(LosslessScaling.resolveCacheFile(context, true) != null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !importing) {
            importing = true
            scope.launch {
                try {
                    val status = withContext(Dispatchers.IO) { LosslessScaling.installFrom(context, uri) }
                    if (status == LosslessScaling.STATUS_OK) ready = true
                    val message = when (status) {
                        LosslessScaling.STATUS_OK -> R.string.ui_lsfg_import_ready
                        LosslessScaling.STATUS_NOT_INSTALLED,
                        LosslessScaling.STATUS_UNREADABLE_FILE -> R.string.ui_lsfg_import_unreadable
                        LosslessScaling.STATUS_NOT_PORTABLE_EXECUTABLE -> R.string.ui_lsfg_import_invalid_dll
                        LosslessScaling.STATUS_MISSING_SHADERS -> R.string.ui_lsfg_import_missing_shaders
                        LosslessScaling.STATUS_INVALID_SHADERS -> R.string.ui_lsfg_import_invalid_shaders
                        LosslessScaling.STATUS_TRANSLATION_FAILED -> R.string.ui_lsfg_import_translation_failed
                        else -> R.string.ui_lsfg_import_cache_error
                    }
                    WinToast.show(context, uiStr(message))
                } finally {
                    importing = false
                }
            }
        }
    }

    val losslessSubtitle = when {
        importing -> R.string.ui_lsfg_importing
        ready -> R.string.ui_lsfg_import_ready
        else -> R.string.ui_lsfg_import_desc
    }

    fun open(target: PreferencePage) {
        if (target == PreferencePage.Steam) {
            context.startActivity(android.content.Intent(context, SteamActivity::class.java))
            return
        }
        if (target == PreferencePage.About) {
            activity?.showAboutDialog()
            return
        }
        childScroll.requestScrollToItem(0)
        page = target
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (landscape) {
            LandscapeScreenHeader()
        } else if (page == null) {
            PortraitMainHeader(uiStr(R.string.settings))
        }
        page?.let { current ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = if (landscape) 0.dp else 5.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { page = null }) {
                    Icon(TablerIcons.ArrowLeft, uiStr(R.string.ui_back), tint = controlAccentColor())
                }
                Text(current.title, style = MaterialTheme.typography.titleLarge)
            }
        }
        LazyColumn(
            state = if (page == null) rootScroll else childScroll,
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp, top = 10.dp,
                // Portrait: BottomNavigation now floats over this list (64dp + 12dp margin)
                // instead of sitting in its own row, so the list needs room to scroll its last
                // item clear of the nav. Landscape's own nav sits in the flow above, not overlapping.
                bottom = if (landscape) 30.dp else 30.dp + 88.dp
            ),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            when (page) {
                null -> {
                    item("personalization") { SectionTitle("PERSONALIZATION") }
                    item("appearance") {
                        GroupCard {
                            PageRow(PreferencePage.Appearance, ThemeManager.currentTheme().displayName, ::open)
                        }
                    }
                    item("workspace") { SectionTitle("WORKSPACE") }
                    item("workspace-pages") {
                        GroupCard {
                            PageRow(PreferencePage.Environments, open = ::open)
                            GroupDivider()
                            PageRow(PreferencePage.Storage, open = ::open)
                            GroupDivider()
                            PageRow(PreferencePage.Steam, open = ::open)
                        }
                    }
                    item("advanced") { SectionTitle("ADVANCED") }
                    item("advanced-pages") {
                        GroupCard {
                            PageRow(PreferencePage.System, open = ::open)
                            GroupDivider()
                            PageRow(PreferencePage.Diagnostics, open = ::open)
                            GroupDivider()
                            PageRow(PreferencePage.About, open = ::open)
                        }
                    }
                }
                PreferencePage.Appearance -> {
                    item("theme") { ThemePreferenceCard() }
                    item("color-title") { SectionTitle("COLOR") }
                    item("accent") { AccentPicker() }
                    item("interface-title") { SectionTitle("INTERFACE") }
                    item("interface") {
                        GroupCard {
                            ToggleRow("Compact rows", ThemeManager.compact, "Fit more settings on screen") {
                                ThemeManager.setCompact(context, it)
                            }
                            GroupDivider()
                            ToggleRow("Reduce motion", ThemeManager.reducedMotion, "Skip tab and selection animations") {
                                ThemeManager.setReducedMotion(context, it)
                            }
                        }
                    }
                }
                PreferencePage.Steam, PreferencePage.About -> Unit
                PreferencePage.Environments -> {
                    item("containers") {
                        NavigationRow(TablerIcons.Server, uiStr(R.string.ui_containers), uiStr(R.string.ui_create_and_manage_windows_environments), onClick = callbacks::onOpenContainers)
                    }
                    item("components") {
                        NavigationRow(TablerIcons.Apps, uiStr(R.string.ui_components), uiStr(R.string.ui_wine_proton_dxvk_vkd3d_and_runtimes), onClick = callbacks::onOpenComponents)
                    }
                    item("lossless-dll") {
                        NavigationRow(
                            TablerIcons.LosslessScalingDuck,
                            uiStr(R.string.ui_lsfg_import),
                            uiStr(losslessSubtitle),
                            enabled = !importing
                        ) {
                            picker.launch(arrayOf("*/*"))
                        }
                    }
                    item("defaults-title") { SectionTitle("DEFAULTS FOR NEW CONTAINERS") }
                    item("defaults") { NewContainerDefaults() }
                    item("presets-title") { SectionTitle("EMULATION PRESETS") }
                    item("presets") {
                        GroupCard {
                            PresetChoiceRow(
                                icon = TablerIcons.Cpu,
                                title = stringResource(R.string.box64_preset),
                                choices = model.box64Presets,
                                selectedId = model.selectedBox64Preset,
                                kind = "box64",
                                onSelected = callbacks::onBox64PresetSelected,
                                onAction = callbacks::onPresetAction
                            )
                            GroupDivider()
                            PresetChoiceRow(
                                icon = TablerIcons.Gauge,
                                title = stringResource(R.string.fexcore_preset),
                                choices = model.fexPresets,
                                selectedId = model.selectedFexPreset,
                                kind = "fexcore",
                                onSelected = callbacks::onFexPresetSelected,
                                onAction = callbacks::onPresetAction
                            )
                        }
                    }
                }
                PreferencePage.Storage -> {
                    item("file-manager") {
                        NavigationRow(TablerIcons.Folder, uiStr(R.string.ui_file_manager), uiStr(R.string.ui_file_manager_desc), onClick = callbacks::onOpenFileManager)
                    }
                    item("sound-title") { SectionTitle("SOUNDFONTS") }
                    item("soundfonts") {
                        SoundFontCard(model.soundFonts, callbacks::onInstallSoundFont, callbacks::onRemoveSoundFont)
                    }

                    item("paths-title") { SectionTitle(uiStr(R.string.ui_path_settings)) }
                    item("user-data-path") { NavigationRow(TablerIcons.Database, uiStr(R.string.ui_app_path), model.userDataPath, onClick = callbacks::onChooseUserDataPath) }
                    item("shortcut-path") { NavigationRow(TablerIcons.FolderOpen, uiStr(R.string.ui_shortcut_export_path), model.shortcutPath, onClick = callbacks::onChooseShortcutPath) }

                    item("cover-art-title") { SectionTitle(uiStr(R.string.ui_cover_art)) }
                    item("cover-art") {
                        // One card, like LOGS: the key toggle (with its field while on), then the two switches.
                        GroupCard {
                            ToggleRow(uiStr(R.string.ui_custom_artwork_sources), model.customArtworkSources) { callbacks.onBooleanChanged("enable_custom_api_key", it) }
                            RevealSection(visible = model.customArtworkSources) {
                                GroupDivider()
                                ArtworkSourcesEditor(model, callbacks)
                            }
                            GroupDivider()
                            ToggleRow(uiStr(R.string.ui_auto_download_artwork_from_the_internet), model.autoDownloadArtwork) { callbacks.onBooleanChanged("auto_download_artwork", it) }
                            GroupDivider()
                            ToggleRow(uiStr(R.string.ui_animated_artwork), model.animatedArtwork) { callbacks.onBooleanChanged("animated_artwork", it) }
                        }
                    }
                }
                PreferencePage.System -> {
                    item("xserver-title") { SectionTitle(stringResource(R.string.xserver)) }
                    item("xserver") {
                        GroupCard {
                            ToggleRow(uiStr(R.string.ui_capture_external_pointer), model.cursorLock) { callbacks.onBooleanChanged("cursor_lock", it) }
                            GroupDivider()
                            ToggleRow(stringResource(R.string.use_dri3_extension), model.useDri3) { callbacks.onBooleanChanged("use_dri3", it) }
                        }
                    }
                    item("experimental-title") { SectionTitle(stringResource(R.string.experimental)) }
                    item("experimental") {
                        GroupCard {
                            ToggleRow(stringResource(R.string.enable_file_provider), model.fileProvider) { callbacks.onBooleanChanged("enable_file_provider", it) }
                            GroupDivider()
                            ToggleRow(stringResource(R.string.open_with_android_browser), model.openInBrowser) { callbacks.onBooleanChanged("open_with_android_browser", it) }
                            GroupDivider()
                            ToggleRow(stringResource(R.string.share_android_clipboard), model.shareClipboard) { callbacks.onBooleanChanged("share_android_clipboard", it) }
                            GroupDivider()
                            ToggleRow(stringResource(R.string.pause_resume_wine), model.pauseWine) { callbacks.onBooleanChanged("pause_resume_wine", it) }
                            GroupDivider()
                            ToggleRow(stringResource(R.string.high_refresh_rate), model.highRefreshRate) { callbacks.onBooleanChanged("high_refresh_rate_mode", it) }
                            GroupDivider()
                            ToggleRow(stringResource(R.string.remove_loading_bar_when_booting_games), model.removeLoadingBar) { callbacks.onBooleanChanged("remove_loading_bar_when_booting_games", it) }
                        }
                    }
                }
                PreferencePage.Diagnostics -> {
                    item("logs-title") { SectionTitle(stringResource(R.string.logs)) }
                    item("logs") {
                        GroupCard {
                            ToggleRow(stringResource(R.string.enable_wine_debug), model.wineDebug) { callbacks.onBooleanChanged("enable_wine_debug", it) }
                            RevealSection(visible = model.wineDebug) {
                                GroupDivider()
                                WineDebugChannelsRow(
                                    selectedValue = model.wineDebugChannels,
                                    options = model.wineDebugOptions,
                                    onSave = callbacks::onWineDebugChannelsChanged
                                )
                            }
                            GroupDivider()
                            ToggleRow(uiStr(R.string.ui_enable_app_logs), model.captureAppLogs) { callbacks.onBooleanChanged("enable_winlator_logs", it) }
                            GroupDivider()
                            ToggleRow(stringResource(R.string.enable_box64_logs), model.box64Logs) { callbacks.onBooleanChanged("enable_box64_logs", it) }
                        }
                    }
                    item("imagefs-title") { SectionTitle(stringResource(R.string.imagefs)) }
                    item("imagefs") { NavigationRow(TablerIcons.Refresh, stringResource(R.string.reinstall_imagefs), null) { confirmReinstallImageFs = true } }
                }
            }
        }
    }

    if (confirmReinstallImageFs) {
        ThemedDialog(onDismissRequest = { confirmReinstallImageFs = false }, cardWidth = 320.dp) {
            ThemedDialogTitle(stringResource(R.string.reinstall_imagefs), showDivider = false)
            ThemedDialogScrollBody {
                ThemedDialogMessage(stringResource(R.string.do_you_want_to_reinstall_imagefs))
            }
            Spacer(Modifier.height(18.dp))
            ThemedDialogActionRow { button ->
                OutlinedButton(
                    modifier = button,
                    onClick = { confirmReinstallImageFs = false },
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onSurface),
                    border = BorderStroke(1.dp, hairlineColor())
                ) { Text(stringResource(R.string.cancel)) }
                Button(
                    modifier = button,
                    onClick = {
                        confirmReinstallImageFs = false
                        callbacks.onReinstallImageFs()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = controlAccentColor(), contentColor = MaterialTheme.colorScheme.onPrimary)
                ) { Text(stringResource(R.string.ok)) }
            }
        }
    }
}

@Composable
private fun NewContainerDefaults() {
    val context = LocalContext.current
    val prefs = remember(context) { PreferenceManager.getDefaultSharedPreferences(context) }
    val screens = remember(context) { context.resources.getStringArray(R.array.screen_size_entries).toList() }
    val wrappers = remember(context) { context.resources.getStringArray(R.array.dxwrapper_entries).associateBy { StringUtils.parseIdentifier(it) } }
    val auto = "Automatic"
    var screen by remember { mutableStateOf(prefs.getString("new_container_screen", null)) }
    var custom by remember { mutableStateOf(screen != null && screens.none { normalizeResolution(it) == screen }) }
    var driver by remember { mutableStateOf(prefs.getString("new_container_gl", null).orEmpty()) }
    var wrapper by remember { mutableStateOf(prefs.getString("new_container_dx", null) ?: Container.DEFAULT_DXWRAPPER) }
    fun setScreen(value: String?) {
        screen = value
        prefs.edit().putString("new_container_screen", value).apply()
    }
    GroupCard {
        val selected = if (custom) "Custom" else screens.firstOrNull { normalizeResolution(it) == screen } ?: auto
        SettingChoice(uiStr(R.string.ui_screen_size), selected, listOf(auto) + screens) {
            custom = it == "Custom"
            if (!custom) setScreen(if (it == auto) null else normalizeResolution(it))
        }
        if (custom) ResolutionField(screen ?: Container.defaultScreenSizeFor(context)) { setScreen(it) }
        GroupDivider()
        SettingMappedChoice(uiStr(R.string.ui_opengl_driver), driver,
            linkedMapOf("" to auto, "zink" to "Zink", "freedreno" to "Freedreno")) {
            driver = it
            prefs.edit().putString("new_container_gl", it.ifEmpty { null }).apply()
        }
        GroupDivider()
        SettingMappedChoice(uiStr(R.string.dxwrapper), wrapper, wrappers) {
            wrapper = it
            prefs.edit().putString("new_container_dx", it).apply()
        }
    }
}

private enum class PreferencePage(val title: String, val hint: String, val icon: ImageVector) {
    Appearance("Appearance", "Theme, accent color and motion", TablerIcons.Palette),
    Environments("Environments", "Containers, components and presets", TablerIcons.Server),
    Storage("Storage & files", "File manager, paths and cover art", TablerIcons.Folder),
    Steam("Steam", "Integration, account and downloads", TablerIcons.BrandSteam),
    System("System", "XServer and experimental features", TablerIcons.Cpu),
    Diagnostics("Diagnostics", "Logs, Wine debug and ImageFS", TablerIcons.Bug),
    About("About", "App information and credits", TablerIcons.InfoCircle)
}

@Composable
private fun PageRow(page: PreferencePage, value: String? = null, open: (PreferencePage) -> Unit) {
    Surface(onClick = { open(page) }, color = MaterialTheme.colorScheme.surface) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = if (ThemeManager.compact) 8.dp else 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SettingsRowIcon(page.icon)
            Column(Modifier.weight(1f)) {
                Text(page.title, style = MaterialTheme.typography.titleMedium)
                Text(page.hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (value != null) Text(value, color = controlAccentColor(), style = MaterialTheme.typography.labelLarge)
            Icon(TablerIcons.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun AccentPicker() {
    val context = LocalContext.current
    val theme = ThemeManager.currentTheme()
    val accent = ThemeManager.accent
    GroupCard {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp)) {
            Text("Accent color", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Text(accent.name, color = controlAccentColor())
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp)) {
            Accent.entries.forEach { option ->
                val selected = option == accent
                Box(Modifier.weight(1f).heightIn(min = 48.dp)
                    .semantics { contentDescription = option.name }
                    .selectable(selected, role = Role.RadioButton) { ThemeManager.setAccent(context, option) },
                    contentAlignment = Alignment.Center) {
                    Box(Modifier.size(34.dp).background(option.color(theme), CircleShape), contentAlignment = Alignment.Center) {
                        if (selected) Icon(TablerIcons.Check, null, tint = MaterialTheme.colorScheme.onPrimary)
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) = WinZSectionTitle(text)

@Composable
private fun GroupCard(content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = WinZShapes.Medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, hairlineColor())
    ) { Column { content() } }
}

@Composable
private fun GroupDivider() {
    HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = dividerColor())
}

@Composable
private fun NavigationRow(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
        shape = WinZShapes.Medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, hairlineColor())
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = if (ThemeManager.compact) 7.dp else 12.dp), verticalAlignment = Alignment.CenterVertically) {
            SettingsRowIcon(icon)
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                if (!subtitle.isNullOrBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Icon(TablerIcons.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun SettingsRowIcon(icon: ImageVector) {
    Surface(Modifier.size(38.dp), shape = WinZShapes.Small, color = MaterialTheme.colorScheme.primaryContainer) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, null, modifier = Modifier.size(21.dp), tint = controlAccentColor()) }
    }
}

@Composable
private fun ToggleRow(title: String, checked: Boolean, subtitle: String? = null, onChecked: (Boolean) -> Unit) {
    // The whole row is the toggle (it used to react only on the switch itself); the Switch is
    // display-only so the row is one accessible "switch" and a tap isn't handled twice.
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChecked)
            .padding(start = 15.dp, end = 11.dp, top = if (ThemeManager.compact) 2.dp else 9.dp, bottom = if (ThemeManager.compact) 2.dp else 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = accentSwitchColors()
        )
    }
}

@Composable
internal fun SpeedRow(title: String, value: Int, onChanged: (Int) -> Unit) {
    var draft by remember(value) { mutableFloatStateOf(value.coerceIn(10, 200).toFloat()) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 15.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, modifier = Modifier.weight(1f))
            Text("${draft.roundToInt()}%", color = controlAccentColor(), style = MaterialTheme.typography.titleMedium.tabularNumbers())
        }
        Slider(
            value = draft,
            onValueChange = { draft = it },
            onValueChangeFinished = { onChanged(draft.roundToInt()) },
            valueRange = 10f..200f,
            colors = accentSliderColors()
        )
    }
}

@Composable
private fun SoundFontCard(choices: List<SettingChoice>, onInstall: () -> Unit, onRemove: (String) -> Unit) {
    GroupCard {
        choices.forEachIndexed { index, choice ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(TablerIcons.Music, null)
                Spacer(Modifier.width(10.dp))
                Text(choice.name, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                IconButton(onClick = { onRemove(choice.name) }) { Icon(TablerIcons.Trash, uiStr(R.string.ui_remove, choice.name)) }
            }
            if (index != choices.lastIndex) GroupDivider()
        }
        Button(
            onClick = onInstall,
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = controlAccentColor(), contentColor = MaterialTheme.colorScheme.onPrimary)
        ) {
            Icon(TablerIcons.Plus, null)
            Spacer(Modifier.width(7.dp))
            Text(uiStr(R.string.ui_install_soundfont))
        }
    }
}

// The key and the four addresses artwork is fetched with, all visible at once and showing the
// default until changed. There is no Save: a value is stored when its field loses focus (Next, Done,
// a tap elsewhere) and when the screen is left. Restoring the defaults is turning the switch off.
