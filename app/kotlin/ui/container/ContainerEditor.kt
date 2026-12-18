@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package ui.container

import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.resources.R
import audio.direct.DirectAudioDriver
import components.content.ContentsManager
import container.Container
import container.ContainerManager
import container.Shortcut
import graphics.GpuTurbo
import graphics.OpenGLDriverDefaults
import graphics.VulkanPacer
import input.xinput.DirectXInput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import org.json.JSONObject
import platform.DefaultVersion
import runtime.LaunchEnvironment
import runtime.RuntimeSelection
import runtime.TranslatorPresets
import runtime.cpu.GameThreadHints
import runtime.guest.GuestProcesses
import runtime.guest.WinHandler
import runtime.wine.WineRegistryEditor
import storage.FileUtils
import ui.components.EditorCategoryLayout
import ui.components.editorCategoryLabel
import ui.components.loadEditorSoundFonts
import ui.settings.DriverOption
import ui.settings.SettingsCatalog
import ui.settings.WineRuntimeOption
import ui.settings.cachedWineRuntimeOptions
import ui.settings.initialSettingsCatalog
import ui.settings.installAdrenoDriver
import ui.settings.installRuntimeComponent
import ui.settings.installWineRuntimeComponent
import ui.settings.loadSettingsCatalog
import ui.settings.loadWineRuntimeOptions
import ui.settings.normalizeResolution
import ui.theme.CategoryNavEntry
import ui.theme.TablerIcons
import ui.theme.WinZShapes
import ui.theme.controlAccentColor
import ui.toast.WinToast
import ui.uiStr
import java.io.File

