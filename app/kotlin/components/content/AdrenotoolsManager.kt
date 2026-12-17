package com.winlator.cmod.contents

import android.content.Context
import android.net.Uri
import android.util.Log
import com.winlator.cmod.R
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.core.GuestProcesses
import com.winlator.cmod.contentdialog.GraphicsDriverConfig
import com.winlator.cmod.core.AppDefaults
import com.winlator.cmod.core.DefaultVersion
import com.winlator.cmod.core.EnvVars
import com.winlator.cmod.core.FileUtils
import com.winlator.cmod.core.GPUInformation
import com.winlator.cmod.core.NativeFileIndex
import com.winlator.cmod.core.NativeZip
import com.winlator.cmod.core.OnExtractFileListener
import com.winlator.cmod.core.TarCompressorUtils
import com.winlator.cmod.core.VersionOrder
import com.winlator.cmod.xenvironment.ImageFs
import org.json.JSONException
import org.json.JSONObject
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption

class AdrenotoolsManager(private val context: Context) {
    private val contentDir = File(context.filesDir, "contents/adrenotools").apply {
        if (!exists()) mkdirs()
    }

    fun getAssetPath(id: String?): String = "graphics_driver/adrenotools-$id.tzst"

    fun getLibraryName(id: String?): String =
        if (id != null && isDriverId(id)) libraryIn(File(contentDir, id)) else ""

    fun getDriverName(id: String): String = metadataValue(id, "name")

    fun getDriverVersion(id: String): String = metadataValue(id, "driverVersion")

    private fun metadataValue(id: String, key: String): String = try {
        JSONObject(FileUtils.readString(File(File(contentDir, id), "meta.json"))).getString(key)
    } catch (_: JSONException) {
        ""
    }

    fun getDriverPath(id: String?): String = "${contentDir.absolutePath}/$id/"

    fun ensureDriverLibrary(id: String?): String = ensureDriverLibrary(id, null)

