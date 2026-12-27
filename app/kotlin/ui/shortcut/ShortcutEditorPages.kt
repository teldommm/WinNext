@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package ui.shortcut

import ui.components.EditorComponentChoices
import ui.settings.SettingMappedChoice
import ui.theme.rowDp
import ui.theme.WinZTextField
import ui.settings.LaunchInputFields
import ui.settings.gamepadApis
import ui.settings.HudDefaults
import ui.settings.LaunchField
import ui.theme.PreferenceValue
import ui.theme.PreferencePercent
import runtime.guest.WinHandler
import android.content.Context
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.resources.R
import audio.direct.DirectAudioDriver
import container.Container
import container.SaveProfiles
import graphics.GpuTurbo
import input.xinput.DirectXInput
import runtime.cpu.GameThreadHints
import ui.components.EditorStartupChoice
import ui.video.displayModeLabels
import ui.settings.AudioDriverOptions
import ui.settings.CpuSelectorRow
import ui.settings.DriverOption
import ui.settings.EnvironmentVariablesEditor
import ui.settings.SettingChoice
import ui.settings.SettingText
import ui.settings.SettingToggle
import ui.settings.SettingsCard
import ui.settings.SettingsCatalog
import ui.settings.SettingsDivider
import ui.settings.localeDisplayValue
import ui.settings.normalizeLocaleValue
import ui.theme.RevealSection
import ui.theme.TablerIcons
import ui.theme.ThemeManager
import ui.theme.WinZMotion
import ui.theme.WinZShapes
import ui.theme.controlAccentColor
import ui.uiStr
import kotlin.math.roundToInt

private val execArgumentPresets = listOf(
    "-force-gfx-direct",
    "-force-d3d11-singlethreaded",
    "-force-dx9",
    "-force-d3d9",
    "-force-d3d11",
    "--force-gfx-direct",
    "--force-d3d11-singlethreaded",
    "--force-dx9",
    "--force-d3d9",
    "--force-d3d11",
    "/d3d9"
)

@Suppress("LongParameterList")
@Composable
internal fun ShortcutCategory(
    category: String,
    s: ShortcutEditorState,
    catalog: SettingsCatalog?,
    screenEntries: List<String>,
    graphicsEntries: List<String>,
    audioEntries: List<String>,
    wrapperEntries: List<String>,
    localeEntries: List<String>,
    soundFonts: List<String>,
    fexPresets: Map<String, String>,
    crossPresets: Map<String, String>,
    boxPresets: Map<String, String>,
    profiles: Map<String, String>,
    containers: List<Container>,
    environmentLabel: (Container) -> String,
    changeContainer: (Int) -> Unit,
    enterContainer: () -> Unit,
    changeExecutable: (Boolean) -> Unit,
    installRuntime: (String, String, (String) -> Unit) -> Unit,
    installDriver: (DriverOption) -> Unit,
    context: Context
) {
    when (category) {
        "General" -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ShortcutLaunchPage(s, containers, environmentLabel, changeContainer, enterContainer, changeExecutable)
            ShortcutAudioPage(s, audioEntries, context)
            ShortcutDisplayPage(s, localeEntries, soundFonts)
        }

        "Video" -> ShortcutVideoPage(s, catalog, screenEntries, graphicsEntries, installDriver, context)

        "Compatibility" -> ShortcutCompatibilityPage(s, catalog, wrapperEntries, fexPresets, crossPresets, boxPresets, installRuntime)

        "Input" -> ShortcutInputPage(s, profiles)

        "Environment" -> EnvironmentVariablesEditor(s.envVars, onChanged = s::setEnvironment)

        else -> ShortcutAdvancedPage(s)
    }
}

