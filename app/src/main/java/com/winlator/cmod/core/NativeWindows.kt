package com.winlator.cmod.core

import java.io.IOException

object NativeWindows {
    init {
        System.loadLibrary("winlite_files")
    }

    @Throws(IOException::class)
    @JvmStatic
    external fun readLink(file: ByteArray): Array<String>
    @Throws(IOException::class)
    @JvmStatic
    external fun writeLink(
        file: ByteArray,
        target: String?,
        args: String?,
        icon: String?,
        index: Int,
        size: Int,
        show: Int,
    )
    @JvmStatic
    external fun clipboardBytes(text: String?): ByteArray?
    @JvmStatic
    external fun clipboardText(data: ByteArray?): String?

    const val NAME = 0
    const val STEM = 1
    const val DIRECTORY = 2
    @JvmStatic
    external fun pathPart(path: String?, part: Int): String
    @JvmStatic
    external fun unix(path: String?): String
    @JvmStatic
    external fun dos(path: String?): String
    @JvmStatic
    external fun splitDrive(path: String?): Array<String>
    @Throws(IOException::class)
    @JvmStatic
    external fun `companion`(drive: String?, relative: String?): Array<String>
}
