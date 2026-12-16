package com.winlator.cmod.container

import android.content.Context
import android.util.Log
import com.winlator.cmod.R
import com.winlator.cmod.contents.ContentsManager
import com.winlator.cmod.core.ApplicationTasks
import com.winlator.cmod.core.Callback
import com.winlator.cmod.core.FileUtils
import com.winlator.cmod.core.MSLink
import com.winlator.cmod.core.NativeLibraryIndex
import com.winlator.cmod.core.RuntimeSelection
import com.winlator.cmod.core.TarCompressorUtils
import com.winlator.cmod.core.WineInfo
import com.winlator.cmod.core.WineThemeManager
import com.winlator.cmod.xenvironment.ImageFs
import kotlinx.coroutines.CoroutineScope
import org.json.JSONException
import org.json.JSONObject
import java.io.File

class ContainerManager(val context: Context) {
    private val entries = ArrayList<Container>()
    private var maxContainerId = 0
    private val homeDir = File(ImageFs.find(context).rootDir, "home")

    val containers: ArrayList<Container>
        get() = synchronized(entries) { ArrayList(entries) }

    val isInitialized: Boolean

    init {
        System.loadLibrary("winlite_core")
        NativeLibraryIndex.containers(homeDir, ImageFs.USER) { root, data ->
            if (data != null) {
                try {
                    val id = nativeContainerIdFromDirectoryName(ImageFs.USER, root.name)
                    if (id < 0) throw IllegalArgumentException("Invalid container directory name: ${root.name}")
                    val container = Container(id, this)
                    container.rootDir = root
                    container.loadData(JSONObject(data))
                    register(container)
                } catch (error: JSONException) {
                    Log.w(TAG, "Cannot load $root", error)
                } catch (error: RuntimeException) {
                    Log.w(TAG, "Cannot load $root", error)
                }
            }
        }
        isInitialized = true
    }

    private fun containerDirectory(id: Int): File = File(homeDir, nativeContainerDirectoryName(ImageFs.USER, id))

    private fun register(container: Container) {
        synchronized(entries) {
            maxContainerId = maxOf(maxContainerId, container.id)
            entries.add(container)
        }
    }

    fun activateContainer(container: Container): Boolean {
        val root = containerDirectory(container.id)
        container.rootDir = root
        WineThemeManager.getUserWallpaperFile(context)
        val status = nativeActivateContainerAlias(homeDir.path, ImageFs.USER, root.name)
        if (status != ALIAS_ACTIVATED) Log.e(TAG, "Cannot activate container ${container.id} (status $status)")
        return status == ALIAS_ACTIVATED
    }

    fun createContainerAsync(
        screen: CoroutineScope,
        data: JSONObject,
        contentsManager: ContentsManager,
        callback: Callback<Container?>,
    ) {
        changes.launch {
            val container = createContainer(data, contentsManager)
            ApplicationTasks.post(screen) { callback.call(container) }
        }
    }

    fun duplicateContainerAsync(screen: CoroutineScope, container: Container, callback: Runnable) {
        changes.launch {
            duplicateContainer(container)
            ApplicationTasks.post(screen, callback)
        }
    }

    fun removeContainerAsync(screen: CoroutineScope, container: Container, callback: Runnable) {
        changes.launch {
            val root = container.rootDir
            if (root != null && nativeRemoveContainerDirectory(root.path)) {
                synchronized(entries) { entries.remove(container) }
            }
            ApplicationTasks.post(screen, callback)
        }
    }

    val nextContainerId: Int
        get() = synchronized(entries) {
            nativeNextAvailableContainerId(homeDir.path, ImageFs.USER, maxContainerId)
        }

    private fun createContainer(data: JSONObject, contentsManager: ContentsManager): Container? {
        val wineVersion = try {
            data.getString("wineVersion")
        } catch (error: JSONException) {
            Log.w(TAG, "Cannot create a container without a Wine version", error)
            return null
        }
        val id = reserveDirectory()
        if (id == 0) return null
        val directory = containerDirectory(id)

        var created = false
        try {
            data.put("id", id)
            val container = Container(id, this)
            container.rootDir = directory
            container.loadData(data)
            container.wineVersion = wineVersion
            if (!extractContainerPatternFile(wineVersion, contentsManager, directory)) return null

            container.saveData()
            if (!container.configFile.isFile) return null
            register(container)
            created = true
            return container
        } catch (error: JSONException) {
            Log.w(TAG, "Cannot create container $id", error)
            return null
        } catch (error: RuntimeException) {
            Log.w(TAG, "Cannot create container $id", error)
            return null
        } finally {
            if (!created) nativeRemoveContainerDirectory(directory.path)
        }
    }

