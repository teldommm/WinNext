@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package ui.shortcut

import ui.settings.SpeedRow
import runtime.guest.WinHandler
import input.InputDefaults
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
import app.resources.R
import audio.AudioOutputSettings
import audio.direct.DirectAudioDriver
import container.Container
import container.SaveProfiles
import graphics.GpuTurbo
import input.xinput.DirectXInput
import runtime.cpu.GameThreadHints
import ui.components.EditorHudModeChoice
import ui.components.EditorStartupChoice
import ui.session.sidebar.displayModeLabels
import ui.settings.AudioDriverOptions
import ui.settings.CpuSelectorRow
import ui.settings.DriverOption
import ui.settings.EnvironmentVariablesEditor
import ui.settings.SettingChoice
import ui.settings.SettingMappedChoice
import ui.settings.SettingText
import ui.settings.SettingToggle
import ui.settings.SettingsCard
import ui.settings.SettingsCatalog
import ui.settings.SettingsDivider
import ui.settings.localeDisplayValue
import ui.settings.normalizeLocaleValue
import ui.theme.RevealSection
import ui.theme.TablerIcons
import ui.theme.WinZMotion
import ui.theme.WinZShapes
import ui.theme.accentSliderColors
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
        "Launch" -> ShortcutLaunchPage(
            s, localeEntries, containers, environmentLabel, changeContainer,
            enterContainer, changeExecutable
        )

        "Audio" -> ShortcutAudioPage(s, audioEntries, soundFonts, context)

        "Graphics" -> ShortcutVideoPage(s, catalog, screenEntries, graphicsEntries, installDriver, context)

        "Compatibility" -> ShortcutCompatibilityPage(s, catalog, wrapperEntries, fexPresets, boxPresets, installRuntime)

        "Input" -> ShortcutInputPage(s, profiles)

        "Variables" -> EnvironmentVariablesEditor(s.envVars, onChanged = s::setEnvironment,
            source = { name -> s.VariableSource(name) })

        else -> ShortcutAdvancedPage(s)
    }
}

@Composable
private fun ShortcutLaunchPage(
    s: ShortcutEditorState,
    localeEntries: List<String>,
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
                colors = ButtonDefaults.buttonColors(containerColor = controlAccentColor(), contentColor = MaterialTheme.colorScheme.onPrimary)
            ) {
                Icon(TablerIcons.PlayerPlay, null)
                Spacer(Modifier.size(7.dp))
                Text(uiStr(R.string.ui_enter_container))
            }
        }
        ExecArgumentsEditor(s.execArgs) {
            s.execArgs = it; s.extra("execArgs", it.ifBlank { null })
        }
        SettingsCard {
            val displayModes = displayModeLabels()
            SettingChoice(uiStr(R.string.ui_display_mode), displayModes[s.displayMode], displayModes) { selected ->
                s.selectDisplayMode(displayModes.indexOf(selected))
            }
            s.Source("displayMode")
        }
        SettingsCard {
            EditorHudModeChoice(s.hudMode) {
                s.hudMode = it
                s.extra("hudMode", s.hudMode.toString())
            }
            s.Source("hudMode")
            SettingsDivider()
            SettingToggle(uiStr(R.string.ui_dxvk_hud), s.dxvkHud) { s.updateDxvkHud(it) }
            s.VariableSource("DXVK_HUD")
        }
        SettingsCard {
            val locale = localeDisplayValue(s.lcAll)
            SettingChoice(uiStr(R.string.ui_locale_lc_all), locale, localeEntries) {
                s.lcAll = normalizeLocaleValue(it)
                s.extra("lc_all", s.lcAll)
            }
            s.Source("lc_all")
        }
    }
}

