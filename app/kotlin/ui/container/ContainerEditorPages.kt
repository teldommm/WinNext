@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package ui.container

import ui.settings.LaunchInputFields
import ui.settings.SettingMappedChoice
import ui.settings.gamepadApis
import runtime.guest.WinHandler
import ui.settings.HudDefaults
import androidx.compose.runtime.produceState
import androidx.compose.runtime.getValue
import input.controls.InputControlsManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.resources.R
import audio.direct.DirectAudioDriver
import container.Container
import graphics.GpuTurbo
import runtime.cpu.GameThreadHints
import runtime.wine.WineThemeManager
import storage.ImageUtils
import ui.components.EditorStartupChoice
import ui.components.WindowsComponentsRow
import ui.filemanager.FilePickerDialog
import ui.session.sidebar.displayModeLabels
import ui.settings.AudioDriverOptions
import ui.settings.CpuSelectorRow
import ui.settings.DriverOption
import ui.settings.EnvironmentVariablesEditor
import ui.settings.SettingChoice
import ui.settings.SettingText
import ui.settings.SettingToggle
import ui.settings.SettingWineRuntimeChoice
import ui.settings.SettingsCard
import ui.settings.SettingsCatalog
import ui.settings.SettingsDivider
import ui.settings.WineRuntimeOption
import ui.settings.localeDisplayValue
import ui.settings.normalizeLocaleValue
import ui.shortcut.DriveLettersEditor
import ui.theme.RevealSection
import ui.toast.WinToast
import ui.uiStr

@Suppress("LongParameterList")
@Composable
internal fun ContainerCategory(
    category: String,
    s: ContainerEditorState,
    runtimes: List<WineRuntimeOption>,
    arm64: Boolean,
    screenEntries: List<String>,
    graphicsEntries: List<String>,
    wrapperEntries: List<String>,
    audioEntries: List<String>,
    localeEntries: List<String>,
    soundFonts: List<String>,
    fexPresets: Map<String, String>,
    boxPresets: Map<String, String>,
    catalog: SettingsCatalog?,
    installing: Set<String>,
    installWine: (WineRuntimeOption) -> Unit,
    installDriver: (DriverOption) -> Unit,
    installRuntime: (String, String, (String) -> Unit) -> Unit
) {
    when (category) {
        "General" -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ContainerEnvironmentPage(s, runtimes, localeEntries, installing, installWine)
            ContainerAudioPage(s, audioEntries, soundFonts)
        }

        "Video" -> ContainerVideoPage(s, screenEntries, graphicsEntries, catalog, installing, installDriver)

        "Compatibility" -> ContainerCompatibilityPage(
            s, arm64, wrapperEntries, fexPresets, boxPresets, catalog, installing, installRuntime
        )

        "Input" -> ContainerInputPage(s)

        "Storage" -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            DriveLettersEditor(
                initialDrives = s.drives,
                subtitle = uiStr(R.string.ui_changes_are_saved_with_this_container)
            ) { s.drives = it }
        }

        "Environment" -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            EnvironmentVariablesEditor(s.envVars, onChanged = { s.envVars = it })
        }

        else -> ContainerAdvancedPage(s)
    }
}

@Composable
private fun ContainerEnvironmentPage(
    s: ContainerEditorState,
    runtimes: List<WineRuntimeOption>,
    localeEntries: List<String>,
    installing: Set<String>,
    installWine: (WineRuntimeOption) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val context = LocalContext.current
        val launchWallpaperPicker: () -> Unit = {
            FilePickerDialog.showImage(context, uiStr(R.string.ui_select_image), null) { picked ->
                runCatching {
                    val bitmap = ImageUtils.getBitmapFromUri(context, Uri.fromFile(picked), 1280) ?: error("Unable to decode image")
                    val target = WineThemeManager.getUserWallpaperFile(context)
                    target.parentFile?.mkdirs()
                    if (!ImageUtils.save(bitmap, target, Bitmap.CompressFormat.PNG, 100)) error("Unable to save image")
                    val stamp = target.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis()
                    s.desktopBackground = "Image"
                    s.wallpaperStamp = stamp
                }.onFailure {
                    WinToast.show(context, uiStr(R.string.ui_unable_to_set_wallpaper_image), Toast.LENGTH_SHORT)
                }
            }
        }

        SettingsCard {
            SettingText(uiStr(R.string.ui_name), s.name) { s.name = it }
            SettingsDivider()
            SettingWineRuntimeChoice(uiStr(R.string.ui_wine_proton), s.runtime, runtimes, installing, installWine) { s.runtime = it }
        }
        // DirectAudio exists only for Proton 9 / 11 arm64ec; switching away clears the choice.
        LaunchedEffect(s.runtime) {
            if (DirectAudioDriver.isSelected(s.audio) && !DirectAudioDriver.isSupportedWine(s.runtime)) {
                s.audio = Container.DEFAULT_AUDIO_DRIVER
            }
        }
        SettingsCard {
            SettingChoice(uiStr(R.string.ui_locale_lc_all), localeDisplayValue(s.locale), localeEntries) {
                s.locale = normalizeLocaleValue(it)
            }
            SettingsDivider()
            val displayModes = displayModeLabels()
            SettingChoice(uiStr(R.string.ui_display_mode), displayModes[s.displayMode], displayModes) { selected ->
                s.displayMode = displayModes.indexOf(selected).coerceAtLeast(Container.DISPLAY_MODE_ASPECT_FIT)
            }
            SettingsDivider()
            HudDefaults(s.launchOptions, emptyMap()) { key, value -> s.launchOptions[key] = value }
        }
        SettingsCard {
            SettingChoice(uiStr(R.string.ui_desktop_theme), s.desktopTheme, listOf("Dark", "Light")) { s.desktopTheme = it }
            SettingsDivider()
            SettingChoice("Desktop Background", s.desktopBackground, listOf("Image", "Solid Color")) { s.desktopBackground = it }
            RevealSection(visible = s.desktopBackground == "Image") {
                SettingsDivider()
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 8.dp, top = 5.dp, bottom = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            uiStr(R.string.ui_wallpaper_image),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            if (s.wallpaperStamp > 0L) uiStr(R.string.ui_custom_image) else uiStr(R.string.ui_default_wallpaper),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(onClick = launchWallpaperPicker) {
                        Text(if (s.wallpaperStamp > 0L) uiStr(R.string.ui_change) else uiStr(R.string.ui_choose))
                    }
                }
            }
        }
    }
}

