package com.winlator.cmod.container

import android.content.Context
import android.util.Log
import com.winlator.cmod.R
import com.winlator.cmod.contents.ContentsManager
import com.winlator.cmod.core.ApplicationTasks
import com.winlator.cmod.core.Callback
import com.winlator.cmod.core.FileUtils
import com.winlator.cmod.core.MSLink
import com.winlator.cmod.core.NativeFileIndex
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
        NativeLibraryIndex.containers(homeDir, ImageFs.USER) { root, data ->
            if (data != null) {
                try {
                    val id = root.name.substring(ImageFs.USER.length + 1).toInt()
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

    private fun containerDirectory(id: Int): File = File(homeDir, "${ImageFs.USER}-$id")

    private fun register(container: Container) {
        synchronized(entries) {
            maxContainerId = maxOf(maxContainerId, container.id)
            entries.add(container)
        }
    }

    fun activateContainer(container: Container) {
        val root = containerDirectory(container.id)
        container.rootDir = root
        WineThemeManager.getUserWallpaperFile(context)

        val alias = File(homeDir, ImageFs.USER)
        val isLink = FileUtils.isSymlink(alias)
        if (!isLink && alias.isDirectory) {
            Log.w(TAG, "Repairing stale real xuser directory before activation")
            if (!FileUtils.delete(alias)) {
                Log.e(TAG, "Unable to remove stale xuser directory: ${alias.absolutePath}")
                return
            }
        } else if ((isLink || alias.exists()) && !alias.delete()) {
            Log.e(TAG, "Unable to remove stale xuser alias: ${alias.absolutePath}")
            return
        }

        if (!FileUtils.symlink("./${root.name}", alias.path)) {
            Log.e(TAG, "Unable to create the xuser alias for container ${container.id}")
        }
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
            if (FileUtils.delete(container.rootDir)) {
                synchronized(entries) { entries.remove(container) }
            }
            ApplicationTasks.post(screen, callback)
        }
    }

    val nextContainerId: Int
        get() {
            var id = synchronized(entries) { maxOf(1, maxContainerId + 1) }
            while (containerDirectory(id).let { it.exists() || FileUtils.isSymlink(it) }) id++
            return id
        }

    private fun createContainer(data: JSONObject, contentsManager: ContentsManager): Container? {
        val wineVersion = try {
            data.getString("wineVersion")
        } catch (error: JSONException) {
            Log.w(TAG, "Cannot create a container without a Wine version", error)
            return null
        }
        val id = nextContainerId
        val directory = containerDirectory(id)
        if (!directory.mkdirs()) {
            Log.e(TAG, "Unable to create container directory: $directory")
            return null
        }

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
            if (!created) FileUtils.delete(directory)
        }
    }

    private fun duplicateContainer(source: Container) {
        val sourceRoot = source.rootDir ?: return
        val id = nextContainerId
        val directory = containerDirectory(id)
        if (!directory.mkdirs()) return

        var created = false
        try {
            if (!FileUtils.copyWithMode(sourceRoot, directory, DUPLICATE_MODE)) return
            val destination = Container(id, this).apply {
                rootDir = directory
                name = "${source.name} (${context.getString(R.string._copy)})"
                screenSize = source.screenSize
                setEnvVars(source.envVars)
                cpuList = source.cpuList
                cpuListWoW64 = source.cpuListWoW64
                graphicsDriver = source.graphicsDriver
                graphicsDriverConfig = source.graphicsDriverConfig
                setRendererDriverId(source.rendererDriverId)
                displayMode = source.displayMode
                setRendererPresentMode(source.rendererPresentMode)
                rendererSwapRB = source.rendererSwapRB
                rendererFilterMode = source.rendererFilterMode
                isForceSsbs = source.isForceSsbs
                putExtra("openGlDefaultInitialized", source.getExtra("openGlDefaultInitialized", "0"))
                putExtra("autoMesaGlVersionOverride", source.getExtra("autoMesaGlVersionOverride", "0"))
                dxWrapper = source.dxWrapper
                setDXWrapperConfig(source.dxWrapperConfig)
                audioDriver = source.audioDriver
                winComponents = source.winComponents
                drives = source.drives
                isShowFPS = source.isShowFPS
                startupSelection = source.startupSelection
                box64Preset = source.box64Preset
                desktopTheme = source.desktopTheme
                wineVersion = source.wineVersion
            }
            destination.saveData()
            register(destination)
            created = true
        } catch (error: RuntimeException) {
            Log.w(TAG, "Cannot duplicate container ${source.id}", error)
        } finally {
            if (!created) FileUtils.delete(directory)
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
            TarCompressorUtils.Type.ZSTD, context, "${wineVersion}_container_pattern.tzst", directory, null
        )
        if (!extracted &&
            !TarCompressorUtils.extract(TarCompressorUtils.Type.XZ, File(winePath, "prefixPack.txz"), directory)
        ) return false

        val system32Source = if (wine.isArm64EC) "aarch64-windows" else "x86_64-windows"
        return extractCommonDlls(wine, system32Source, "system32", directory) &&
            extractCommonDlls(wine, "i386-windows", "syswow64", directory)
    }

    private fun extractCommonDlls(wine: WineInfo, source: String, destination: String, directory: File): Boolean {
        val library = File(wine.path, "lib/wine")
        val target = File(directory, ".wine/drive_c/windows/$destination")
        val staleIcuDll = File(target, "icu.dll")
        if (staleIcuDll.exists() && !FileUtils.delete(staleIcuDll)) return false

        val files = NativeFileIndex.regular(File(library, source)) ?: return false
        for (file in files) {
            val name = file.name
            if (name == "tabtip.exe" || name == "icu.dll") continue
            val dst = File(target, name)
            if (dst.exists()) continue
            val src = if (name == "iexplore.exe" && wine.isArm64EC && source == "aarch64-windows") {
                File(library, "i386-windows/iexplore.exe")
            } else {
                file
            }
            if (!FileUtils.isSymlink(src) && !FileUtils.copy(src, dst)) return false
        }
        return true
    }

    private companion object {
        const val TAG = "ContainerManager"
        const val DUPLICATE_MODE = 0x1F9 // 0771
        val changes = ApplicationTasks(1)
    }
}
