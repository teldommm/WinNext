package com.winlator.cmod.components

import android.content.Context
import android.net.Uri
import com.winlator.cmod.R
import com.winlator.cmod.contents.ContentProfile
import com.winlator.cmod.contents.ContentProfile.ContentType
import com.winlator.cmod.contents.ContentsManager
import com.winlator.cmod.contents.ContentsManager.InstallFailedReason
import com.winlator.cmod.contents.ContentsManager.OnInstallFinishedCallback
import com.winlator.cmod.core.BundledComponents
import com.winlator.cmod.core.Downloader
import com.winlator.cmod.core.RemoteSources
import com.winlator.cmod.core.VersionOrder
import com.winlator.cmod.core.WineRuntimeGuard
import java.io.File
import java.util.IdentityHashMap
import java.util.Locale

/** Package catalog for Wine, Proton, translators and graphics components. */
class ContentsSource(private val manager: ContentsManager) : ComponentSource {
    override fun title(): String = "Component list"

    @Throws(ComponentException::class)
    override fun refresh(context: Context) {
        try {
            manager.loadRemoteProfiles(RemoteSources.contentsUrl(context))
        } catch (failure: Downloader.DownloadException) {
            throw ComponentException(failure.userMessage(), failure)
        } finally {
            manager.syncContents()
        }
    }

    override fun entries(context: Context): List<ComponentEntry> {
        val claimed = HashSet<String>()
        val installedFor = IdentityHashMap<ContentProfile, ContentProfile>()
        for (type in ContentType.entries) {
            for (profile in manager.getProfiles(type).orEmpty()) {
                if (profile.remoteUrl == null) continue
                val installed = findInstalledFor(profile) ?: continue
                if (claimed.add(ContentsManager.getEntryName(installed))) installedFor[profile] = installed
            }
        }

        val rows = ArrayList<ContentEntry>()
        val seen = HashSet<String>()
        val newest = HashMap<String, ContentEntry>()
        for (type in ContentType.entries) {
            val typeName = displayType(type)
            if (typeName.isEmpty()) continue
            for (profile in manager.getProfiles(type).orEmpty()) {
                val name = profile.verName
                if (name.isNullOrEmpty()) continue
                val installed = if (profile.remoteUrl == null) {
                    if (ContentsManager.getEntryName(profile) in claimed) continue
                    profile
                } else installedFor[profile]

                val builtIn = installed == null && profile.remoteUrl != null &&
                    BundledComponents.contains(context, typeName, name)
                val entry = ContentEntry(typeName, name, profile, installed, builtIn)
                if (!seen.add(entry.id)) continue
                rows.add(entry)

                val current = newest[typeName]
                if (current == null || entry.versionCode > current.versionCode ||
                    (entry.versionCode == current.versionCode &&
                        VersionOrder.compareNewestFirst(entry.name, current.name) < 0)
                ) {
                    newest[typeName] = entry
                }
            }
        }

        for (type in ContentType.entries) {
            val typeName = displayType(type)
            if (typeName.isEmpty()) continue
            for (profile in manager.getInstalledProfiles(type)) {
                if (ContentsManager.getEntryName(profile) in claimed) continue
                val name = profile.verName?.takeIf(String::isNotEmpty) ?: continue
                val entry = ContentEntry(typeName, name, profile, profile, builtIn = false)
                if (seen.add(entry.id)) rows.add(entry)
            }
        }

        val typesWithMarks = HashSet<String>()
        for (entry in rows) {
            if (entry.markedInCatalog()) {
                entry.recommended = true
                entry.pinnedRecommended = true
                typesWithMarks.add(entry.type)
            }
        }
        for ((type, entry) in newest) {
            if (type !in typesWithMarks) entry.recommended = true
        }
        return rows
    }

    /** Resolves exact matches, then remembered aliases, then the newest same-name installation. */
    private fun findInstalledFor(candidate: ContentProfile): ContentProfile? {
        val installed = manager.getInstalledProfiles(candidate.type)
        val exact = installed.firstOrNull { it.verCode == candidate.verCode && it.verName == candidate.verName }
        if (exact != null || candidate.remoteUrl == null) return exact

        manager.getRememberedInstall(candidate)?.let { remembered ->
            installed.firstOrNull { ContentsManager.getEntryName(it) == remembered }?.let { return it }
        }
        return installed.asSequence()
            .filter { it.verName == candidate.verName }
            .maxByOrNull { it.verCode }
    }

    fun findRemote(type: ContentType, verName: String): ContentProfile? =
        manager.getProfiles(type)?.firstOrNull { it.verName == verName && it.remoteUrl != null }

