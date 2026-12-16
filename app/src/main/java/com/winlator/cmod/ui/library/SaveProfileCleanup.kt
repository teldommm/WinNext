package com.winlator.cmod.ui.library

import com.winlator.cmod.core.GuestProcesses
import com.winlator.cmod.R
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.winlator.cmod.container.SaveProfiles
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.ui.ThemedAlertHost
import com.winlator.cmod.ui.toast.WinToast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// After a shortcut is removed: offer to delete its save folder in Winlator/saves too. Only for a
// game's own profile that no other shortcut (a copy in another container) still uses; the shared
// _Common profile is never offered. Keeping the saves is the default (Cancel).
object SaveProfileCleanup {
    @JvmStatic
    fun offerDelete(activity: AppCompatActivity, shortcut: Shortcut) {
        if (!SaveProfiles.isOwn(shortcut)) return
        // The confirmation belongs to the activity because removing a shortcut closes its detail page.
        activity.lifecycleScope.launch {
            val dir = withContext(Dispatchers.IO) {
                if (SaveProfiles.isUsedByOtherShortcut(activity, shortcut)) null
                else SaveProfiles.findProfileDir(shortcut)
            } ?: return@launch
            if (activity.isFinishing) return@launch
            ThemedAlertHost.confirm(
                activity,
                activity.getString(R.string.ui_delete_saves_title),
                activity.getString(R.string.ui_delete_saves_message, shortcut.name, SaveProfiles.displayPath(dir)),
                activity.getString(R.string.ui_delete),
                Runnable {
                    activity.lifecycleScope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            GuestProcesses.withContainerEdits(GuestProcesses.SHARED_RUNTIME) {
                                !SaveProfiles.isUsedByOtherShortcut(activity, shortcut) && SaveProfiles.deleteProfile(shortcut)
                            } == true
                        }
                        val message = if (ok) R.string.ui_saves_deleted else R.string.ui_saves_delete_failed
                        WinToast.show(activity, activity.getString(message), Toast.LENGTH_SHORT)
                    }
                },
                true
            )
        }
    }
}
