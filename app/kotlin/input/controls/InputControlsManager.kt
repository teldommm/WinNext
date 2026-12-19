package input.controls

import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.util.JsonReader
import androidx.preference.PreferenceManager
import container.AppDefaults
import org.json.JSONException
import org.json.JSONObject
import platform.AppUtils
import storage.FileUtils
import storage.NativeFileIndex
import java.io.File
import java.io.IOException
import java.io.InputStream

class InputControlsManager(private val context: Context) {
    private var profiles = ArrayList<ControlsProfile>()
    private var maxProfileId = 0
    private var profilesLoaded = false

    fun getProfiles(): ArrayList<ControlsProfile> = getProfiles(false)

    fun getProfiles(ignoreTemplates: Boolean): ArrayList<ControlsProfile> {
        if (!profilesLoaded) loadProfiles(ignoreTemplates)
        return profiles
    }

    private fun copyAssetProfilesIfNeeded(profilesDir: File) {
        if (FileUtils.isEmpty(profilesDir)) {
            FileUtils.copy(context, ASSET_PROFILES, profilesDir)
            return
        }

        val preferences = PreferenceManager.getDefaultSharedPreferences(context)
        val version = AppUtils.getVersionCode(context)
        if (preferences.getInt("inputcontrols_app_version", 0) == version) return

        val files = NativeFileIndex.entries(profilesDir) ?: return
        val installed = files.mapNotNull { file ->
            val profile = loadProfile(context, file) ?: return@mapNotNull null
            (profile.id to profile.name) to file
        }.toMap()
        try {
            val assets = context.assets
            for (asset in assets.list(ASSET_PROFILES).orEmpty()) {
                val path = "$ASSET_PROFILES/$asset"
                val profile = loadProfile(context, assets.open(path)) ?: continue
                val target = installed[profile.id to profile.name] ?: continue
                if (!FileUtils.copy(context, path, target)) return
            }
            preferences.edit().putInt("inputcontrols_app_version", version).apply()
        } catch (_: IOException) {
            // Retry asset updates on the next load.
        }
    }

    fun loadProfiles(ignoreTemplates: Boolean) {
        val profilesDir = getProfilesDir(context)
        copyAssetProfilesIfNeeded(profilesDir)

        val loaded = ArrayList<ControlsProfile>()
        for (file in NativeFileIndex.entries(profilesDir).orEmpty()) {
            val profile = loadProfile(context, file) ?: continue
            maxProfileId = maxOf(maxProfileId, profile.id)
            if (!ignoreTemplates || !profile.isTemplate) loaded.add(profile)
        }
        rememberLastId()
        loaded.sort()
        profiles = loaded
        profilesLoaded = true
    }

    fun createProfile(name: String): ControlsProfile {
        val loaded = getProfiles()
        val profile = ControlsProfile(context, nextProfileId())
        profile.name = name
        profile.save()
        loaded.add(profile)
        return profile
    }

    fun duplicateProfile(source: ControlsProfile): ControlsProfile? {
        val loaded = getProfiles()
        val names = loaded.mapTo(HashSet()) { it.name }
        val name = generateSequence(1) { it + 1 }
            .map { "${source.name} ($it)" }
            .first { it !in names }

        return try {
            val data = JSONObject(FileUtils.readString(ControlsProfile.getProfileFile(context, source.id)))
            data.put("name", name)
            data.remove("template")
            val profile = storeProfile(data) ?: return null
            loaded.add(profile)
            profile
        } catch (_: JSONException) {
            null
        }
    }

    fun removeProfile(profile: ControlsProfile) {
        val file = ControlsProfile.getProfileFile(context, profile.id)
        if (file.isFile && file.delete()) getProfiles().remove(profile)
    }

