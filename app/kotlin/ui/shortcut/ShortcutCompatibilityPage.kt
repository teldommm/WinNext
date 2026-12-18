@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.winlite.ui.shortcut

import com.winlite.runtime.cpu.ForceSsbs
import com.winlite.ui.settings.graphics.WrapperChoices
import com.winlite.ui.theme.RevealSection
import com.winlite.ui.uiStr
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.winlite.R
import com.winlite.container.Container
import com.winlite.platform.util.StringUtils
import com.winlite.runtime.RuntimeSelection
import com.winlite.ui.settings.DDrawWrapperChoice
import com.winlite.ui.settings.DxvkAsyncMode
import com.winlite.ui.settings.SettingChoice
import com.winlite.ui.settings.SettingInstallChoice
import com.winlite.ui.settings.SettingMappedChoice
import com.winlite.ui.settings.SettingText
import com.winlite.ui.settings.SettingToggle
import com.winlite.ui.settings.SettingsCard
import com.winlite.ui.settings.SettingsCatalog
import com.winlite.ui.settings.SettingsDivider
import com.winlite.ui.settings.dxvkAsyncMode
import com.winlite.ui.settings.emulator64Labels
import com.winlite.ui.settings.filterDxvkForVkd3d
import com.winlite.ui.settings.isDxvkCompatibleWithVkd3d
import com.winlite.ui.settings.isVkd3dEnabled
import com.winlite.ui.settings.pickCompatibleInstalledDxvk
import com.winlite.ui.settings.readConfig

