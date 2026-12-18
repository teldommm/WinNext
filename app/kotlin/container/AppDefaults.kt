package com.winlite.container

import android.content.Context
import android.os.Environment
import androidx.preference.PreferenceManager

object AppDefaults {
    const val DEFAULT_WINE_DEBUG_CHANNELS = "warn,err,fixme"
    @JvmField val DEFAULT_USER_DATA_PATH = Environment.getExternalStorageDirectory().path + "/Winlator"
    @JvmField val DEFAULT_SHORTCUT_EXPORT_PATH = "$DEFAULT_USER_DATA_PATH/Shortcuts"

    // Re-extract the emulators on the next launch after an ImageFs installation.
    @JvmStatic
    fun resetEmulatorsVersion(context: Context) {
        PreferenceManager.getDefaultSharedPreferences(context).edit()
            .remove("current_box64_version")
            .remove("current_wowbox64_version")
            .remove("current_fexcore_version")
            .apply()
    }
}