    private fun duplicateContainer(source: Container) {
        val sourceRoot = source.rootDir ?: return
        val id = reserveDirectory()
        if (id == 0) return
        val directory = containerDirectory(id)

        var created = false
        try {
            if (!FileUtils.copyWithMode(sourceRoot, directory, DUPLICATE_MODE)) return
            val destination = Container(id, this).apply {
                rootDir = directory
                name = "${source.name} (${context.getString(R.string._copy)})"
                for (field in nativeDuplicateContainerFields()) {
                    when (field) {
                        "screenSize" -> screenSize = source.screenSize
                        "envVars" -> setEnvVars(source.envVars)
                        "cpuList" -> cpuList = source.cpuList
                        "cpuListWoW64" -> cpuListWoW64 = source.cpuListWoW64
                        "graphicsDriver" -> graphicsDriver = source.graphicsDriver
                        "graphicsDriverConfig" -> graphicsDriverConfig = source.graphicsDriverConfig
                        "rendererDriverId" -> setRendererDriverId(source.rendererDriverId)
                        "displayMode" -> displayMode = source.displayMode
                        "rendererPresentMode" -> setRendererPresentMode(source.rendererPresentMode)
                        "rendererSwapRB" -> rendererSwapRB = source.rendererSwapRB
                        "rendererFilterMode" -> rendererFilterMode = source.rendererFilterMode
                        "isForceSsbs" -> isForceSsbs = source.isForceSsbs
                        "extra.openGlDefaultInitialized" ->
                            putExtra("openGlDefaultInitialized", source.getExtra("openGlDefaultInitialized", "0"))
                        "extra.autoMesaGlVersionOverride" ->
                            putExtra("autoMesaGlVersionOverride", source.getExtra("autoMesaGlVersionOverride", "0"))
                        "dxWrapper" -> dxWrapper = source.dxWrapper
                        "dxWrapperConfig" -> setDXWrapperConfig(source.dxWrapperConfig)
                        "audioDriver" -> audioDriver = source.audioDriver
                        "winComponents" -> winComponents = source.winComponents
                        "drives" -> drives = source.drives
                        "isShowFPS" -> isShowFPS = source.isShowFPS
                        "startupSelection" -> startupSelection = source.startupSelection
                        "box64Preset" -> box64Preset = source.box64Preset
                        "desktopTheme" -> desktopTheme = source.desktopTheme
                        "wineVersion" -> wineVersion = source.wineVersion
                    }
                }
            }
            destination.saveData()
            register(destination)
            created = true
        } catch (error: RuntimeException) {
            Log.w(TAG, "Cannot duplicate container ${source.id}", error)
        } finally {
            if (!created) nativeRemoveContainerDirectory(directory.path)
        }
    }

    fun loadShortcuts(): ArrayList<Shortcut> {
        val shortcuts = ArrayList<Shortcut>()
        for (container in containers) {
            val links = ArrayList<File>()
            NativeLibraryIndex.desktop(container.desktopDir) { file, text ->
                if (text == null) links.add(file)
                else shortcuts.add(Shortcut(container, file, text))
            }
            // Conversion adds directory entries, so wait until the native scan completes.
            for (link in links) {
                val target = File(link.parentFile, "${link.nameWithoutExtension}.desktop")
                if (!target.exists() && MSLink.createDesktopFile(link, context, container)) {
                    shortcuts.add(Shortcut(container, target))
                }
            }
        }
        shortcuts.sortBy { it.name }
        return shortcuts
    }

    fun getContainerById(id: Int): Container? =
        synchronized(entries) { entries.firstOrNull { it.id == id } }

    private fun extractContainerPatternFile(
        wineVersion: String,
        contentsManager: ContentsManager,
        directory: File,
    ): Boolean {
        val wine = RuntimeSelection.wine(context, contentsManager, wineVersion)
        val winePath = wine.path
        if (winePath.isNullOrEmpty()) return false

        val extracted = TarCompressorUtils.extract(
            TarCompressorUtils.Type.ZSTD, context, nativeContainerPatternAsset(wineVersion), directory, null
        )
        if (!extracted &&
            !TarCompressorUtils.extract(TarCompressorUtils.Type.XZ, File(winePath, "prefixPack.txz"), directory)
        ) return false

        val system32Source = nativeContainerSystem32Source(wine.isArm64EC)
        return extractCommonDlls(wine, system32Source, "system32", directory) &&
            extractCommonDlls(wine, "i386-windows", "syswow64", directory)
    }

    private fun extractCommonDlls(wine: WineInfo, source: String, destination: String, directory: File): Boolean {
        val library = File(wine.path, "lib/wine")
        val target = File(directory, ".wine/drive_c/windows/$destination")
        val staleIcuDll = File(target, "icu.dll")
        if (staleIcuDll.exists() && !FileUtils.delete(staleIcuDll)) return false

        val plan = nativeCommonDllCopyPlan(library.path, target.path, source, wine.isArm64EC) ?: return false
        for (index in plan.indices step 2) {
            if (!FileUtils.copy(File(plan[index]), File(plan[index + 1]))) return false
        }
        return true
    }

    private fun reserveDirectory(): Int = synchronized(entries) {
        nativeReserveContainerDirectory(homeDir.path, ImageFs.USER, maxContainerId)
    }

    private companion object {
        const val TAG = "ContainerManager"
        const val DUPLICATE_MODE = 0x1F9 // 0771
        const val ALIAS_ACTIVATED = 2
        val changes = ApplicationTasks(1)

        @JvmStatic private external fun nativeContainerDirectoryName(user: String, id: Int): String
        @JvmStatic private external fun nativeContainerIdFromDirectoryName(user: String, directoryName: String): Int
        @JvmStatic private external fun nativeContainerSystem32Source(arm64EC: Boolean): String
        @JvmStatic private external fun nativeContainerPatternAsset(wineVersion: String): String
        @JvmStatic private external fun nativeCommonDllCopyPlan(
            libraryDirectory: String, targetDirectory: String, source: String, arm64EC: Boolean
        ): Array<String>?
        @JvmStatic private external fun nativeDuplicateContainerFields(): Array<String>
        @JvmStatic private external fun nativeNextAvailableContainerId(home: String, user: String, maximumId: Int): Int
        @JvmStatic private external fun nativeReserveContainerDirectory(home: String, user: String, maximumId: Int): Int
        @JvmStatic private external fun nativeRemoveContainerDirectory(path: String): Boolean
        @JvmStatic private external fun nativeActivateContainerAlias(
            home: String, user: String, containerName: String
        ): Int
    }
}
