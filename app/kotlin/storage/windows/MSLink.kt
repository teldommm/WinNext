package com.winlite.storage.windows

import android.content.Context
import android.util.Log
import com.winlite.components.ImageFs
import com.winlite.container.Container
import com.winlite.container.NativeShortcut
import com.winlite.storage.FileUtils
import com.winlite.storage.NativeFiles
import java.io.File
import java.io.IOException

object MSLink {
    const val SW_SHOWNORMAL: Byte = 1
    const val SW_SHOWMAXIMIZED: Byte = 3
    const val SW_SHOWMINNOACTIVE: Byte = 7

    class Options {
        @JvmField var targetPath: String? = null
        @JvmField var cmdArgs: String? = null
        @JvmField var iconLocation: String? = null
        @JvmField var iconIndex: Int = 0
        @JvmField var fileSize: Int = 0
        @JvmField var showCommand: Int = SW_SHOWNORMAL.toInt()
    }

    @JvmStatic
    fun createFile(options: Options, outputFile: File): Boolean {
        return try {
            NativeWindows.writeLink(
                NativeFiles.path(outputFile), options.targetPath, options.cmdArgs,
                options.iconLocation, options.iconIndex, options.fileSize, options.showCommand,
            )
            true
        } catch (error: IOException) {
            Log.w("MSLink", "Cannot write shortcut", error)
            false
        }
    }

    @JvmStatic
    fun createDesktopFile(file: File, context: Context, container: Container): Boolean = try {
        val link = NativeWindows.readLink(NativeFiles.path(file))
        val name = FileUtils.getBasename(file.name)
        val entry = NativeShortcut.createWithEnvironment(
            container, name, ImageFs.find(context).wineprefix, link[0], link[1], null, -1, true,
        )
        FileUtils.writeString(File(file.parentFile, "$name.desktop"), entry)
    } catch (_: IOException) {
        false
    }
}
