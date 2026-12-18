package components

import android.content.Context
import runtime.wine.WineInfo
import storage.FileUtils
import java.io.File

class ImageFs private constructor(val rootDir: File) {
    var winePath: String? = "$rootDir/opt/${WineInfo.MAIN_WINE_VERSION.identifier()}"
    @JvmField val home_path = "$rootDir$HOME_PATH"
    @JvmField val cache_path = "$rootDir$CACHE_PATH"
    @JvmField val config_path = "$rootDir$CONFIG_PATH"
    @JvmField val wineprefix = "$rootDir$WINEPREFIX"

    val isValid: Boolean
        get() = rootDir.isDirectory && version > 0 && !ImageFsInstaller.hasCoreTransaction(this)

    val version: Int
        get() = FileUtils.readString(imgVersionFile).trim().toIntOrNull() ?: 0

    fun createImgVersionFile(version: Int): Boolean =
        (configDir.isDirectory || configDir.mkdirs()) && FileUtils.writeString(imgVersionFile, version.toString())

    val configDir: File get() = File(rootDir, ".winlator")
    val imgVersionFile: File get() = File(configDir, ".img_version")
    val tmpDir: File get() = File(rootDir, "usr/tmp")
    val libDir: File get() = File(rootDir, "usr/lib")
    val binDir: File get() = File(rootDir, "usr/bin")
    val shareDir: File get() = File(rootDir, "usr/share")

    override fun toString(): String = rootDir.path

    companion object {
        const val USER = "xuser"
        const val HOME_PATH = "/home/$USER"
        const val CACHE_PATH = "$HOME_PATH/.cache"
        const val CONFIG_PATH = "$HOME_PATH/.config"
        const val WINEPREFIX = "$HOME_PATH/.wine"

        @JvmStatic
        fun find(context: Context): ImageFs = find(File(context.filesDir, "imagefs"))

        @JvmStatic
        fun find(rootDir: File): ImageFs = ImageFs(rootDir)
    }
}
