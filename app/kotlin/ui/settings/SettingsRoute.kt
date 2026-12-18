package com.winlite.ui.settings

import com.winlite.storage.NativeFileIndex
import com.winlite.ui.uiStr
import android.net.Uri
import android.widget.Toast
import com.winlite.ui.toast.WinToast
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.preference.PreferenceManager
import com.winlite.R
import com.winlite.audio.midi.MidiManager
import com.winlite.container.AppDefaults
import com.winlite.runtime.TranslatorPresets
import com.winlite.steam.artwork.ArtworkRepository
import com.winlite.storage.FileUtils
import com.winlite.storage.network.RemoteSources
import com.winlite.ui.ThemedAlertHost
import com.winlite.ui.dialogs.PreloaderDialog
import com.winlite.ui.filemanager.FilePickerDialog
import com.winlite.ui.shell.MainActivity
import com.winlite.ui.theme.findActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import java.io.File
import java.io.FileNotFoundException
import kotlin.math.roundToInt

// Settings as a plain composable tab of MainShell (replaces SettingsFragment). Behaviour is the
// same; the differences are structural:
//  - File/folder pickers use the app's own picker (FilePickerDialog, plain java.io.File browsing)
//    instead of the system Storage Access Framework; a picked folder is stored as a file:// URI
//    under the same preference keys, which FileUtils.getFilePathFromUri resolves.
//  - The model is built off the main thread when the screen (re)appears; user-initiated changes
//    still rebuild synchronously so switches/sliders respond in the same frame.
//  - Refresh on resume matches the fragment's onResume (back from Components/Containers
//    activities, from a game, …); MainShell's re-show also refreshes.
//  - The static constants/helpers that other code used from SettingsFragment moved to
//    core/AppDefaults.java.

@Composable
fun SettingsRoute(shownSerial: Int) {
    val activity = LocalContext.current.findActivity() as AppCompatActivity
    val scope = rememberCoroutineScope()
    val state = remember { SettingsScreenState(activity, scope) }

    LifecycleResumeEffect(state) {
        state.reload()
        onPauseOrDispose { }
    }
    LaunchedEffect(shownSerial) {
        if (shownSerial > 0) state.reload()
    }

    val model = state.model
    if (model != null) {
        SettingsScreen(model, state)
    } else {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
    }
}

