package steam

import app.resources.R
import ui.uiStr
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.mutableIntStateOf
import com.bumptech.glide.Glide
import org.json.JSONObject
import platform.ApplicationTasks
import storage.FileUtils
import storage.NativeFileIndex
import storage.NativeLibraryIndex
import ui.library.LibraryItem
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

object SteamLibrary {
    private val artworkRevision = mutableIntStateOf(0)
    val artworkVersion get() = artworkRevision.intValue
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val invalidateArtwork = Runnable { artworkRevision.intValue++ }
    private val images = ApplicationTasks(2)
    private val requested = ConcurrentHashMap.newKeySet<String>()
    fun appId(path: String): Int? = path.removePrefix("steam://").takeIf { path.startsWith("steam://") }?.toIntOrNull()
    fun items(context: Context, json: String, filterType: String = "game"): List<LibraryItem> {
        val apps = runCatching { JSONObject(json).optJSONArray("owned_apps") }.getOrNull()
        val owned = (0 until (apps?.length() ?: 0)).mapNotNull { index ->
            apps?.optJSONObject(index)?.takeIf { it.optInt("id") > 0 }
        }
        val installed = linkedMapOf<Int, JSONObject>()
        NativeLibraryIndex.installed(context.filesDir, false) { id, data ->
            val common = runCatching { JSONObject(checkNotNull(data)).optJSONObject("common") }.getOrNull()
            installed[id] = JSONObject().put("id", id)
                .put("type", common?.optString("type").orEmpty().ifBlank { "game" })
                .put("name", common?.optString("name").orEmpty().ifBlank { uiStr(R.string.steam_ui_game) })
        }
        val artworkNames = NativeFileIndex.names(File(context.cacheDir, "steam-art"))?.toSet().orEmpty()
        val preferences = context.getSharedPreferences("steam-settings", 0)
        return (owned + installed.values).distinctBy { it.optInt("id") }.mapNotNull { app ->
            val id = app.optInt("id")
            val local = installed[id]
            val type = app.optString("type").trim().ifBlank { local?.optString("type").orEmpty() }
                .ifBlank { if (local != null) "game" else "" }
            if (!type.equals(filterType, true)) return@mapNotNull null
            LibraryItem("steam-$id", "steam://$id",
                app.optString("name").ifBlank { local?.optString("name").orEmpty() }.ifBlank { uiStr(R.string.ui_app, id) },
                if (local != null) uiStr(R.string.ui_steam_installed) else uiStr(R.string.ui_steam_not_installed),
                artwork(context, id, "cover").takeIf { "$id-cover.jpg" in artworkNames }?.path,
                false, null,
                artwork(context, id, "banner").takeIf { "$id-banner.jpg" in artworkNames }?.path,
                null, null, preferences.getBoolean("favorite-$id", false), steamInstalled = local != null)
        }
    }
    private fun artwork(context: Context, id: Int, kind: String) = File(context.cacheDir, "steam-art/$id-$kind.jpg")
    fun requestArtwork(context: Context, path: String, kind: String) {
        val id = appId(path) ?: return
        val type = if (kind.contains("banner", true)) "banner" else "cover"
        val target = artwork(context, id, type)
        if (target.isFile || !requested.add("$id-$type")) return
        val app = context.applicationContext
        images.launch {
            try {
                val image = if (type == "cover") "library_600x900_2x.jpg" else "header.jpg"
                val request = Glide.with(app).downloadOnly().load("https://shared.steamstatic.com/store_item_assets/steam/apps/$id/$image").submit()
                try {
                    val file = request.get(25, TimeUnit.SECONDS)
                    target.parentFile?.mkdirs(); check(FileUtils.copy(file, target)) { "Cannot save Steam artwork" }
                    main.removeCallbacks(invalidateArtwork); main.postDelayed(invalidateArtwork, 500)
                } finally { Glide.with(app).clear(request) }
            } catch (_: Exception) { requested.remove("$id-$type") }
        }
    }
    fun open(context: Context, path: String) {
        val id = appId(path)
        if (id != null && File(context.filesDir, "steam-library/$id.json").isFile) {
            context.startActivity(Intent(context, SteamActivity::class.java).putExtra("steam_app_id", id))
            return
        }
        appId(path)?.let { SteamSheets.game(context, it) }
    }
}
