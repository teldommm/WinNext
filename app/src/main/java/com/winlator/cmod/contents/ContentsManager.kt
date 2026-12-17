package com.winlator.cmod.contents

import android.content.Context
import android.net.Uri
import android.util.Log
import com.winlator.cmod.contents.ContentProfile.ContentType
import com.winlator.cmod.core.Downloader
import com.winlator.cmod.core.FileUtils
import com.winlator.cmod.core.NativeFileIndex
import com.winlator.cmod.core.TarCompressorUtils
import com.winlator.cmod.xenvironment.ImageFs
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption

class ContentsManager(private val context: Context) {
    private val preferences = context.getSharedPreferences("contents_manager_prefs", Context.MODE_PRIVATE)
    private val imageFs = ImageFs.find(context)
    private val pathTemplates = mapOf(
        "\${libdir}" to imageFs.libDir.path,
        "\${system32}" to "${imageFs.wineprefix}/drive_c/windows/system32",
        "\${syswow64}" to "${imageFs.wineprefix}/drive_c/windows/syswow64",
        "\${bindir}" to imageFs.binDir.path,
        "\${sharedir}" to imageFs.shareDir.path,
    )

    @Volatile private var profiles: Map<ContentType, List<ContentProfile>> = emptyMap()
    @Volatile private var remoteProfiles: List<ContentProfile> = emptyList()

    enum class InstallFailedReason {
        ERROR_BADTAR,
        ERROR_NOPROFILE,
        ERROR_BADPROFILE,
        ERROR_MISSINGFILES,
        ERROR_UNTRUSTPROFILE,
        ERROR_UNKNOWN,
    }

    class InstallFailure internal constructor(
        val reason: InstallFailedReason,
        val duringValidation: Boolean,
        cause: IOException? = null,
    ) : IOException(reason.name, cause)

    fun rememberRemoteInstall(remote: ContentProfile?, installed: ContentProfile?) {
        if (remote?.type == null || installed?.type == null) return
        synchronized(installLock) {
            preferences.edit().putString(remoteInstallKey(remote), getEntryName(installed)).apply()
        }
    }

    fun getRememberedInstall(remote: ContentProfile?): String? = remote?.takeIf { it.type != null }?.let {
        preferences.getString(remoteInstallKey(it), null)
    }

    private fun forgetRemoteInstalls(entryName: String) {
        val keys = preferences.all.filter { (key, value) ->
            key.startsWith(REMOTE_INSTALL_PREFIX) && value == entryName
        }.keys
        if (keys.isNotEmpty()) preferences.edit().apply { keys.forEach(::remove) }.apply()
    }

    fun setRemoteProfiles(json: String) {
        val catalog = try {
            JSONArray(json)
        } catch (error: JSONException) {
            Log.w(TAG, "Invalid component catalog", error)
            return
        }
        publishCatalog(catalog)
    }

    @Synchronized
    private fun publishCatalog(catalog: JSONArray) {
        remoteProfiles = (0 until catalog.length()).mapNotNull { index ->
            try {
                val item = catalog.getJSONObject(index)
                val type = ContentType.getTypeByName(item.getString("type")) ?: return@mapNotNull null
                ContentProfile().apply {
                    remoteUrl = item.getString("remoteUrl")
                    this.type = type
                    verName = item.getString("verName")
                    verCode = item.getInt("verCode")
                    remoteSha256 = item.optString("sha256", "").trim().takeIf(String::isNotEmpty)
                    remoteRecommended = item.optBoolean("recommended", false)
                }
            } catch (error: JSONException) {
                Log.w(TAG, "Invalid component catalog entry at index $index", error)
                null
            }
        }
        syncContents()
    }

    fun isRecommendedInCatalog(type: ContentType?, verName: String?): Boolean =
        verName != null && remoteProfiles.any {
            it.remoteRecommended && it.type == type && it.verName == verName
        }

