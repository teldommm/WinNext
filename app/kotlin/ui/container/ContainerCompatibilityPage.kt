@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package ui.container

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import app.resources.R
import container.Container
import platform.util.StringUtils
import runtime.cpu.ForceSsbs
import ui.settings.DDrawWrapperChoice
import ui.settings.DxvkAsyncMode
import ui.settings.SettingChoice
import ui.settings.SettingInstallChoice
import ui.settings.SettingMappedChoice
import ui.settings.SettingText
import ui.settings.SettingToggle
import ui.settings.SettingsCard
import ui.settings.SettingsCatalog
import ui.settings.SettingsDivider
import ui.settings.dxvkAsyncMode
import ui.settings.emulator64Labels
import ui.settings.filterDxvkForVkd3d
import ui.settings.graphics.WrapperChoices
import ui.settings.isDxvkCompatibleWithVkd3d
import ui.settings.isVkd3dEnabled
import ui.settings.pickCompatibleInstalledDxvk
import ui.settings.readConfig
import ui.theme.RevealSection
import ui.uiStr

@Composable
internal fun ContainerCompatibilityPage(
    s: ContainerEditorState,
    arm64: Boolean,
    wrapperEntries: List<String>,
    fexPresets: Map<String, String>,
    crossPresets: Map<String, String>,
    boxPresets: Map<String, String>,
    catalog: SettingsCatalog?,
    installing: Set<String>,
    installRuntime: (String, String, (String) -> Unit) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingsCard {
            val shownWrapper = wrapperEntries.firstOrNull { StringUtils.parseIdentifier(it).equals(s.wrapper, true) } ?: s.wrapper
            SettingChoice(uiStr(R.string.dxwrapper), shownWrapper, wrapperEntries) { s.wrapper = StringUtils.parseIdentifier(it) }
            RevealSection(visible = s.wrapper.contains("dxvk", true)) {
                val c = catalog ?: return@RevealSection
                val dxvkCatalog = filterDxvkForVkd3d(c.dxvk, s.vkd3dVersion)
                SettingsDivider()
                SettingInstallChoice(uiStr(R.string.ui_dxvk_version), s.dxvkVersion, dxvkCatalog, installing, "DXVK", { v ->
                    installRuntime("DXVK", v) { installed -> s.selectDxvkVersion(installed) }
                }) { s.selectDxvkVersion(it) }
                SettingsDivider()
                SettingInstallChoice(uiStr(R.string.ui_vkd3d_version), s.vkd3dVersion, c.vkd3d, installing, "VKD3D", { v ->
                    installRuntime("VKD3D", v) { installed ->
                        s.vkd3dVersion = installed
                        s.wrapperValue("vkd3dVersion", installed)
                        if (isVkd3dEnabled(installed) && !isDxvkCompatibleWithVkd3d(s.dxvkVersion)) {
                            pickCompatibleInstalledDxvk(c.dxvk)?.let(s::selectDxvkVersion)
                        }
                    }
                }) {
                    s.vkd3dVersion = it
                    s.wrapperValue("vkd3dVersion", it)
                    if (isVkd3dEnabled(it) && !isDxvkCompatibleWithVkd3d(s.dxvkVersion)) {
                        pickCompatibleInstalledDxvk(c.dxvk)?.let(s::selectDxvkVersion)
                    }
                }
                SettingsDivider()
                SettingChoice(uiStr(R.string.ui_vkd3d_feature_level), s.vkd3dLevel, WrapperChoices.VKD3D_FEATURE_LEVELS) {
                    s.vkd3dLevel = it; s.wrapperValue("vkd3dLevel", it)
                }
                SettingsDivider()
                SettingText(uiStr(R.string.ui_frame_rate), s.frameRate) {
                    s.frameRate = it.filter(Char::isDigit).take(4); s.wrapperValue("framerate", s.frameRate.ifBlank { "0" })
                }
                SettingsDivider()
                SettingToggle(uiStr(R.string.ui_dxvk_max_frame_latency), s.maxFrameLatency) {
                    s.maxFrameLatency = it; s.wrapperValue("maxFrameLatency", if (it) "1" else "0")
                }
                SettingsDivider()
                SettingChoice(uiStr(R.string.ui_dxvk_anisotropic_filtering), WrapperChoices.ANISOTROPY_LABELS.getOrElse(WrapperChoices.ANISOTROPY_VALUES.indexOf(readConfig(s.wrapperConfig, "anisotropy", ','))) { WrapperChoices.ANISOTROPY_LABELS[0] }, WrapperChoices.ANISOTROPY_LABELS.toList()) {
                    s.wrapperValue("anisotropy", WrapperChoices.ANISOTROPY_VALUES[WrapperChoices.ANISOTROPY_LABELS.indexOf(it).coerceAtLeast(0)])
                }
                SettingsDivider()
                SettingChoice(uiStr(R.string.ui_dxvk_texture_sharpness), WrapperChoices.LOD_BIAS_LABELS.getOrElse(WrapperChoices.LOD_BIAS_VALUES.indexOf(readConfig(s.wrapperConfig, "lodBias", ','))) { WrapperChoices.LOD_BIAS_LABELS[0] }, WrapperChoices.LOD_BIAS_LABELS.toList()) {
                    s.wrapperValue("lodBias", WrapperChoices.LOD_BIAS_VALUES[WrapperChoices.LOD_BIAS_LABELS.indexOf(it).coerceAtLeast(0)])
                }
                val asyncMode = dxvkAsyncMode(s.dxvkVersion)
                RevealSection(visible = asyncMode != DxvkAsyncMode.NONE) {
                    SettingsDivider()
                    SettingToggle(uiStr(R.string.ui_async), s.async) { s.async = it; s.wrapperValue("async", if (it) "1" else "0") }
                }
                RevealSection(visible = asyncMode == DxvkAsyncMode.GPL_ASYNC) {
                    SettingsDivider()
                    SettingToggle(uiStr(R.string.ui_async_cache), s.asyncCache) { s.asyncCache = it; s.wrapperValue("asyncCache", if (it) "1" else "0") }
                }
                SettingsDivider()
                DDrawWrapperChoice(s.ddrawWrapper, catalog) {
                    s.ddrawWrapper = it; s.wrapperValue("ddrawrapper", it)
                }
            }
        }
        SettingsCard {
            if (arm64) {
                SettingChoice(uiStr(R.string.ui_32_bit_emulator), s.emulator, listOf("FEXCore", "WOWBox64", Container.EMULATOR_CROSS86)) { s.emulator = it }
                SettingsDivider()
                SettingMappedChoice(uiStr(R.string.ui_64_bit_emulator), s.emulator64, emulator64Labels) {
                    s.emulator64 = it
                }
                RevealSection(visible = s.emulator == Container.EMULATOR_CROSS86 || s.emulator64 == Container.EMULATOR_CROSS86) {
                    SettingsDivider()
                    SettingMappedChoice(uiStr(R.string.cross86_preset), s.crossPreset, crossPresets) {
                        s.crossPreset = it
                    }
                }
                val fex64 = s.emulator64 == Container.DEFAULT_EMULATOR
                RevealSection(visible = fex64 || s.emulator == Container.DEFAULT_EMULATOR) {
                    catalog?.let { c ->
                        SettingsDivider()
                        SettingInstallChoice(uiStr(if (fex64) R.string.ui_fexcore_version else R.string.ui_fexcore_version_32), s.fexVersion, c.fex, installing, "FEXCore", { v ->
                            installRuntime("FEXCore", v) { installed -> s.fexVersion = installed }
                        }) { s.fexVersion = it }
                    }
                    SettingsDivider()
                    SettingMappedChoice(uiStr(if (fex64) R.string.fexcore_preset else R.string.ui_fexcore_preset_32), s.fexPreset, fexPresets) { s.fexPreset = it }
                }
                RevealSection(visible = ForceSsbs.isSupportedWine(s.runtime)) {
                    SettingsDivider()
                    SettingToggle(uiStr(R.string.ui_force_ssbs), s.forceSsbs) { s.forceSsbs = it }
                }
            }
            RevealSection(visible = !arm64 || s.emulator == "WOWBox64") {
                catalog?.let { c ->
                    val type = if (arm64) "WOWBox64" else "Box64"
                    val versions = if (arm64) c.wow else c.box
                    if (arm64) SettingsDivider()
                    SettingInstallChoice(uiStr(R.string.ui_version, type), s.boxVersion, versions, installing, type, { v ->
                        installRuntime(type, v) { installed -> s.boxVersion = installed }
                    }) { s.boxVersion = it }
                }
            }
            RevealSection(visible = !arm64 || s.emulator == "WOWBox64") {
                SettingsDivider()
                SettingMappedChoice(uiStr(R.string.box64_preset), s.boxPreset, boxPresets) { s.boxPreset = it }
            }
        }
    }
}
