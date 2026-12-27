package runtime.cpu

/** The native worker schedules sampling and reports on all supported Android versions. */
object ThreadAffinity {
    @JvmStatic
    fun load(): Boolean = try {
        System.loadLibrary("x11_server")
        true
    } catch (_: UnsatisfiedLinkError) {
        false
    } catch (_: SecurityException) {
        false
    }

    @JvmStatic external fun create(cpus: Int): Long
    @JvmStatic external fun hintsAvailable(manager: Any?): Boolean
    @JvmStatic external fun placement(handle: Long, enabled: Boolean)
    @JvmStatic external fun hints(handle: Long, display: Long, limited: Boolean)
    @JvmStatic external fun power(handle: Long, limited: Boolean)
    @JvmStatic external fun stop(handle: Long)
    @JvmStatic external fun destroy(handle: Long)
}
