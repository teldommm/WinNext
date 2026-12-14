package com.winlator.cmod.core

import android.content.Context
import com.winlator.cmod.container.Container
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File

object WineStartMenuCreator {
    private fun parseShowCommand(value: String): Int = when (value) {
        "SW_SHOWMAXIMIZED" -> MSLink.SW_SHOWMAXIMIZED.toInt()
        "SW_SHOWMINNOACTIVE" -> MSLink.SW_SHOWMINNOACTIVE.toInt()
        else -> MSLink.SW_SHOWNORMAL.toInt()
    }

    private fun createMenuEntry(item: JSONObject, directory: File) {
        val name = item.getString("name")
        if (item.has("children")) {
            val childDir = File(directory, name)
            childDir.mkdirs()
            val children = item.getJSONArray("children")
            for (index in 0 until children.length()) createMenuEntry(children.getJSONObject(index), childDir)
        } else {
            val options = MSLink.Options().apply {
                targetPath = item.getString("path")
                cmdArgs = item.optString("cmdArgs")
                iconLocation = item.optString("iconLocation", targetPath)
                iconIndex = item.optInt("iconIndex", 0)
                if (item.has("showCommand")) showCommand = parseShowCommand(item.getString("showCommand"))
            }
            MSLink.createFile(options, File(directory, "$name.lnk"))
        }
    }

    private fun removeMenuEntry(item: JSONObject, directory: File) {
        val name = item.getString("name")
        if (item.has("children")) {
            val childDir = File(directory, name)
            val children = item.getJSONArray("children")
            for (index in 0 until children.length()) removeMenuEntry(children.getJSONObject(index), childDir)
            if (FileUtils.isEmpty(childDir)) childDir.delete()
        } else {
            File(directory, "$name.lnk").delete()
        }
    }

    private fun removeOldMenu(menuFile: File, directory: File) {
        if (!menuFile.isFile) return
        val entries = JSONArray(FileUtils.readString(menuFile))
        for (index in 0 until entries.length()) removeMenuEntry(entries.getJSONObject(index), directory)
    }

    @JvmStatic
    fun create(context: Context, container: Container) {
        try {
            val directory = container.startMenuDir
            val menuFile = File(container.rootDir, ".startmenu")
            removeOldMenu(menuFile, directory)
            val entries = JSONArray(FileUtils.readString(context, "wine_startmenu.json"))
            FileUtils.writeString(menuFile, entries.toString())
            for (index in 0 until entries.length()) createMenuEntry(entries.getJSONObject(index), directory)
        } catch (_: JSONException) {
            // A malformed menu cannot be installed.
        }
    }
}
