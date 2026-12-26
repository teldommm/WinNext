package ui.shell

import android.Manifest
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import androidx.annotation.IntRange
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.ui.platform.ComposeView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.preference.PreferenceManager
import app.resources.R
import container.AppDefaults
import container.ContainerManager
import container.Shortcut
import platform.AppUtils
import platform.logging.LogSharing
import platform.logging.LogcatLogger
import platform.services.NotificationService
import runtime.wine.WineThemeManager
import storage.ImageUtils
import ui.AboutDialogHost
import ui.ThemedAlertHost
import ui.dialogs.PreloaderDialog
import ui.onboarding.OnboardingActivity
import ui.settings.SystemInstallation
import ui.theme.WinZSystemBars
import java.io.File

class MainActivity : AppCompatActivity() {
    @JvmField val preloaderDialog = PreloaderDialog(this)

    private var mainShell: MainShellController? = null
    private lateinit var sharedPreferences: SharedPreferences
    private var orientationLocked = false
    private var orientationMode: String? = ORIENTATION_MODE_AUTO

    private var menuLogger: LogcatLogger? = null

    override fun onStart() {
        super.onStart()
        updateMenuLogging(sharedPreferences.getBoolean("enable_winlator_logs", false))
    }

    override fun onStop() {
        updateMenuLogging(false)
        super.onStop()
    }

    internal fun updateMenuLogging(enabled: Boolean) {
        if (!enabled) {
            menuLogger?.stop()
            menuLogger = null
        } else if (menuLogger == null) {
            menuLogger = LogcatLogger(LogSharing.standby(this), 4L * 1024 * 1024).also { it.start() }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        sharedPreferences = PreferenceManager.getDefaultSharedPreferences(this)
        orientationMode = sharedPreferences.getString("orientation_mode", ORIENTATION_MODE_AUTO)
        orientationLocked = sharedPreferences.getBoolean("orientation_locked", false)

        // Persist the default for components that read this preference independently.
        if (!sharedPreferences.contains("dark_mode")) {
            sharedPreferences.edit().putBoolean("dark_mode", true).apply()
        }
        if (sharedPreferences.getBoolean("dark_mode", true)) {
            AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
            setTheme(R.style.AppTheme_Dark)
        } else {
            AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO)
            setTheme(R.style.AppTheme)
        }

        super.onCreate(savedInstanceState)
        applyOrientationMode()
        applyImmersiveMode()

        if (!sharedPreferences.getBoolean(OnboardingActivity.PREF_ONBOARDING_COMPLETE, false)) {
            startActivity(Intent(this, OnboardingActivity::class.java))
            finish()
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && hasNotificationPermission()) {
            NotificationService.ensureChannel(this)
        }

        setContentView(R.layout.main_activity)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK

        val userDataDir = File(AppDefaults.DEFAULT_USER_DATA_PATH)
        if (!userDataDir.exists()) userDataDir.mkdirs()
        val containerManager = ContainerManager(this)

        val editInputControls = intent.getBooleanExtra("edit_input_controls", false)
        val selectedProfileId = if (editInputControls) intent.getIntExtra("selected_profile_id", 0) else 0
        val initialTab = if (editInputControls) {
            R.id.main_menu_input_controls
        } else {
            val selectedMenuItemId = intent.getIntExtra("selected_menu_item_id", 0)
            if (MainShellController.isTab(selectedMenuItemId)) {
                selectedMenuItemId
            } else {
                containerManager.loadShortcuts()
                R.id.main_menu_shortcuts
            }
        }

        mainShell = MainShellHost.attach(
            findViewById<ComposeView>(R.id.MainShellCompose),
            initialTab,
            selectedProfileId,
            editInputControls,
            ::navigateToMainDestination,
        )

        if (!editInputControls && !SystemInstallation.installIfNeeded(this, ::requestAppPermissions)) {
            NotificationService.startLibrary(this)
        }
    }

    private fun showAllFilesAccessDialog() {
        ThemedAlertHost.confirm(
            this,
            "All Files Access Required",
            "In order to grant access to additional storage devices such as USB storage device, the All Files Access permission must be granted. Press Okay to grant All Files Access in your Android Settings.",
            "Okay",
            Runnable {
                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
                intent.data = Uri.parse("package:$packageName")
                startActivity(intent)
            },
        )
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val granted = grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
        when (requestCode) {
            PERMISSION_POST_NOTIFICATIONS_REQUEST_CODE -> if (granted) NotificationService.startLibrary(this)
            PERMISSION_WRITE_EXTERNAL_STORAGE_REQUEST_CODE -> if (granted) requestAppPermissions() else finish()
        }
    }

