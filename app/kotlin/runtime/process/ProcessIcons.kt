package runtime.process

internal object ProcessIcons {
    init {
        System.loadLibrary("x11_server")
    }

    @JvmStatic
    external fun nativeIcons(
        display: Long, records: ByteArray, previousKeys: LongArray, keys: LongArray, images: Array<ByteArray?>,
    )
}
