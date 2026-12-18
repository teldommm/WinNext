package com.winlite.runtime.process

internal object ProcessIcons {
    init {
        System.loadLibrary("winlite_x11")
    }

    @JvmStatic
    external fun nativeIcons(
        display: Long, records: ByteArray, previousKeys: LongArray, keys: LongArray, images: Array<ByteArray?>,
    )
}