    @Throws(Downloader.DownloadException::class)
    fun loadRemoteProfiles(url: String?) {
        val json = Downloader.fetchText(url, CATALOG_MAX_BYTES)
        val catalog = try {
            JSONArray(json)
        } catch (_: JSONException) {
            throw Downloader.DownloadException(Downloader.Reason.BAD_RESPONSE, "The component list is not valid JSON")
        }
        publishCatalog(catalog)
    }

    @Synchronized
    fun syncContents() {
        val remotes = remoteProfiles
        profiles = ContentType.entries.associateWith { type ->
            val folders = NativeFileIndex.profiles(getContentTypeDir(context, type), PROFILE_NAME).orEmpty()
            val entries = folders.mapNotNull { folder ->
                readProfile(File(folder, PROFILE_NAME))?.takeIf {
                    it.type == type && folder.name == installFolderName(it)
                } ?: run {
                    Log.w(TAG, "Invalid local profile at $folder")
                    null
                }
            }.toMutableList()
            val releases = entries.mapTo(HashSet()) { it.verName to it.verCode }
            for (remote in remotes) {
                if (remote.type == type && releases.add(remote.verName to remote.verCode)) entries.add(remote)
            }
            entries.toList()
        }
    }

    /**
     * Extract and validate in a directory owned by this invocation. Only publication is serialized
     * across managers, so simultaneous downloads and extraction never share a staging tree.
     */
    @Throws(InstallFailure::class)
    fun installArchive(
        uri: Uri,
        progress: TarCompressorUtils.OnExtractProgressListener,
        onValidated: (ContentProfile) -> Unit,
    ): ContentProfile {
        val staging = try {
            val parent = Files.createDirectories(File(getContentDir(context), ".staging").toPath())
            Files.createTempDirectory(parent, "component-").toFile()
        } catch (error: IOException) {
            throw InstallFailure(InstallFailedReason.ERROR_UNKNOWN, duringValidation = false, cause = error)
        }

        try {
            val extracted = TarCompressorUtils.extract(TarCompressorUtils.Type.XZ, context, uri, staging, null, progress) ||
                (FileUtils.clear(staging) &&
                    TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, context, uri, staging, null, progress))
            if (!extracted) throw InstallFailure(InstallFailedReason.ERROR_BADTAR, duringValidation = true)
            val profile = validateArchive(staging)
            onValidated(profile)
            val installed = synchronized(installLock) { publishArchive(staging, profile) }
            syncContents()
            return installed
        } finally {
            if (staging.exists() && !FileUtils.delete(staging)) Log.w(TAG, "Could not remove staging directory $staging")
        }
    }

    private fun validateArchive(staging: File): ContentProfile {
        val profileFile = File(staging, PROFILE_NAME)
        if (!profileFile.isFile) throw InstallFailure(InstallFailedReason.ERROR_NOPROFILE, duringValidation = true)
        val profile = readProfile(profileFile)
            ?: throw InstallFailure(InstallFailedReason.ERROR_BADPROFILE, duringValidation = true)
        for (entry in profile.fileList.orEmpty()) {
            if (resolveContentSource(staging, entry?.source) == null) {
                throw InstallFailure(InstallFailedReason.ERROR_MISSINGFILES, duringValidation = true)
            }
            if (resolveTarget(entry?.target) == null) {
                throw InstallFailure(InstallFailedReason.ERROR_UNTRUSTPROFILE, duringValidation = true)
            }
        }
        if (profile.type.isWineRuntime()) {
            if (resolveInside(staging, profile.wineBinPath)?.isDirectory != true ||
                resolveInside(staging, profile.wineLibPath)?.isDirectory != true ||
                resolveContentSource(staging, profile.winePrefixPack) == null
            ) {
                throw InstallFailure(InstallFailedReason.ERROR_MISSINGFILES, duringValidation = true)
            }
        }
        return profile
    }

    private fun publishArchive(staging: File, profile: ContentProfile): ContentProfile {
        val destination = getInstallDir(context, profile)
        try {
            val installed = readProfile(File(destination, PROFILE_NAME))
            if (installed != null && getEntryName(installed) == getEntryName(profile)) return installed

            Files.createDirectories(checkNotNull(destination.parentFile).toPath())
            if (destination.exists() && !FileUtils.delete(destination)) {
                throw IOException("Could not clear incomplete component at $destination")
            }
            Files.move(staging.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE)
            return profile
        } catch (error: IOException) {
            throw InstallFailure(InstallFailedReason.ERROR_UNKNOWN, duringValidation = false, cause = error)
        }
    }

    fun readProfile(file: File): ContentProfile? {
        return try {
            val json = JSONObject(FileUtils.readString(file))
            val type = ContentType.getTypeByName(json.getString(ContentProfile.MARK_TYPE)) ?: return null
            val version = json.getString(ContentProfile.MARK_VERSION_NAME)
            if (!isVersionName(version)) return null
            ContentProfile().apply {
                this.type = type
                verName = version
                verCode = json.getInt(ContentProfile.MARK_VERSION_CODE)
                desc = json.getString(ContentProfile.MARK_DESC)
                val files = json.getJSONArray(ContentProfile.MARK_FILE_LIST)
                fileList = List(files.length()) { index ->
                    val entry = files.getJSONObject(index)
                    ContentProfile.ContentFile().apply {
                        source = entry.getString(ContentProfile.MARK_FILE_SOURCE)
                        target = entry.getString(ContentProfile.MARK_FILE_TARGET)
                    }
                }
                if (type.isWineRuntime()) {
                    val wine = json.getJSONObject(ContentProfile.MARK_WINE)
                    wineLibPath = wine.getString(ContentProfile.MARK_WINE_LIBPATH)
                    wineBinPath = wine.getString(ContentProfile.MARK_WINE_BINPATH)
                    winePrefixPack = wine.getString(ContentProfile.MARK_WINE_PREFIX_PACK)
                }
            }
        } catch (_: JSONException) {
            null
        }
    }

    fun getProfiles(type: ContentType?): List<ContentProfile>? = profiles[type]

    fun getInstalledProfiles(type: ContentType?): List<ContentProfile> =
        getProfiles(type).orEmpty().filter { it.remoteUrl == null }

    fun removeContent(profile: ContentProfile): Boolean {
        if (profile.type == null || !isVersionName(profile.verName)) return false
        val removed = synchronized(installLock) {
            val folder = getInstallDir(context, profile)
            val installed = readProfile(File(folder, PROFILE_NAME)) ?: return@synchronized false
            if (getEntryName(installed) != getEntryName(profile) || !FileUtils.delete(folder) ||
                !Files.notExists(folder.toPath(), NOFOLLOW_LINKS)
            ) return@synchronized false
            forgetRemoteInstalls(getEntryName(profile))
            true
        }
        syncContents()
        return removed
    }

    fun getProfileByEntryName(entryName: String?): ContentProfile? {
        if (entryName.isNullOrEmpty()) return null
        val delimiter = entryName.indexOf('-')
        if (delimiter <= 0 || delimiter == entryName.lastIndex) return null
        val type = ContentType.getTypeByName(entryName.substring(0, delimiter)) ?: return null
        val entries = getProfiles(type).orEmpty()
        entries.firstOrNull { getEntryName(it) == entryName }?.let { return it }
        if (type.isWineRuntime()) return null
        val version = entryName.substring(delimiter + 1)
        return entries.filter { it.remoteUrl == null && it.verName == version }.maxByOrNull { it.verCode }
    }

    fun isContentApplied(profile: ContentProfile): Boolean {
        if (profile.type.isWineRuntime()) return true
        if (profile.type == null || !isVersionName(profile.verName)) return false
        val directory = getInstallDir(context, profile)
        val files = profile.fileList ?: return false
        return files.all { entry ->
            val source = resolveContentSource(directory, entry?.source)
            val target = resolveTarget(entry?.target)
            source != null && target?.isFile == true && !Files.isSymbolicLink(target.toPath()) &&
                source.length() == target.length()
        }
    }

    fun applyContent(profile: ContentProfile): Boolean = synchronized(installLock) {
        val type = profile.type ?: return@synchronized false
        if (type.isWineRuntime()) return@synchronized true
        if (!isVersionName(profile.verName)) return@synchronized false
        val directory = getInstallDir(context, profile)
        val files = profile.fileList ?: return@synchronized false
        val placements = files.map { entry ->
            val source = resolveContentSource(directory, entry?.source)
            val target = resolveTarget(entry?.target)
            if (source == null || target == null || target.isDirectory) {
                Log.e(TAG, "Missing or invalid component file: ${entry?.source}")
                return@synchronized false
            }
            source to target
        }
        for ((source, target) in placements) {
            val copied = if (type == ContentType.CONTENT_TYPE_BOX64) {
                FileUtils.copyWithMode(source, target, BOX64_MODE)
            } else {
                FileUtils.copy(source, target)
            }
            if (!copied || !target.isFile || source.length() != target.length()) {
                Log.e(TAG, "Could not apply component file: $source -> $target")
                return@synchronized false
            }
        }
        true
    }

    private fun resolveInside(root: File, relative: String?): File? {
        if (relative.isNullOrEmpty() || File(relative).isAbsolute) return null
        return try {
            val base = root.canonicalFile.toPath()
            val file = File(root, relative).canonicalFile
            file.takeIf { it.toPath().startsWith(base) }
        } catch (_: IOException) {
            null
        }
    }

    private fun resolveContentSource(root: File, relative: String?): File? =
        resolveInside(root, relative)?.takeIf(File::isFile)

    private fun resolveTarget(target: String?): File? {
        if (target.isNullOrEmpty()) return null
        val path = pathTemplates.entries.fold(target) { value, (key, directory) -> value.replace(key, directory) }
        return try {
            val raw = File(path).absoluteFile.toPath().normalize()
            val root = imageFs.rootDir.absoluteFile.toPath().normalize()
            val canonicalRoot = imageFs.rootDir.canonicalFile.toPath()
            val realParent = raw.parent?.toFile()?.canonicalFile?.toPath() ?: return null
            val destination = realParent.resolve(raw.fileName)
            destination.toFile().takeIf {
                raw != root && raw.startsWith(root) && path.indexOf("dosdevices") < 0 &&
                    destination.startsWith(canonicalRoot) && destination != canonicalRoot
            }
        } catch (_: IOException) {
            null
        }
    }

    companion object {
        const val PROFILE_NAME = "profile.json"
        private const val TAG = "ContentsManager"
        private const val REMOTE_INSTALL_PREFIX = "remote_install|"
        private const val CATALOG_MAX_BYTES = 2 * 1024 * 1024
        private const val BOX64_MODE = 0x1f9 // 0771
        private val installLock = Any()

        @JvmStatic
        fun getEntryName(profile: ContentProfile): String =
            "${requireNotNull(profile.type)}-${profile.verName}-${profile.verCode}"

        @JvmStatic
        fun getContentDir(context: Context): File = File(context.filesDir, "contents")

        @JvmStatic
        fun getContentTypeDir(context: Context, type: ContentType): File = File(getContentDir(context), type.toString())

        @JvmStatic
        fun getInstallDir(context: Context, profile: ContentProfile): File {
            require(isVersionName(profile.verName)) { "Invalid component version name" }
            return File(getContentTypeDir(context, requireNotNull(profile.type)), installFolderName(profile))
        }

        private fun remoteInstallKey(profile: ContentProfile): String =
            "$REMOTE_INSTALL_PREFIX${profile.type}|${profile.verName}|${profile.verCode}"

        private fun installFolderName(profile: ContentProfile): String = "${profile.verName}-${profile.verCode}"

        private fun isVersionName(name: String?): Boolean =
            !name.isNullOrEmpty() && name.none { it == '/' || it == '\\' || it == '\u0000' }

        private fun ContentType?.isWineRuntime(): Boolean =
            this == ContentType.CONTENT_TYPE_WINE || this == ContentType.CONTENT_TYPE_PROTON
    }
}
