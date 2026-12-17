package com.winlator.cmod.container

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Environment
import android.util.Log
import com.winlator.cmod.core.FileUtils
import com.winlator.cmod.core.GuestProcesses
import com.winlator.cmod.core.LaunchEnvironment
import com.winlator.cmod.xserver.SurfaceFormat
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.util.UUID

class Shortcut internal constructor(
    @JvmField val container: Container,
    @JvmField val file: File,
    text: String,
) {
    constructor(container: Container, file: File) : this(container, file, FileUtils.readString(file))

    @JvmField val name: String = FileUtils.getBasename(file.path)
    @JvmField var path: String
    @JvmField var icon: Bitmap? = null
    @JvmField var iconFile: File? = null
    @JvmField val wmClass: String

    private val extraData = JSONObject()
    private val pendingExtras = linkedMapOf<String, String?>()
    private var persistedExtras = storedExtras(text)
    private val coverArt: Bitmap?

    init {
        val fields = NativeShortcut.parse(text)
        path = fields[0]
        wmClass = fields[2]
        loadIcons(fields[1])
        for (index in EXTRA_FIELDS_START until fields.size step 2) {
            putExtra(fields[index], fields[index + 1])
        }
        coverArt = loadCoverArt()
        Container.checkObsoleteOrMissingProperties(extraData)
        pendingExtras.clear()
    }

    private fun loadIcons(iconName: String) {
        if (iconName.isNotEmpty()) {
            for (size in ICON_SIZES) {
                val dir = container.getIconsDir(size)
                val png = File(dir, "$iconName.png")
                val candidate = if (png.exists()) png else File(dir, "$iconName.ico")
                if (candidate.isFile) {
                    icon = BitmapFactory.decodeFile(candidate.path)
                    iconFile = candidate
                    break
                }
            }
        }

        try {
            val customIcons = File(Environment.getExternalStorageDirectory(), "Winlator/icons")
            val customIcon = File(customIcons, "$name.png")
            if (customIcon.exists()) {
                BitmapFactory.decodeFile(customIcon.absolutePath)?.let {
                    icon = it
                    iconFile = customIcon
                }
            }

            // Keep the file used for copying separate from the icon chosen for display.
            val userIcon = File(customIcons, "$name.user.png")
            if (userIcon.isFile && userIcon.length() > 0) {
                BitmapFactory.decodeFile(userIcon.absolutePath)?.let { icon = it }
            }
        } catch (_: Exception) {
            // External storage may be unavailable.
        }
    }

    private fun loadCoverArt(): Bitmap? {
        val customPath = getExtra("customCoverArtPath")
        if (customPath.isNotEmpty()) {
            val custom = File(customPath)
            if (custom.isFile) return BitmapFactory.decodeFile(custom.path)
        }
        val fallback = File("app_data/cover_arts", "$name.png")
        return if (fallback.isFile) BitmapFactory.decodeFile(fallback.path) else null
    }

    /** Changes the launch target on disk and in this instance. The caller holds the edit lease. */
    fun setExecutablePath(executable: String): Boolean {
        if (!file.isFile || !file.name.endsWith(".desktop") || executable.any { it in "\"\r\n" }) {
            return false
        }

        var staged: File? = null
        return try {
            val updated = NativeShortcut.replaceTarget(readDesktop(file), executable) ?: return false
            val newPath = NativeShortcut.parse(updated)[0]
            staged = File.createTempFile("shortcut-exe-", ".tmp", file.absoluteFile.parentFile)
            Files.write(staged.toPath(), updated.toByteArray(Charsets.UTF_8))
            Files.move(staged.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            path = newPath
            true
        } catch (e: IOException) {
            Log.w(TAG, "Could not update executable", e)
            false
        } finally {
            staged?.delete()
        }
    }

    fun getExtra(name: String): String = getExtra(name, "").orEmpty()

    fun getExtra(name: String, fallback: String?): String? = try {
        if (extraData.has(name)) extraData.getString(name) else fallback
    } catch (_: JSONException) {
        fallback
    }

    fun putExtra(name: String, value: String?) = synchronized(Shortcut::class.java) {
        if (value == null) extraData.remove(name) else extraData.put(name, value)
        pendingExtras[name] = value
    }

    // Missing only for shortcuts created before environment snapshots were introduced.
    fun hasOwnEnvVars(): Boolean = extraData.has("envVars")

    fun setOwnEnvVars(envVars: String?) {
        putExtra("envVars", envVars.orEmpty())
        putExtra(LaunchEnvironment.AUTOMATIC_MESA_OVERRIDE, null)
    }

    internal fun hasPendingSettings(): Boolean = synchronized(Shortcut::class.java) { pendingExtras.isNotEmpty() }

    internal fun saveOptions(vararg changes: Pair<String, String>): Boolean =
        GuestProcesses.withContainerEdits(container.id) {
            synchronized(Shortcut::class.java) {
                val before = pendingExtras.toMap()
                val options = changes.associate { it.first to getExtra(it.first, null) }
                changes.forEach { (key, value) -> putExtra(key, value) }
                if (saveSessionData()) return@synchronized true
                options.forEach(::putExtra)
                pendingExtras.clear()
                pendingExtras.putAll(before)
                false
            }
        } ?: false

    fun saveData(): Boolean =
        GuestProcesses.withContainerEdits(container.id) { saveSessionData() } ?: false

    /** For startup and live settings writes made by the owner of the running session. */
    internal fun saveSessionData(): Boolean = synchronized(Shortcut::class.java) {
        if (!file.name.endsWith(".desktop") || !file.isFile) return false
        try {
            val text = readDesktop(file)
            val extras = storedExtras(text)
            val writes = pendingExtras.toMap()
            for ((key, value) in writes) {
                if (extras[key] != persistedExtras[key] && extras[key] != value) {
                    Log.w(TAG, "Shortcut setting $key was modified by another editor: $file")
                    return false
                }
                if (value == null) extras.remove(key) else extras[key] = value
            }
            if (writes.isNotEmpty() && !FileUtils.writeString(file, renderExtras(text, extras))) {
                Log.w(TAG, "Could not write shortcut $file")
                return false
            }
            val keys = extraData.keys().asSequence().toList()
            keys.forEach(extraData::remove)
            extras.forEach { (key, value) -> extraData.put(key, value) }
            Container.checkObsoleteOrMissingProperties(extraData)
            persistedExtras = extras
            pendingExtras.clear()
            true
        } catch (e: IOException) {
            Log.w(TAG, "Could not save shortcut", e)
            false
        }
    }

    fun genUUID(): Boolean {
        if (getExtra("uuid").isNotEmpty()) return true
        putExtra("uuid", UUID.randomUUID().toString())
        if (saveData()) return true
        putExtra("uuid", null)
        return false
    }

    val pipelineCacheDir: File?
        get() = pipelineCacheDir(container, file)

    /** The caller must hold the container's edit lease. */
    fun deleteFileAndPipelineCache(): Boolean = delete(removeLaunchers = false)

    private fun delete(removeLaunchers: Boolean): Boolean {
        if (!file.delete()) return false
        if (removeLaunchers) deleteCompanionLaunchers()
        val cache = pipelineCacheDir
        if (cache != null && Files.exists(cache.toPath(), LinkOption.NOFOLLOW_LINKS) && !FileUtils.delete(cache)) {
            Log.w(TAG, "Could not delete wrapper pipeline cache $cache")
        }
        return true
    }

    fun deleteFromLibrary(): Boolean {
        if (!GuestProcesses.acquireContainerEdit(container.id)) return false
        return try {
            delete(removeLaunchers = true)
        } finally {
            GuestProcesses.releaseContainerEdit(container.id)
        }
    }

    private fun deleteCompanionLaunchers() {
        val dot = file.name.lastIndexOf('.')
        if (dot <= 0) return
        val base = file.name.substring(0, dot)
        File(file.parentFile, "$base.lnk").delete()
        File(file.parentFile, "$base.bat").delete()
    }

    fun movePipelineCache(target: Container, targetFile: File) {
        val source = pipelineCacheDir ?: return
        val destination = pipelineCacheDir(target, targetFile) ?: return
        if (!source.isDirectory) return
        try {
            Files.createDirectories(destination.parentFile?.toPath() ?: return)
            Files.move(source.toPath(), destination.toPath())
        } catch (e: IOException) {
            Log.w(TAG, "Could not move wrapper pipeline cache $source", e)
        }
    }

    /** Copies the desktop file and its settings before removing the original launchers. */
    internal fun moveToContainer(target: Container?, prepare: (Shortcut) -> Boolean): File? {
        if (target == null || target.id == container.id) return null
        return GuestProcesses.withContainerEdits(container.id, target.id) {
            val destination = File(target.desktopDir, file.name)
            if (destination.exists() || !cloneToContainer(target)) return@withContainerEdits null
            var moved = false
            try {
                if (!prepare(Shortcut(target, destination)) || !file.delete()) return@withContainerEdits null
                moved = true
                // A companion .lnk would regenerate the old shortcut on the next load.
                deleteCompanionLaunchers()
                movePipelineCache(target, destination)
                destination
            } finally {
                if (!moved && !FileUtils.delete(destination)) Log.w(TAG, "Could not discard $destination")
            }
        }
    }

    class Metadata(file: File) {
        @JvmField val name: String
        @JvmField val containerId: Int

        init {
            val fields = NativeShortcut.parse(FileUtils.readString(file))
            name = fields[3]
            containerId = fields[4].toIntOrNull() ?: 0
        }
    }

    @Throws(IOException::class)
    fun exportTo(destination: File, id: Int): Boolean {
        val text = NativeShortcut.snapshotEnvironment(
            readDesktop(file), LaunchEnvironment.configured(container, null).toString(),
        )
        return FileUtils.writeString(destination, NativeShortcut.relocate(text, id))
    }

    fun cloneToContainer(newContainer: Container): Boolean =
        GuestProcesses.withContainerEdits(container.id, newContainer.id) { cloneWithinLease(newContainer) } ?: false

    private fun cloneWithinLease(newContainer: Container): Boolean {
        return try {
            if (newContainer.rootDir?.isDirectory != true) return false
            // Keep the save profile ID in the copy so the game retains access to its saves.
            SaveProfiles.ensureId(this)
            val destination = File(newContainer.desktopDir, file.name)
            if (!Files.notExists(destination.toPath(), LinkOption.NOFOLLOW_LINKS) ||
                !exportTo(destination, newContainer.id)
            ) return false
            iconFile?.takeIf { it.isFile }?.let { icon ->
                val copy = File(newContainer.getIconsDir(64), icon.name)
                if (Files.notExists(copy.toPath(), LinkOption.NOFOLLOW_LINKS) && !FileUtils.copy(icon, copy)) {
                    Log.w(TAG, "Could not copy shortcut icon $icon")
                }
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to clone shortcut to new container", e)
            false
        }
    }

    val executable: String get() = NativeShortcut.filename(path)
    val targetPath: String get() = NativeShortcut.target(path)
    fun launchArguments(): String = NativeShortcut.launch(path, getExtra("execArgs"))

    fun getSurfaceFormat(): SurfaceFormat {
        val value = getExtra("surfaceFormat")
        return if (value.isEmpty()) container.getSurfaceFormat() else SurfaceFormat.fromId(value)
    }

    fun setSurfaceFormat(format: SurfaceFormat?) {
        putExtra("surfaceFormat", (format ?: SurfaceFormat.DEFAULT).id)
    }

    fun isSurfaceUbwc(): Boolean = when (val value = getExtra("surfaceUbwc")) {
        "" -> container.isSurfaceUbwc()
        else -> value == "1"
    }

    fun setSurfaceUbwc(enabled: Boolean) = putExtra("surfaceUbwc", if (enabled) "1" else "0")

    fun isPerfHintEnabled(): Boolean = getExtra("perfHint") == "1"
    fun setPerfHintEnabled(enabled: Boolean) = putExtra("perfHint", if (enabled) "1" else "0")

    fun getDisplayMode(): Int {
        val mode = getExtra("displayMode").singleOrNull()?.minus('0')
        if (mode != null && mode in Container.DISPLAY_MODE_ASPECT_FIT..Container.DISPLAY_MODE_INTEGER_SCALING) {
            return mode
        }
        return when (getExtra("fullscreenStretched")) {
            "1" -> Container.DISPLAY_MODE_FULLSCREEN
            "0" -> Container.DISPLAY_MODE_ASPECT_FIT
            else -> container.displayMode
        }
    }

    fun setDisplayMode(value: Int) {
        putExtra("displayMode", value.toString())
        putExtra("fullscreenStretched", if (value == Container.DISPLAY_MODE_FULLSCREEN) "1" else "0")
    }

    fun getRendererPresentMode(): String =
        getExtra("rendererPresentMode").ifEmpty { container.rendererPresentMode }

    fun setRendererPresentMode(value: String?) = putExtra("rendererPresentMode", value ?: "fifo")

    fun getRendererSwapRB(): Boolean =
        getExtra("rendererSwapRB", null)?.let { it == "1" } ?: container.rendererSwapRB

    fun setRendererSwapRB(enabled: Boolean) = putExtra("rendererSwapRB", if (enabled) "1" else "0")

    fun getRendererDriverId(): String = getExtra("rendererDriverId", null) ?: container.rendererDriverId
    fun setRendererDriverId(value: String?) = putExtra("rendererDriverId", value.orEmpty())

    fun getRendererFilterMode(): Int {
        val value = getExtra("rendererFilterMode")
        return if (value.isEmpty()) container.rendererFilterMode else value.toIntOrNull() ?: 0
    }

    fun setRendererFilterMode(value: Int) = putExtra("rendererFilterMode", value.toString())

    companion object {
        private const val TAG = "Shortcut"
        private const val EXTRA_FIELDS_START = 5
        private val ICON_SIZES = intArrayOf(64, 48, 32, 16)

        internal fun storedExtras(text: String): LinkedHashMap<String, String> {
            val fields = NativeShortcut.parse(text)
            val extras = linkedMapOf<String, String>()
            for (index in EXTRA_FIELDS_START until fields.size step 2) {
                extras[fields[index]] = fields[index + 1]
            }
            return extras
        }

        internal fun renderExtras(text: String, extras: Map<String, String>): String =
            NativeShortcut.save(text, extras.flatMap { (key, value) -> listOf(key, value) }.toTypedArray())

        internal fun readForMove(container: Container, file: File): Shortcut {
            val text = readDesktop(file)
            if (text.isBlank()) throw IOException("Empty shortcut $file")
            return Shortcut(container, file, text)
        }

        private fun readDesktop(file: File): String =
            String(Files.readAllBytes(file.toPath()), Charsets.UTF_8)

        private fun pipelineCacheDir(owner: Container, shortcutFile: File): File? {
            if (!shortcutFile.name.endsWith(".desktop")) return null
            return try {
                val desktop = owner.desktopDir.canonicalFile
                if (desktop != shortcutFile.absoluteFile.parentFile?.canonicalFile) return null
                val key = UUID.nameUUIDFromBytes(shortcutFile.name.toByteArray(Charsets.UTF_8)).toString()
                owner.getWrapperPipelineCacheDir(key)
            } catch (e: IOException) {
                Log.w(TAG, "Could not resolve wrapper pipeline cache directory", e)
                null
            }
        }

        /** Captures the current environment for older shortcuts before the container changes. */
        @JvmStatic
        @Throws(IOException::class)
        fun snapshotExistingEnvironments(container: Container, environment: String) {
            synchronized(Shortcut::class.java) {
                val desktop = container.desktopDir
                if (!desktop.exists()) return
                val files = desktop.listFiles { _, name -> name.endsWith(".desktop") }
                    ?: throw IOException("Could not read the container's shortcuts")
                for (file in files) {
                    if (!file.isFile) continue
                    val text = readDesktop(file)
                    val snapshot = NativeShortcut.snapshotEnvironment(text, environment)
                    if (text != snapshot && !FileUtils.writeString(file, snapshot)) {
                        throw IOException("Could not save the environment for ${file.name}")
                    }
                }
            }
        }
    }
}
