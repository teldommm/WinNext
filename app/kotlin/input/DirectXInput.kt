package com.winlator.cmod.core

import android.content.Context
import android.content.res.AssetManager
import android.util.Log
import com.winlator.cmod.container.Container
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.inputcontrols.DirectXInputSlots
import com.winlator.cmod.winhandler.GamepadMode
import java.io.File
import java.io.IOException

object DirectXInput {
    const val EXTRA_ENABLED = "directXInput"
    private const val TAG = "DirectXInput"

    @JvmStatic
    fun isEnabled(container: Container, shortcut: Shortcut?): Boolean {
        val fallback = container.getExtra(EXTRA_ENABLED, "0")
        return (if (shortcut == null) fallback else shortcut.getExtra(EXTRA_ENABLED, fallback)) == "1"
    }

    @JvmStatic
    @Synchronized
    fun configure(
        context: Context, prefix: File, tmpDir: File, arm64ec: Boolean,
        enabled: Boolean, gamepadMode: Int, shortcut: Shortcut?, env: EnvVars,
    ): DirectXInputSlots? {
        val active = enabled && (gamepadMode == GamepadMode.BOTH || gamepadMode == GamepadMode.XINPUT)
        try {
            System.loadLibrary("winlator")
            val values = arrayOfNulls<ByteArray>(2)
            val handle = prepare(
                prefix.canonicalPath.toByteArray(), tmpDir.absolutePath.toByteArray(),
                env.get("WINEDLLOVERRIDES").toByteArray(), shortcut?.path.orEmpty().toByteArray(),
                arm64ec, if (active) context.assets else null, values,
            )
            if (handle == 0L) return null
            val slots = DirectXInputSlots(handle)
            try {
                env.put("WINEDLLOVERRIDES", checkNotNull(values[0]).toString(Charsets.UTF_8))
                env.put("WINLITE_XINPUT_SLOTS", checkNotNull(values[1]).toString(Charsets.UTF_8))
                return slots
            } catch (error: Throwable) {
                slots.close()
                throw error
            }
        } catch (error: Throwable) {
            if (error !is IOException && error !is LinkageError && error !is SecurityException) throw error
            Log.w(TAG, "Cannot configure Direct XInput", error)
            return null
        }
    }

    @JvmStatic
    @Throws(IOException::class)
    private external fun prepare(
        prefix: ByteArray, tmpDir: ByteArray, overrides: ByteArray, command: ByteArray,
        arm64ec: Boolean, assets: AssetManager?, values: Array<ByteArray?>,
    ): Long
}
