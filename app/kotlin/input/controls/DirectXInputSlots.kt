package com.winlator.cmod.inputcontrols

/** Owns the native shared-slot session for the WinLite Direct XInput DLLs. */
class DirectXInputSlots internal constructor(private var session: Long) : AutoCloseable {
    // Writers hold this monitor across JNI, excluding close/munmap.
    fun handleLocked(): Long {
        assert(Thread.holdsLock(this))
        return session
    }

    @Synchronized
    override fun close() {
        if (session == 0L) return
        nativeClose(session)
        session = 0L
    }

    private companion object {
        @JvmStatic private external fun nativeClose(session: Long)
    }
}
