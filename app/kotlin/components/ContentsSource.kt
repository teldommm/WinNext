package components

import ui.uiStr
import android.content.Context
import android.net.Uri
import app.resources.R
import components.content.ContentProfile
import components.content.ContentProfile.ContentType
import components.content.ContentsManager
import runtime.wine.WineRuntimeGuard
import storage.network.Downloader
import storage.network.RemoteSources
import storage.network.VersionOrder
import java.io.File
import java.util.IdentityHashMap
import java.util.Locale

/** Package catalog for Wine, Proton, translators and graphics components. */
class ContentsSource(private val manager: ContentsManager) : ComponentSource {
    override fun title(): String = uiStr(R.string.ui_component_list)

    @Throws(ComponentException::class)
    override fun refresh(context: Context) {
        try {
            manager.loadRemoteProfiles(RemoteSources.contentsUrl(context))
        } catch (failure: Downloader.DownloadException) {
            manager.syncContents() // Local entries are still available offline.
            throw ComponentException(failure.userMessage(), failure)
        }
    }

    override fun entries(context: Context): List<ComponentEntry> {
        val claimed = HashSet<String>()
        val installedFor = IdentityHashMap<ContentProfile, ContentProfile>()
        val local = ContentType.entries.associateWith { LocalIndex(manager.getInstalledProfiles(it)) }
        for (type in ContentType.entries) {
            for (profile in manager.getProfiles(type).orEmpty()) {
                if (profile.remoteUrl == null) continue
                val installed = findInstalledFor(profile, local.getValue(type)) ?: continue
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
            for (profile in local.getValue(type).profiles) {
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

    private class LocalIndex(val profiles: List<ContentProfile>) {
        val exact = profiles.groupBy { it.verName to it.verCode }
        val byEntry = profiles.groupBy(ContentsManager::getEntryName)
        val newest = profiles.groupBy { it.verName }.mapValues { (_, rows) -> rows.maxByOrNull { it.verCode } }
    }

    /** Resolves exact matches, then remembered aliases, then the newest same-name installation. */
    private fun findInstalledFor(
        candidate: ContentProfile,
        local: LocalIndex = LocalIndex(manager.getInstalledProfiles(candidate.type)),
    ): ContentProfile? {
        val exact = local.exact[candidate.verName to candidate.verCode]?.firstOrNull()
        if (exact != null || candidate.remoteUrl == null) return exact
        manager.getRememberedInstall(candidate)?.let { remembered ->
            local.byEntry[remembered]?.firstOrNull()?.let { return it }
        }
        return local.newest[candidate.verName]
    }

    fun findRemote(type: ContentType, verName: String): ContentProfile? =
        manager.getProfiles(type)?.firstOrNull { it.verName == verName && it.remoteUrl != null }

    /** Downloads and verifies a catalog archive, then installs it. */
    @Throws(ComponentException::class)
    fun installRemote(context: Context, profile: ContentProfile, sink: InstallSink): ContentProfile {
        val name = profile.verName?.takeIf(String::isNotEmpty)
            ?: throw ComponentException(uiStr(R.string.ui_the_selected_component_has_no_version_name))
        sink.progress(uiStr(R.string.ui_preparing_component, name), 0)
        val archive = File(context.cacheDir, "winlite-component-${System.nanoTime()}")
        try {
            val options = Downloader.Options().sha256(profile.remoteSha256).progress { percent ->
                sink.progress(uiStr(R.string.ui_downloading_component, name), if (percent < 0) -1 else minOf(70, percent * 70 / 100))
            }
            try {
                Downloader.downloadToFile(profile.remoteUrl, archive, options)
            } catch (failure: Downloader.DownloadException) {
                throw ComponentException(uiStr(R.string.ui_install_error_detail, name, failure.userMessage()), failure)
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
        sink.progress(uiStr(R.string.ui_installing_named_component, displayName), startProgress)
        val installed = try {
            manager.installArchive(uri, { percent ->
                val progress = if (percent < 0) -1 else startProgress + (92 - startProgress) * percent / 100
                sink.progress(uiStr(R.string.ui_installing_named_component, displayName), progress)
            }) { profile ->
                sink.progress(uiStr(R.string.ui_validating, profile.verName ?: displayName), 92)
            }
        } catch (failure: ContentsManager.InstallFailure) {
            val stage = if (failure.duringValidation) uiStr(R.string.ui_package_validation_failed) else uiStr(R.string.ui_installation_failed)
            throw ComponentException(uiStr(R.string.ui_2, stage, failure.reason), failure)
        }
        sink.progress(uiStr(R.string.ui_install_complete, installed.verName ?: displayName), 100)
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
                    uiStr(R.string.ui_runtime_is_in_use),
                    uiStr(R.string.ui_cannot_be_deleted_because_it_is_used, current.verName, using),
                )
            }
            return RemovePlan.confirm(
                uiStr(R.string.ui_delete_component),
                uiStr(R.string.ui_the_installed_files_will_be_removed_from, context.getString(R.string.app_name)),
            )
        }

        override fun remove(context: Context) {
            val current = findInstalledFor(profile) ?: throw ComponentException(uiStr(R.string.ui_cannot_find, name))
            if (!WineRuntimeGuard.canRemove(context, current)) {
                throw ComponentException(uiStr(R.string.ui_is_in_use_and_cannot_be_deleted, name))
            }
            if (!manager.removeContent(current)) throw ComponentException(uiStr(R.string.ui_could_not_delete, name))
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
