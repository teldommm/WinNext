package ui.onboarding

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import app.resources.R
import components.ContentsSource
import components.ProtonPackageManager
import components.content.ContentProfile
import components.content.ContentsManager
import container.Container
import container.ContainerManager
import graphics.OpenGLDriverDefaults
import org.json.JSONObject
import platform.AppUtils
import platform.DefaultVersion
import runtime.RuntimeSelection
import runtime.TranslatorPresets
import runtime.wine.WineInfo
import runtime.wine.WineRuntimeGuard
import ui.UiStrings
import ui.filemanager.FilePickerDialog
import ui.settings.ComponentCatalogController
import ui.shell.MainActivity
import ui.toast.WinToast

class OnboardingActivity : AppCompatActivity(), ComponentCatalogController.Host {
    private val controller = ComponentCatalogController(this)
    private lateinit var preferences: SharedPreferences
    private lateinit var contentsManager: ContentsManager
    private var componentManagerMode = false
    private var completingOnboarding = false
    private var selectedInitialWine: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppUtils.applyOrientationMode(this)

        componentManagerMode = intent.getBooleanExtra(EXTRA_COMPONENT_MANAGER, false)
        val autoInstallType = intent.getStringExtra(EXTRA_AUTO_INSTALL_TYPE)
        val autoInstallVersion = intent.getStringExtra(EXTRA_AUTO_INSTALL_VERSION)
        val autoInstallVersionCode = intent.getIntExtra(EXTRA_AUTO_INSTALL_VERSION_CODE, Int.MIN_VALUE)

        controller.initialize(autoInstallType, autoInstallVersion, autoInstallVersionCode)
        contentsManager = controller.contentsManager
        preferences = controller.preferences
        selectedInitialWine = preferences.getString(PREF_INITIAL_WINE, "")

