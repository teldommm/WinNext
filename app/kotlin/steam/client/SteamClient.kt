// JNI symbols depend on this package path and class name.
package com.winlite.feature.stores.steam.winlitesteam

import timber.log.Timber

// JVM-side entry point to the native Steam client library.
object WinLiteSteamClient {

    @Volatile
    private var loaded: Boolean = false

    // Load libwinlite_steam.so once; failed loads can be retried.
    fun ensureLoaded() {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            System.loadLibrary("winlite_steam")
            loaded = true
            Timber.tag(TAG).i("libwinlite_steam.so loaded, native version = %s", nativeVersion())
        }
    }

    // Native library semver string.
    fun version(): String {
        ensureLoaded()
        return nativeVersion()
    }

    @JvmStatic
    private external fun nativeVersion(): String

    private const val TAG = "WinLiteSteamClient"
}
