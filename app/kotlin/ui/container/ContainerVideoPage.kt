@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package ui.container

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.resources.R
import platform.util.StringUtils
import runtime.x11.SurfaceFormat
import ui.settings.DriverOption
import ui.settings.GpuSpoofSettingRow
import ui.settings.ResolutionField
import ui.settings.SettingChoice
import ui.settings.SettingDriverChoice
import ui.settings.SettingMappedChoice
import ui.settings.SettingToggle
import ui.settings.SettingsCard
import ui.settings.SettingsCatalog
import ui.settings.SettingsDivider
import ui.settings.VulkanExtensionsSetting
import ui.settings.normalizeResolution
import ui.session.sidebar.FpsLimiterCard
import ui.session.sidebar.LsfgCard
import ui.session.sidebar.POST_EFFECTS
import ui.theme.PreferencePercent
import ui.theme.RevealSection
import kotlin.math.roundToInt
import ui.uiStr

@Composable
internal fun ContainerVideoPage(
    s: ContainerEditorState,
    screenEntries: List<String>,
    graphicsEntries: List<String>,
    catalog: SettingsCatalog?,
    installing: Set<String>,
    installDriver: (DriverOption) -> Unit
) {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingsCard {
            var customScreenSelected by remember {
                mutableStateOf(screenEntries.none { normalizeResolution(it).equals(s.screen, true) })
            }
            val shownScreen = if (customScreenSelected) "Custom"
            else screenEntries.firstOrNull { normalizeResolution(it).equals(s.screen, true) } ?: "Custom"
            SettingChoice(uiStr(R.string.ui_screen_size), shownScreen, screenEntries) {
                if (it.equals("Custom", true)) {
                    customScreenSelected = true
                } else {
                    customScreenSelected = false
                    s.screen = normalizeResolution(it)
                }
            }
            RevealSection(visible = shownScreen == "Custom") {
                SettingsDivider()
                ResolutionField(s.screen) { s.screen = it }
            }
            SettingsDivider()
            SettingChoice(uiStr(R.string.ui_renderer), "Vulkan", listOf("Vulkan")) {}
            SettingsDivider()
            SettingToggle(uiStr(R.string.ui_vulkan_perf), s.perfHint) { s.perfHint = it }
            SettingsDivider()
            SettingToggle(uiStr(R.string.ui_vulkan_pacer), s.vulkanPacer) { s.vulkanPacer = it }
            SettingsDivider()
            SettingChoice(
                uiStr(R.string.ui_surface_format),
                s.surfaceFormat.label,
                SurfaceFormat.values().map { it.label }
            ) { s.surfaceFormat = SurfaceFormat.fromLabel(it) }
            // UBWC compression only works with RGBA buffers (and only on proprietary Adreno).
            RevealSection(visible = s.surfaceFormat == SurfaceFormat.RGBA) {
                SettingsDivider()
                SettingToggle(uiStr(R.string.ui_surface_ubwc), s.surfaceUbwc) { s.surfaceUbwc = it }
            }
            SettingsDivider()
            SettingChoice(uiStr(R.string.ui_present_mode), s.rendererPresentMode, listOf("fifo", "mailbox")) {
                s.rendererPresentMode = it
            }
            SettingsDivider()
            SettingToggle(uiStr(R.string.ui_swap_red_blue_channels), s.rendererSwapRB) { s.rendererSwapRB = it }
            catalog?.let { c ->
                SettingsDivider()
                SettingMappedChoice(uiStr(R.string.ui_renderer_driver), s.rendererDriver, c.rendererDrivers) {
                    s.rendererDriver = it
                }
            }
            SettingsDivider()
            val filters = listOf(
                uiStr(R.string.ui_bilinear),
                uiStr(R.string.ui_nearest_neighbor),
                uiStr(R.string.ui_snapdragon_super_resolution),
                uiStr(R.string.ui_snapdragon_super_resolution_plus),
                uiStr(R.string.ui_snapdragon_super_resolution_hq)
            )
            SettingChoice(uiStr(R.string.ui_texture_filter), filters.getOrElse(s.video.filter) { filters.first() }, filters) {
                s.video.filter = filters.indexOf(it)
            }
            if (s.video.filter in 2..4) {
                SettingsDivider()
                VideoPercent("Sharpness", s.video.sharpnessPercent) { s.video.sharpnessPercent = it }
            }
        }
        FpsLimiterCard(s.video.fpsLimit) { s.video.fpsLimit = it }
        SettingsCard {
            SettingChoice("Post effect", POST_EFFECTS[s.video.postEffect], POST_EFFECTS) {
                s.video.postEffect = POST_EFFECTS.indexOf(it)
            }
            if (s.video.postEffect != 0) {
                SettingsDivider()
                VideoPercent("Effect strength", s.video.effectStrengthPercent) { s.video.effectStrengthPercent = it }
            }
        }
        LsfgCard(s.video.lsfg)
        SettingsCard {
            SettingChoice(
                "Graphics Driver",
                graphicsEntries.firstOrNull { StringUtils.parseIdentifier(it).equals(s.graphicsDriver, true) } ?: s.graphicsDriver,
                graphicsEntries
            ) { s.graphicsDriver = StringUtils.parseIdentifier(it) }
            catalog?.let { c ->
                SettingsDivider()
                SettingDriverChoice("Driver Version", s.driverVersion, c.drivers, installing, installDriver) {
                    s.driverVersion = it
                    s.graphics("version", it)
                }
                SettingsDivider()
                VulkanExtensionsSetting(context, s.driverVersion, s.blacklistedExtensions) {
                    s.graphics("blacklistedExtensions", it)
                }
                SettingsDivider()
            }
            SettingChoice(uiStr(R.string.ui_vulkan_version), s.vulkanVersion, listOf("1.1", "1.2", "1.3", "1.4")) {
                s.vulkanVersion = it; s.graphics("vulkanVersion", it)
            }
            SettingsDivider()
            GpuSpoofSettingRow(s.graphicsConfig) { s.graphicsConfig = it }
            SettingsDivider()
            SettingChoice(uiStr(R.string.ui_max_device_memory), s.maxMemory, listOf("0", "512", "1024", "2048", "4096", "8192", "12288", "16384")) {
                s.maxMemory = it; s.graphics("maxDeviceMemory", it)
            }
            SettingsDivider()
            SettingChoice(uiStr(R.string.ui_memory_budget_mode), s.memoryBudgetMode, listOf("off", "proportional", "emulated")) {
                s.memoryBudgetMode = it; s.graphics("memoryBudgetMode", it)
            }
            SettingsDivider()
            SettingChoice(uiStr(R.string.ui_driver_present_mode), s.driverPresentMode, listOf("mailbox", "fifo", "immediate", "relaxed")) {
                s.driverPresentMode = it; s.graphics("presentMode", it)
            }
            SettingsDivider()
            SettingToggle(uiStr(R.string.ui_disable_present_wait), s.disablePresentWait) {
                s.disablePresentWait = it; s.graphics("disablePresentWait", if (it) "1" else "0")
            }
            SettingsDivider()
            SettingChoice(uiStr(R.string.ui_resource_type), s.resourceType, listOf("auto", "dmabuf", "ahb", "opaque")) {
                s.resourceType = it; s.graphics("resourceType", it)
            }
            SettingsDivider()
            SettingChoice(uiStr(R.string.ui_bcn_emulation), s.bcn, listOf("none", "partial", "full", "auto")) {
                s.bcn = it; s.graphics("bcnEmulation", it)
            }
            SettingsDivider()
            SettingChoice(uiStr(R.string.ui_bcn_emulation_type), s.bcnType, listOf("software", "compute")) {
                s.bcnType = it; s.graphics("bcnEmulationType", it)
            }
            SettingsDivider()
            SettingToggle(uiStr(R.string.ui_bcn_emulation_cache), s.bcnCache) {
                s.bcnCache = it; s.graphics("bcnEmulationCache", if (it) "1" else "0")
            }
        }
    }
}

@Composable
private fun VideoPercent(label: String, value: Int, save: (Int) -> Unit) {
    var draft by remember(value) { mutableStateOf(value.toFloat()) }
    PreferencePercent(label, draft, 0f..100f, { draft = it }, { save(draft.roundToInt()) })
}
