package com.winlite.runtime.cpu

/** Only lifecycle and power changes cross JNI. The native worker owns all periodic work. */
object ThreadAffinity {
    @JvmStatic
    fun load(): Boolean = try {
        System.loadLibrary("winlite_x11")
        true
    } catch (_: UnsatisfiedLinkError) {
        false
    } catch (_: SecurityException) {
        false
    }

    @JvmStatic external fun create(cpus: Int): Long
    @JvmStatic external fun hintsAvailable(): Boolean
    @JvmStatic external fun placement(handle: Long, enabled: Boolean)
    @JvmStatic external fun hints(handle: Long, display: Long, limited: Boolean)
    @JvmStatic external fun power(handle: Long, limited: Boolean)
    @JvmStatic external fun stop(handle: Long)
    @JvmStatic external fun destroy(handle: Long)
}