    private fun ensureDriverLibrary(id: String?, listener: OnExtractFileListener?): String {
        if (id == null || !isDriverId(id)) return ""
        synchronized(AdrenotoolsManager::class.java) {
            val directory = File(contentDir, id)
            val installed = libraryIn(directory)
            if (installed.isNotEmpty() || !isFromResources(id)) return installed

            var staging: File? = null
            try {
                staging = Files.createTempDirectory(contentDir.toPath(), ".restore-").toFile()
                if (!TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, context, getAssetPath(id), staging, listener)) {
                    return ""
                }
                val library = libraryIn(staging)
                if (library.isEmpty()) return ""
                GPUInformation.invalidateDriver(id)
                if (directory.exists() && !FileUtils.delete(directory)) return ""
                return if (staging.renameTo(directory)) library else ""
            } catch (e: IOException) {
                Log.w(TAG, "Could not restore driver $id", e)
                return ""
            } finally {
                if (staging?.exists() == true) FileUtils.delete(staging)
            }
        }
    }

    private class DriverReference(val file: File, val previous: ByteArray, val replacement: String)

    private fun replacementConfig(value: String?, id: String): String? {
        val config = value?.let(GraphicsDriverConfig::parseGraphicsDriverConfig) ?: return null
        if (config["version"] != id) return null
        config["version"] = DefaultVersion.WRAPPER
        return GraphicsDriverConfig.toGraphicsDriverConfig(config)
    }

    private fun driverReferences(id: String): List<DriverReference> = buildList {
        val home = File(ImageFs.find(context).rootDir, "home")
        if (!home.exists()) return@buildList
        val roots = home.listFiles() ?: throw IOException("Could not read the containers")
        val prefix = "${ImageFs.USER}-"
        for (root in roots) {
            if (!root.name.startsWith(prefix) || root.name.removePrefix(prefix).toIntOrNull() == null ||
                !Files.isDirectory(root.toPath(), LinkOption.NOFOLLOW_LINKS)) continue
            val file = File(root, ".container")
            if (!file.exists()) continue
            val previous = Files.readAllBytes(file.toPath())
            val data = JSONObject(previous.toString(Charsets.UTF_8))
            val config = replacementConfig(data.optString("graphicsDriverConfig"), id)
            val renderer = data.optString("rendererDriverId") == id
            if (config != null) data.put("graphicsDriverConfig", config)
            if (renderer) data.put("rendererDriverId", "system")
            if (config != null || renderer) add(DriverReference(file, previous, data.toString()))

            val desktop = File(root, ".wine/drive_c/users/${ImageFs.USER}/Desktop")
            if (!desktop.exists()) continue
            val shortcuts = desktop.listFiles { _, name -> name.endsWith(".desktop") }
                ?: throw IOException("Could not read the shortcuts for ${root.name}")
            for (shortcut in shortcuts) {
                if (!Files.isRegularFile(shortcut.toPath(), LinkOption.NOFOLLOW_LINKS)) continue
                val original = Files.readAllBytes(shortcut.toPath())
                val text = original.toString(Charsets.UTF_8)
                val extras = Shortcut.storedExtras(text)
                val guestConfig = replacementConfig(extras["graphicsDriverConfig"], id)
                val rendererMatch = extras["rendererDriverId"] == id
                if (guestConfig != null) extras["graphicsDriverConfig"] = guestConfig
                if (rendererMatch) extras["rendererDriverId"] = "system"
                if (guestConfig != null || rendererMatch) {
                    add(DriverReference(shortcut, original, Shortcut.renderExtras(text, extras)))
                }
            }
        }
    }

    @Throws(IOException::class)
    fun removeDriver(id: String) {
        if (!isDriverId(id) || isFromResources(id)) throw IOException("This driver cannot be removed")
        GuestProcesses.withContainerEdits(GuestProcesses.SHARED_RUNTIME) {
            synchronized(AdrenotoolsManager::class.java) {
                val directory = File(contentDir, id)
                if (!Files.isDirectory(directory.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                    throw IOException("The driver is no longer installed")
                }
                val trash = Files.createTempDirectory(contentDir.toPath(), ".removed-").toFile()
                val staged = File(trash, "driver")
                val applied = ArrayList<DriverReference>()
                try {
                    // Until publication, every old reference still has a working driver.
                    for (reference in driverReferences(id)) {
                        if (!FileUtils.writeString(reference.file, reference.replacement)) {
                            throw IOException("Could not update ${reference.file.name}")
                        }
                        applied.add(reference)
                    }
                    Files.move(directory.toPath(), staged.toPath(), StandardCopyOption.ATOMIC_MOVE)
                } catch (failure: Exception) {
                    val restored = applied.asReversed().map { FileUtils.write(it.file, it.previous) }.all { it }
                    FileUtils.delete(trash)
                    if (!restored) throw IOException("The driver remains installed, but some settings could not be restored", failure)
                    throw IOException(failure.message ?: "Could not remove the driver", failure)
                }
                GPUInformation.invalidateDriver(id)
                if (!FileUtils.delete(trash)) {
                    throw IOException("The driver was detached, but its files could not be completely deleted")
                }
            }
        } ?: throw IOException("Close the running container or wait for the current edit before removing a driver")
    }

    fun enumarateInstalledDrivers(): ArrayList<String> {
        val result = ArrayList<String>()
        for (file in NativeFileIndex.entries(contentDir).orEmpty()) {
            val id = file.name
            if (isDriverId(id) && !isFromResources(id) && libraryIn(file).isNotEmpty()) result.add(id)
        }
        return result
    }

    fun enumerateRendererDrivers(): ArrayList<String> {
        val result = LinkedHashSet<String>()
        val bundled = context.resources.getStringArray(R.array.wrapper_graphics_driver_version_entries)
        for (id in bundled) {
            if (!id.equals("System", ignoreCase = true) && isFromResources(id)) result.add(id)
        }

        val installed = enumarateInstalledDrivers()
        val labels = installed.associateWith { "${getDriverName(it)} ${getDriverVersion(it)}".trim { ch -> ch <= ' ' } }
        installed.sortWith { left, right ->
            val byLabel = VersionOrder.compareNatural(labels.getValue(right), labels.getValue(left))
            if (byLabel != 0) byLabel else left.compareTo(right)
        }
        result.addAll(installed)
        return ArrayList(result)
    }

    fun isFromResources(id: String?): Boolean = try {
        context.resources.assets.open(getAssetPath(id)).use {}
        true
    } catch (_: IOException) {
        false
    }

    fun extractDriverFromResources(id: String?, listener: OnExtractFileListener?): Boolean =
        ensureDriverLibrary(id, listener).isNotEmpty()

    fun installDriver(driverUri: Uri): String {
        var staging: File? = null
        try {
            staging = Files.createTempDirectory(contentDir.toPath(), ".import-").toFile().canonicalFile
            unpackDriver(driverUri, staging)
            val base = if (File(staging, "meta.json").isFile) staging else
                NativeFileIndex.entries(staging)?.singleOrNull()?.takeIf(File::isDirectory) ?: staging
            val metadata = readMetadata(base)
            val id = metadata.optString("name").trim { it <= ' ' }
            if (!isDriverId(id)) throw IOException("Invalid driver ID")
            val library = validatedLibrary(base, metadata)
            checkLibraryHeader(File(base, library))

            synchronized(AdrenotoolsManager::class.java) {
                val destination = File(contentDir, id)
                if (destination.exists() || isFromResources(id)) throw IOException("Driver already exists")
                if (!base.renameTo(destination)) throw IOException("Could not finalize driver installation")
                GPUInformation.invalidateDriver(id)
            }
            return id
        } catch (e: IOException) {
            Log.w(TAG, "Could not install driver", e)
        } catch (e: JSONException) {
            Log.w(TAG, "Could not install driver", e)
        } catch (e: SecurityException) {
            Log.w(TAG, "Could not install driver", e)
        } finally {
            if (staging?.exists() == true) FileUtils.delete(staging)
        }
        return ""
    }

    private fun unpackDriver(uri: Uri, staging: File) {
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException("Cannot open driver ZIP")
        input.use { NativeZip.unpack(it, staging, null) }
    }

    private fun checkLibraryHeader(library: File) {
        val header = ByteArray(20)
        DataInputStream(Files.newInputStream(library.toPath())).use { it.readFully(header) }
        if (header[0] != 0x7f.toByte() || header[1] != 'E'.code.toByte() || header[2] != 'L'.code.toByte() ||
            header[3] != 'F'.code.toByte() || header[4] != 2.toByte() || header[5] != 1.toByte() ||
            header[16] != 3.toByte() || header[17] != 0.toByte() ||
            header[18] != 183.toByte() || header[19] != 0.toByte()
        ) throw IOException("Driver is not an ARM64 shared library")
    }

    fun setDriverById(envVars: EnvVars, imageFs: ImageFs, id: String?): Boolean {
        val library = ensureDriverLibrary(id)
        if (library.isEmpty()) return false
        envVars.put("ADRENOTOOLS_DRIVER_PATH", getDriverPath(id))
        envVars.put("ADRENOTOOLS_HOOKS_PATH", imageFs.libDir)
        envVars.put("ADRENOTOOLS_DRIVER_NAME", library)
        val winlatorDir = File(AppDefaults.DEFAULT_WINLATOR_PATH)
        if (File(winlatorDir, "qgl_config.txt").exists()) {
            envVars.put("ADRENOTOOLS_REDIRECT_DIR", "${winlatorDir.absolutePath}/")
        }
        return true
    }

    companion object {
        private const val TAG = "AdrenotoolsManager"

        @JvmStatic
        fun isCustomDriver(id: String?): Boolean = !id.isNullOrEmpty() && !id.equals("System", ignoreCase = true)

        private fun isDriverId(id: String): Boolean =
            isCustomDriver(id) && !id.startsWith('.') && '/' !in id && '\\' !in id && '\u0000' !in id

        private fun readMetadata(directory: File): JSONObject {
            val manifest = File(directory, "meta.json")
            if (!manifest.isFile || manifest.length() > 64 * 1024) {
                throw IOException("Missing or oversized driver metadata")
            }
            return JSONObject(FileUtils.readString(manifest))
        }

        private fun validatedLibrary(directory: File, metadata: JSONObject): String {
            val name = metadata.optString("libraryName").trim { it <= ' ' }
            if (name.isEmpty() || name.startsWith('/') || '\\' in name || '\u0000' in name) {
                throw IOException("Invalid Vulkan library name")
            }
            val library = File(directory, name).canonicalFile
            if (!library.toPath().startsWith(directory.canonicalFile.toPath()) || !library.isFile || library.length() == 0L) {
                throw IOException("Vulkan library is missing or outside the driver directory")
            }
            return name
        }

        private fun libraryIn(directory: File): String = try {
            validatedLibrary(directory, readMetadata(directory))
        } catch (_: IOException) {
            ""
        } catch (_: JSONException) {
            ""
        }
    }
}