@Composable
internal fun ShortcutCompatibilityPage(
    s: ShortcutEditorState,
    catalog: SettingsCatalog?,
    wrapperEntries: List<String>,
    fexPresets: Map<String, String>,
    boxPresets: Map<String, String>,
    installRuntime: (String, String, (String) -> Unit) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingsCard {
            val shown = wrapperEntries.firstOrNull { StringUtils.parseIdentifier(it).equals(s.wrapper, true) } ?: s.wrapper
            SettingChoice(uiStr(R.string.dxwrapper), shown, wrapperEntries) { s.wrapper = StringUtils.parseIdentifier(it); s.extra("dxwrapper", s.wrapper) }
            if (s.wrapper.contains("dxvk", true)) {
                catalog?.let { c ->
                    val dxvkCatalog = filterDxvkForVkd3d(c.dxvk, s.vkd3dVersion)
                    SettingsDivider()
                    SettingInstallChoice(uiStr(R.string.ui_dxvk_version), s.dxvkVersion, dxvkCatalog, s.installing, "DXVK",
                        { v -> installRuntime("DXVK", v) { installed -> s.selectDxvkVersion(installed) } }) { s.selectDxvkVersion(it) }
                    SettingsDivider()
                    SettingInstallChoice(uiStr(R.string.ui_vkd3d_version), s.vkd3dVersion, c.vkd3d, s.installing, "VKD3D",
                        { v -> installRuntime("VKD3D", v) { installed ->
                            s.vkd3dVersion = installed
                            s.wrapperValue("vkd3dVersion", installed)
                            if (isVkd3dEnabled(installed) && !isDxvkCompatibleWithVkd3d(s.dxvkVersion)) {
                                pickCompatibleInstalledDxvk(c.dxvk)?.let(s::selectDxvkVersion)
                            }
                        } }) {
                        s.vkd3dVersion = it
                        s.wrapperValue("vkd3dVersion", it)
                        if (isVkd3dEnabled(it) && !isDxvkCompatibleWithVkd3d(s.dxvkVersion)) {
                            pickCompatibleInstalledDxvk(c.dxvk)?.let(s::selectDxvkVersion)
                        }
                    }
                }
                SettingsDivider()
                SettingChoice(uiStr(R.string.ui_vkd3d_feature_level), s.vkd3dLevel, WrapperChoices.VKD3D_FEATURE_LEVELS) {
                    s.vkd3dLevel = it
                    s.wrapperValue("vkd3dLevel", it)
                }
                SettingsDivider()
                SettingText(uiStr(R.string.ui_frame_rate), s.frameRate) { s.frameRate = it.filter(Char::isDigit).take(4); s.wrapperValue("framerate", s.frameRate.ifBlank { "0" }) }
                SettingsDivider()
                SettingToggle(uiStr(R.string.ui_dxvk_max_frame_latency), s.maxFrameLatency) { s.maxFrameLatency = it; s.wrapperValue("maxFrameLatency", if (it) "1" else "0") }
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
                DDrawWrapperChoice(s.ddrawWrapper) { s.ddrawWrapper = it; s.wrapperValue("ddrawrapper", it) }
            } else {
                SettingsDivider()
                SettingToggle("CSMT", s.csmt) { s.csmt = it; s.wrapperValue("csmt", if (it) "3" else "0") }
                SettingsDivider()
                SettingToggle(uiStr(R.string.strict_shader_math), s.strictShaderMath) { s.strictShaderMath = it; s.wrapperValue("strict_shader_math", if (it) "1" else "0") }
                SettingsDivider()
                SettingChoice(uiStr(R.string.ui_offscreen_rendering_mode), s.offscreenMode, listOf("fbo", "backbuffer")) { s.offscreenMode = it; s.wrapperValue("OffscreenRenderingMode", it) }
                SettingsDivider()
                SettingChoice(uiStr(R.string.ui_wine_renderer), s.wineRenderer, listOf("vulkan", "gl")) { s.wineRenderer = it; s.wrapperValue("renderer", it) }
                SettingsDivider()
                SettingText(uiStr(R.string.ui_video_memory), s.videoMemory) { s.videoMemory = it.filter(Char::isDigit).take(6); s.wrapperValue("videoMemorySize", s.videoMemory) }
            }
        }
        SettingsCard {
            if (s.arm64) {
                SettingChoice(uiStr(R.string.ui_32_bit_emulator), s.emulator, listOf("FEXCore", "WOWBox64")) {
                    s.emulator = it; s.extra("emulator", RuntimeSelection.storedEmulator(s.arm64, it))
                }
                SettingsDivider()
                SettingMappedChoice(uiStr(R.string.ui_64_bit_emulator), s.emulator64, emulator64Labels) {
                    s.emulator64 = it
                    s.extra(Container.EXTRA_EMULATOR64, it.takeUnless { choice -> choice == s.containerEmulator64 })
                }
                val fex64 = s.emulator64 == Container.DEFAULT_EMULATOR
                RevealSection(visible = fex64 || s.emulator == Container.DEFAULT_EMULATOR) {
                    catalog?.let { c ->
                        SettingsDivider()
                        SettingInstallChoice(uiStr(if (fex64) R.string.ui_fexcore_version else R.string.ui_fexcore_version_32), s.fexVersion, c.fex, s.installing, "FEXCore",
                            { v -> installRuntime("FEXCore", v) { installed -> s.fexVersion = installed; s.extra("fexcoreVersion", installed) } }) {
                            s.fexVersion = it; s.extra("fexcoreVersion", it)
                        }
                    }
                    SettingsDivider()
                    SettingMappedChoice(uiStr(if (fex64) R.string.fexcore_preset else R.string.ui_fexcore_preset_32), s.fexPreset, fexPresets) { s.fexPreset = it; s.extra("fexcorePreset", it) }
                }
                RevealSection(visible = ForceSsbs.isSupportedWine(s.container.wineVersion)) {
                    SettingsDivider()
                    SettingToggle(uiStr(R.string.ui_force_ssbs), s.forceSsbs) { enabled ->
                        s.forceSsbs = enabled
                        s.extra("forceSsbs", if (enabled) "1" else "0")
                    }
                }
            }
            RevealSection(visible = !s.arm64 || s.emulator == "WOWBox64") {
                catalog?.let { c ->
                    val versionCatalog = if (s.arm64) c.wow else c.box
                    val type = if (s.arm64) "WOWBox64" else "Box64"
                    SettingsDivider()
                    SettingInstallChoice(uiStr(R.string.ui_version, type), s.boxVersion, versionCatalog, s.installing, type,
                        { v -> installRuntime(type, v) { installed -> s.boxVersion = installed; s.extra("box64Version", installed) } }) {
                        s.boxVersion = it; s.extra("box64Version", it)
                    }
                }
            }
            RevealSection(visible = !s.arm64 || s.emulator == "WOWBox64" || s.emulator64 == Container.EMULATOR64_BOX64EC) {
                SettingsDivider()
                SettingMappedChoice(uiStr(R.string.box64_preset), s.boxPreset, boxPresets) { s.boxPreset = it; s.extra("box64Preset", it) }
            }
        }
    }
}
