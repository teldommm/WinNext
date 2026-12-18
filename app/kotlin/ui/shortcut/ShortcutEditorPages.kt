@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.winlite.ui.shortcut

import com.winlite.audio.direct.DirectAudioDriver
import com.winlite.ui.session.sidebar.displayModeLabels
import com.winlite.ui.theme.RevealSection
import com.winlite.ui.theme.accentSliderColors
import com.winlite.ui.uiStr
import android.content.Context
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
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
import com.winlite.R
import com.winlite.container.Container
import com.winlite.container.SaveProfiles
import com.winlite.graphics.gpu.GpuTurbo
import com.winlite.input.xinput.DirectXInput
import com.winlite.runtime.cpu.GameThreadHints
import com.winlite.ui.components.EditorHudModeChoice
import com.winlite.ui.components.EditorStartupChoice
import com.winlite.ui.settings.AudioDriverOptions
import com.winlite.ui.settings.CpuSelectorRow
import com.winlite.ui.settings.DriverOption
import com.winlite.ui.settings.EnvironmentVariablesEditor
import com.winlite.ui.settings.SettingChoice
import com.winlite.ui.settings.SettingMappedChoice
import com.winlite.ui.settings.SettingText
import com.winlite.ui.settings.SettingToggle
import com.winlite.ui.settings.SettingsCard
import com.winlite.ui.settings.SettingsCatalog
import com.winlite.ui.settings.SettingsDivider
import com.winlite.ui.settings.localeDisplayValue
import com.winlite.ui.settings.normalizeLocaleValue
import com.winlite.ui.theme.controlAccentColor
import kotlin.math.roundToInt
import com.winlite.ui.theme.TablerIcons
import com.winlite.ui.theme.WinZMotion
import com.winlite.ui.theme.WinZShapes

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
        "General" -> ShortcutGeneralPage(
            s, audioEntries, localeEntries, soundFonts, containers, environmentLabel, changeContainer,
            enterContainer, changeExecutable, context
        )

        "Video" -> ShortcutVideoPage(s, catalog, screenEntries, graphicsEntries, installDriver, context)

        "Compatibility" -> ShortcutCompatibilityPage(s, catalog, wrapperEntries, fexPresets, boxPresets, installRuntime)

        "Input" -> ShortcutInputPage(s, profiles)

        "Environment" -> EnvironmentVariablesEditor(s.envVars, onChanged = { s.setEnvironment(it) })

        else -> ShortcutAdvancedPage(s)
    }
}

