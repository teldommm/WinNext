package ui.inputcontrols

import android.content.Intent
import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.hardware.input.InputManager
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import input.InputPreferences
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleStartEffect
import app.resources.R
import input.controls.ControlsProfile
import input.controls.InputControlsManager
import input.gamepad.ExternalController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import storage.FileUtils
import storage.network.HttpUtils
import storage.network.RemoteSources
import container.ContainerManager
import input.controls.ProfileUsage
import ui.ThemedAlertHost
import ui.ThemedLoadingOverlayHost
import ui.filemanager.FilePickerDialog
import ui.theme.findActivity
import ui.toast.WinToast
import ui.uiStr
import java.io.File

// Input Controls as a plain composable tab of MainShell — the first screen moved off Fragments.
// Everything InputControlsFragment did lives in InputControlsScreenState below, with the same
// dialogs, toasts, activities and download flow. What changed besides the host:
//
//  - Profiles are (re)loaded off the main thread into a fresh InputControlsManager that is then
//    swapped in on the main thread. The fragment built a new manager (and re-read every
//    profile JSON) synchronously on every tab switch, right when the transition started.
//  - Importing a local profile uses the app's own file picker (FilePickerDialog, plain java.io.File
//    browsing) instead of the system Storage Access Framework picker.
//  - Refresh points are explicit: whenever the activity (re)starts — e.g. back from
//    ControlsEditorActivity / ExternalControllerBindingsActivity, same as the fragment's
//    onStart — and whenever MainShell re-shows the tab (shownSerial).

@Composable
fun InputControlsRoute(initialProfileId: Int, shownSerial: Int) {
    val activity = LocalContext.current.findActivity() as AppCompatActivity
    val scope = rememberCoroutineScope()
    var returnedId by remember { mutableStateOf<Int?>(null) }
    val editor = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val id = result.data?.getIntExtra("profile_id", -1) ?: -1
        if (result.resultCode == Activity.RESULT_OK && id > 0) returnedId = id
    }
    val state = remember { InputControlsScreenState(activity, initialProfileId, scope) { editor.launch(it) } }

    LaunchedEffect(returnedId) {
        returnedId?.let { state.reload(it) }
        returnedId = null
    }
    LifecycleStartEffect(state) {
        state.reload()
        val devices = activity.getSystemService(InputManager::class.java)
        val listener = object : InputManager.InputDeviceListener {
            override fun onInputDeviceAdded(deviceId: Int) = state.refreshDevices()
            override fun onInputDeviceRemoved(deviceId: Int) = state.refreshDevices()
            override fun onInputDeviceChanged(deviceId: Int) = state.refreshDevices()
        }
        devices?.registerInputDeviceListener(listener, null)
        onStopOrDispose { devices?.unregisterInputDeviceListener(listener) }
    }
    LaunchedEffect(shownSerial) {
        if (shownSerial > 0) state.reload()
    }

    val model = state.model
    if (model != null) {
        InputControlsScreen(model, state)
    } else {
        // First load is in flight (a few ms of disk IO off the main thread).
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
    }
}

