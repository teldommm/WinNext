package ui.settings

import android.content.Context
import android.text.format.Formatter
import android.widget.Toast
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.preference.PreferenceManager
import container.Container
import container.ContainerManager
import container.Shortcut
import container.ShortcutBatch
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import runtime.guest.GuestProcesses
import storage.NativeFileIndex
import storage.FileUtils

import ui.theme.rowDp
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.resources.R
import input.InputPreferences
import kotlin.math.roundToInt
import steam.SteamActivity
import ui.LandscapeScreenHeader
import ui.PortraitMainHeader
import ui.ShellChrome
import ui.shell.DetailHeader
import ui.shell.MainActivity
import ui.theme.AppearanceControls
import ui.theme.DialogSystemBarsPolicy
import ui.theme.PreferenceDivider
import ui.theme.PreferenceGroup
import ui.theme.PreferenceIcon
import ui.theme.PreferencePercent
import ui.theme.PreferenceToggle
import ui.theme.RevealSection
import ui.theme.TablerIcons
import ui.theme.ThemeManager
import ui.theme.ThemedDialog
import ui.theme.ThemedDialogActionRow
import ui.theme.ThemedDialogMessage
import ui.theme.ThemedDialogScrollBody
import ui.theme.ThemedDialogTitle
import ui.theme.WinZSectionTitle
import ui.theme.controlAccentColor
import ui.theme.findActivity
import ui.theme.hairlineColor
import ui.uiStr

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
    val cursorSpeedPercent: Int,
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
    fun onImportLossless()
    fun onOpenContainers()
    fun onCursorSpeedChanged(percent: Int)
    fun onOpenComponents()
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
internal fun SettingsScreen(
    model: SettingsModel,
    callbacks: SettingsScreenState,
    currentPage: PreferencePage? = null,
    onOpenPage: (PreferencePage) -> Unit = {},
    onBack: () -> Unit = {}
) {
    val importing = callbacks.importingLossless
    val ready = callbacks.losslessReady
    var appearance by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val landscape = configuration.screenWidthDp > configuration.screenHeightDp
    val activity = context.findActivity() as? MainActivity
    var confirmReinstallImageFs by remember { mutableStateOf(false) }

    val losslessSubtitle = when {
        importing -> R.string.ui_lsfg_importing
        ready -> R.string.ui_lsfg_import_ready
        else -> R.string.ui_lsfg_import_desc
    }

    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            if (currentPage != null) {
                DetailHeader(currentPage.title, onBack)
            } else if (landscape) {
                LandscapeScreenHeader()
            } else {
                PortraitMainHeader(uiStr(R.string.settings))
            }
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp, top = 10.dp,
                    bottom = if (!landscape && currentPage == null) 30.dp + ShellChrome.PortraitNavClearance else 30.dp
                ),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                when (currentPage) {
                    null -> {
                        item("personalization") { SectionTitle("Personalization") }
                        item("appearance") {
                            GroupCard {
                                PageRow(TablerIcons.Palette, "Appearance", "Theme, accent color and motion",
                                    value = ThemeManager.currentTheme().displayName) { appearance = true }
                            }
                        }
                        item("environment-title") { SectionTitle("Environment") }
                        item("components") {
                            GroupCard {
                                NavigationRow(TablerIcons.Server, uiStr(R.string.ui_containers),
                                    uiStr(R.string.ui_create_and_manage_windows_environments), onClick = callbacks::onOpenContainers)
                                PreferenceDivider()
                                NavigationRow(TablerIcons.Apps, uiStr(R.string.ui_components),
                                    uiStr(R.string.ui_wine_proton_dxvk_vkd3d_and_runtimes), onClick = callbacks::onOpenComponents)
                                PreferenceDivider()
                                PageRow(PreferencePage.Presets, navigate = onOpenPage)
                                PreferenceDivider()
                                NavigationRow(TablerIcons.LosslessScalingDuck, uiStr(R.string.ui_lsfg_import),
                                    uiStr(losslessSubtitle), enabled = !importing, onClick = callbacks::onImportLossless)
                            }
                        }
                        item("application-title") { SectionTitle("Application") }
                        item("application-pages") {
                            GroupCard {
                                PageRow(PreferencePage.Storage, navigate = onOpenPage)
                                PreferenceDivider()
                                PageRow(TablerIcons.BrandSteam, "Steam", "Integration, account and downloads") {
                                    context.startActivity(android.content.Intent(context, SteamActivity::class.java))
                                }
                            }
                        }
                        item("advanced") { SectionTitle("Advanced") }
                        item("advanced-pages") {
                            GroupCard {
                                PageRow(PreferencePage.System, navigate = onOpenPage)
                                PreferenceDivider()
                                PageRow(PreferencePage.RenderCache, navigate = onOpenPage)
                                PreferenceDivider()
                                PageRow(PreferencePage.Diagnostics, navigate = onOpenPage)
                                PreferenceDivider()
                                PageRow(TablerIcons.InfoCircle, "About", "App information and credits") { activity?.showAboutDialog() }
                            }
                        }
                    }
                    PreferencePage.Presets -> {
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
                                PreferenceDivider()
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
                            PreferenceGroup { NavigationRow(TablerIcons.Folder, uiStr(R.string.ui_file_manager), uiStr(R.string.ui_file_manager_desc), onClick = callbacks::onOpenFileManager) }
                        }
                        item("paths-title") { SectionTitle(uiStr(R.string.ui_path_settings)) }
                        item("paths") {
                            PreferenceGroup {
                                NavigationRow(TablerIcons.Database, uiStr(R.string.ui_app_path), model.userDataPath, onClick = callbacks::onChooseUserDataPath)
                                PreferenceDivider()
                                NavigationRow(TablerIcons.FolderOpen, uiStr(R.string.ui_shortcut_export_path), model.shortcutPath, onClick = callbacks::onChooseShortcutPath)
                            }
                        }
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
                                var speed by remember(model.cursorSpeedPercent) { mutableFloatStateOf(model.cursorSpeedPercent.toFloat()) }
                                PreferencePercent(uiStr(R.string.ui_cursor_speed), speed, 10f..200f, { speed = it },
                                    { callbacks.onCursorSpeedChanged(speed.roundToInt()) })
                                GroupDivider()
                                ToggleRow(uiStr(R.string.ui_capture_external_pointer), model.cursorLock) { callbacks.onBooleanChanged(InputPreferences.CAPTURE, it) }
                                GroupDivider()
                                ToggleRow(stringResource(R.string.use_dri3_extension), model.useDri3) { callbacks.onBooleanChanged("use_dri3", it) }
                            }
                        }
                        item("sound-title") { SectionTitle("MIDI SoundFonts") }
                        item("soundfonts") {
                            SoundFontCard(model.soundFonts, callbacks::onInstallSoundFont, callbacks::onRemoveSoundFont)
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
                    PreferencePage.RenderCache -> item("render-cache") { RenderCacheSettings() }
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
                        item("imagefs") { PreferenceGroup { NavigationRow(TablerIcons.Refresh, stringResource(R.string.reinstall_imagefs), null) { confirmReinstallImageFs = true } } }
                    }
                }
            }
        }
    }

    if (appearance) {
        ModalBottomSheet(
            onDismissRequest = { appearance = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            DialogSystemBarsPolicy()
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)
                .padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(uiStr(R.string.ui_appearance), style = MaterialTheme.typography.headlineMedium)
                AppearanceControls()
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

internal enum class PreferencePage(val title: String, val hint: String, val icon: ImageVector) {
    Presets("Emulation presets", "Manage Box64 and FEXCore presets", TablerIcons.Cpu),
    RenderCache("Render Cache", "Vulkan pipelines by container and game", TablerIcons.Database),
    Storage("Storage & files", "File manager, paths and cover art", TablerIcons.Folder),
    System("System", "XServer, input, MIDI and experimental features", TablerIcons.Cpu),
    Diagnostics("Diagnostics", "Logs, Wine debug and ImageFS", TablerIcons.Bug),
}

@Composable
private fun PageRow(page: PreferencePage, navigate: (PreferencePage) -> Unit) {
    PageRow(page.icon, page.title, page.hint) { navigate(page) }
}

@Composable
private fun PageRow(icon: ImageVector, title: String, hint: String, value: String? = null, onClick: () -> Unit) {
    Surface(onClick = onClick, color = MaterialTheme.colorScheme.surface) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = if (ThemeManager.compact) 8.dp else 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SettingsRowIcon(icon)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (value != null) Text(value, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            Icon(TablerIcons.ChevronRight, null, Modifier.size(17.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SectionTitle(text: String) = WinZSectionTitle(text)

@Composable
private fun GroupCard(content: @Composable () -> Unit) = PreferenceGroup { content() }

@Composable
private fun GroupDivider() {
    PreferenceDivider(withIcon = false)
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
        color = MaterialTheme.colorScheme.surface
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = if (ThemeManager.compact) 7.dp else 12.dp), verticalAlignment = Alignment.CenterVertically) {
            SettingsRowIcon(icon)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                if (!subtitle.isNullOrBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Icon(TablerIcons.ChevronRight, null, Modifier.size(17.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun SettingsRowIcon(icon: ImageVector) = PreferenceIcon(icon)

@Composable
private fun ToggleRow(title: String, checked: Boolean, subtitle: String? = null, onChecked: (Boolean) -> Unit) {
    PreferenceToggle(title, checked, subtitle = subtitle, onChanged = onChecked)
}

@Composable
private fun SoundFontCard(choices: List<SettingChoice>, onInstall: () -> Unit, onRemove: (String) -> Unit) {
    GroupCard {
        choices.forEachIndexed { index, choice ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = rowDp(9, 4)), verticalAlignment = Alignment.CenterVertically) {
                Icon(TablerIcons.Music, null)
                Spacer(Modifier.width(10.dp))
                Text(choice.name, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                IconButton(onClick = { onRemove(choice.name) }) { Icon(TablerIcons.Trash, uiStr(R.string.ui_remove, choice.name)) }
            }
            if (index != choices.lastIndex) GroupDivider()
        }
        Button(
            onClick = onInstall,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = rowDp(12, 6)),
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

private enum class CacheKind(val title: String) {
    Render("Render cache"), Wrapper("Wrapper pipeline cache")
}

private data class CacheAction(
    val owner: Container,
    val label: String,
    val kind: CacheKind,
    val path: File,
    val bytes: Long
)

private fun cacheActions(context: Context): List<CacheAction> = buildList {
    for (owner in ContainerManager(context).containers) {
        fun entry(label: String, kind: CacheKind, path: File?) {
            if (path == null || !path.isDirectory) return
            val bytes = NativeFileIndex.measure(path, 0, 0L, null).bytes
            if (bytes > 0) add(CacheAction(owner, label, kind, path, bytes))
        }
        entry("All games and desktop", CacheKind.Render, owner.renderCacheRoot)
        entry("Desktop", CacheKind.Render, owner.renderCacheDir("desktop"))
        entry("Desktop", CacheKind.Wrapper, owner.desktopPipelineCacheDir)
        for (name in ShortcutBatch.names(owner.desktopDir).sorted()) {
            val key = Shortcut.cacheKey(owner, File(owner.desktopDir, name)) ?: continue
            val title = name.removeSuffix(".desktop")
            entry(title, CacheKind.Render, owner.renderCacheDir(key))
            entry(title, CacheKind.Wrapper, owner.getWrapperPipelineCacheDir(key))
        }
    }
}

private fun clearSelectedCache(action: CacheAction): Int? {
    val id = action.owner.id
    if (!GuestProcesses.acquireContainerEdit(id)) return R.string.ui_clear_cache_busy
    return try {
        val path = action.path
        val root = if (action.kind == CacheKind.Render) action.owner.renderCacheRoot
            else action.owner.wrapperPipelineCacheRoot
        if (root == null || (path != root && path.parentFile != root) ||
            FileUtils.isSymlink(path) || (path.exists() && !FileUtils.clear(path))) {
            R.string.ui_clear_cache_failed
        } else null
    } finally {
        GuestProcesses.releaseContainerEdit(id)
    }
}

@Composable
private fun RenderCacheSettings() {
    val context = LocalContext.current
    val prefs = remember(context) { PreferenceManager.getDefaultSharedPreferences(context) }
    var enabled by remember { mutableStateOf(prefs.getBoolean("xpp_render_cache", true)) }
    var pending by remember { mutableStateOf<CacheAction?>(null) }
    var busy by remember { mutableStateOf(false) }
    var actions by remember { mutableStateOf<List<CacheAction>?>(null) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    suspend fun refresh() {
        val result = withContext(Dispatchers.IO) { runCatching { cacheActions(context) } }
        failed = result.isFailure
        actions = result.getOrDefault(emptyList())
    }
    LaunchedEffect(context) { refresh() }
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        SectionTitle("Vulkan")
        GroupCard {
            ToggleRow("Render cache", enabled, "Reuse X++ graphics pipelines between sessions. Changes apply on the next launch.") {
                enabled = it
                prefs.edit().putBoolean("xpp_render_cache", it).apply()
            }
        }
        if (actions.isNullOrEmpty()) {
            GroupCard {
                NavigationRow(TablerIcons.Refresh, "Refresh", when {
                    failed -> "Could not read the cache. Tap to retry."
                    actions == null -> "Checking stored pipelines…"
                    else -> "No cached pipelines yet. Close a game to save its render cache."
                }, enabled = actions != null && !busy) {
                    scope.launch { busy = true; refresh(); busy = false }
                }
            }
        }
        for ((owner, rows) in actions.orEmpty().groupBy { it.owner }) {
            SectionTitle(owner.name)
            GroupCard {
                rows.forEachIndexed { index, action ->
                    if (index != 0) PreferenceDivider()
                    val size = Formatter.formatFileSize(context, action.bytes)
                    NavigationRow(TablerIcons.Database, action.label, "${action.kind.title} · $size", enabled = !busy) {
                        pending = action
                    }
                }
            }
        }
    }
    pending?.let { action ->
        ThemedDialog(onDismissRequest = { pending = null }, cardWidth = 320.dp) {
            ThemedDialogTitle("Clear ${action.kind.title.lowercase()}?", showDivider = false)
            ThemedDialogScrollBody {
                ThemedDialogMessage("${action.owner.name} · ${action.label}\nPipelines will be rebuilt when needed. Game files and saves will stay intact.")
            }
            Spacer(Modifier.height(18.dp))
            ThemedDialogActionRow { button ->
                OutlinedButton(modifier = button, onClick = { pending = null },
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onSurface),
                    border = BorderStroke(1.dp, hairlineColor())
                ) { Text(stringResource(R.string.cancel)) }
                Button(modifier = button, onClick = {
                    pending = null
                    busy = true
                    scope.launch {
                        try {
                            val error = withContext(Dispatchers.IO) {
                                runCatching { clearSelectedCache(action) }.getOrElse { R.string.ui_clear_cache_failed }
                            }
                            if (error != null) Toast.makeText(context, error, Toast.LENGTH_SHORT).show()
                            refresh()
                        } finally { busy = false }
                    }
                }, colors = ButtonDefaults.buttonColors(containerColor = controlAccentColor(), contentColor = MaterialTheme.colorScheme.onPrimary)) {
                    Text("Clear")
                }
            }
        }
    }
}
