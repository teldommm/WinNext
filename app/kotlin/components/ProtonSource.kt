package com.winlator.cmod.components

import android.content.Context
import com.winlator.cmod.R
import com.winlator.cmod.core.Downloader
import com.winlator.cmod.core.ProtonPackageManager
import com.winlator.cmod.core.ProtonPackageManager.PackageInfo
import com.winlator.cmod.core.WineRuntimeGuard
import java.io.File

/** The bundled Proton package and installed packages absent from the catalog. */
class ProtonSource : ComponentSource {
    override fun title(): String = "Proton packages"

    override fun refresh(context: Context) = Unit

    override fun entries(context: Context): List<ComponentEntry> =
        ProtonPackageManager.getInstalledUnlisted(context).map(::unlistedEntry)

    fun entryFor(context: Context, identifier: String): ComponentEntry? {
        val info = ProtonPackageManager.getPackage(identifier)
        if (info != null) {
            return ProtonEntry(info).apply {
                installed = ProtonPackageManager.isInstalled(context, identifier)
            }
        }
        return if (identifier in ProtonPackageManager.getInstalledUnlisted(context)) {
            unlistedEntry(identifier)
        } else null
    }

    private fun unlistedEntry(identifier: String): ProtonEntry =
        ProtonEntry(PackageInfo(identifier, identifier, identifier, longArrayOf())).apply {
            installed = true
        }

    private class ProtonEntry(private val info: PackageInfo) :
        ComponentEntry("release-proton:${info.identifier}", "Proton", info.title, 0) {

        override fun runtimeName(): String? = if (installed) info.identifier else null
        override fun runtimeId(): String = info.identifier
        override fun downloadUrl(): String? = info.directUrl
        override fun sha256(): String? = info.sha256

        override fun install(context: Context, sink: InstallSink) {
            sink.progress("Preparing $name", 0)
            val archive = File(context.cacheDir, "${info.identifier}-${System.nanoTime()}")
            try {
                try {
                    ProtonPackageManager.downloadPackageOrThrow(info, archive) { percent ->
                        sink.progress("Downloading $name", minOf(70, percent * 70 / 100))
                    }
                } catch (failure: Downloader.DownloadException) {
                    throw ComponentException("Unable to install $name: ${failure.userMessage()}", failure)
                }
                sink.progress("Installing $name", 72)
                if (!ProtonPackageManager.installPackage(context, info.identifier, archive)) {
                    throw ComponentException("Unable to install $name: the package could not be unpacked")
                }
            } finally {
                archive.delete()
            }
        }

        override fun planRemoval(context: Context): RemovePlan {
            val using = WineRuntimeGuard.getContainerUsing(context, info.identifier)
            if (using != null) {
                return RemovePlan.blocked("Runtime is in use", "$name cannot be deleted because it is used by $using.")
            }
            return RemovePlan.confirm(
                "Delete component?",
                "The installed files will be removed from ${context.getString(R.string.app_name)}.",
            )
        }

        override fun remove(context: Context) {
            if (WineRuntimeGuard.getContainerUsing(context, info.identifier) != null) {
                throw ComponentException("$name is in use and cannot be deleted")
            }
            ProtonPackageManager.deletePackage(context, info.identifier)
        }
    }
}
