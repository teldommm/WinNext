package ui.library

import app.resources.R
import ui.uiStr
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.util.Log
import android.widget.Toast
import app.resources.BuildConfig
import ui.toast.WinToast

class ShortcutBroadcastReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_SHORTCUT_ADDED) {
            Log.d(TAG, "Unexpected broadcast action received.")
            return
        }

        if (intent.getBooleanExtra("shortcut_added", false)) {
            Log.d(TAG, "Shortcut added successfully!")
            WinToast.show(context, uiStr(R.string.ui_sorry_your_device_may_not_be_supported), Toast.LENGTH_SHORT)
        } else {
            Log.d(TAG, "Shortcut addition failed.")
            WinToast.show(context, uiStr(R.string.ui_failed_to_add_shortcut), Toast.LENGTH_SHORT)
            addShortcutToHomeScreen(context, intent)
        }
    }

    @Suppress("DEPRECATION")
    private fun addShortcutToHomeScreen(context: Context, originalIntent: Intent) {
        val shortcutName = originalIntent.getStringExtra("shortcut_name")
        val shortcutIcon = originalIntent.getParcelableExtra<Bitmap>("shortcut_icon")
        val shortcutIntent = originalIntent.getParcelableExtra<Intent>(Intent.EXTRA_SHORTCUT_INTENT)
        if (shortcutName == null || shortcutIcon == null || shortcutIntent == null) {
            Log.e(TAG, "Missing shortcut data, cannot add to home screen.")
            return
        }

        val shortcutManager = context.getSystemService(ShortcutManager::class.java)
        if (shortcutManager?.isRequestPinShortcutSupported != true) return

        val shortcut = ShortcutInfo.Builder(context, shortcutName)
            .setShortLabel(shortcutName)
            .setIcon(Icon.createWithBitmap(shortcutIcon))
            .setIntent(shortcutIntent)
            .build()

        Log.d(TAG, "Requesting pin shortcut from the BroadcastReceiver...")
        val requested = shortcutManager.requestPinShortcut(shortcut, null)
        Log.d(TAG, "Pin shortcut requested with result: $requested")
        if (requested) {
            WinToast.show(context, uiStr(R.string.ui_shortcut_added_successfully_from_broadcastreceiver), Toast.LENGTH_SHORT)
        } else {
            Log.e(TAG, "Failed to add shortcut from BroadcastReceiver.")
        }
    }

    private companion object {
        const val TAG = "ShortcutBroadcastReceiver"
        const val ACTION_SHORTCUT_ADDED = "${BuildConfig.APPLICATION_ID}.SHORTCUT_ADDED"
    }
}