@Composable
private fun ShortcutGeneralPage(
    s: ShortcutEditorState,
    audioEntries: List<String>,
    localeEntries: List<String>,
    soundFonts: List<String>,
    containers: List<Container>,
    environmentLabel: (Container) -> String,
    changeContainer: (Int) -> Unit,
    enterContainer: () -> Unit,
    changeExecutable: (Boolean) -> Unit,
    context: Context
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingsCard {
            SettingText(uiStr(R.string.ui_name), s.name) { s.name = it }
            if (s.canChangeExecutable) {
                SettingsDivider()
                Row(
                    Modifier.fillMaxWidth().clickable { changeExecutable(false) }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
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
                    Icon(TablerIcons.FolderOpen, contentDescription = null)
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
                SettingChoice(uiStr(R.string.ui_cat_environment), currentLabel, labels.values.toList()) { selected ->
                    labels.entries.firstOrNull { it.value == selected }?.key?.let(changeContainer)
                }
            } else {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(uiStr(R.string.ui_cat_environment), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(currentLabel, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                    }
                }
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
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = controlAccentColor(), contentColor = Color.White)
            ) {
                Icon(TablerIcons.PlayerPlay, null)
                Spacer(Modifier.size(7.dp))
                Text(uiStr(R.string.ui_enter_container))
            }
        }
        SettingsCard {
            val visibleAudioEntries = DirectAudioDriver.audioEntriesFor(audioEntries, s.container.wineVersion)
            AudioDriverOptions(
                driver = Container.resolveAudioDriver(s.audio),
                driverEntries = visibleAudioEntries,
                value = { s.audioOptions[it].orEmpty() },
                inherited = { s.container.getExtra(it) },
                onDriverChanged = { s.audio = it; s.extra("audioDriver", it) },
                onOptionsConfirmed = { options ->
                    s.audioOptions = s.audioOptions + options
                    options.forEach { (key, value) -> s.extra(key, value) }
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
            val displayModes = displayModeLabels()
            SettingChoice(uiStr(R.string.ui_display_mode), displayModes[s.displayMode], displayModes) { selected ->
                s.selectDisplayMode(displayModes.indexOf(selected))
            }
        }
        SettingsCard {
            EditorHudModeChoice(s.hudMode) {
                s.hudMode = it
                s.extra("hudMode", s.hudMode.toString())
            }
            SettingsDivider()
            SettingToggle(uiStr(R.string.ui_dxvk_hud), s.dxvkHud) { s.updateDxvkHud(it) }
        }
        SettingsCard {
            val locale = localeDisplayValue(s.lcAll)
            SettingChoice(uiStr(R.string.ui_locale_lc_all), locale, localeEntries) {
                s.lcAll = normalizeLocaleValue(it)
                s.extra("lc_all", s.lcAll.ifBlank { null })
            }
            SettingsDivider()
            val sound = s.midiSoundFont.ifBlank { uiStr(R.string.disabled) }
            SettingChoice(uiStr(R.string.ui_midi_soundfont), sound, soundFonts) {
                s.midiSoundFont = if (it == uiStr(R.string.disabled)) "" else it; s.extra("midiSoundFont", s.midiSoundFont)
            }
        }
    }
}

@Composable
private fun ShortcutInputPage(
    s: ShortcutEditorState,
    profiles: Map<String, String>
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingsCard {
            SettingMappedChoice(uiStr(R.string.ui_controls_profile), s.controlsProfile, profiles) { s.controlsProfile = it; s.extra("controlsProfile", it.takeUnless { id -> id == "0" }) }
            SettingsDivider()
            SettingToggle(uiStr(R.string.ui_exclusive_input), s.exclusive) {
                s.exclusive = it
                if (!it) { s.xinput = true; s.dinput = true } else if (s.xinput && s.dinput) s.dinput = false
                s.saveInput()
            }
            SettingsDivider()
            SettingToggle(uiStr(R.string.ui_enable_xinput), s.xinput, s.exclusive) { s.xinput = it; if (s.exclusive && it && s.dinput) s.dinput = false; s.saveInput() }
            SettingsDivider()
            SettingToggle(uiStr(R.string.ui_direct_xinput), s.directXInput, !s.exclusive || s.xinput) {
                s.directXInput = it
                s.extra(DirectXInput.EXTRA_ENABLED, if (it) "1" else "0")
            }
            SettingsDivider()
            SettingToggle(uiStr(R.string.ui_enable_dinput), s.dinput, s.exclusive) { s.dinput = it; if (s.exclusive && it && s.xinput) s.xinput = false; s.saveInput() }
            SettingsDivider()
            val touchModes = listOf(uiStr(R.string.ui_trackpad), uiStr(R.string.ui_touchscreen), uiStr(R.string.ui_off))
            SettingChoice(uiStr(R.string.ui_touch_mode), touchModes[s.touchMode.coerceIn(0, 2)], touchModes) { selected ->
                s.touchMode = touchModes.indexOf(selected).coerceAtLeast(0)
                if (s.touchMode == 2) {
                    s.extra("disableMouse", "1")
                } else {
                    s.extra("disableMouse", null)
                    s.extra("simTouchScreen", if (s.touchMode == 1) "1" else "0")
                }
            }
            SettingsDivider()
            SettingToggle(uiStr(R.string.ui_relative_mouse), s.relativeMouse) { s.relativeMouse = it; s.extra("enableRelativeMouse", if (it) "1" else null) }
            // Touch-surface only, so hidden while Touch Mode is Off (value kept).
            RevealSection(visible = s.touchMode != 2) {
                SettingsDivider()
                // Mouse input keeps working; only the drawn cursor overlay is hidden
                // (games with their own software cursor, titles that never hide the Windows one).
                SettingToggle(uiStr(R.string.ui_hide_cursor), s.hideCursor) { s.hideCursor = it; s.extra("hideCursor", if (it) "1" else null) }
                SettingsDivider()
                SettingToggle(uiStr(R.string.ui_tap_to_click), s.tapToClick) { s.tapToClick = it; s.extra("tapToClick", if (it) null else "0") }
            }
        }
    }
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
            SettingToggle(uiStr(R.string.ui_sync_cpu_topology), s.syncCpu) { s.syncCpu = it; s.saveCpu() }
            SettingsDivider()
            SettingToggle(uiStr(R.string.ui_thread_placement), s.threadPlacement) { s.threadPlacement = it; s.saveCpu() }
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
            SettingChoice(uiStr(R.string.ui_sharpness_effect), s.sharpnessEffect, listOf("None", "CAS", "DLS")) {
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
            shortcutComponentRows.forEachIndexed { index, (key, label) ->
                val entries = listOf(uiStr(R.string.ui_builtin_wine), uiStr(R.string.ui_native_windows))
                val selected = entries[(s.components[key] ?: 0).coerceIn(0, 1)]
                SettingChoice(label, selected, entries) {
                    s.components[key] = entries.indexOf(it).coerceAtLeast(0); s.saveComponents()
                }
                if (index != shortcutComponentRows.lastIndex) SettingsDivider()
            }
        }
    }
}

@Composable
private fun CompanionExecutableRow(path: String, onBrowse: () -> Unit, onClear: () -> Unit) {
    val hasPath = path.isNotBlank()
    val offLabel = uiStr(R.string.ui_off)
    val clearLabel = uiStr(R.string.ui_clear_companion_executable)
    val iconColor = LocalContentColor.current
    // The 48 dp slot includes the 12 dp that used to surround the folder icon at the trailing edge.
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onBrowse).padding(start = 14.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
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
                    Icon(TablerIcons.FolderOpen, contentDescription = null)
                }
            }
        }
    }
}

@Composable
private fun SharpnessSlider(label: String, value: String, onChanged: (String) -> Unit) {
    val numeric = value.toFloatOrNull()?.coerceIn(0f, 100f) ?: 100f
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Text(label, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(numeric.roundToInt().toString(), fontWeight = FontWeight.SemiBold)
        }
        Slider(
            value = numeric,
            onValueChange = { onChanged(it.roundToInt().coerceIn(0, 100).toString()) },
            valueRange = 0f..100f,
            colors = accentSliderColors()
        )
    }
}

@Composable
private fun ExecArgumentsEditor(value: String, onChanged: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    SettingsCard {
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = value,
                onValueChange = onChanged,
                label = { Text(uiStr(R.string.ui_exec_arguments)) },
                modifier = Modifier.weight(1f),
                singleLine = true,
                shape = WinZShapes.Small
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
