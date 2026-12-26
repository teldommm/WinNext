package container

import android.content.Context
import android.util.Log
import app.resources.R
import components.ImageFs
import components.content.ContentsManager
import kotlinx.coroutines.CoroutineScope
import org.json.JSONException
import org.json.JSONObject
import platform.ApplicationTasks
import platform.Callback
import runtime.RuntimeSelection
import runtime.guest.GuestProcesses
import runtime.wine.WineInfo
import storage.FileUtils
import storage.NativeLibraryIndex
import storage.TarCompressorUtils
import storage.windows.MSLink
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

class ContainerManager(val context: Context) {
    private val entries = ArrayList<Container>()
    private var maxContainerId = 0
    private val homeDir = File(ImageFs.find(context).rootDir, "home")

    val containers: ArrayList<Container>
        get() = synchronized(entries) { ArrayList(entries) }

    val isInitialized: Boolean

    init {
        System.loadLibrary("guest_runtime")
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

    private fun containerDirectory(id: Int): File = File(homeDir, "${ImageFs.USER}-$id")

    private fun register(container: Container) {
        synchronized(entries) {
            maxContainerId = maxOf(maxContainerId, container.id)
            entries.add(container)
        }
    }

    fun activateContainer(container: Container): Boolean {
        val root = containerDirectory(container.id)
        container.rootDir = root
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

    enum class ChangeResult { SUCCESS, BUSY, FAILED }

    fun duplicateContainerAsync(screen: CoroutineScope, container: Container, callback: Callback<ChangeResult>) {
        changes.launch {
            val result = changeContainer(container) { duplicateContainer(container) }
            ApplicationTasks.post(screen) { callback.call(result) }
        }
    }

    fun removeContainerAsync(
        screen: CoroutineScope,
        container: Container,
        target: Container?,
        expected: Set<String>,
        onRelocated: (Context, Shortcut) -> Unit,
        callback: (ChangeResult, Boolean) -> Unit,
    ) {
        changes.launch {
            var conflict = false
            var targetBusy = false
            val result = changeContainer(container) {
                val root = container.rootDir ?: return@changeContainer false
                if (!root.isDirectory) return@changeContainer false
                if (ShortcutBatch.names(container.desktopDir) != expected) return@changeContainer false
                if (target != null) {
                    if (target.id == container.id) return@changeContainer false
                    val relocation = changeContainer(target) relocate@{
                        if (target.rootDir?.isDirectory != true) return@relocate false
                        val copies = try {
                            ShortcutRelocation.copyAll(container, target, context, expected)
                        } catch (error: ShortcutBatch.Conflict) {
                            conflict = true
                            throw error
                        }
                        // A failed recursive delete may be partial. Retain all verified copies in that case.
                        if (!removeContainer(container, root)) return@relocate false
                        for (copy in copies) {
                            try {
                                onRelocated(context, copy)
                            } catch (error: Exception) {
                                Log.w(TAG, "Could not refresh shortcut ${copy.name}", error)
                            }
                        }
                        true
                    }
                    targetBusy = relocation == ChangeResult.BUSY
                    return@changeContainer relocation == ChangeResult.SUCCESS
                }
                removeContainer(container, root)
            }
            ApplicationTasks.post(screen) { callback(if (targetBusy) ChangeResult.BUSY else result, conflict) }
        }
    }

    private fun removeContainer(container: Container, root: File): Boolean {
        if (!nativeRemoveContainerDirectory(root.path)) return false
        container.renderCacheRoot?.let { if (it.exists() && !FileUtils.delete(it)) Log.w(TAG, "Cannot remove $it") }
        synchronized(entries) { entries.remove(container) }
        return true
    }

    private fun changeContainer(container: Container, action: () -> Boolean): ChangeResult {
        if (!GuestProcesses.acquireContainerEdit(container.id)) return ChangeResult.BUSY
        return try {
            if (action()) ChangeResult.SUCCESS else ChangeResult.FAILED
        } catch (error: Exception) {
            Log.w(TAG, "Cannot change container ${container.id}", error)
            ChangeResult.FAILED
        } finally {
            GuestProcesses.releaseContainerEdit(container.id)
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
        val acquired = GuestProcesses.acquireContainerEdit(id)
        try {
            if (!acquired) return null
            data.put("id", id)
            val container = Container(id, this)
            container.rootDir = directory
            container.loadData(data, persisted = false)
            container.wineVersion = wineVersion
            if (!extractContainerPatternFile(wineVersion, contentsManager, directory)) return null

            if (!container.saveData()) return null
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
            if (acquired) GuestProcesses.releaseContainerEdit(id)
        }
    }

    private fun duplicateContainer(source: Container): Boolean {
        val sourceRoot = source.rootDir ?: return false
        if (!sourceRoot.isDirectory) return false
        val id = reserveDirectory()
        if (id == 0) return false
        val directory = containerDirectory(id)

        var created = false
        var staging: File? = null
        try {
            val sourceData = JSONObject(FileUtils.readString(source.configFile))
            val current = Container(source.id, this).apply { loadData(sourceData) }
            val stagedRoot = Files.createTempDirectory(homeDir.toPath(), ".container-copy-").toFile()
            staging = stagedRoot
            if (!FileUtils.copyWithMode(sourceRoot, stagedRoot, DUPLICATE_MODE)) return false
            val destination = Container(id, this).apply {
                rootDir = stagedRoot
                current.copyConfigurationTo(this)
                name = "${current.name} (${context.getString(R.string._copy)})"
            }
            if (!relocateCopiedShortcuts(destination) || !destination.saveData()) return false
            Files.move(stagedRoot.toPath(), directory.toPath(), StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING)
            staging = null
            destination.rootDir = directory
            register(destination)
            created = true
            return true
        } finally {
            staging?.let { nativeRemoveContainerDirectory(it.path) }
            if (!created) nativeRemoveContainerDirectory(directory.path)
        }
    }

    private fun relocateCopiedShortcuts(container: Container): Boolean {
        val desktop = container.desktopDir
        if (!desktop.exists()) return true
        val files = desktop.listFiles() ?: return false
        for (file in files) {
            if (!file.name.endsWith(".desktop") || !file.isFile || FileUtils.isSymlink(file)) continue
            val text = FileUtils.read(file)?.toString(Charsets.UTF_8) ?: return false
            if (!FileUtils.writeString(file, NativeShortcut.relocate(text, container.id))) return false
        }
        return true
    }

    fun loadShortcuts(): ArrayList<Shortcut> {
        val shortcuts = ArrayList<Shortcut>()
        for (container in containers) {
            val links = ArrayList<File>()
            NativeLibraryIndex.desktop(container.desktopDir) { file, text ->
                if (text == null) links.add(file)
                else shortcuts.add(Shortcut(container, file, text))
            }
            if (links.isNotEmpty()) GuestProcesses.withContainerEdits(container.id) {
                for (link in links) {
                    val target = File(link.parentFile, "${link.nameWithoutExtension}.desktop")
                    if (!target.exists() && MSLink.createDesktopFile(link, context)) {
                        shortcuts.add(Shortcut(container, target))
                    }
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
        if (!extracted) {
            // WineUtils builds drive mappings from the container settings at launch.
            // A downloaded prefix can contain absolute links from the packager's device.
            val drives = directory.toPath().toAbsolutePath().normalize().resolve(".wine/dosdevices")
            val prefix = File(winePath, "prefixPack.txz")
            val unpacked = TarCompressorUtils.extract(TarCompressorUtils.Type.XZ, prefix, directory) { file, _ ->
                file.takeUnless { it.toPath().startsWith(drives) }
            }
            if (!unpacked) return false
        }

        val system32Source = if (wine.isArm64EC) "aarch64-windows" else "x86_64-windows"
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

        @JvmStatic private external fun nativeContainerIdFromDirectoryName(user: String, directoryName: String): Int
        @JvmStatic private external fun nativeCommonDllCopyPlan(
            libraryDirectory: String, targetDirectory: String, source: String, arm64EC: Boolean
        ): Array<String>?
        @JvmStatic private external fun nativeNextAvailableContainerId(home: String, user: String, maximumId: Int): Int
        @JvmStatic private external fun nativeReserveContainerDirectory(home: String, user: String, maximumId: Int): Int
        @JvmStatic private external fun nativeRemoveContainerDirectory(path: String): Boolean
        @JvmStatic private external fun nativeActivateContainerAlias(
            home: String, user: String, containerName: String
        ): Int
    }
}