        val composeController = OnboardingComposeHost.attach(
            this,
            controller.isCoreReady,
            controller.coreProgress,
            WineRuntimeGuard.isBundledMainInstalled(this),
            WineRuntimeGuard.isInUse(this, WineInfo.MAIN_WINE_VERSION.identifier()),
            componentManagerMode,
            controller.createCallbacks(object : ComponentCatalogController.ExtraCallbacks {
                override fun onBrowseLocal() {
                    FilePickerDialog.show(
                        this@OnboardingActivity,
                        UiStrings.get(R.string.ui_select_component_package),
                        listOf("wcp", "zip", "xz", "zst", "tzst", "tar"),
                        null,
                    ) { file -> controller.handleLocalPackagePicked(Uri.fromFile(file)) }
                }

                override fun onRuntimeSelected(runtimeIdentifier: String?) {
                    selectedInitialWine = runtimeIdentifier
                    preferences.edit().putString(PREF_INITIAL_WINE, runtimeIdentifier).apply()
                }

                override fun onRequestPermissions() = requestStoragePermission()
            }),
        )
        controller.attachComposeController(composeController)
        controller.start()
    }

    override fun onDestroy() {
        controller.shutdown()
        super.onDestroy()
    }

    override fun context(): Context = this
    override fun hostActivity(): AppCompatActivity = this
    override fun isAlive(): Boolean = !isFinishing
    override fun close() = finish()

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_ALL_FILES) continuePermissionFlow()
    }

    private fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun requestStoragePermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R &&
            (!hasPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) ||
                !hasPermission(Manifest.permission.READ_EXTERNAL_STORAGE))
        ) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.READ_EXTERNAL_STORAGE),
                REQUEST_STORAGE,
            )
            return
        }
        continuePermissionFlow()
    }

    private fun continuePermissionFlow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()) {
            val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))
            startActivityForResult(intent, REQUEST_ALL_FILES)
            return
        }
        if (Build.VERSION.SDK_INT >= 33 && !hasPermission(Manifest.permission.POST_NOTIFICATIONS)) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
            return
        }
        finishOnboarding()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, results)
        when (requestCode) {
            REQUEST_STORAGE -> {
                if (results.firstOrNull() == PackageManager.PERMISSION_GRANTED) continuePermissionFlow()
                else WinToast.show(this, UiStrings.get(R.string.ui_storage_access_required), Toast.LENGTH_LONG)
            }
            REQUEST_NOTIFICATIONS -> finishOnboarding()
        }
    }

    private fun finishOnboarding() {
        if (completingOnboarding) return
        if (componentManagerMode) {
            finish()
            return
        }
        completingOnboarding = true
        lifecycleScope.launch {
            try {
                val (manager, runtime, wineInfo) = withContext(Dispatchers.IO) {
                    contentsManager.syncContents()
                    val manager = ContainerManager(this@OnboardingActivity)
                    val runtime = if (manager.containers.isEmpty()) resolveSelectedRuntime() else null
                    Triple(manager, runtime, runtime?.let { RuntimeSelection.wine(this@OnboardingActivity, contentsManager, it) })
                }
                if (manager.containers.isNotEmpty()) {
                    enterMainApp()
                    return@launch
                }
                if (runtime == null) {
                    completingOnboarding = false
                    WinToast.show(this@OnboardingActivity, UiStrings.get(R.string.ui_install_select_wine_first), Toast.LENGTH_LONG)
                    return@launch
                }
                if (wineInfo == null || wineInfo.path.isNullOrEmpty()) {
                    completingOnboarding = false
                    WinToast.show(this@OnboardingActivity, UiStrings.get(R.string.ui_the_selected_wine_proton_layer_is_no_long), Toast.LENGTH_LONG)
                    return@launch
                }
                val data = JSONObject().apply {
                    put("name", "Container-${manager.nextContainerId}")
                    put("screenSize", Container.defaultScreenSizeFor(this@OnboardingActivity))
                    put("envVars", Container.DEFAULT_ENV_VARS)
                    put("graphicsDriver", Container.DEFAULT_GRAPHICS_DRIVER)
                    put("graphicsDriverConfig", Container.DEFAULT_GRAPHICSDRIVERCONFIG)
                    put("rendererPresentMode", "fifo")
                    put("dxwrapper", Container.DEFAULT_DXWRAPPER)
                    put("dxwrapperConfig", Container.DEFAULT_DXWRAPPERCONFIG)
                    put("audioDriver", Container.DEFAULT_AUDIO_DRIVER)
                    put("emulator", if (wineInfo.isArm64EC) "FEXCore" else "Box64")
                    put("wincomponents", Container.DEFAULT_WINCOMPONENTS)
                    put("drives", Container.DEFAULT_DRIVES)
                    put("box64Version", if (wineInfo.isArm64EC) DefaultVersion.WOWBOX64 else DefaultVersion.BOX64)
                    put("box64Preset", TranslatorPresets.COMPATIBILITY)
                    put("fexcoreVersion", DefaultVersion.FEXCORE)
                    put("fexcorePreset", TranslatorPresets.INTERMEDIATE)
                    put("wineVersion", runtime)
                }
                withContext(Dispatchers.IO) { OpenGLDriverDefaults.initialize(this@OnboardingActivity, data) }

                manager.createContainerAsync(lifecycleScope, data, contentsManager) { created ->
                    if (created == null) {
                        completingOnboarding = false
                        WinToast.show(this@OnboardingActivity, UiStrings.get(R.string.ui_unable_to_create_the_first_container), Toast.LENGTH_LONG)
                    } else {
                        enterMainApp()
                    }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                completingOnboarding = false
                WinToast.show(this@OnboardingActivity, UiStrings.get(R.string.ui_unable_to_prepare_the_first_container), Toast.LENGTH_LONG)
            }
        }
    }

    private fun resolveSelectedRuntime(): String? {
        val selected = selectedInitialWine
        if (!selected.isNullOrEmpty() && runtimeInstalled(selected)) return selected

        val bundled = WineInfo.MAIN_WINE_VERSION.identifier()
        if (WineRuntimeGuard.isBundledMainInstalled(this)) return bundled
        for (type in ContentProfile.ContentType.values()) {
            val typeName = ContentsSource.displayType(type)
            if (typeName != "Wine" && typeName != "Proton") continue
            val installed = contentsManager.getInstalledProfiles(type).firstOrNull()
            if (installed != null) return ContentsManager.getEntryName(installed)
        }
        return ProtonPackageManager.getInstalledIdentifiers(this).firstOrNull { it != bundled }
    }

    private fun runtimeInstalled(identifier: String): Boolean {
        if (WineInfo.MAIN_WINE_VERSION.identifier() == identifier) {
            return WineRuntimeGuard.isBundledMainInstalled(this)
        }
        if (ProtonPackageManager.isInstalled(this, identifier)) return true
        if (ProtonPackageManager.isKnownPackage(identifier)) return false
        val type = contentsManager.getProfileByEntryName(identifier)?.type
        return type == ContentProfile.ContentType.CONTENT_TYPE_WINE ||
            type == ContentProfile.ContentType.CONTENT_TYPE_PROTON
    }

    private fun enterMainApp() {
        preferences.edit()
            .putBoolean(PREF_ONBOARDING_COMPLETE, true)
            .putString(PREF_INITIAL_WINE, selectedInitialWine.orEmpty())
            .apply()
        startActivity(Intent(this, MainActivity::class.java))
        overridePendingTransition(0, 0)
        finish()
    }

    companion object {
        const val PREF_ONBOARDING_COMPLETE = "winz_onboarding_complete"
        const val EXTRA_COMPONENT_MANAGER = "component_manager"
        const val EXTRA_AUTO_INSTALL_TYPE = "auto_install_type"
        const val EXTRA_AUTO_INSTALL_VERSION = "auto_install_version"
        const val EXTRA_AUTO_INSTALL_VERSION_CODE = "auto_install_version_code"

        private const val PREF_INITIAL_WINE = "winz_initial_wine_version"
        private const val REQUEST_STORAGE = 820
        private const val REQUEST_NOTIFICATIONS = 821
        private const val REQUEST_ALL_FILES = 823
    }
}
