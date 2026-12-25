package container

import android.content.Context
import android.util.Log
import org.json.JSONObject
import storage.FileUtils
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.UUID

/** Wine is stopped throughout each transition. The marker is committed before touching user.reg. */
object SaveRegistry {
    private const val TAG = "SaveRegistry"
    const val FILE = "registry.reg"
    const val SESSION_FILE = "save_registry_session.json"
    const val USER_REG = "user.reg"
    private const val LOCAL = "save-registry-local.reg"
    private const val ACTIVE = "save-registry-active.reg"
    private const val EXPORT = "save-registry-export.reg"
    private const val WORK = "save-registry-work.reg"

    init { System.loadLibrary("file_operations") }

    private fun path(file: File): ByteArray = file.absolutePath.toByteArray()
    private fun pending(context: Context, id: String) =
        File(context.filesDir, "pending-${UUID.nameUUIDFromBytes(id.toByteArray())}.reg")

    private fun copy(source: File, target: File) {
        if (!source.isFile || !FileUtils.copy(source, target)) throw IOException("Cannot copy registry to $target")
    }

    private fun publish(context: Context, profile: File, id: String) {
        val staged = pending(context, id)
        if (Files.notExists(staged.toPath())) return
        if (SaveProfiles.readMetaId(profile) != id) throw IOException("Save profile changed")
        copy(staged, File(profile, FILE))
        if (!staged.delete()) throw IOException("Cannot clear pending registry")
    }

    /** A restore must not be overwritten later by an unpublished session. */
    @Synchronized
    @Throws(IOException::class)
    fun flushPending(context: Context, profile: File) {
        val id = SaveProfiles.readMetaId(profile) ?: throw IOException("Missing profile ID")
        publish(context, profile, id)
    }

    private fun record(marker: File, json: JSONObject, phase: String) {
        if (!FileUtils.writeString(marker, json.put("phase", phase).toString()))
            throw IOException("Cannot commit registry session")
    }

    @JvmStatic
    @Synchronized
    @Throws(IOException::class)
    fun beforeLaunch(context: Context, container: Container, profile: File) {
        val dir = context.filesDir
        val marker = File(dir, SESSION_FILE)
        val user = File(container.rootDir, ".wine/$USER_REG")
        val id = SaveProfiles.readMetaId(profile) ?: throw IOException("Missing profile ID")
        if (marker.exists() || !user.isFile) throw IOException("Wine registry unavailable")
        publish(context, profile, id)
        val saved = File(profile, FILE)
        val work = File(dir, WORK)
        val local = File(dir, LOCAL)
        val active = File(dir, ACTIVE)
        val session = JSONObject().put("profile", profile.absolutePath)
            .put("profileId", id).put("userReg", user.absolutePath)
        copy(user, local)
        if (Files.notExists(saved.toPath())) {
            if (!FileUtils.writeString(work, "WINE REGISTRY Version 2\n\n"))
                throw IOException("Cannot initialize registry")
        } else copy(saved, work)
        record(marker, session, "rollback")
        try {
            sync(path(work), path(user), null, false)
            copy(user, active)
            record(marker, session, "active")
        } catch (failure: IOException) {
            finishSession(context)
            throw failure
        }
    }

    /** Replaying any interrupted phase is safe, including after the local hive was restored. */
    @JvmStatic
    @Synchronized
    fun finishSession(context: Context): Boolean {
        val dir = context.filesDir
        val marker = File(dir, SESSION_FILE)
        if (Files.notExists(marker.toPath())) return true
        try {
            val session = JSONObject(FileUtils.readString(marker))
            val user = File(session.getString("userReg"))
            val profile = File(session.getString("profile"))
            val id = session.getString("profileId")
            val local = File(dir, LOCAL)
            val active = File(dir, ACTIVE)
            val work = File(dir, WORK)
            val staged = pending(context, id)
            val export = File(dir, EXPORT)
            if (Files.notExists(user.toPath())) {
                // Keep the remaining evidence together without blocking unrelated containers.
                val unresolved = File(dir, "unresolved-${UUID.randomUUID()}")
                if (!unresolved.mkdir()) throw IOException("Cannot archive registry session")
                for (file in listOf(local, active, work, export, marker)) {
                    if (file.exists() && !file.renameTo(File(unresolved, file.name)))
                        throw IOException("Cannot archive ${file.name}")
                }
                Log.w(TAG, "Wine registry missing, session archived at $unresolved")
                return true
            }
            when (session.getString("phase")) {
                "active" -> {
                    // Keep the original immutable so a deletion-only export can be replayed.
                    copy(work, export)
                    val changes = sync(path(user), path(export), path(active), false)
                    if (changes > 0) copy(export, staged)
                    record(marker, session, "rollback")
                }
                "rollback" -> Unit
                else -> throw IOException("Unknown registry session phase")
            }
            sync(path(local), path(user), null, true)
            if (!marker.delete()) throw IOException("Cannot clear registry session")
            listOf(local, active, work, export).forEach { it.delete() }
            publish(context, profile, id)
            return true
        } catch (failure: Exception) {
            Log.w(TAG, "Registry recovery pending", failure)
            return false
        }
    }

    @JvmStatic
    @Throws(IOException::class)
    private external fun sync(from: ByteArray, to: ByteArray, baseline: ByteArray?, restore: Boolean): Int
}
