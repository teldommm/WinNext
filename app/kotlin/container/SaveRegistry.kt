package com.winlator.cmod.container

import android.content.Context
import android.util.Log
import com.winlator.cmod.core.FileUtils
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.UUID

/**
 * Imports a profile's registry sections into user.reg before launch and exports changed sections
 * after Wine stops. The session marker lets the next launch recover a missed export.
 */
object SaveRegistry {
    private const val TAG = "SaveRegistry"

    const val FILE = "registry.reg"
    const val SESSION_FILE = "save_registry_session.json"
    const val USER_REG = "user.reg"

    init {
        System.loadLibrary("winlite_files")
    }

    private fun path(file: File): ByteArray = file.absolutePath.toByteArray()

    @JvmStatic
    @Synchronized
    @Throws(IOException::class)
    fun beforeLaunch(context: Context, container: Container, profile: File) {
        val userReg = File(File(container.rootDir, ".wine"), USER_REG)
        if (!userReg.isFile) {
            Log.w(TAG, "No user.reg in container ${container.id}, registry not synced")
            return
        }
        val saved = File(profile, FILE)
        val pending = pendingFile(context, profile, SaveProfiles.readMetaId(profile))
        if (pending.isFile) {
            sync(path(pending), path(saved), true, 0)
            if (!pending.delete()) throw IOException("Cannot clear pending registry changes")
        }
        if (saved.isFile) {
            val count = sync(path(saved), path(userReg), false, 0)
            if (count > 0) Log.i(TAG, "Imported $count registry keys from ${profile.name}")
        }
        writeSession(context, profile, userReg, System.currentTimeMillis() / 1000)
    }

    /** Call while Wine is stopped, after the game exits or before the next launch. */
    @JvmStatic
    @Synchronized
    fun finishSession(context: Context?): Boolean {
        val marker = sessionFile(context)?.takeIf { it.isFile } ?: return true
        try {
            val json = JSONObject(FileUtils.readString(marker))
            val profile = File(json.getString("profile"))
            val userReg = File(json.getString("userReg"))
            val started = json.getLong("startedAt")
            if (Files.notExists(userReg.toPath())) {
                // A deleted container has no hive to export. Retain the old marker for recovery.
                val orphan = File(marker.parentFile, "unresolved-${UUID.randomUUID()}.json")
                if (!marker.renameTo(orphan)) throw IOException("Cannot archive stale registry session")
                Log.w(TAG, "Missing Wine registry, session archived at $orphan")
                return true
            }
            try {
                val count = sync(path(userReg), path(File(profile, FILE)), true, started)
                if (count > 0) Log.i(TAG, "Saved $count registry keys to ${profile.name}")
            } catch (unavailable: IOException) {
                // Freeze the delta before another game can change this container's user.reg.
                val pending = pendingFile(checkNotNull(context), profile, json.takeUnless { it.isNull("profileId") }?.optString("profileId"))
                sync(path(userReg), path(pending), true, started)
                Log.w(TAG, "Registry changes staged locally for the next profile launch", unavailable)
            }
            if (!marker.delete() && marker.exists()) throw IOException("Cannot clear registry session")
            return true
        } catch (e: Exception) {
            Log.w(TAG, "Registry export pending", e)
            return false
        }
    }

    private fun pendingFile(context: Context, profile: File, id: String?): File {
        val key = if (id.isNullOrEmpty()) path(profile) else id.toByteArray()
        return File(context.filesDir, "pending-${UUID.nameUUIDFromBytes(key)}.reg")
    }

    private fun sessionFile(context: Context?): File? =
        context?.filesDir?.let { File(it, SESSION_FILE) }

    @Throws(IOException::class)
    private fun writeSession(context: Context, profile: File, userReg: File, startedAt: Long) {
        val marker = sessionFile(context)
        if (marker == null || marker.exists()) throw IOException("Registry session unavailable")
        try {
            val json = JSONObject()
                .put("profile", profile.absolutePath)
                .put("profileId", SaveProfiles.readMetaId(profile))
                .put("userReg", userReg.absolutePath)
                .put("startedAt", startedAt)
            if (!FileUtils.writeString(marker, json.toString())) throw IOException("Cannot save session")
        } catch (e: Exception) {
            throw IOException("Could not write registry session marker", e)
        }
    }

    @JvmStatic
    @Throws(IOException::class)
    private external fun sync(from: ByteArray, to: ByteArray, exporting: Boolean, startedAt: Long): Int
}
