@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.winlite.ui.shortcut

import com.winlite.ui.theme.RevealSection
import com.winlite.ui.uiStr
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import com.winlite.R
import com.winlite.graphics.drivers.OpenGLDriverDefaults
import com.winlite.graphics.vulkan.VulkanPacer
import com.winlite.platform.util.StringUtils
import com.winlite.runtime.x11.SurfaceFormat
import com.winlite.ui.settings.DriverOption
import com.winlite.ui.settings.GpuSpoofSettingRow
import com.winlite.ui.settings.ResolutionField
import com.winlite.ui.settings.SettingChoice
import com.winlite.ui.settings.SettingDriverChoice
import com.winlite.ui.settings.SettingMappedChoice
import com.winlite.ui.settings.SettingToggle
import com.winlite.ui.settings.SettingsCard
import com.winlite.ui.settings.SettingsCatalog
import com.winlite.ui.settings.SettingsDivider
import com.winlite.ui.settings.VulkanExtensionsSetting
import com.winlite.ui.settings.normalizeResolution

@Composable
internal fun ShortcutVideoPage(
    s: ShortcutEditorState,
    catalog: SettingsCatalog?,
    screenEntries: List<String>,
    graphicsEntries: List<String>,
    installDriver: (DriverOption) -> Unit,
    context: Context
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingsCard {
            var customScreenSelected by remember {
                mutableStateOf(screenEntries.none { normalizeResolution(it).equals(s.screen, true) })
            }
            val screenChoice = if (customScreenSelected) "Custom"
            else screenEntries.firstOrNull { normalizeResolution(it).equals(s.screen, true) } ?: "Custom"
            SettingChoice(uiStr(R.string.ui_screen_size), screenChoice, screenEntries) {
                if (it.equals("Custom", true)) {
                    customScreenSelected = true
                } else {
                    customScreenSelected = false
                    s.screen = normalizeResolution(it)
                    s.extra("screenSize", s.screen)
                }
            }
            RevealSection(visible = screenChoice == "Custom") {
                SettingsDivider()
                ResolutionField(s.screen) { value ->
                    s.screen = value
                    s.extra("screenSize", value)
                }
            }
            SettingsDivider()
            SettingChoice(uiStr(R.string.ui_renderer), "Vulkan", listOf("Vulkan")) {}
            SettingsDivider()
            SettingToggle(uiStr(R.string.ui_vulkan_perf), s.perfHint, onChanged = s::savePerfHint)
            SettingsDivider()
            SettingToggle(uiStr(R.string.ui_vulkan_pacer), s.vulkanPacer) {
                s.vulkanPacer = it
                s.extra(VulkanPacer.EXTRA_ENABLED, if (it) "1" else "0")
            }
            SettingsDivider()
            SettingChoice(
                uiStr(R.string.ui_surface_format),
                s.surfaceFormat.label,
                SurfaceFormat.values().map { it.label }
            ) {
                s.surfaceFormat = SurfaceFormat.fromLabel(it)
                s.saveRenderer()
            }
            // UBWC compression only works with RGBA buffers (and only on proprietary Adreno).
            RevealSection(visible = s.surfaceFormat == SurfaceFormat.RGBA) {
                SettingsDivider()
                SettingToggle(uiStr(R.string.ui_surface_ubwc), s.surfaceUbwc) {
                    s.surfaceUbwc = it
                    s.saveRenderer()
                }
            }
            SettingsDivider()
            SettingChoice(uiStr(R.string.ui_present_mode), s.presentMode, listOf("fifo", "mailbox")) {
                s.presentMode = it
                s.saveRenderer()
            }
            SettingsDivider()
            SettingToggle(uiStr(R.string.ui_swap_red_blue_channels), s.rendererSwapRB) {
                s.rendererSwapRB = it
                s.saveRenderer()
            }
            catalog?.let { c ->
                SettingsDivider()
                SettingMappedChoice(uiStr(R.string.ui_renderer_driver), s.rendererDriver, c.rendererDrivers) {
                    s.rendererDriver = it
                    s.saveRenderer()
                }
            }
            SettingsDivider()
            val filters = listOf("Bilinear", "Nearest neighbor", "Snapdragon Super Resolution", "Snapdragon Super Resolution+", "Snapdragon Super Resolution HQ")
            SettingChoice(uiStr(R.string.ui_texture_filter), filters.getOrElse(s.filterMode) { filters.first() }, filters) {
                s.filterMode = filters.indexOf(it)
                s.saveRenderer()
            }
        }
        SettingsCard {
            SettingChoice("Graphics Driver", graphicsEntries.firstOrNull { StringUtils.parseIdentifier(it).equals(s.graphicsDriver, true) } ?: s.graphicsDriver, graphicsEntries) {
                s.selectGraphicsDriver(StringUtils.parseIdentifier(it))
            }
            catalog?.let { c ->
                SettingsDivider()
                SettingDriverChoice("Driver Version", s.driverVersion, c.drivers, s.installing, installDriver) {
                    s.driverVersion = it; s.graphics("version", it)
                }
            }
            SettingsDivider()
            VulkanExtensionsSetting(context, s.driverVersion, s.blacklistedExtensions) {
                s.blacklistedExtensions = it; s.graphics("blacklistedExtensions", it)
            }
            RevealSection(visible = OpenGLDriverDefaults.isTurnipDriver(s.driverVersion)) {
                SettingsDivider()
                SettingChoice("Rendering Mode", s.renderingMode, listOf("None", "Sysmem", "Gmem", "Autotuner Profiled")) { s.applyRenderingMode(it) }
            }
            SettingsDivider()
            SettingChoice(uiStr(R.string.ui_vulkan_version), s.vulkanVersion, listOf("1.1", "1.2", "1.3", "1.4")) { s.vulkanVersion = it; s.graphics("vulkanVersion", it) }
            SettingsDivider()
            GpuSpoofSettingRow(s.graphicsConfig) { s.replaceGraphicsConfig(it) }
            SettingsDivider()
            SettingChoice(uiStr(R.string.ui_max_device_memory), s.maxMemory, listOf("0", "512", "1024", "2048", "4096", "8192", "12288", "16384")) {
                s.maxMemory = it; s.graphics("maxDeviceMemory", it)
            }
            SettingsDivider()
            SettingChoice(uiStr(R.string.ui_memory_budget_mode), s.memoryBudgetMode, listOf("off", "proportional", "emulated")) {
                s.memoryBudgetMode = it; s.graphics("memoryBudgetMode", it)
            }
            SettingsDivider()
            SettingChoice(uiStr(R.string.ui_driver_present_mode), s.graphicsPresentMode, listOf("mailbox", "fifo", "immediate", "relaxed")) {
                s.graphicsPresentMode = it; s.graphics("presentMode", it)
            }
            SettingsDivider()
            SettingToggle(uiStr(R.string.ui_disable_present_wait), s.disablePresentWait) { s.disablePresentWait = it; s.graphics("disablePresentWait", if (it) "1" else "0") }
            SettingsDivider()
            SettingChoice(uiStr(R.string.ui_resource_type), s.resourceType, listOf("auto", "dmabuf", "ahb", "opaque")) { s.resourceType = it; s.graphics("resourceType", it) }
            SettingsDivider()
            SettingChoice(uiStr(R.string.ui_bcn_emulation), s.bcn, listOf("none", "partial", "full", "auto")) { s.bcn = it; s.graphics("bcnEmulation", it) }
            SettingsDivider()
            SettingChoice(uiStr(R.string.ui_bcn_emulation_type), s.bcnType, listOf("software", "compute")) { s.bcnType = it; s.graphics("bcnEmulationType", it) }
            SettingsDivider()
            SettingToggle(uiStr(R.string.ui_bcn_emulation_cache), s.bcnCache) { s.bcnCache = it; s.graphics("bcnEmulationCache", if (it) "1" else "0") }
        }
    }
}
