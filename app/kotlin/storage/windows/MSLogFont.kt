package com.winlite.storage.windows

/** Wine WindowMetrics uses the fixed-width LOGFONTW record. */
object MSLogFont {
    init {
        System.loadLibrary("winlite_files")
    }

    @JvmStatic
    fun windowFont(weight: Int): ByteArray =
        serialize(-11, 0, 0, 0, weight, 0, 0, 0, 0, 0, 0, 0, 34, "Tahoma")

    @JvmStatic
    external fun serialize(
        height: Int,
        width: Int,
        escapement: Int,
        orientation: Int,
        weight: Int,
        italic: Int,
        underline: Int,
        strikeOut: Int,
        charset: Int,
        outPrecision: Int,
        clipPrecision: Int,
        quality: Int,
        pitchAndFamily: Int,
        face: String?,
    ): ByteArray
}