    private fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun hasNotificationPermission(): Boolean =
        Build.VERSION.SDK_INT < 33 || hasPermission(Manifest.permission.POST_NOTIFICATIONS)

    private fun requestAppPermissions() {
        if (!hasPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) ||
            !hasPermission(Manifest.permission.READ_EXTERNAL_STORAGE)
        ) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.READ_EXTERNAL_STORAGE),
                PERMISSION_WRITE_EXTERNAL_STORAGE_REQUEST_CODE,
            )
            return
        }
        if (!hasNotificationPermission()) {
            NotificationService.ensureChannel(this)
            ActivityCompat.requestPermissions(
                this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), PERMISSION_POST_NOTIFICATIONS_REQUEST_CODE,
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()) {
            showAllFilesAccessDialog()
        }
        NotificationService.startLibrary(this)
    }

    val isOrientationLocked: Boolean get() = orientationLocked
    val isVerticalModeEnabled: Boolean get() = orientationMode == ORIENTATION_MODE_VERTICAL
    val isHorizontalModeEnabled: Boolean get() = orientationMode == ORIENTATION_MODE_HORIZONTAL

    fun toggleOrientationLock(): Boolean {
        orientationLocked = !orientationLocked
        sharedPreferences.edit().putBoolean("orientation_locked", orientationLocked).apply()
        applyOrientationMode()
        return orientationLocked
    }

    fun toggleVerticalMode(): Boolean {
        orientationMode = if (isVerticalModeEnabled) ORIENTATION_MODE_AUTO else ORIENTATION_MODE_VERTICAL
        sharedPreferences.edit().putString("orientation_mode", orientationMode).apply()
        applyOrientationMode()
        return isVerticalModeEnabled
    }

    fun toggleHorizontalMode(): Boolean {
        orientationMode = if (isHorizontalModeEnabled) ORIENTATION_MODE_AUTO else ORIENTATION_MODE_HORIZONTAL
        sharedPreferences.edit().putString("orientation_mode", orientationMode).apply()
        applyOrientationMode()
        return isHorizontalModeEnabled
    }

    private fun applyOrientationMode() {
        AppUtils.applyOrientationMode(this)
        invalidateOptionsMenu()
    }

    fun navigateToMainDestination(menuItemId: Int) {
        if (menuItemId == R.id.main_menu_about) {
            showAboutDialog()
            return
        }
        if (!MainShellController.isTab(menuItemId)) return
        val shell = mainShell ?: return
        shell.closeAllDetails()
        shell.select(menuItemId)
    }

    @JvmOverloads
    fun openGameDetail(shortcutPath: String, preloaded: Shortcut? = null) {
        mainShell?.pushDetail(ShellDetail.GameDetail(shortcutPath, preloaded))
    }

    fun openFileManager(directory: File? = null) {
        mainShell?.pushDetail(ShellDetail.FileManager(directory))
    }

    fun openContainersSettings() {
        mainShell?.pushDetail(ShellDetail.Containers)
    }

    fun openComponentManager() {
        mainShell?.pushDetail(ShellDetail.ComponentManager)
    }

    private fun applyImmersiveMode() {
        WinZSystemBars.apply(window, WinZSystemBars.isPortrait(resources.configuration))
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyImmersiveMode()
    }

    fun showAboutDialog() = AboutDialogHost.show(this)

    public override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == OPEN_IMAGE_REQUEST_CODE.toInt() && resultCode == RESULT_OK) {
            val bitmap = ImageUtils.getBitmapFromUri(this, data?.data, 1280) ?: return
            val wallpaper = WineThemeManager.getUserWallpaperFile(this)
            ImageUtils.save(bitmap, wallpaper, Bitmap.CompressFormat.PNG, 100)
        }
    }

    companion object {
        @IntRange(from = 1, to = 19)
        const val CONTAINER_PATTERN_COMPRESSION_LEVEL: Byte = 9
        const val PERMISSION_WRITE_EXTERNAL_STORAGE_REQUEST_CODE = 500
        const val PERMISSION_POST_NOTIFICATIONS_REQUEST_CODE = 501
        const val OPEN_FILE_REQUEST_CODE: Byte = 2
        const val OPEN_DIRECTORY_REQUEST_CODE: Byte = 4
        const val OPEN_IMAGE_REQUEST_CODE: Byte = 5

        private const val ORIENTATION_MODE_AUTO = "auto"
        private const val ORIENTATION_MODE_VERTICAL = "vertical"
        private const val ORIENTATION_MODE_HORIZONTAL = "horizontal"
    }
}