@Composable
private fun ShortcutLaunchPage(
    s: ShortcutEditorState,
    containers: List<Container>,
    environmentLabel: (Container) -> String,
    changeContainer: (Int) -> Unit,
    enterContainer: () -> Unit,
    changeExecutable: (Boolean) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingsCard {
            SettingText(uiStr(R.string.ui_name), s.name) { s.name = it }
            if (s.canChangeExecutable) {
                SettingsDivider()
                Row(
                    Modifier.fillMaxWidth().clickable { changeExecutable(false) }
                        .padding(horizontal = 14.dp, vertical = rowDp(10, 5)),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(uiStr(R.string.ui_game_executable), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            s.executablePath.ifBlank { uiStr(R.string.ui_select_game_executable) },
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.MiddleEllipsis
                        )
                    }
                    Icon(TablerIcons.FolderOpen, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            SettingsDivider()
            CompanionExecutableRow(
                path = s.companionExecutable,
                onBrowse = { changeExecutable(true) },
                onClear = { s.selectCompanion("") }
            )
        }
        SettingsCard {
            val currentLabel = environmentLabel(s.container)
            if (containers.size > 1) {
                val labels = containers.associate { it.id to environmentLabel(it) }
                SettingChoice(uiStr(R.string.ui_container), currentLabel, labels.values.toList()) { selected ->
                    labels.entries.firstOrNull { it.value == selected }?.key?.let(changeContainer)
                }
            } else {
                PreferenceValue(uiStr(R.string.ui_container), currentLabel)
            }
            SettingsDivider()
            // Off: saves stay in the container. Own: Winlator/saves/<Game>. Shared: Winlator/saves/_Common.
            val saveProfileLabels = linkedMapOf(
                SaveProfiles.MODE_OFF to uiStr(R.string.ui_off),
                SaveProfiles.MODE_OWN to uiStr(R.string.ui_own_folder),
                SaveProfiles.MODE_SHARED to uiStr(R.string.ui_shared_common)
            )
            SettingChoice(uiStr(R.string.ui_save_profile), saveProfileLabels[s.saveProfileMode] ?: uiStr(R.string.ui_off), saveProfileLabels.values.toList()) { selected ->
                val mode = saveProfileLabels.entries.firstOrNull { it.value == selected }?.key ?: SaveProfiles.MODE_OFF
                if (SaveProfiles.setMode(s.shortcut, mode)) s.saveProfileMode = mode
                else s.reportSaveFailure()
            }
            SettingsDivider()
            Button(
                onClick = enterContainer,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = rowDp(10, 5)),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ThemeManager.accent.dark,
                    contentColor = Color(0xFF071727)
                )
            ) {
                Icon(TablerIcons.PlayerPlay, contentDescription = null, modifier = Modifier.size(22.dp))
                Text(
                    uiStr(R.string.ui_enter_container),
                    modifier = Modifier.padding(start = 8.dp),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun ShortcutDisplayPage(s: ShortcutEditorState, localeEntries: List<String>, soundFonts: List<String>) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingsCard {
            val locale = localeDisplayValue(s.lcAll)
            SettingMappedChoice(uiStr(R.string.ui_locale_lc_all), locale, localeEntries.associateWith {
                if (it == "Default") uiStr(R.string.ui_default) else it
            }) {
                s.lcAll = normalizeLocaleValue(it)
                s.extra("lc_all", s.lcAll)
            }
            SettingsDivider()
            val sound = s.midiSoundFont.ifBlank { uiStr(R.string.disabled) }
            SettingChoice(uiStr(R.string.ui_midi_soundfont), sound, soundFonts) {
                s.midiSoundFont = if (it == uiStr(R.string.disabled)) "" else it; s.extra("midiSoundFont", s.midiSoundFont)
            }
            SettingsDivider()
            val displayModes = displayModeLabels()
            SettingChoice(uiStr(R.string.ui_display_mode), displayModes[s.displayMode], displayModes) { selected ->
                s.selectDisplayMode(displayModes.indexOf(selected))
            }
            SettingsDivider()
            SettingToggle(uiStr(R.string.ui_dxvk_hud), s.dxvkHud) { s.updateDxvkHud(it) }
        }
    }
}

@Composable
private fun ShortcutAudioPage(
    s: ShortcutEditorState, audioEntries: List<String>, context: Context
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingsCard {
            val visibleAudioEntries = DirectAudioDriver.audioEntriesFor(audioEntries, s.container.wineVersion)
            AudioDriverOptions(
                driver = Container.resolveAudioDriver(s.audio),
                driverEntries = visibleAudioEntries,
                value = { s.audioOptions[it].orEmpty() },
                inherited = { s.container.getExtra(it) },
                onDriverChanged = { s.audio = it; s.extra("audioDriver", it) },
                onOptionsConfirmed = { options ->
                    if (options.isNotEmpty()) {
                        if (s.saveOptions(options)) s.audioOptions = s.audioOptions + options.keys.associateWith { s.shortcut.getExtra(it) }
                    }
                }
            )
            RevealSection(visible = DirectAudioDriver.isSelected(s.audio)) {
                SettingsDivider()
                SettingToggle(uiStr(R.string.ui_microphone), s.directAudioMic) {
                    s.directAudioMic = it
                    s.extra(DirectAudioDriver.EXTRA_MIC, if (it) "1" else "0")
                    if (it) DirectAudioDriver.requestMicPermission(context)
                }
            }
            SettingsDivider()
            HudDefaults(s.launchOverrides, s.parentOptions, s::setLaunchOption)
        }
    }
}

@Composable
private fun ShortcutInputPage(
    s: ShortcutEditorState,
    profiles: Map<String, String>
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LaunchInputFields(s.launchOverrides, s.parentOptions, profiles, s::setLaunchOption) {
            SettingsCard {
                val switches = mapOf("1" to uiStr(R.string.ui_gpu_spoof_on), "0" to uiStr(R.string.ui_off))
                val container = s.container
                InputChoice(s, "exclusiveXInput", uiStr(R.string.ui_exclusive_input), switches)
                val exclusive = (s.launchOverrides["exclusiveXInput"] ?: s.parentOptions["exclusiveXInput"]) == "1"
                val x = WinHandler.FLAG_INPUT_TYPE_XINPUT.toInt()
                RevealSection(visible = exclusive) {
                    SettingsDivider()
                    InputChoice(s, "inputType", uiStr(R.string.ui_gamepad_api), gamepadApis)
                }
                val mask = s.launchOverrides["inputType"]?.toIntOrNull() ?: container.inputType
                RevealSection(visible = !exclusive || (mask and x) != 0) {
                    SettingsDivider()
                    InputChoice(s, DirectXInput.EXTRA_ENABLED, uiStr(R.string.ui_direct_xinput), switches)
                }
            }
        }
    }
}

