package com.winlite.components

import android.content.Context
import com.winlite.platform.Callback
import com.winlite.storage.FileUtils
import com.winlite.storage.NativeFileIndex
import com.winlite.storage.network.Downloader
import java.io.File

object ProtonPackageManager {
    const val DEFAULT_IDENTIFIER = "proton-9.0-arm64ec"
    // Source of the runtime bundled by the Gradle downloadProton task.
    private const val BUNDLED_URL = "https://github.com/teldommm/WinLite/releases/download/Assest/proton-9.0-arm64ec.tar.zst"

    class PackageInfo @JvmOverloads constructor(
        @JvmField val identifier: String,
        @JvmField val title: String,
        @JvmField val fileName: String,
        @JvmField val partSizes: LongArray?,
        @JvmField val directUrl: String? = null,
        @JvmField val sha256: String? = null,
    )

    private val packages = listOf(
        PackageInfo(
            DEFAULT_IDENTIFIER,
            "Proton 9 arm64ec",
            "proton-9.0-arm64ec.tar.zst",
            longArrayOf(65421756L),
            BUNDLED_URL,
            "2483eed26069968f5221295b7975a65bb1320d30fced8d0cd4458eeb93dd7b8b",
        )
    )

    @JvmStatic
    fun getPackages(): List<PackageInfo> = ArrayList(packages)

    @JvmStatic
    fun getPackage(identifier: String?): PackageInfo? = packages.firstOrNull { it.identifier == identifier }

    @JvmStatic
    fun isKnownPackage(identifier: String?): Boolean = getPackage(identifier) != null

    @JvmStatic
    fun getInstallDir(context: Context, identifier: String?): File = File(ImageFs.find(context).rootDir, "opt/$identifier")

    @JvmStatic
    fun isInstalled(context: Context, identifier: String?): Boolean = NativeFileIndex.populated(getInstallDir(context, identifier))

    @JvmStatic
    fun getInstalledIdentifiers(context: Context): List<String> = ArrayList<String>().apply {
        for (info in packages) {
            if (isInstalled(context, info.identifier)) add(info.identifier)
        }
        addAll(getInstalledUnlisted(context))
    }

    /** Installed Proton runtimes outside the bundled package list remain available. */
    @JvmStatic
    fun getInstalledUnlisted(context: Context): List<String> {
        val opt = File(ImageFs.find(context).rootDir, "opt")
        return NativeFileIndex.runtimes(opt, "proton-").filterNot(::isKnownPackage).sorted().toMutableList()
    }

    @JvmStatic
    @Throws(Downloader.DownloadException::class)
    fun downloadPackageOrThrow(packageInfo: PackageInfo?, output: File?, progressCallback: Callback<Int>?) {
        val url = packageInfo?.directUrl
        if (url == null || output == null) {
            throw Downloader.DownloadException(Downloader.Reason.INVALID_URL, "This package has no download address")
        }
        val size = packageInfo.partSizes?.firstOrNull() ?: 0L
        val options = Downloader.Options().expectedSize(size).sha256(packageInfo.sha256)
        if (progressCallback != null) {
            options.progress { percent -> if (percent >= 0) progressCallback.call(percent) }
        }
        Downloader.downloadToFile(url, output, options)
    }

    @JvmStatic
    fun installPackage(context: Context, identifier: String, archiveFile: File?): Boolean {
        if (ImageFsInstaller.installWineArchive(context, identifier, archiveFile) && isInstalled(context, identifier)) {
            return true
        }
        deletePackage(context, identifier)
        return false
    }

    @JvmStatic
    fun deletePackage(context: Context, identifier: String?) {
        FileUtils.delete(getInstallDir(context, identifier))
    }
}
