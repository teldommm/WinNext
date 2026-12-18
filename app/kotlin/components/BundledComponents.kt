package com.winlite.components

import android.content.Context
import com.winlite.R
import com.winlite.platform.DefaultVersion

/** Versions shipped in the APK, in picker order. */
object BundledComponents {
    @JvmStatic
    fun names(context: Context, displayType: String?): List<String> = when (displayType) {
        "DXVK" -> context.resources.getStringArray(R.array.dxvk_version_entries).asList()
        "VKD3D" -> context.resources.getStringArray(R.array.vkd3d_version_entries)
            .filterNot { it.equals("None", ignoreCase = true) }
        "FEXCore" -> DefaultVersion.FEXCORE_BUNDLED.asList()
        "Box64" -> listOf(DefaultVersion.BOX64)
        "WOWBox64" -> listOf(DefaultVersion.WOWBOX64)
        else -> emptyList()
    }

    @JvmStatic
    fun contains(context: Context, displayType: String?, versionName: String?): Boolean =
        versionName != null && names(context, displayType).any { it.equals(versionName, ignoreCase = true) }
}
