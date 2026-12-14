package com.winlator.cmod.components

import android.content.Context
import com.winlator.cmod.contents.AdrenotoolsManager
import com.winlator.cmod.contents.ContentProfile.ContentType
import com.winlator.cmod.contents.ContentsManager
import com.winlator.cmod.contents.RemoteDriverCatalog
import com.winlator.cmod.core.Downloader
import java.util.Collections

/** Catalog shared by the component manager and runtime and driver pickers. */
class ComponentCatalog(
    private val context: Context,
    private val contentsManager: ContentsManager,
    private val adrenotools: AdrenotoolsManager,
) {
    constructor(context: Context) : this(context, ContentsManager(context), AdrenotoolsManager(context))

    private val contents = ContentsSource(contentsManager)
    private val proton = ProtonSource()
    private val drivers = DriverSource(adrenotools)
    private val sources = Collections.unmodifiableList(listOf(contents, proton, drivers))

    fun contentsManager(): ContentsManager = contentsManager
    fun adrenotools(): AdrenotoolsManager = adrenotools
    fun contents(): ContentsSource = contents
    fun sources(): List<ComponentSource> = sources

    fun entries(): List<ComponentEntry> = entries(includeDrivers = true)
    fun componentEntries(): List<ComponentEntry> = entries(includeDrivers = false)

    private fun entries(includeDrivers: Boolean): List<ComponentEntry> = buildList {
        for (source in sources) {
            if (!includeDrivers && source === drivers) continue
            try {
                addAll(source.entries(context))
            } catch (_: RuntimeException) {
                // A broken source must not hide the other sources.
            }
        }
    }

    /** Refreshes the requested sources for a picker, retaining the available rows on failure. */
    fun refreshQuietly(includeDrivers: Boolean) {
        for (source in sources) {
            if (!includeDrivers && source === drivers) continue
            try {
                source.refresh(context)
            } catch (_: Exception) {
                // The component manager reports refresh failures separately.
            }
        }
    }

    /** Installs a catalog component and returns its installed version name. */
    fun installContent(typeName: String, version: String): InstallOutcome {
        val type = ContentType.getTypeByName(typeName)
            ?: return InstallOutcome.failed("Unknown component type $typeName")
        val refreshError = try {
            contents.refresh(context)
            null
        } catch (failure: ComponentException) {
            failure.message
        }
        val profile = contents.findRemote(type, version) ?: return InstallOutcome.failed(
            "$version is not in the component list" + (refreshError?.let { " ($it)" } ?: ""),
        )

        return try {
            val installed = contents.installRemote(context, profile, NO_PROGRESS)
            InstallOutcome.ok(installed.verName ?: version)
        } catch (failure: ComponentException) {
            InstallOutcome.failed(failure.message)
        } catch (_: RuntimeException) {
            InstallOutcome.failed("Unable to install $version")
        } finally {
            ContentsManager.cleanTmpDir(context)
            contentsManager.syncContents()
        }
    }

    /** Installs the selected Wine or Proton runtime and returns its container identifier. */
    fun installRuntime(identifier: String, typeName: String, version: String): InstallOutcome {
        val packageEntry = proton.entryFor(context, identifier)
        if (packageEntry != null) return installProton(identifier, packageEntry)

        val outcome = installContent(typeName, version)
        val installedVersion = outcome.id ?: return outcome
        val type = ContentType.getTypeByName(typeName)
        val newest = contentsManager.getInstalledProfiles(type)
            .filter { it.verName == installedVersion }
            .maxByOrNull { it.verCode }
        return if (newest != null) InstallOutcome.ok(ContentsManager.getEntryName(newest))
        else InstallOutcome.failed("Unable to install $version: it was not found after installing")
    }

    private fun installProton(identifier: String, entry: ComponentEntry): InstallOutcome {
        if (entry.installed) return InstallOutcome.ok(identifier)
        return try {
            entry.install(context, NO_PROGRESS)
            InstallOutcome.ok(identifier)
        } catch (failure: ComponentException) {
            InstallOutcome.failed(failure.message)
        } catch (_: RuntimeException) {
            InstallOutcome.failed("Unable to install ${entry.name}")
        }
    }

    fun installDriver(url: String, sha256: String?): InstallOutcome = try {
        val id = RemoteDriverCatalog.installOrThrow(context, url, sha256)
        if (id.isEmpty()) InstallOutcome.failed("Not a valid AdrenoTools driver package")
        else InstallOutcome.ok(id)
    } catch (failure: Downloader.DownloadException) {
        InstallOutcome.failed(failure.userMessage())
    } catch (_: RuntimeException) {
        InstallOutcome.failed("Unable to install the driver")
    }

    private companion object {
        val NO_PROGRESS = InstallSink { _, _ -> }
    }
}