@Composable
private fun ShortcutAudioPage(
    s: ShortcutEditorState, audioEntries: List<String>, soundFonts: List<String>, context: Context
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
                        if (s.saveOptions(options)) s.audioOptions = s.audioOptions + options
                    }
                }
            )
            s.Source("audioDriver")
            val driver = Container.resolveAudioDriver(s.audio)
            if (driver == Container.AUDIO_ALSA_OBOE || driver == Container.AUDIO_PULSE_OBOE) {
                val alsa = driver == Container.AUDIO_ALSA_OBOE
                fun effective(key: String) = s.audioOptions[key].orEmpty().ifEmpty { s.container.getExtra(key).orEmpty() }
                val api = effective(AudioOutputSettings.API).ifEmpty { "auto" }
                s.Source(AudioOutputSettings.API, detail = "Output API · $api")
                val key = if (alsa) AudioOutputSettings.BUFFER else AudioOutputSettings.LATENCY
                val amount = effective(key).toIntOrNull() ?: 0
                val label = if (alsa) "Buffer" else "Latency"
                val value = if (amount == 0) "Auto" else if (alsa) "$amount bytes" else "$amount ms"
                s.Source(key, detail = "$label · $value")
            }
            RevealSection(visible = DirectAudioDriver.isSelected(s.audio)) {
                SettingsDivider()
                SettingToggle(uiStr(R.string.ui_microphone), s.directAudioMic) {
                    s.directAudioMic = it
                    s.extra(DirectAudioDriver.EXTRA_MIC, if (it) "1" else "0")
                    if (it) DirectAudioDriver.requestMicPermission(context)
                }
                s.Source(DirectAudioDriver.EXTRA_MIC)
            }
            SettingsDivider()
            val sound = s.midiSoundFont.ifBlank { uiStr(R.string.disabled) }
            SettingChoice(uiStr(R.string.ui_midi_soundfont), sound, soundFonts) {
                s.midiSoundFont = if (it == uiStr(R.string.disabled)) "" else it; s.extra("midiSoundFont", s.midiSoundFont)
            }
            s.Source("midiSoundFont")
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
            val global = s.globalInput
            val names = profiles.mapValues { (id, name) -> if (id == "0") "Off" else "$name (#$id)" }
            val defaultName = names[global.profile.toString()] ?: "Unavailable · Off"
            InputChoice(s, InputDefaults.PROFILE, uiStr(R.string.ui_controls_profile), names, defaultName)
            SettingsDivider()
            val switches = mapOf("1" to "On", "0" to "Off")
            val container = s.container
            InputChoice(s, "exclusiveXInput", uiStr(R.string.ui_exclusive_input), switches,
                if (container.isExclusiveXInput) "On" else "Off", true)
            val exclusive = s.inputOverrides["exclusiveXInput"]?.let { it == "1" } ?: container.isExclusiveXInput
            val x = WinHandler.FLAG_INPUT_TYPE_XINPUT.toInt()
            val d = WinHandler.FLAG_INPUT_TYPE_DINPUT.toInt()
            val apis = mapOf("0" to "Off", "$x" to "XInput", "$d" to "DInput", "${x or d}" to "Both")
            if (exclusive) {
                SettingsDivider()
                InputChoice(s, "inputType", "Gamepad API", apis, apis[container.inputType.toString()] ?: "Off", true)
            }
            val mask = s.inputOverrides["inputType"]?.toIntOrNull() ?: container.inputType
            if (!exclusive || (mask and x) != 0) {
                SettingsDivider()
                InputChoice(s, DirectXInput.EXTRA_ENABLED, uiStr(R.string.ui_direct_xinput), switches,
                    if (DirectXInput.isEnabled(container, null)) "On" else "Off", true)
            }
        }
        SettingsCard {
            var expanded by remember { mutableStateOf(false) }
            SettingToggle("Advanced Input", expanded) { expanded = it }
            RevealSection(visible = expanded) {
                val global = s.globalInput
                val modes = mapOf("0" to "Trackpad", "1" to "Touchscreen", "2" to "Off")
                SettingsDivider()
                InputChoice(s, InputDefaults.MODE, uiStr(R.string.ui_touch_mode), modes, modes.getValue(global.mode.toString()))
                SettingsDivider()
                InputChoice(s, InputDefaults.RELATIVE, uiStr(R.string.ui_relative_mouse),
                    mapOf("1" to "On", "0" to "Off"), if (global.relative) "On" else "Off")
                SettingsDivider()
                val speed = s.inputOverrides[InputDefaults.SPEED]?.toIntOrNull()
                SettingToggle("Custom cursor speed · Global ${global.speed}%", speed != null) {
                    s.setInput(InputDefaults.SPEED, if (it) global.speed.toString() else null)
                }
                if (speed != null) SpeedRow(uiStr(R.string.ui_cursor_speed), speed) {
                    s.setInput(InputDefaults.SPEED, it.toString())
                }
                s.Source(InputDefaults.SPEED)
            }
        }
    }
}

