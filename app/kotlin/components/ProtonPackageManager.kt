package components

import android.content.Context
import app.resources.BuildConfig
import storage.NativeFileIndex
import java.io.File

object ProtonPackageManager {
    const val DEFAULT_IDENTIFIER = BuildConfig.BUNDLED_PROTON_IDENTIFIER
    const val TITLE = BuildConfig.BUNDLED_PROTON_TITLE
    const val ASSET = BuildConfig.BUNDLED_PROTON_FILENAME

    @JvmStatic
    fun isKnownPackage(identifier: String?): Boolean = identifier == DEFAULT_IDENTIFIER

    @JvmStatic
    fun getInstallDir(context: Context, identifier: String?): File = File(ImageFs.find(context).rootDir, "opt/$identifier")

    @JvmStatic
    fun isInstalled(context: Context, identifier: String?): Boolean =
        identifier != null && ImageFsInstaller.isRuntimeInstalled(context, identifier)

    @JvmStatic
    fun getInstalledIdentifiers(context: Context): List<String> = ArrayList<String>().apply {
        if (isInstalled(context, DEFAULT_IDENTIFIER)) add(DEFAULT_IDENTIFIER)
        addAll(getInstalledUnlisted(context))
    }

    /** Installed Proton runtimes outside the bundled package list remain available. */
    @JvmStatic
    fun getInstalledUnlisted(context: Context): List<String> {
        val opt = File(ImageFs.find(context).rootDir, "opt")
        return NativeFileIndex.runtimes(opt, "proton-").filterNot(::isKnownPackage).sorted().toMutableList()
    }

    @JvmStatic
    fun deletePackage(context: Context, identifier: String?): Boolean =
        identifier != null && ImageFsInstaller.deleteRuntime(context, identifier)
}