    /** Downloads and verifies a catalog archive, then installs it. */
    @Throws(ComponentException::class)
    fun installRemote(context: Context, profile: ContentProfile, sink: InstallSink): ContentProfile {
        val name = profile.verName?.takeIf(String::isNotEmpty)
            ?: throw ComponentException("The selected component has no version name.")
        sink.progress("Preparing $name", 0)
        val archive = File(context.cacheDir, "winlite-component-${System.nanoTime()}")
        try {
            val options = Downloader.Options().sha256(profile.remoteSha256).progress { percent ->
                sink.progress("Downloading $name", if (percent < 0) -1 else minOf(70, percent * 70 / 100))
            }
            try {
                Downloader.downloadToFile(profile.remoteUrl, archive, options)
            } catch (failure: Downloader.DownloadException) {
                throw ComponentException("Unable to install $name: ${failure.userMessage()}", failure)
            }
            val installed = installArchive(Uri.fromFile(archive), name, 72, sink)
            manager.rememberRemoteInstall(profile, installed)
            return installed
        } finally {
            archive.delete()
        }
    }

    /** Installs a downloaded or manually selected archive from disk. */
    @Throws(ComponentException::class)
    fun installArchive(uri: Uri, displayName: String, startProgress: Int, sink: InstallSink): ContentProfile {
        sink.progress("Installing $displayName", startProgress)
        var extracted: ContentProfile? = null
        var failure: ComponentException? = null
        manager.extraContentFile(uri, { percent ->
            val progress = if (percent < 0) -1 else startProgress + (92 - startProgress) * percent / 100
            sink.progress("Installing $displayName", progress)
        }, object : OnInstallFinishedCallback {
            override fun onFailed(reason: InstallFailedReason, error: Exception?) {
                failure = ComponentException("Package validation failed: $reason")
            }

            override fun onSucceed(profile: ContentProfile?) {
                extracted = profile
            }
        })

        failure?.let { throw it }
        val unpacked = extracted ?: throw ComponentException("Package validation failed")
        val installedName = unpacked.verName?.takeIf { it.isNotEmpty() } ?: displayName
        sink.progress("Validating $installedName", 92)

        var result: ContentProfile? = null
        manager.finishInstallContent(unpacked, object : OnInstallFinishedCallback {
            override fun onFailed(reason: InstallFailedReason, error: Exception?) {
                if (reason == InstallFailedReason.ERROR_EXIST) result = unpacked
                else failure = ComponentException("Installation failed: $reason")
            }

            override fun onSucceed(profile: ContentProfile?) {
                result = profile ?: unpacked
            }
        })
        failure?.let { throw it }
        val installed = result ?: throw ComponentException("Installation failed")
        sink.progress("Installed $installedName", 100)
        return installed
    }

    private inner class ContentEntry(
        typeName: String,
        versionName: String,
        private val profile: ContentProfile,
        private val installedProfile: ContentProfile?,
        private val builtIn: Boolean,
    ) : ComponentEntry("$typeName:${profile.verCode}:$versionName", typeName, versionName, profile.verCode) {

        init {
            installed = installedProfile != null || builtIn
        }

        fun markedInCatalog(): Boolean =
            manager.isRecommendedInCatalog(profile.type, profile.verName) ||
                (installedProfile != null && installedProfile !== profile &&
                    manager.isRecommendedInCatalog(installedProfile.type, installedProfile.verName))

        private val isRuntime = type == "Wine" || type == "Proton"

        override fun removable(): Boolean = !builtIn && installed

        override fun runtimeName(): String? {
            if (!isRuntime || !installed) return null
            return installedProfile?.let { ContentsManager.getEntryName(it) }.orEmpty()
        }

        override fun runtimeId(): String? =
            if (isRuntime) ContentsManager.getEntryName(installedProfile ?: profile) else null

        override fun downloadUrl(): String? = profile.remoteUrl
        override fun sha256(): String? = profile.remoteSha256
        override fun canInstall(): Boolean = !installed && !profile.remoteUrl.isNullOrEmpty()

        override fun install(context: Context, sink: InstallSink) {
            installRemote(context, profile, sink)
        }

        override fun planRemoval(context: Context): RemovePlan? {
            val current = findInstalledFor(profile) ?: return null
            if (!WineRuntimeGuard.canRemove(context, current)) {
                val using = WineRuntimeGuard.getContainerUsing(context, ContentsManager.getEntryName(current))
                return RemovePlan.blocked(
                    "Runtime is in use",
                    "${current.verName} cannot be deleted because it is used by $using.",
                )
            }
            return RemovePlan.confirm(
                "Delete component?",
                "The installed files will be removed from ${context.getString(R.string.app_name)}.",
            )
        }

        override fun remove(context: Context) {
            val current = findInstalledFor(profile) ?: return
            if (!WineRuntimeGuard.canRemove(context, current)) {
                throw ComponentException("$name is in use and cannot be deleted")
            }
            manager.removeContent(current)
            manager.syncContents()
        }
    }

    companion object {
        @JvmStatic
        fun displayType(type: ContentType): String {
            val key = type.toString().lowercase(Locale.ENGLISH).replace("content_type_", "").replace("_", "")
            return when {
                "wowbox64" in key -> "WOWBox64"
                "box64" in key -> "Box64"
                "fexcore" in key -> "FEXCore"
                "vkd3d" in key -> "VKD3D"
                "dxvk" in key -> "DXVK"
                "proton" in key -> "Proton"
                "wine" in key -> "Wine"
                else -> ""
            }
        }
    }
}