@Composable
private fun InputChoice(
    s: ShortcutEditorState, key: String, label: String, choices: Map<String, String>,
    inherited: String, fromContainer: Boolean = false
) {
    val source = if (fromContainer) "Use container" else "Use global"
    val entries = linkedMapOf("" to "$source · $inherited")
    entries.putAll(choices)
    val selected = s.inputOverrides[key].orEmpty()
    if (selected !in entries) entries[selected] = "Unavailable · $inherited"
    SettingMappedChoice(label, selected, entries) { s.setInput(key, it.ifEmpty { null }) }
    s.Source(key)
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
            s.Source("startupSelection")
        }
        SettingsCard {
            SettingToggle(uiStr(R.string.ui_sync_cpu_topology), s.syncCpu) { s.syncCpu = it; s.extra("syncCpuTopology", if (it) "1" else "0") }
            s.Source("syncCpuTopology")
            SettingsDivider()
            SettingToggle(uiStr(R.string.ui_thread_placement), s.threadPlacement) { s.threadPlacement = it; s.extra("threadPlacement", if (it) "1" else "0") }
            s.Source("threadPlacement")
            SettingsDivider()
            if (GameThreadHints.isSupported()) {
                SettingToggle(uiStr(R.string.ui_thread_hints), s.threadHints) {
                    s.threadHints = it
                    s.extra(GameThreadHints.EXTRA_ENABLED, if (it) "1" else "0")
                }
                s.Source(GameThreadHints.EXTRA_ENABLED)
                SettingsDivider()
            }
            if (GpuTurbo.isSupported()) {
                SettingToggle(uiStr(R.string.ui_gpu_turbo), s.gpuTurbo) {
                    s.gpuTurbo = it
                    s.extra(GpuTurbo.EXTRA_ENABLED, if (it) "1" else "0")
                }
                s.Source(GpuTurbo.EXTRA_ENABLED)
                SettingsDivider()
            }
            CpuSelectorRow(uiStr(R.string.processor_affinity), s.cpu) { index, checked -> s.cpu[index] = checked; s.saveCpu() }
            s.Source("cpuList")
        }
        SettingsCard {
            SettingChoice(uiStr(R.string.ui_sharpness_effect), s.sharpnessEffect, listOf("None", "CAS", "DLS")) {
                s.sharpnessEffect = it; s.extra("sharpnessEffect", it)
            }
            s.Source("sharpnessEffect")
            RevealSection(visible = s.sharpnessEffect != "None") {
                SettingsDivider()
                SharpnessSlider(uiStr(R.string.ui_sharpness_level), s.sharpnessLevel) {
                    s.sharpnessLevel = it; s.extra("sharpnessLevel", it)
                }
                s.Source("sharpnessLevel")
                SettingsDivider()
                SharpnessSlider(uiStr(R.string.ui_sharpness_denoise), s.sharpnessDenoise) {
                    s.sharpnessDenoise = it; s.extra("sharpnessDenoise", it)
                }
                s.Source("sharpnessDenoise")
            }
        }
        SettingsCard {
            shortcutComponentRows.forEachIndexed { index, (key, label) ->
                val entries = listOf(uiStr(R.string.ui_builtin_wine), uiStr(R.string.ui_native_windows))
                val selected = entries[(s.components[key] ?: 0).coerceIn(0, 1)]
                SettingChoice(label, selected, entries) {
                    s.components[key] = entries.indexOf(it).coerceAtLeast(0); s.saveComponent(key)
                }
                s.Source("wincomponents", key)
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
            Text("${numeric.roundToInt()}%", color = controlAccentColor(), fontWeight = FontWeight.SemiBold)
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