internal class SettingsScreenState(
    private val activity: AppCompatActivity,
    private val scope: CoroutineScope
) : SettingsCallbacks {

    private val preferences = PreferenceManager.getDefaultSharedPreferences(activity)
    private var reloadJob: Job? = null

    var model by mutableStateOf<SettingsModel?>(null)
        private set

    // ---------- Model ----------

    fun reload() {
        reloadJob?.cancel()
        reloadJob = scope.launch {
            model = withContext(Dispatchers.IO) { buildModel() }
        }
    }

    private fun rebuild() {
        reloadJob?.cancel()
        model = buildModel()
    }

    private fun buildModel(): SettingsModel {
        val box64Choices = TranslatorPresets.BOX64.list(activity).map { SettingChoice(it.id, it.name) }
        val fexChoices = TranslatorPresets.FEXCORE.list(activity).map { SettingChoice(it.id, it.name) }

        val soundFontChoices = ArrayList<SettingChoice>()
        soundFontChoices.add(SettingChoice(MidiManager.DEFAULT_SF2_FILE, MidiManager.DEFAULT_SF2_FILE))
        NativeFileIndex.regular(MidiManager.getSoundFontDir(activity))
            ?.sortedWith { left, right -> left.name.compareTo(right.name, ignoreCase = true) }
            ?.forEach { soundFontChoices.add(SettingChoice(it.name, it.name)) }

        val wineDebugOptions = ArrayList<String>()
        try {
            val channels = JSONArray(FileUtils.readString(activity, "wine_debug_channels.json"))
            for (i in 0 until channels.length()) {
                val channel = channels.optString(i, "").trim()
                if (channel.isNotEmpty()) wineDebugOptions.add(channel)
            }
        } catch (ignored: JSONException) {
        }
        if (wineDebugOptions.isEmpty()) {
            wineDebugOptions.addAll(AppDefaults.DEFAULT_WINE_DEBUG_CHANNELS.split(","))
        }

        return SettingsModel(
            box64Choices,
            preferences.getString("box64_preset", TranslatorPresets.COMPATIBILITY) ?: TranslatorPresets.COMPATIBILITY,
            fexChoices,
            preferences.getString("fexcore_preset", TranslatorPresets.COMPATIBILITY) ?: TranslatorPresets.COMPATIBILITY,
            soundFontChoices,
            resolveStoredPath("winlator_path_uri", AppDefaults.DEFAULT_USER_DATA_PATH),
            resolveStoredPath("shortcuts_export_path_uri", AppDefaults.DEFAULT_SHORTCUT_EXPORT_PATH),
            (preferences.getFloat("cursor_speed", 1.0f) * 100.0f).roundToInt(),
            preferences.getBoolean("cursor_lock", true),
            preferences.getBoolean("use_dri3", true),
            preferences.getBoolean("high_refresh_rate_mode", false),
            preferences.getBoolean("enable_file_provider", true),
            preferences.getBoolean("open_with_android_browser", false),
            preferences.getBoolean("share_android_clipboard", false),
            preferences.getBoolean("pause_resume_wine", true),
            preferences.getBoolean("auto_download_artwork", true),
            preferences.getBoolean("animated_artwork", true),
            preferences.getBoolean("remove_loading_bar_when_booting_games", false),
            preferences.getBoolean("enable_wine_debug", false),
            preferences.getString("wine_debug_channels", AppDefaults.DEFAULT_WINE_DEBUG_CHANNELS)
                ?: AppDefaults.DEFAULT_WINE_DEBUG_CHANNELS,
            preferences.getBoolean("enable_winlator_logs", false),
            preferences.getBoolean("enable_box64_logs", false),
            // On when the person turned it on, or when an override is already stored (an address set
            // before these settings moved here must not sit hidden behind an "off" switch).
            preferences.getBoolean("enable_custom_api_key", false) || RemoteSources.hasArtworkOverrides(activity),
            RemoteSources.steamGridApiKey(activity),
            RemoteSources.get(activity, RemoteSources.KEY_STEAMGRID, RemoteSources.DEFAULT_STEAMGRID),
            RemoteSources.get(activity, RemoteSources.KEY_GAMESDB_SEARCH, RemoteSources.DEFAULT_GAMESDB_SEARCH),
            RemoteSources.get(activity, RemoteSources.KEY_GAMESDB_CDN, RemoteSources.DEFAULT_GAMESDB_CDN),
            wineDebugOptions
        )
    }

    private fun resolveStoredPath(key: String, fallback: String): String {
        val stored = preferences.getString(key, null) ?: return fallback
        return FileUtils.getFilePathFromUri(activity, Uri.parse(stored)) ?: stored
    }

    // ---------- Pickers ----------

    // The picked file arrives as a file:// Uri, which the existing readers (ContentResolver streams,
    // FileUtils.getUriFileName) handle like any other.
    private fun pickDocument(title: String, extensions: List<String>, action: (Uri) -> Unit) {
        FilePickerDialog.show(activity, title, extensions, null) { file -> action(Uri.fromFile(file)) }
    }

    private fun pickTreeFor(preferenceKey: String) {
        val label = if (preferenceKey == "shortcuts_export_path_uri") uiStr(R.string.ui_shortcut_export_folder) else uiStr(R.string.ui_winlite_folder)
        val fallback = if (preferenceKey == "shortcuts_export_path_uri") AppDefaults.DEFAULT_SHORTCUT_EXPORT_PATH else AppDefaults.DEFAULT_USER_DATA_PATH
        // Open on the current folder, or the nearest existing parent when it was not created yet.
        var start: File? = File(resolveStoredPath(preferenceKey, fallback))
        while (start != null && !start.isDirectory) start = start.parentFile
        FilePickerDialog.showFolder(activity, label, start) { dir -> onTreePicked(preferenceKey, dir) }
    }

    private fun onTreePicked(key: String, dir: File) {
        // Stored as a file:// URI under the same key the SAF tree URI used; getFilePathFromUri turns
        // it back into the path. No persistable URI permission is involved any more.
        preferences.edit().putString(key, Uri.fromFile(dir).toString()).apply()
        rebuild()
        val label = if (key == "shortcuts_export_path_uri") uiStr(R.string.ui_shortcut_export_folder) else uiStr(R.string.ui_winlite_folder)
        val path = resolveStoredPath(key, "")
        WinToast.show(activity, if (path.isEmpty()) uiStr(R.string.ui_updated, label) else uiStr(R.string.ui_2, label, path), Toast.LENGTH_SHORT)
    }

    // ---------- Detail screens (MainShell detail stack) ----------

    override fun onOpenComponents() {
        (activity as? MainActivity)?.openComponentManager()
    }

    override fun onOpenFileManager() {
        (activity as? MainActivity)?.navigateToMainDestination(R.id.main_menu_file_manager)
    }

    override fun onOpenContainers() {
        (activity as? MainActivity)?.openContainersSettings()
    }

    // ---------- SettingsCallbacks ----------

    override fun onBox64PresetSelected(id: String) {
        preferences.edit().putString("box64_preset", id).apply()
        rebuild()
    }

    override fun onFexPresetSelected(id: String) {
        preferences.edit().putString("fexcore_preset", id).apply()
        rebuild()
    }

    override fun onInstallSoundFont() {
        pickDocument(uiStr(R.string.ui_select_soundfont), listOf("sf2")) { uri ->
            scope.launch {
                val dialog = PreloaderDialog(activity)
                dialog.show(R.string.installing_content)
                val result = try {
                    withContext(Dispatchers.IO) { MidiManager.installSF2File(activity, uri) }
                } finally {
                    dialog.close()
                }
                if (result < 0) {
                    WinToast.show(activity, uiStr(R.string.ui_soundfont_installed), Toast.LENGTH_SHORT)
                    rebuild()
                } else {
                    val message = when (result) {
                        MidiManager.ERROR_BADFORMAT -> uiStr(R.string.ui_bad_soundfont_format)
                        MidiManager.ERROR_EXIST -> uiStr(R.string.ui_soundfont_you_want_to_install_already_exi)
                        else -> uiStr(R.string.ui_soundfont_installation_failed)
                    }
                    ThemedAlertHost.info(activity, uiStr(R.string.ui_soundfont_install_failed), message)
                }
            }
        }
    }

    override fun onRemoveSoundFont(name: String) {
        if (MidiManager.DEFAULT_SF2_FILE == name) {
            WinToast.show(activity, R.string.cannot_remove_default_sound_font, Toast.LENGTH_SHORT)
            return
        }
        ThemedAlertHost.confirm(
            activity,
            uiStr(R.string.ui_remove_soundfont),
            uiStr(R.string.ui_do_you_want_to_remove_this_soundfont),
            uiStr(R.string.remove),
            {
                if (MidiManager.removeSF2File(activity, name)) {
                    WinToast.show(activity, R.string.sound_font_removed_success, Toast.LENGTH_SHORT)
                    rebuild()
                } else {
                    WinToast.show(activity, R.string.sound_font_removed_failed, Toast.LENGTH_SHORT)
                }
            },
            true
        )
    }

    override fun onChooseUserDataPath() = pickTreeFor("winlator_path_uri")

    override fun onChooseShortcutPath() = pickTreeFor("shortcuts_export_path_uri")

    override fun onBooleanChanged(key: String, value: Boolean) {
        val editor = preferences.edit().putBoolean(key, value)
        editor.apply()
        if ("enable_custom_api_key" == key && !value) {
            // Off means the defaults: the key and every artwork address go back to them.
            RemoteSources.resetArtwork(activity)
            ArtworkRepository.clearBlock()
        }
        if ("enable_file_provider" == key) {
            WinToast.show(activity, uiStr(R.string.ui_this_option_will_take_effect_at_the_next), Toast.LENGTH_SHORT)
        }
        rebuild()
    }

    override fun onCursorSpeedChanged(percent: Int) {
        val clamped = percent.coerceIn(10, 200)
        preferences.edit().putFloat("cursor_speed", clamped / 100.0f).apply()
        rebuild()
    }

    override fun onArtworkSourcesSaved(steamGridApiKey: String, steamGridUrl: String, gamesDbSearchUrl: String, gamesDbCdnUrl: String) {
        // The editor also saves as it leaves the screen; if the switch was just turned off (which put
        // the defaults back) that must not write the old edits over them.
        if (!preferences.getBoolean("enable_custom_api_key", false) && !RemoteSources.hasArtworkOverrides(activity)) return
        RemoteSources.set(activity, RemoteSources.KEY_STEAMGRID_API_KEY, steamGridApiKey, RemoteSources.DEFAULT_STEAMGRID_API_KEY)
        RemoteSources.set(activity, RemoteSources.KEY_STEAMGRID, steamGridUrl, RemoteSources.DEFAULT_STEAMGRID)
        RemoteSources.set(activity, RemoteSources.KEY_GAMESDB_SEARCH, gamesDbSearchUrl, RemoteSources.DEFAULT_GAMESDB_SEARCH)
        RemoteSources.set(activity, RemoteSources.KEY_GAMESDB_CDN, gamesDbCdnUrl, RemoteSources.DEFAULT_GAMESDB_CDN)
        // A key that was rejected (or a rate-limit pause) may be fixed now: try again right away.
        ArtworkRepository.clearBlock()
        rebuild()
    }

    override fun onWineDebugChannelsChanged(value: String) {
        val normalized = value.trim().replace(" ", "").ifEmpty { AppDefaults.DEFAULT_WINE_DEBUG_CHANNELS }
        preferences.edit().putString("wine_debug_channels", normalized).apply()
        rebuild()
    }

    override fun onReinstallImageFs() {
        val mainActivity = activity as? MainActivity ?: return
        SystemInstallation.install(mainActivity)
    }

    override fun onPresetAction(kind: String, id: String, action: String) {
        val translator = if (kind == "box64") TranslatorPresets.BOX64 else TranslatorPresets.FEXCORE
        when (action) {
            "add", "edit" -> {
                val presetId = if (action == "edit") id else null
                PresetEditorComposeDialog.showPreset(activity, translator, presetId) {
                    rebuild()
                    val message = if (presetId == null) R.string.ui_preset_added else R.string.ui_preset_saved
                    WinToast.show(activity, uiStr(message), Toast.LENGTH_SHORT)
                }
            }
            "duplicate" -> ThemedAlertHost.confirm(
                activity,
                uiStr(R.string.ui_clone_preset),
                uiStr(R.string.do_you_want_to_duplicate_this_preset),
                uiStr(R.string.ui_clone),
                {
                    translator.duplicate(activity, id)
                    rebuild()
                    WinToast.show(activity, uiStr(R.string.ui_preset_duplicated), Toast.LENGTH_SHORT)
                }
            )
            "remove" -> {
                if (!TranslatorPresets.isCustom(id)) {
                    WinToast.show(activity, uiStr(R.string.you_cannot_remove_this_preset), Toast.LENGTH_SHORT)
                    return
                }
                ThemedAlertHost.confirm(
                    activity,
                    uiStr(R.string.ui_remove_preset),
                    uiStr(R.string.do_you_want_to_remove_this_preset),
                    uiStr(R.string.remove),
                    {
                        translator.store(activity).remove(id)
                        val key = "${translator.prefix}_preset"
                        if (id == preferences.getString(key, "")) {
                            preferences.edit().putString(key, TranslatorPresets.COMPATIBILITY).apply()
                        }
                        rebuild()
                        WinToast.show(activity, uiStr(R.string.ui_preset_removed), Toast.LENGTH_SHORT)
                    },
                    true
                )
            }
            "import" -> pickDocument(uiStr(R.string.ui_select_preset_file), listOf("wbp")) { uri ->
                try {
                    val imported = activity.contentResolver.openInputStream(uri)?.use {
                        translator.store(activity).importPreset(it)
                    } == true
                    rebuild()
                    val message = if (imported) R.string.ui_preset_imported else R.string.ui_unable_to_import_preset
                    WinToast.show(activity, uiStr(message), Toast.LENGTH_SHORT)
                } catch (_: FileNotFoundException) {
                    WinToast.show(activity, uiStr(R.string.ui_unable_to_import_preset), Toast.LENGTH_SHORT)
                }
            }
            "export" -> {
                if (!TranslatorPresets.isCustom(id)) {
                    WinToast.show(activity, uiStr(R.string.ui_cannot_export_this_preset), Toast.LENGTH_SHORT)
                    return
                }
                val file = translator.store(activity).exportPreset(id)
                if (file != null) {
                    WinToast.show(activity, uiStr(R.string.ui_preset_exported, file.name, file.parent), Toast.LENGTH_LONG)
                } else {
                    WinToast.show(activity, uiStr(R.string.ui_failed_export_preset), Toast.LENGTH_SHORT)
                }
            }
        }
    }
}