internal class InputControlsScreenState(
    private val activity: AppCompatActivity,
    initialProfileId: Int,
    private val scope: CoroutineScope,
    private val openEditor: (Intent) -> Unit
) : InputControlsCallbacks {

    private var manager: InputControlsManager? = null
    private var currentProfile: ControlsProfile? = null
    private var visibleControllers: List<ExternalController> = emptyList()

    // Profile to select on the first load (from MainActivity's edit_input_controls intent).
    private val input = InputPreferences(activity)
    private var pendingProfileId: Int? = initialProfileId.takeIf {
        it > 0 || activity.intent.getBooleanExtra("edit_input_controls", false)
    }
    private var reloadJob: Job? = null

    var model by mutableStateOf<InputControlsModel?>(null)
        private set

    // ---------- Loading ----------

    fun reload(returnedProfile: Int? = null) {
        if (returnedProfile != null) pendingProfileId = returnedProfile
        val keepProfileId = pendingProfileId ?: currentProfile?.id ?: input.editorProfile
        reloadJob?.cancel()
        reloadJob = scope.launch {
            val fresh = withContext(Dispatchers.IO) {
                InputControlsManager(activity.applicationContext).also { it.getProfiles() }
            }
            manager = fresh
            currentProfile = if (keepProfileId > 0) fresh.getProfile(keepProfileId) else null
            pendingProfileId = null
            rebuild()
        }
    }

    fun refreshDevices() = rebuild()

    private fun rebuild() {
        val manager = manager ?: return
        val profileItems = manager.getProfiles().map { InputProfileItem(it.id, it.name, it.isTemplate) }

        visibleControllers = collectVisibleControllers()
        val controllerItems = visibleControllers.mapIndexed { index, controller ->
            InputControllerItem(
                index,
                controller.name,
                controller.controllerBindingCount,
                controller.isConnected,
                ExternalController.isBlocked(controller.id)
            )
        }

        val selected = currentProfile?.takeUnless { it.isTemplate }?.id ?: 0
        if (activity.intent.getBooleanExtra("edit_input_controls", false)) {
            activity.setResult(Activity.RESULT_OK, Intent().putExtra("profile_id", selected))
        } else if (currentProfile?.isTemplate != true && input.editorProfile != selected) {
            input.editorProfile = selected
        }
        model = InputControlsModel(
            profileItems,
            currentProfile?.id ?: 0,
            controllerItems,
            input.opacity
        )
    }

    private fun collectVisibleControllers(): List<ExternalController> {
        val controllers = ArrayList(currentProfile?.loadControllers().orEmpty().distinct())
        for (connected in ExternalController.getControllers(true)) {
            if (!controllers.contains(connected)) controllers.add(connected)
        }
        return controllers
    }

    // ---------- InputControlsCallbacks ----------

    override fun onOpacityChanged(percent: Int) {
        input.opacity = percent
        rebuild()
    }

    override fun onProfileSelected(profileId: Int) {
        val manager = manager ?: return
        currentProfile = if (profileId > 0) manager.getProfile(profileId) else null
        rebuild()
    }

    override fun onAddProfile() {
        ThemedAlertHost.prompt(activity, uiStr(R.string.ui_profile_name), "", uiStr(R.string.ui_add_2)) { name ->
            val trimmed = name.trim()
            val manager = manager
            if (trimmed.isEmpty() || manager == null) return@prompt
            currentProfile = manager.createProfile(trimmed) ?: return@prompt profileError()
            rebuild()
            WinToast.show(activity, uiStr(R.string.ui_profile_created, trimmed), Toast.LENGTH_SHORT)
        }
    }

    override fun onEditProfile() {
        val profile = requireProfile() ?: return
        ThemedAlertHost.prompt(activity, uiStr(R.string.ui_profile_name), profile.name, uiStr(R.string.ui_save)) { name ->
            val trimmed = name.trim()
            if (trimmed.isEmpty()) return@prompt
            val old = profile.name
            profile.name = trimmed
            if (!profile.save()) {
                profile.name = old
                return@prompt profileError()
            }
            rebuild()
            WinToast.show(activity, uiStr(R.string.ui_profile_renamed_to, trimmed), Toast.LENGTH_SHORT)
        }
    }

    override fun onDuplicateProfile() {
        val profile = requireProfile() ?: return
        ThemedAlertHost.confirm(
            activity,
            uiStr(R.string.ui_duplicate_profile_2),
            uiStr(R.string.ui_do_you_want_to_duplicate_this_profile),
            uiStr(R.string.duplicate),
            {
                val manager = manager ?: return@confirm
                currentProfile = manager.duplicateProfile(profile) ?: return@confirm profileError()
                rebuild()
                WinToast.show(activity, uiStr(R.string.ui_profile_duplicated), Toast.LENGTH_SHORT)
            }
        )
    }

    private fun profileError() = WinToast.show(activity, "Could not save the profile.")

    override fun onRemoveProfile() {
        val profile = requireProfile() ?: return
        val context = activity.applicationContext
        scope.launch {
            val usage = withContext(Dispatchers.IO) {
                runCatching { ProfileUsage.read(ContainerManager(context), profile.id) }.getOrNull()
            } ?: return@launch WinToast.show(activity, "Could not check profile usage.")
            if (currentProfile?.id != profile.id || activity.isFinishing) return@launch
            fun remove() {
                scope.launch {
                    val deleted = withContext(Dispatchers.IO) {
                        runCatching { usage.clearAndDelete(context, profile.id) }.getOrDefault(false)
                    }
                    if (deleted) {
                        if (currentProfile?.id == profile.id) { currentProfile = null; input.editorProfile = 0 }
                        WinToast.show(activity, uiStr(R.string.ui_profile_removed, profile.name))
                    } else {
                        WinToast.show(activity, "Profile kept. Check assignments and close any running games before retrying.")
                    }
                    reload()
                }
            }
            val warning = buildString {
                append("Delete ${profile.name}?")
                if (usage.games.isNotEmpty()) append("\n\nGames assigned directly to this profile (${usage.games.size}) will use their container settings.")
                if (usage.containers.isNotEmpty()) append("\n\nContainers using this profile (${usage.containers.size}) will turn off touch controls for all games that inherit it.")
            }
            ThemedAlertHost.confirm(activity, uiStr(R.string.ui_remove_profile_2),
                warning, uiStr(R.string.remove), { remove() }, true)
        }
    }

    override fun onImportProfile() {
        ThemedAlertHost.actions(
            activity,
            uiStr(R.string.ui_import_profile),
            listOf(
                ThemedAlertHost.ActionItem(uiStr(R.string.ui_open_local_profile), { showProfilePicker() }),
                ThemedAlertHost.ActionItem(uiStr(R.string.ui_download_profiles), { downloadProfileList() })
            )
        )
    }

    override fun onExportProfile() {
        val profile = requireProfile() ?: return
        val exportedFile = manager?.exportProfile(profile) ?: return WinToast.show(activity, "Could not export the profile.")
        WinToast.show(activity, uiStr(R.string.ui_profile_exported_to) + exportedFile.path, Toast.LENGTH_LONG)
    }

    override fun onOpenEditor() {
        val profile = requireProfile() ?: return
        val intent = Intent(activity, ControlsEditorActivity::class.java)
        intent.putExtra("profile_id", profile.id)
        openEditor(intent)
        @Suppress("DEPRECATION")
        activity.overridePendingTransition(R.anim.shared_axis_enter, R.anim.shared_axis_exit)
    }

    override fun onOpenController(index: Int) {
        val profile = requireProfile() ?: return
        if (profile.isTemplate) return WinToast.show(activity, "Duplicate the template before editing bindings.")
        val controller = visibleControllers.getOrNull(index) ?: return
        if (ExternalController.isBlocked(controller.id)) return
        val intent = Intent(activity, ExternalControllerBindingsActivity::class.java)
        intent.putExtra("profile_id", profile.id)
        intent.putExtra("controller_id", controller.id)
        activity.startActivity(intent)
        @Suppress("DEPRECATION")
        activity.overridePendingTransition(R.anim.shared_axis_enter, R.anim.shared_axis_exit)
    }

    override fun onToggleControllerBlocked(index: Int) {
        val controller = visibleControllers.getOrNull(index) ?: return
        ExternalController.setBlocked(controller.id, !ExternalController.isBlocked(controller.id))
        rebuild()
    }

    override fun onRemoveController(index: Int) {
        val profile = currentProfile?.takeUnless { it.isTemplate } ?: return
        val controller = visibleControllers.getOrNull(index) ?: return
        ThemedAlertHost.confirm(
            activity,
            uiStr(R.string.ui_remove_controller_2),
            uiStr(R.string.ui_do_you_want_to_remove_this_controller),
            uiStr(R.string.remove),
            {
                profile.removeController(controller)
                if (!profile.save()) {
                    reload()
                    return@confirm profileError()
                }
                rebuild()
                WinToast.show(activity, uiStr(R.string.ui_controller_removed), Toast.LENGTH_SHORT)
            },
            true
        )
    }

    // ---------- Import / download ----------

    // Opens the in-app picker on the folder exported profiles are written to (so a profile exported
    // earlier is one tap away), listing .icp files.
    private fun showProfilePicker() {
        FilePickerDialog.show(
            activity,
            uiStr(R.string.ui_select_profile_file),
            listOf("icp"),
            InputControlsManager.getExportDir(activity)
        ) { file -> importProfileFrom(file) }
    }

    fun importProfileFrom(file: File) {
        scope.launch {
            // A profile is a small JSON file; the read still stays off the main thread.
            val json = withContext(Dispatchers.IO) {
                try {
                    if (!file.isFile || file.length() > MAX_PROFILE_BYTES) null
                    else JSONObject(FileUtils.readString(file))
                } catch (e: Exception) {
                    null
                }
            }
            val manager = manager
            // importProfile returns null when the JSON has no "id"/"name", i.e. it is not a profile.
            val imported = if (json != null && manager != null) manager.importProfile(json) else null
            if (imported != null) {
                currentProfile = imported
                rebuild()
                WinToast.show(activity, uiStr(R.string.ui_profile_imported), Toast.LENGTH_SHORT)
            } else {
                WinToast.show(activity, uiStr(R.string.ui_unable_to_import_profile), Toast.LENGTH_SHORT)
            }
        }
    }

    private fun downloadProfileList() {
        scope.launch {
            val loadingOverlay = ThemedLoadingOverlayHost.show(activity, activity.getString(R.string.loading))
            val content = try {
                withContext(Dispatchers.IO) {
                    HttpUtils.download(RemoteSources.inputControlsUrl(activity, "index.txt"))
                }
            } finally {
                ThemedLoadingOverlayHost.dismiss(loadingOverlay)
            }
            if (content == null) {
                WinToast.show(activity, uiStr(R.string.ui_unable_to_load_profile_list), Toast.LENGTH_SHORT)
                return@launch
            }
            val items = content.split("\n")
            ThemedAlertHost.multiChoice(activity, uiStr(R.string.ui_import_profile), items, uiStr(R.string.ui_download_2), { positions ->
                if (positions.isNotEmpty()) {
                    ThemedAlertHost.confirm(
                        activity,
                        uiStr(R.string.ui_download_profiles_2),
                        uiStr(R.string.ui_do_you_want_to_download_the_selected_prof),
                        uiStr(R.string.ui_download_2),
                        { downloadSelectedProfiles(items, positions) }
                    )
                }
            })
        }
    }

    private fun downloadSelectedProfiles(items: List<String>, positions: List<Int>) {
        val manager = manager ?: return
        scope.launch {
            val overlay = ThemedLoadingOverlayHost.show(activity, activity.getString(R.string.downloading_file))
            currentProfile = null
            val imported = try {
                withContext(Dispatchers.IO) {
                    positions.count { position ->
                        ensureActive()
                        val text = HttpUtils.download(RemoteSources.inputControlsUrl(activity, items[position]))
                        ensureActive()
                        try {
                            if (text == null) false
                            else {
                                manager.importProfile(JSONObject(text)) != null
                            }
                        } catch (_: JSONException) {
                            false
                        }
                    }
                }
            } finally {
                ThemedLoadingOverlayHost.dismiss(overlay)
            }
            rebuild()
            val failed = positions.size - imported
            when {
                imported == 0 -> WinToast.show(activity, uiStr(R.string.ui_unable_to_download_profiles), Toast.LENGTH_LONG)
                failed > 0 -> WinToast.show(
                    activity,
                    uiStr(R.string.ui_downloaded_of_profiles_failed, imported, positions.size, failed),
                    Toast.LENGTH_LONG
                )
                imported == 1 -> WinToast.show(activity, uiStr(R.string.ui_profile_downloaded), Toast.LENGTH_SHORT)
                else -> WinToast.show(activity, uiStr(R.string.ui_profiles_downloaded, imported), Toast.LENGTH_SHORT)
            }
        }
    }

    private fun requireProfile(): ControlsProfile? {
        val profile = currentProfile
        if (profile == null) WinToast.show(activity, uiStr(R.string.ui_no_profile_selected), Toast.LENGTH_SHORT)
        return profile
    }

    private companion object {
        // Real profiles are a few KB; anything this large is not one.
        const val MAX_PROFILE_BYTES = 8L * 1024 * 1024
    }
}
