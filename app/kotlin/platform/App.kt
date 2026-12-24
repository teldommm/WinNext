package platform

import ui.theme.WindowMotion
import android.app.Application
import android.content.Intent
import input.gamepad.ExternalController
import platform.services.NotificationHost
import ui.UiStrings
import ui.session.XServerDisplayActivity
import ui.shell.MainActivity
import ui.toast.ForegroundActivityTracker

class App : Application(), NotificationHost {
    override fun openIntent(session: Boolean): Intent = if (session) {
        Intent(this, XServerDisplayActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    } else {
        (packageManager.getLaunchIntentForPackage(packageName) ?: Intent(this, MainActivity::class.java))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
    }

    override fun requestSessionQuit(): Boolean = XServerDisplayActivity.requestQuit()


    override fun onCreate() {
        super.onCreate()
        WindowMotion.install(this)
        ExternalController.initializeDevicePreferences(this)
        UiStrings.install(this)
        ForegroundActivityTracker.install(this)
    }
}
