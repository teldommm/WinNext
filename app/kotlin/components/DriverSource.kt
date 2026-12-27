package components

import app.resources.R
import ui.uiStr
import android.content.Context
import components.content.AdrenotoolsManager
import components.content.RemoteDriverCatalog
import storage.network.Downloader
import storage.network.RemoteSources
import storage.network.VersionOrder
import java.io.IOException
import java.util.Locale

/** Installed AdrenoTools drivers and the latest listing from each configured repository. */
class DriverSource(private val adrenotools: AdrenotoolsManager) : ComponentSource {
    @Volatile
    private var remoteByRepo: Map<String, List<RemoteDriverCatalog.Entry>> = emptyMap()

    override fun title(): String = uiStr(R.string.ui_driver_repositories)

    @Throws(ComponentException::class)
    override fun refresh(context: Context) {
        val errors = mutableListOf<String>()
        val previous = remoteByRepo
        val next = LinkedHashMap<String, List<RemoteDriverCatalog.Entry>>()
        for (repo in RemoteSources.driverRepos(context)) {
            val url = repo.apiUrl
            if (url.trim { it <= ' ' }.isEmpty()) continue
            try {
                val result = RemoteDriverCatalog.loadRepo(context, repo)
                next[url] = result.entries
                result.warning?.let { errors.add(uiStr(R.string.ui_2, repo.name, it)) }
            } catch (failure: Downloader.DownloadException) {
                errors.add(uiStr(R.string.ui_2, repo.name, failure.userMessage()))
                previous[url]?.let { next[url] = it }
            }
        }
        remoteByRepo = next
        if (errors.isNotEmpty()) {
            val more = if (errors.size > 1) uiStr(R.string.ui_more_errors_suffix, errors.size - 1) else ""
            throw ComponentException(errors.first() + more)
        }
    }

    override fun entries(context: Context): List<ComponentEntry> {
        val existing = HashSet<String>()
        val installed = adrenotools.enumarateInstalledDrivers().map { id ->
            val label = "${adrenotools.getDriverName(id)} ${adrenotools.getDriverVersion(id)}".trim { it <= ' ' }
            existing.add(label.lowercase(Locale.ENGLISH))
            InstalledDriverEntry(id, label)
        }.sortedWith { left, right ->
            val byLabel = VersionOrder.compareNatural(right.name, left.name)
            if (byLabel != 0) byLabel else left.driverId.compareTo(right.driverId)
        }

        val rows = ArrayList<ComponentEntry>(installed)
        remoteByRepo.values.flatten()
            .sortedByDescending { it.publishedAt }
            .filter { it.name.lowercase(Locale.ENGLISH) !in existing }
            .mapTo(rows) { RemoteDriverEntry(it) }
        return rows
    }

    private inner class InstalledDriverEntry(val driverId: String, label: String) :
        ComponentEntry("adrenotools:$driverId", TYPE, label, 0) {

        init {
            installed = true
        }

        override fun isDriver(): Boolean = true

        override fun install(context: Context, sink: InstallSink) {
            throw ComponentException(uiStr(R.string.ui_is_already_installed, name))
        }

        override fun planRemoval(context: Context): RemovePlan =
            RemovePlan.confirm(uiStr(R.string.ui_delete_driver), uiStr(R.string.ui_the_installed_driver_files_will_be_removed))

        override fun remove(context: Context) {
            try {
                adrenotools.removeDriver(driverId)
            } catch (failure: IOException) {
                throw ComponentException(failure.message ?: uiStr(R.string.ui_could_not_remove, name), failure)
            }
        }

        override fun removedMessage(): String = uiStr(R.string.ui_driver_removed)
    }

    private class RemoteDriverEntry(private val driver: RemoteDriverCatalog.Entry) :
        ComponentEntry("remote-driver:${driver.name}:${Integer.toHexString(driver.url.hashCode())}", TYPE, driver.name, 0) {

        override fun label(): String = "${driver.name} • ${driver.repository}"
        override fun downloadUrl(): String = driver.url
        override fun sha256(): String? = driver.sha256
        override fun removable(): Boolean = false
        override fun isDriver(): Boolean = true

        override fun install(context: Context, sink: InstallSink) {
            sink.progress(uiStr(R.string.ui_installing_named_component, name), -1)
            val installedId = try {
                RemoteDriverCatalog.installOrThrow(context, driver.url, driver.sha256) { percent ->
                    sink.progress(uiStr(R.string.ui_downloading_component, name), percent)
                }
            } catch (failure: Downloader.DownloadException) {
                throw ComponentException(uiStr(R.string.ui_install_error_detail, name, failure.userMessage()), failure)
            }
            if (installedId.isEmpty()) {
                throw ComponentException(uiStr(R.string.ui_unable_to_install_not_a_valid_adrenotools, name))
            }
        }

        override fun planRemoval(context: Context): RemovePlan? = null

        override fun remove(context: Context) = Unit
    }

    private companion object {
        const val TYPE = "AdrenoTools"
    }
}