@Composable
private fun InputChoice(
    s: ShortcutEditorState, key: String, label: String, choices: Map<String, String>
) {
    LaunchField(key, label, s.launchOverrides[key] ?: s.parentOptions.getValue(key), choices, change = s::setLaunchOption)
}

@Composable
private fun ShortcutAdvancedPage(
    s: ShortcutEditorState
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingsCard {
            EditorStartupChoice(s.startup) {
                s.startup = it; s.extra("startupSelection", s.startup.toString())
            }
        }
        SettingsCard {
            SettingToggle(uiStr(R.string.ui_sync_cpu_topology), s.syncCpu) { s.syncCpu = it; s.extra("syncCpuTopology", if (it) "1" else "0") }
            SettingsDivider()
            SettingToggle(uiStr(R.string.ui_thread_placement), s.threadPlacement) { s.threadPlacement = it; s.extra("threadPlacement", if (it) "1" else "0") }
            SettingsDivider()
            if (GameThreadHints.isSupported()) {
                SettingToggle(uiStr(R.string.ui_thread_hints), s.threadHints) {
                    s.threadHints = it
                    s.extra(GameThreadHints.EXTRA_ENABLED, if (it) "1" else "0")
                }
                SettingsDivider()
            }
            if (GpuTurbo.isSupported()) {
                SettingToggle(uiStr(R.string.ui_gpu_turbo), s.gpuTurbo) {
                    s.gpuTurbo = it
                    s.extra(GpuTurbo.EXTRA_ENABLED, if (it) "1" else "0")
                }
                SettingsDivider()
            }
            CpuSelectorRow(uiStr(R.string.processor_affinity), s.cpu) { index, checked -> s.cpu[index] = checked; s.saveCpu() }
        }
        SettingsCard {
            SettingMappedChoice(uiStr(R.string.ui_sharpness_effect), s.sharpnessEffect, mapOf(
                "None" to uiStr(R.string.ui_none), "CAS" to "CAS", "DLS" to uiStr(R.string.ui_dls)
            )) {
                s.sharpnessEffect = it; s.extra("sharpnessEffect", it)
            }
            RevealSection(visible = s.sharpnessEffect != "None") {
                SettingsDivider()
                SharpnessSlider(uiStr(R.string.ui_sharpness_level), s.sharpnessLevel) {
                    s.sharpnessLevel = it; s.extra("sharpnessLevel", it)
                }
                SettingsDivider()
                SharpnessSlider(uiStr(R.string.ui_sharpness_denoise), s.sharpnessDenoise) {
                    s.sharpnessDenoise = it; s.extra("sharpnessDenoise", it)
                }
            }
        }
        ExecArgumentsEditor(s.execArgs) {
            s.execArgs = it; s.extra("execArgs", it.ifBlank { null })
        }
        SettingsCard {
            EditorComponentChoices(s.components) { key, value ->
                s.components[key] = value
                s.saveComponent(key)
            }
        }
        ResetGameSettings(s)
    }
}

