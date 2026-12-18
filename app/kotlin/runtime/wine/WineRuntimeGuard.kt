package com.winlite.runtime.wine

import android.content.Context
import com.winlite.components.ImageFs
import com.winlite.components.content.ContentProfile
import com.winlite.components.content.ContentsManager
import com.winlite.container.ContainerManager
import com.winlite.storage.FileUtils
import com.winlite.storage.NativeFileIndex
import java.io.File

object WineRuntimeGuard {
    @JvmStatic
    fun getContainerUsing(context: Context, runtimeIdentifier: String?): String? {
        if (runtimeIdentifier.isNullOrEmpty()) return null
        return ContainerManager(context).containers.firstOrNull { it.wineVersion == runtimeIdentifier }?.name
    }

    /** Reads the container list once for screens that check several installed runtimes. */
    @JvmStatic
    fun runtimesInUse(context: Context): Set<String> = ContainerManager(context).containers
        .mapNotNullTo(HashSet()) { it.wineVersion?.takeIf(String::isNotEmpty) }

    @JvmStatic
    fun isInUse(context: Context, runtimeIdentifier: String?): Boolean =
        getContainerUsing(context, runtimeIdentifier) != null

    @JvmStatic
    fun isBundledMainInstalled(context: Context): Boolean {
        val identifier = WineInfo.MAIN_WINE_VERSION.identifier()
        return NativeFileIndex.populated(File(ImageFs.find(context).rootDir, "opt/$identifier"))
    }

    @JvmStatic
    fun removeBundledMain(context: Context): Boolean {
        val identifier = WineInfo.MAIN_WINE_VERSION.identifier()
        if (isInUse(context, identifier)) return false
        val runtime = File(ImageFs.find(context).rootDir, "opt/$identifier")
        return !runtime.exists() || FileUtils.delete(runtime)
    }

    @JvmStatic
    fun identifierFor(profile: ContentProfile?): String =
        if (profile == null) "" else ContentsManager.getEntryName(profile)

    @JvmStatic
    fun canRemove(context: Context, profile: ContentProfile?): Boolean = when (profile?.type) {
        ContentProfile.ContentType.CONTENT_TYPE_WINE,
        ContentProfile.ContentType.CONTENT_TYPE_PROTON -> !isInUse(context, identifierFor(profile))
        else -> true
    }
}
