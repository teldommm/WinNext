package com.winlite.components

import android.content.Context
import com.winlite.components.content.AdrenotoolsManager
import com.winlite.components.content.RemoteDriverCatalog
import com.winlite.storage.network.Downloader
import com.winlite.storage.network.RemoteSources
import com.winlite.storage.network.VersionOrder
import java.io.IOException
import java.util.Locale

/** Installed AdrenoTools drivers and the latest listing from each configured repository. */
class DriverSource(private val adrenotools: AdrenotoolsManager) : ComponentSource {
    @Volatile
    private var remoteByRepo: Map<String, List<RemoteDriverCatalog.Entry>> = emptyMap()

    override fun title(): String = "Driver repositories"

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
                result.warning?.let { errors.add("${repo.name}: $it") }
            } catch (failure: Downloader.DownloadException) {
                errors.add("${repo.name}: ${failure.userMessage()}")
                previous[url]?.let { next[url] = it }
            }
        }
        remoteByRepo = next
        if (errors.isNotEmpty()) {
            val more = if (errors.size > 1) " (+${errors.size - 1} more)" else ""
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
            throw ComponentException("$name is already installed")
        }

        override fun planRemoval(context: Context): RemovePlan =
            RemovePlan.confirm("Delete driver?", "The installed driver files will be removed.")

        override fun remove(context: Context) {
            try {
                adrenotools.removeDriver(driverId)
            } catch (failure: IOException) {
                throw ComponentException(failure.message ?: "Could not remove $name", failure)
            }
        }

        override fun removedMessage(): String = "Driver removed"
    }

    private class RemoteDriverEntry(private val driver: RemoteDriverCatalog.Entry) :
        ComponentEntry("remote-driver:${driver.name}:${Integer.toHexString(driver.url.hashCode())}", TYPE, driver.name, 0) {

        override fun label(): String = "${driver.name} • ${driver.repository}"
        override fun downloadUrl(): String = driver.url
        override fun sha256(): String? = driver.sha256
        override fun removable(): Boolean = false
        override fun isDriver(): Boolean = true

        override fun install(context: Context, sink: InstallSink) {
            sink.progress("Installing $name", -1)
            val installedId = try {
                RemoteDriverCatalog.installOrThrow(context, driver.url, driver.sha256) { percent ->
                    sink.progress("Downloading $name", percent)
                }
            } catch (failure: Downloader.DownloadException) {
                throw ComponentException("Unable to install $name: ${failure.userMessage()}", failure)
            }
            if (installedId.isEmpty()) {
                throw ComponentException("Unable to install $name: not a valid AdrenoTools driver package")
            }
        }

        override fun planRemoval(context: Context): RemovePlan? = null

        override fun remove(context: Context) = Unit
    }

    private companion object {
        const val TYPE = "AdrenoTools"
    }
}