@Composable
internal fun ContainerEditor(editId: Int?, onBack: () -> Unit, onCreated: () -> Unit) {
    val context = LocalContext.current
    var loaded by remember(context, editId) { mutableStateOf<Triple<ContainerManager, ContentsManager, ContainerEditorState>?>(null) }
    LaunchedEffect(context, editId) {
        loaded = withContext(Dispatchers.IO) {
            val manager = ContainerManager(context)
            val contents = ContentsManager(context).apply { syncContents() }
            val editing = editId?.let(manager::getContainerById)
            Triple(manager, contents, ContainerEditorState(context, manager, contents, editing))
        }
    }
    if (loaded == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }
    val (manager, contents, state) = loaded ?: return
    val editing = state.editing
    val scope = rememberCoroutineScope()

    var category by remember { mutableStateOf("General") }
    val categories = listOf("General", "Video", "Compatibility", "Input", "Storage", "Environment", "Advanced")
    val landscape = LocalConfiguration.current.screenWidthDp > LocalConfiguration.current.screenHeightDp
    var revision by remember { mutableIntStateOf(0) }
    var installing by remember { mutableStateOf<Set<String>>(emptySet()) }
    var creating by remember { mutableStateOf(false) }

    val runtimeOptions by produceState(cachedWineRuntimeOptions(), revision) {
        value = loadWineRuntimeOptions(context)
    }
    LaunchedEffect(runtimeOptions, editing?.id) {
        if (state.runtime.isBlank()) state.runtime = runtimeOptions.firstOrNull { it.installed }?.id.orEmpty()
    }
    LaunchedEffect(editing?.id, state.driverVersion) {
        if (!state.openGlDefaultInitialized) {
            if (OpenGLDriverDefaults.isTurnipDriver(state.driverVersion)) state.graphicsDriver = "freedreno"
            state.openGlDefaultInitialized = true
        }
    }

    val selectedWine by produceState<runtime.wine.WineInfo?>(null, state.runtime, revision) {
        val id = state.runtime
        value = withContext(Dispatchers.IO) {
            id.takeIf { it.isNotBlank() }?.let { RuntimeSelection.wine(context, contents, it) }
        }
    }
    val arm64 = selectedWine?.isArm64EC == true

    LaunchedEffect(selectedWine, editing?.id) {
        if (editing == null && selectedWine != null) {
            if (arm64) {
                if (state.emulator != "FEXCore" && state.emulator != "WOWBox64") state.emulator = "FEXCore"
                if (state.boxVersion == DefaultVersion.BOX64) state.boxVersion = DefaultVersion.WOWBOX64
            } else {
                state.emulator = "Box64"
                if (state.boxVersion == DefaultVersion.WOWBOX64) state.boxVersion = DefaultVersion.BOX64
            }
        }
    }

    val screenEntries = remember { context.resources.getStringArray(R.array.screen_size_entries).toList() }
    val graphicsEntries = remember { context.resources.getStringArray(R.array.graphics_driver_entries).toList() }
    val wrapperEntries = remember { context.resources.getStringArray(R.array.dxwrapper_entries).toList() }
    val audioEntries = remember { context.resources.getStringArray(R.array.audio_driver_entries).toList() }
    val localeEntries = remember { listOf("Default") + context.resources.getStringArray(R.array.some_lc_all).toList() }
    val soundFonts by produceState(emptyList<String>(), revision) {
        value = withContext(Dispatchers.IO) { loadEditorSoundFonts(context) }
    }
    val fexPresets by produceState(emptyMap<String, String>()) {
        value = withContext(Dispatchers.IO) { TranslatorPresets.FEXCORE.list(context).associate { it.id to it.name } }
    }
    val boxPresets by produceState(emptyMap<String, String>()) {
        value = withContext(Dispatchers.IO) { TranslatorPresets.BOX64.list(context).associate { it.id to it.name } }
    }

    // The local catalog is read first on IO; the network refresh then refines it.
    val catalog by produceState<SettingsCatalog?>(null, arm64, revision, state.dxvkVersion, state.vkd3dVersion, state.driverVersion) {
        value = withContext(Dispatchers.IO) { initialSettingsCatalog(
            context, arm64, state.dxvkVersion, state.vkd3dVersion,
            state.fexVersion, state.boxVersion, state.driverVersion
        ) }
        value = loadSettingsCatalog(
            context, arm64, state.dxvkVersion, state.vkd3dVersion,
            state.fexVersion, state.boxVersion, state.driverVersion
        )
    }

    fun installRuntime(type: String, version: String, done: (String) -> Unit) {
        val key = "$type:$version"
        if (key in installing) return
        installing = installing + key
        scope.launch {
            val outcome = installRuntimeComponent(context, type, version)
            val installed = outcome.id
            installing = installing - key
            if (installed == null) WinToast.show(context, outcome.failureText(uiStr(R.string.ui_unable_to_install, version)), Toast.LENGTH_SHORT)
            else {
                withContext(Dispatchers.IO) { contents.syncContents() }
                done(installed)
                revision++
                WinToast.show(context, uiStr(R.string.ui_installed, version), Toast.LENGTH_SHORT)
            }
        }
    }

    fun installWine(option: WineRuntimeOption) {
        val key = "wine:${option.id}"
        if (key in installing) return
        installing = installing + key
        scope.launch {
            val outcome = installWineRuntimeComponent(context, option)
            val installedId = outcome.id
            installing = installing - key
            if (installedId == null) WinToast.show(context, outcome.failureText(uiStr(R.string.ui_unable_to_install, option.label)), Toast.LENGTH_LONG)
            else {
                state.runtime = installedId
                withContext(Dispatchers.IO) { contents.syncContents() }
                revision++
                WinToast.show(context, uiStr(R.string.ui_installed, option.label), Toast.LENGTH_SHORT)
            }
        }
    }

    fun installDriver(option: DriverOption) {
        val key = "driver:${option.remoteUrl ?: option.id}"
        if (key in installing) return
        installing = installing + key
        scope.launch {
            val outcome = installAdrenoDriver(context, option)
            val installed = outcome.id
            installing = installing - key
            if (installed == null) WinToast.show(context, outcome.failureText(uiStr(R.string.ui_unable_to_install, option.label)), Toast.LENGTH_SHORT)
            else {
                state.driverVersion = installed
                state.graphics("version", installed)
                revision++
                WinToast.show(context, uiStr(R.string.ui_installed, option.label), Toast.LENGTH_SHORT)
            }
        }
    }

    fun applyMouseWarp(container: Container) {
        WineRegistryEditor(File(container.rootDir, ".wine/user.reg")).use { registry ->
            registry.setStringValue("Software\\Wine\\DirectInput", "MouseWarpOverride", state.mouseWarp)
        }
    }

    fun saveExisting(container: Container) {
        val previousEnvironment = LaunchEnvironment.configured(container, null).toString()
        if (previousEnvironment != state.envVars) {
            val current = Container(container.id, container.manager).apply {
                rootDir = container.rootDir
                loadData(JSONObject(FileUtils.readString(container.configFile)))
            }
            if (LaunchEnvironment.configured(current, null).toString() != previousEnvironment) {
                throw java.io.IOException("The container environment changed in another editor")
            }
            try {
                Shortcut.snapshotExistingEnvironments(container, previousEnvironment)
            } catch (error: java.io.IOException) {
                android.util.Log.w("ContainerEditor", "Could not preserve shortcut environments", error)
                WinToast.show(context, uiStr(R.string.ui_could_not_preserve_shortcut_environments), Toast.LENGTH_LONG)
                return
            }
        }
        container.name = state.name.trim().ifBlank { container.name }
        container.screenSize = normalizeResolution(state.screen)
        container.setEnvVars(state.envVars)
        container.drives = state.drives
        container.cpuList = state.cpu64.indices.filter { state.cpu64[it] }.joinToString(",")
        container.cpuListWoW64 = state.cpu32.indices.filter { state.cpu32[it] }.joinToString(",")
        container.isSyncCpuTopology = state.syncCpu
        container.putExtra("threadPlacement", if (state.threadPlacement) "1" else "0")
        container.putExtra(GameThreadHints.EXTRA_ENABLED, if (state.threadHints) "1" else "0")
        container.putExtra(GpuTurbo.EXTRA_ENABLED, if (state.gpuTurbo) "1" else "0")
        container.graphicsDriver = state.graphicsDriver
        container.graphicsDriverConfig = state.graphicsConfig
        container.setRendererPresentMode(state.rendererPresentMode)
        container.rendererSwapRB = state.rendererSwapRB
        container.setRendererDriverId(state.rendererDriver)
        container.rendererFilterMode = state.filterMode
        container.setSurfaceFormat(state.surfaceFormat)
        container.setSurfaceUbwc(state.surfaceUbwc)
        container.putExtra("perfHint", if (state.perfHint) "1" else "0")
        container.putExtra(VulkanPacer.EXTRA_ENABLED, if (state.vulkanPacer) "1" else "0")
        container.dxWrapper = state.wrapper
        container.setDXWrapperConfig(state.wrapperConfig)
        container.audioDriver = state.audio
        state.audioOptions.forEach { (key, value) -> if (value.isNotEmpty()) container.putExtra(key, value) }
        container.putExtra(DirectAudioDriver.EXTRA_MIC, if (state.directAudioMic) "1" else "0")
        container.emulator = RuntimeSelection.storedEmulator(arm64, state.emulator)
        container.winComponents = serializeContainerComponents(state.components)
        container.isShowFPS = state.hudMode != 0
        container.displayMode = state.displayMode
        container.isExclusiveXInput = state.exclusive
        container.putExtra(DirectXInput.EXTRA_ENABLED, if (state.directXInput) "1" else "0")
        var inputType = 0
        if (state.xinput) inputType = inputType or WinHandler.FLAG_INPUT_TYPE_XINPUT.toInt()
        if (state.dinput) inputType = inputType or WinHandler.FLAG_INPUT_TYPE_DINPUT.toInt()
        container.inputType = inputType
        container.startupSelection = state.startup.toByte()
        container.box64Version = state.boxVersion
        container.box64Preset = state.boxPreset
        container.fexCoreVersion = state.fexVersion
        container.fexCorePreset = state.fexPreset
        container.isForceSsbs = state.forceSsbs
        container.desktopTheme = containerDesktopThemeValue(state.desktopTheme, state.desktopBackground, state.wallpaperStamp)
        container.midiSoundFont = state.soundFont
        container.lcAll = state.locale
        if (arm64) container.putExtra(Container.EXTRA_EMULATOR64, state.emulator64)
        container.putExtra("hudMode", state.hudMode.toString())
        container.putExtra("mouseWarpOverride", state.mouseWarp)
        container.putExtra("openGlDefaultInitialized", if (state.openGlDefaultInitialized) "1" else "0")
        container.putExtra(LaunchEnvironment.AUTOMATIC_MESA_OVERRIDE, null)
        if (!container.saveData()) throw java.io.IOException("Cannot save container configuration")
        applyMouseWarp(container)
    }

    val fingerprint = state.fingerprint()
    LaunchedEffect(editing?.id, fingerprint, arm64) {
        if (editing == null) return@LaunchedEffect
        if (!GuestProcesses.acquireContainerEdit(editing.id)) {
            WinToast.show(context, uiStr(R.string.ui_container_operation_busy), Toast.LENGTH_SHORT)
            return@LaunchedEffect
        }
        try {
            saveExisting(editing)
        } catch (error: Exception) {
            android.util.Log.w("ContainerEditor", "Could not save container ${editing.id}", error)
            WinToast.show(context, uiStr(R.string.ui_container_save_failed), Toast.LENGTH_LONG)
        } finally {
            GuestProcesses.releaseContainerEdit(editing.id)
        }
    }

    fun createContainer() {
        if (creating || state.runtime.isBlank()) return
        val wineInfo = RuntimeSelection.wine(context, contents, state.runtime)
        if (wineInfo.path.isNullOrBlank()) {
            WinToast.show(context, uiStr(R.string.ui_selected_wine_proton_is_not_installed), Toast.LENGTH_LONG)
            return
        }
        creating = true
        try {
            val data = JSONObject().apply {
                put("name", state.name.trim().ifBlank { "Container-${manager.nextContainerId}" })
                put("screenSize", normalizeResolution(state.screen))
                put("envVars", state.envVars)
                put("cpuList", state.cpu64.indices.filter { state.cpu64[it] }.joinToString(","))
                put("cpuListWoW64", state.cpu32.indices.filter { state.cpu32[it] }.joinToString(","))
                if (state.syncCpu) put("syncCpuTopology", true)
                put("graphicsDriver", state.graphicsDriver)
                put("graphicsDriverConfig", state.graphicsConfig)
                put("rendererPresentMode", state.rendererPresentMode)
                if (state.rendererSwapRB) put("rendererSwapRB", true)
                if (state.rendererDriver.isNotBlank()) put("rendererDriverId", state.rendererDriver)
                if (state.filterMode != 0) put("rendererFilterMode", state.filterMode)
                put("dxwrapper", state.wrapper)
                put("dxwrapperConfig", state.wrapperConfig)
                put("audioDriver", state.audio)
                put("emulator", RuntimeSelection.storedEmulator(arm64, state.emulator))
                put("wincomponents", serializeContainerComponents(state.components))
                put("drives", state.drives)
                put("showFPS", state.hudMode != 0)
                put("displayMode", state.displayMode)
                put("exclusiveXInput", state.exclusive)
                var inputType = 0
                if (state.xinput) inputType = inputType or WinHandler.FLAG_INPUT_TYPE_XINPUT.toInt()
                if (state.dinput) inputType = inputType or WinHandler.FLAG_INPUT_TYPE_DINPUT.toInt()
                put("inputType", inputType)
                put("startupSelection", state.startup)
                put("box64Version", state.boxVersion)
                put("box64Preset", state.boxPreset)
                put("fexcoreVersion", state.fexVersion)
                put("fexcorePreset", state.fexPreset)
                put("forceSsbs", state.forceSsbs)
                put("desktopTheme", containerDesktopThemeValue(state.desktopTheme, state.desktopBackground, state.wallpaperStamp))
                put("wineVersion", state.runtime)
                put("midiSoundFont", state.soundFont)
                put("lc_all", state.locale)
                put("extraData", JSONObject()
                    .put(Container.EXTRA_EMULATOR64, if (arm64) state.emulator64 else Container.DEFAULT_EMULATOR)
                    .put("hudMode", state.hudMode.toString())
                    .put("mouseWarpOverride", state.mouseWarp)
                    .put("surfaceFormat", state.surfaceFormat.id)
                    .put("surfaceUbwc", if (state.surfaceUbwc) "1" else "0")
                    .put("perfHint", if (state.perfHint) "1" else "0")
                    .put(VulkanPacer.EXTRA_ENABLED, if (state.vulkanPacer) "1" else "0")
                    .apply { state.audioOptions.forEach { (key, value) -> if (value.isNotEmpty()) put(key, value) } }
                    .put(DirectAudioDriver.EXTRA_MIC, if (state.directAudioMic) "1" else "0")
                    .put("openGlDefaultInitialized", if (state.openGlDefaultInitialized) "1" else "0")
                    .put("threadPlacement", if (state.threadPlacement) "1" else "0")
                    .put(DirectXInput.EXTRA_ENABLED, if (state.directXInput) "1" else "0")
                    .put(GameThreadHints.EXTRA_ENABLED, if (state.threadHints) "1" else "0")
                    .put(GpuTurbo.EXTRA_ENABLED, if (state.gpuTurbo) "1" else "0"))
            }
            manager.createContainerAsync(scope, data, contents) { created ->
                creating = false
                if (created == null) WinToast.show(context, uiStr(R.string.ui_unable_to_create_container), Toast.LENGTH_LONG)
                else {
                    applyMouseWarp(created)
                    onCreated()
                    WinToast.show(context, uiStr(R.string.ui_container_created, created.name), Toast.LENGTH_SHORT)
                }
            }
        } catch (_: Exception) {
            creating = false
            WinToast.show(context, uiStr(R.string.ui_unable_to_create_container), Toast.LENGTH_LONG)
        }
    }

    val runtimeChoices = if (editing == null) runtimeOptions else runtimeOptions.filter { it.id == state.runtime }

    Scaffold(
        modifier = Modifier.fillMaxSize().imePadding(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(if (editing == null) uiStr(R.string.ui_new_container) else state.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(TablerIcons.ArrowLeft, uiStr(R.string.ui_back)) } },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        bottomBar = {
            if (editing == null) {
                Surface(
                    modifier = Modifier.navigationBarsPadding(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    Button(
                        onClick = ::createContainer,
                        enabled = state.runtime.isNotBlank() && !creating,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp).height(50.dp),
                        shape = WinZShapes.Medium,
                        colors = ButtonDefaults.buttonColors(containerColor = controlAccentColor(), contentColor = Color.White)
                    ) {
                        Text(if (creating) uiStr(R.string.ui_creating) else uiStr(R.string.ui_create_container), fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    ) { padding ->
        EditorCategoryLayout(
            entries = categories.map { CategoryNavEntry(it, editorCategoryLabel(it)) },
            selected = category,
            onSelect = { category = it },
            landscape = landscape,
            title = uiStr(R.string.ui_container_settings),
            padding = padding,
            landscapeBottomPadding = 14.dp,
            portraitBottomPadding = 14.dp
        ) { page ->
            ContainerCategory(
                page, state, runtimeChoices, arm64, screenEntries, graphicsEntries,
                wrapperEntries, audioEntries, localeEntries, soundFonts, fexPresets,
                boxPresets, catalog, installing, ::installWine, ::installDriver, ::installRuntime
            )
        }
    }
}
