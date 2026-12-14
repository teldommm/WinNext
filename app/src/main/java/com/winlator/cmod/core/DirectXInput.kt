package com.winlator.cmod.core

import android.content.Context
import android.util.Log
import com.winlator.cmod.container.Container
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.inputcontrols.DirectXInputSlots
import com.winlator.cmod.winhandler.GamepadMode
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException

object DirectXInput {
    const val EXTRA_ENABLED = "directXInput"
    private const val ASSETS = "winlite-xinput/"
    private const val TAG = "DirectXInput"
    private val empty = ByteArray(0)

    @JvmStatic
    fun isEnabled(container: Container, shortcut: Shortcut?): Boolean {
        val fallback = container.getExtra(EXTRA_ENABLED, "0")
        return (if (shortcut == null) fallback else shortcut.getExtra(EXTRA_ENABLED, fallback)) == "1"
    }

    // Only the Android boundary knows about APK assets and their signed manifest.
    private class Assets(private val context: Context) {
        private val checksums = HashMap<String, String>()

        @Throws(IOException::class, JSONException::class)
        private fun verified(name: String): ByteArray {
            if (checksums.isEmpty()) {
                val files = JSONObject(FileUtils.readString(context, ASSETS + "manifest.json")).getJSONArray("files")
                for (index in 0 until files.length()) {
                    val item = files.getJSONObject(index)
                    checksums[item.getString("asset")] = item.getString("sha256")
                }
            }
            val expected = checksums[name]
            val data = FileUtils.read(context, ASSETS + name)
            if (expected?.length != 64 || data == null) {
                throw IOException("Missing XInput asset or checksum for $name")
            }
            if (!Sha256Util.verify(data, expected.toByteArray(Charsets.US_ASCII))) {
                throw IOException("Invalid XInput checksum for $name")
            }
            return data
        }
    }

    @JvmStatic
    @Synchronized
    fun configure(
        context: Context, prefix: File, tmpDir: File, arm64ec: Boolean,
        enabled: Boolean, gamepadMode: Int, shortcut: Shortcut?, env: EnvVars,
    ): DirectXInputSlots? {
        val active = enabled && (gamepadMode == GamepadMode.BOTH || gamepadMode == GamepadMode.XINPUT)
        var slots: DirectXInputSlots? = null
        var root: ByteArray? = null
        try {
            System.loadLibrary("winlator")
            root = prefix.canonicalPath.toByteArray()
            val existing = env.get("WINEDLLOVERRIDES")
            if (active) slots = DirectXInputSlots.open(tmpDir)
            val suffix = prepare(
                root,
                if (active) existing.toByteArray() else empty,
                if (active) shortcut?.path?.toByteArray() ?: empty else empty,
                arm64ec,
                if (active) Assets(context) else null,
            )
            if (suffix.isEmpty()) {
                slots?.close()
                return null
            }
            env.put("WINEDLLOVERRIDES", (if (existing.isEmpty()) "" else "$existing;") + suffix.toString(Charsets.UTF_8))
            env.put(DirectXInputSlots.ENV_SLOTS, slots!!.environmentValue())
            return slots
        } catch (error: Throwable) {
            if (!isConfigurationError(error)) throw error
            slots?.close()
            // The installation batch has rolled back. Disable a previous managed installation
            // because this launch has no live slot session.
            if (active && root != null) {
                try {
                    prepare(root, empty, empty, false, null)
                } catch (restoreError: Throwable) {
                    if (!isConfigurationError(restoreError)) throw restoreError
                    error.addSuppressed(restoreError)
                }
            }
            Log.w(TAG, "Cannot configure Direct XInput", error)
            return null
        }
    }

    private fun isConfigurationError(error: Throwable): Boolean =
        error is IOException || error is JSONException || error is LinkageError || error is SecurityException

    @JvmStatic
    @Throws(IOException::class, JSONException::class)
    private external fun prepare(
        prefix: ByteArray, overrides: ByteArray, command: ByteArray, arm64ec: Boolean, assets: Assets?,
    ): ByteArray
}