@Composable
private fun CompanionExecutableRow(path: String, onBrowse: () -> Unit, onClear: () -> Unit) {
    val hasPath = path.isNotBlank()
    val offLabel = uiStr(R.string.ui_off)
    val clearLabel = uiStr(R.string.ui_clear_companion_executable)
    val iconColor = MaterialTheme.colorScheme.error
    // The 48 dp slot includes the 12 dp that used to surround the folder icon at the trailing edge.
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onBrowse).padding(start = 14.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(vertical = rowDp(10, 5))) {
            Text(uiStr(R.string.ui_companion_executable), style = MaterialTheme.typography.bodyLarge)
            Crossfade(
                targetState = path,
                animationSpec = WinZMotion.standard(),
                label = "Companion executable path"
            ) { displayedPath ->
                Text(
                    displayedPath.ifBlank { offLabel },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis
                )
            }
        }
        Crossfade(
            targetState = hasPath,
            modifier = Modifier.size(48.dp),
            animationSpec = WinZMotion.standard(),
            label = "Companion executable action"
        ) { showClear ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (showClear) {
                    IconButton(onClick = onClear, enabled = hasPath) {
                        Icon(TablerIcons.Trash, clearLabel, tint = iconColor)
                    }
                } else {
                    Icon(TablerIcons.FolderOpen, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun SharpnessSlider(label: String, value: String, onChanged: (String) -> Unit) {
    val numeric = value.toFloatOrNull()?.coerceIn(0f, 100f) ?: 100f
    PreferencePercent(label, numeric, 0f..100f,
        onChange = { onChanged(it.roundToInt().coerceIn(0, 100).toString()) })
}

@Composable
private fun ExecArgumentsEditor(value: String, onChanged: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    SettingsCard {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = rowDp(12, 6)),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            WinZTextField(
                value = value,
                onValueChange = onChanged,
                label = { Text(uiStr(R.string.ui_exec_arguments)) },
                modifier = Modifier.weight(1f),
            )
            Box {
                IconButton(onClick = { open = true }) { Icon(TablerIcons.DotsVertical, null) }
                DropdownMenu(
                    expanded = open,
                    onDismissRequest = { open = false },
                    shape = WinZShapes.Medium,
                    containerColor = MaterialTheme.colorScheme.surface
                ) {
                    val accent = controlAccentColor()
                    execArgumentPresets.forEach { arg ->
                        val alreadyAdded = value.split(' ').contains(arg)
                        DropdownMenuItem(
                            text = {
                                Text(
                                    arg,
                                    color = if (alreadyAdded) accent else MaterialTheme.colorScheme.onSurface,
                                    fontWeight = if (alreadyAdded) FontWeight.SemiBold else FontWeight.Normal
                                )
                            },
                            trailingIcon = { if (alreadyAdded) Icon(TablerIcons.Check, null, tint = accent) },
                            onClick = {
                                if (!alreadyAdded) onChanged(listOf(value.trim(), arg).filter(String::isNotBlank).joinToString(" "))
                                open = false
                            }
                        )
                    }
                }
            }
        }
    }
}
