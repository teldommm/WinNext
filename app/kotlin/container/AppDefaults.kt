package com.winlator.cmod.core

import android.content.Context
import android.os.Environment
import androidx.preference.PreferenceManager

object AppDefaults {
    const val DEFAULT_WINE_DEBUG_CHANNELS = "warn,err,fixme"
    @JvmField val DEFAULT_WINLATOR_PATH = Environment.getExternalStorageDirectory().path + "/Winlator"
    @JvmField val DEFAULT_SHORTCUT_EXPORT_PATH = "$DEFAULT_WINLATOR_PATH/Shortcuts"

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