@Composable
private fun ContainerAudioPage(s: ContainerEditorState, audioEntries: List<String>, soundFonts: List<String>) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val visibleAudioEntries = DirectAudioDriver.audioEntriesFor(audioEntries, s.runtime)
        SettingsCard {
            AudioDriverOptions(
                driver = Container.resolveAudioDriver(s.audio),
                driverEntries = visibleAudioEntries,
                value = { s.audioOptions[it].orEmpty() },
                onDriverChanged = { s.audio = it },
                onOptionsConfirmed = { s.audioOptions = s.audioOptions + it }
            )
            RevealSection(visible = DirectAudioDriver.isSelected(s.audio)) {
                val micContext = LocalContext.current
                SettingsDivider()
                SettingToggle(uiStr(R.string.ui_microphone), s.directAudioMic) {
                    s.directAudioMic = it
                    if (it) DirectAudioDriver.requestMicPermission(micContext)
                }
            }
            SettingsDivider()
            SettingChoice(uiStr(R.string.ui_midi_soundfont), s.soundFont.ifBlank { uiStr(R.string.disabled) }, soundFonts) {
                s.soundFont = if (it == uiStr(R.string.disabled)) "" else it
            }
        }
    }
}

@Composable
private fun ContainerInputPage(
    s: ContainerEditorState
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val context = LocalContext.current
        val profiles by produceState<Map<String, String>>(emptyMap(), context) {
            value = withContext(Dispatchers.IO) {
                InputControlsManager(context).getProfiles(true).associate { it.id.toString() to it.name }
            }
        }
        LaunchInputFields(s.launchOptions, emptyMap(), profiles, { key, value -> s.launchOptions[key] = value }) {
            SettingsCard {
                SettingToggle(uiStr(R.string.ui_exclusive_input), s.exclusive) { s.exclusive = it }
                if (s.exclusive) {
                    SettingsDivider()
                    val x = WinHandler.FLAG_INPUT_TYPE_XINPUT.toInt()
                    val d = WinHandler.FLAG_INPUT_TYPE_DINPUT.toInt()
                    val api = (if (s.xinput) x else 0) or (if (s.dinput) d else 0)
                    SettingMappedChoice("Gamepad API", api.toString(), gamepadApis) {
                        val mask = it.toInt()
                        s.xinput = (mask and x) != 0
                        s.dinput = (mask and d) != 0
                    }
                }
                if (!s.exclusive || s.xinput) {
                    SettingsDivider()
                    SettingToggle(uiStr(R.string.ui_direct_xinput), s.directXInput) { s.directXInput = it }
                }
            }
        }
    }
}

@Composable
private fun ContainerAdvancedPage(
    s: ContainerEditorState
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingsCard {
            EditorStartupChoice(s.startup) {
                s.startup = it
            }
        }
        SettingsCard {
            SettingToggle(uiStr(R.string.ui_sync_cpu_topology), s.syncCpu) { s.syncCpu = it }
            SettingsDivider()
            SettingToggle(uiStr(R.string.ui_thread_placement), s.threadPlacement) { s.threadPlacement = it }
            SettingsDivider()
            if (GameThreadHints.isSupported()) {
                SettingToggle(uiStr(R.string.ui_thread_hints), s.threadHints) { s.threadHints = it }
                SettingsDivider()
            }
            if (GpuTurbo.isSupported()) {
                SettingToggle(uiStr(R.string.ui_gpu_turbo), s.gpuTurbo) { s.gpuTurbo = it }
                SettingsDivider()
            }
            CpuSelectorRow(uiStr(R.string.processor_affinity), s.cpu64) { index, checked -> s.cpu64[index] = checked }
            SettingsDivider()
            CpuSelectorRow(uiStr(R.string.ui_processor_affinity_32_bit_apps), s.cpu32) { index, checked -> s.cpu32[index] = checked }
        }
        SettingsCard {
            containerComponentRows.forEachIndexed { index, (key, label) ->
                val entries = listOf(uiStr(R.string.ui_builtin_wine), uiStr(R.string.ui_native_windows))
                val selected = entries[(s.components[key] ?: 0).coerceIn(0, 1)]
                SettingChoice(label, selected, entries) { s.components[key] = entries.indexOf(it).coerceAtLeast(0) }
                if (index != containerComponentRows.lastIndex) SettingsDivider()
            }
        }
        SettingsCard {
            WindowsComponentsRow(s.editing)
        }
    }
}
