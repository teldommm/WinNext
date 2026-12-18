package com.winlite.runtime.wine

import android.content.Context
import android.util.Log
import com.winlite.container.Container
import com.winlite.storage.FileUtils
import com.winlite.storage.windows.MSLink
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONException
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path

object WineStartMenuCreator {
    private fun parseShowCommand(value: String): Int = when (value) {
        "SW_SHOWMAXIMIZED" -> MSLink.SW_SHOWMAXIMIZED.toInt()
        "SW_SHOWMINNOACTIVE" -> MSLink.SW_SHOWMINNOACTIVE.toInt()
        else -> MSLink.SW_SHOWNORMAL.toInt()
    }

    private fun collectEntries(entries: JSONArray, directory: Path, result: MutableMap<Path, JSONObject>) {
        for (index in 0 until entries.length()) {
            val item = entries.getJSONObject(index)
            val name = item.getString("name")
            if (name.isBlank() || name == "." || name == ".." || '/' in name || '\\' in name) {
                throw IOException("Invalid Wine Start Menu name")
            }
            if (item.has("children")) collectEntries(item.getJSONArray("children"), directory.resolve(name), result)
            else result[directory.resolve("$name.lnk")] = item
        }
    }

    @JvmStatic
    fun create(context: Context, container: Container) {
        val root = container.rootDir ?: throw IOException("Container root is unavailable")
        val directory = container.startMenuDir.toPath()
        val menuFile = File(root, ".startmenu")
        val entries = JSONArray(FileUtils.readString(context, "wine_startmenu.json"))
        val desired = linkedMapOf<Path, JSONObject>()
        collectEntries(entries, directory, desired)
        val old = linkedMapOf<Path, JSONObject>()
        if (menuFile.isFile) {
            try {
                collectEntries(JSONArray(FileUtils.readString(menuFile)), directory, old)
            } catch (error: JSONException) {
                old.clear()
                Log.w("WineStartMenu", "Could not read the previous Start Menu manifest", error)
            }
        }
        WineUtils.stagePrefixChanges(root.toPath()) { staging ->
            val changes = linkedMapOf<Path, Path?>()
            for ((destination, item) in desired) {
                val options = MSLink.Options().apply {
                    targetPath = item.getString("path")
                    cmdArgs = item.optString("cmdArgs")
                    iconLocation = item.optString("iconLocation", targetPath.orEmpty())
                    iconIndex = item.optInt("iconIndex", 0)
                    if (item.has("showCommand")) showCommand = parseShowCommand(item.getString("showCommand"))
                }
                Files.createDirectories(destination.parent)
                val prepared = staging.resolve("menu-${changes.size}.lnk")
                if (!MSLink.createFile(options, prepared.toFile())) throw IOException("Cannot stage $destination")
                changes[destination] = prepared
            }
            for (path in old.keys - desired.keys) changes[path] = null
            val manifest = staging.resolve("startmenu")
            if (!FileUtils.writeString(manifest.toFile(), entries.toString())) {
                throw IOException("Cannot save the Wine Start Menu manifest")
            }
            changes[menuFile.toPath()] = manifest
            changes
        }
    }
}