    fun importProfile(data: JSONObject): ControlsProfile? {
        if (!data.has("id") || !data.has("name")) return null
        val loaded = getProfiles()
        return try {
            val profile = storeProfile(data) ?: return null
            val index = loaded.indexOfFirst { it.name == profile.name }
            if (index >= 0) loaded[index] = profile else loaded.add(profile)
            profile
        } catch (_: JSONException) {
            null
        }
    }

    private fun rememberLastId() {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        if (maxProfileId > prefs.getInt("lastControlsProfileId", 0)) {
            prefs.edit().putInt("lastControlsProfileId", maxProfileId).apply()
        }
    }

    private fun nextProfileId(): Int {
        // Never reuse a deleted profile ID still referenced by a game.
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        maxProfileId = maxOf(maxProfileId, prefs.getInt("lastControlsProfileId", 0))
        do {
            maxProfileId++
        } while (ControlsProfile.getProfileFile(context, maxProfileId).exists())
        rememberLastId()
        return maxProfileId
    }

    private fun storeProfile(data: JSONObject): ControlsProfile? {
        val id = nextProfileId()
        data.put("id", id)
        val json = data.toString()
        val profile = loadProfile(context, json.byteInputStream()) ?: return null
        val file = ControlsProfile.getProfileFile(context, id)
        return if (FileUtils.writeString(file, json)) profile else null
    }

    fun exportProfile(profile: ControlsProfile): File? {
        val destination = File(getExportDir(context), "${profile.name}.icp")
        FileUtils.copy(ControlsProfile.getProfileFile(context, profile.id), destination)
        MediaScannerConnection.scanFile(context, arrayOf(destination.absolutePath), null, null)
        return destination.takeIf { it.isFile }
    }

    fun getProfile(id: Int): ControlsProfile? = getProfiles().firstOrNull { it.id == id }

    companion object {
        private const val ASSET_PROFILES = "inputcontrols/profiles"

        @JvmStatic
        fun getProfilesDir(context: Context): File =
            File(context.filesDir, "profiles").apply { if (!isDirectory) mkdir() }

        @JvmStatic
        fun getExportDir(context: Context): File {
            val preferences = PreferenceManager.getDefaultSharedPreferences(context)
            val path = preferences.getString("winlator_path_uri", null)
                ?.let { FileUtils.getFilePathFromUri(context, Uri.parse(it)) }
            return File(path ?: AppDefaults.DEFAULT_USER_DATA_PATH, "profiles")
        }

        @JvmStatic
        fun loadProfile(context: Context, file: File): ControlsProfile? = try {
            loadProfile(context, file.inputStream())
        } catch (_: IOException) {
            null
        }

        @JvmStatic
        fun loadProfile(context: Context, stream: InputStream): ControlsProfile? = try {
            JsonReader(stream.reader(Charsets.UTF_8)).use { reader ->
                var id = 0
                var name: String? = null
                var cursorSpeed = Float.NaN
                var savedThemeColor = 0
                var savedFillColor = 0
                var savedAppearance = ControlAppearance.DEFAULT
                reader.beginObject()
                while (reader.hasNext()) {
                    when (reader.nextName()) {
                        "id" -> id = reader.nextInt()
                        "name" -> name = reader.nextString()
                        "cursorSpeed" -> cursorSpeed = reader.nextDouble().toFloat()
                        "themeColor" -> savedThemeColor = reader.nextInt()
                        "fillColor" -> savedFillColor = reader.nextInt()
                        "appearance" -> savedAppearance = ControlAppearance.read(reader)
                        else -> reader.skipValue()
                    }
                }
                reader.endObject()

                name?.let { profileName ->
                    ControlsProfile(context, id).apply {
                        this.name = profileName
                        setCursorSpeed(cursorSpeed)
                        this.themeColor = savedThemeColor
                        this.fillColor = savedFillColor
                        this.appearance = savedAppearance
                    }
                }
            }
        } catch (_: IOException) {
            null
        } catch (_: IllegalStateException) {
            null
        } catch (_: NumberFormatException) {
            null
        }
    }
}
