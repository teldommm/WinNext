package com.winlator.cmod.xenvironment

import android.content.Context
import com.winlator.cmod.core.FileUtils
import com.winlator.cmod.core.WineInfo
import java.io.File
import java.io.IOException

class ImageFs private constructor(val rootDir: File) {
    var winePath: String? = "$rootDir/opt/${WineInfo.MAIN_WINE_VERSION.identifier()}"
    @JvmField val home_path = "$rootDir$HOME_PATH"
    @JvmField val cache_path = "$rootDir$CACHE_PATH"
    @JvmField val config_path = "$rootDir$CONFIG_PATH"
    @JvmField val wineprefix = "$rootDir$WINEPREFIX"

    val isValid: Boolean
        get() = rootDir.isDirectory && imgVersionFile.exists()

    val version: Int
        get() {
            val file = imgVersionFile
            return if (file.exists()) FileUtils.readLines(file)[0].toInt() else 0
        }

    fun createImgVersionFile(version: Int) {
        configDir.mkdirs()
        val file = imgVersionFile
        try {
            file.createNewFile()
            FileUtils.writeString(file, version.toString())
        } catch (error: IOException) {
            error.printStackTrace()
        }
    }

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
