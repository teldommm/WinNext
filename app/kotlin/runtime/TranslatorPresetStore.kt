package com.winlator.cmod.core

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.widget.Toast
import androidx.preference.PreferenceManager
import com.winlator.cmod.R
import com.winlator.cmod.ui.UiStrings
import com.winlator.cmod.ui.toast.WinToast
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.PrintWriter
import java.util.regex.Pattern

internal class TranslatorPresetStore(private val context: Context, private val prefix: String) {
    private val preferences: SharedPreferences = PreferenceManager.getDefaultSharedPreferences(context)
    private val key = "${prefix}_custom_presets"

    fun entries(): List<Array<String>> = rows().map { fieldSeparator.split(it, -1) }

    fun nextId(): Int = nextId(rows())

    fun edit(id: String?, name: String, environment: EnvVars) {
        synchronized(writeLock) {
            val records = rows().toMutableList()
            if (id == null) {
                records.add("CUSTOM-${nextId(records)}|$name|$environment")
            } else {
                val index = records.indexOfFirst { it.substringBefore('|') == id }
                if (index >= 0) records[index] = "$id|$name|$environment"
            }
            save(records)
        }
    }

    fun duplicate(name: String, environment: EnvVars, builtInNames: List<String>) {
        synchronized(writeLock) {
            val records = rows()
            val names = builtInNames.toHashSet()
            records.mapNotNullTo(names) { fieldSeparator.split(it, -1).getOrNull(1) }
            val duplicateName = generateSequence(1) { it + 1 }
                .map { "$name ($it)" }
                .first { it !in names }
            save(records + "CUSTOM-${nextId(records)}|$duplicateName|$environment")
        }
    }

    fun remove(id: String) {
        synchronized(writeLock) {
            save(rows().filterNot { it.substringBefore('|') == id })
        }
    }

    fun exportPreset(id: String) {
        val entry = entries().firstOrNull { it[0] == id }
        val file = entry?.let { preset ->
            val uri = preferences.getString("winlator_path_uri", null)
            val directory = if (uri == null) AppDefaults.DEFAULT_WINLATOR_PATH
                else FileUtils.getFilePathFromUri(context, Uri.parse(uri))
            val target = File(directory, "Presets/${prefix}_${preset[1]}.wbp")
            target.parentFile?.mkdirs()
            try {
                PrintWriter(target.outputStream()).use { writer ->
                    writer.write("ID:${preset[0]}\n")
                    writer.write("Name:${preset[1]}\n")
                    writer.write("EnvVars:${preset[2]}\n")
                }
            } catch (_: IOException) {
            }
            target
        }
        if (file != null && file.exists()) {
            WinToast.show(context, UiStrings.get(R.string.ui_preset_exported, file.name, file.parent), Toast.LENGTH_LONG)
        } else {
            WinToast.show(context, UiStrings.get(R.string.ui_failed_export_preset), Toast.LENGTH_SHORT)
        }
    }

    fun importPreset(stream: InputStream): Boolean {
        try {
            var name: String? = null
            var environment: String? = null
            val reader = stream.bufferedReader()
            reader.lineSequence().forEach { line ->
                val parts = importFields.split(line)
                when (parts.firstOrNull()) {
                    "ID", "Name", "EnvVars" -> {
                        if (parts.size < 2) return false
                        // The source ID is optional. This device assigns a new ID.
                        if (parts[0] == "Name") name = parts[1]
                        if (parts[0] == "EnvVars") environment = parts[1]
                    }
                    null -> return false
                    else -> Unit
                }
            }
            if (name == null || environment == null) return false
            synchronized(writeLock) {
                val records = rows()
                save(records + "CUSTOM-${nextId(records)}|$name|$environment")
            }
            return true
        } catch (_: IOException) {
            return false
        } catch (_: RuntimeException) {
            return false
        }
    }

    private fun rows(): List<String> {
        val stored = preferences.getString(key, "").orEmpty()
        return if (stored.isEmpty()) emptyList() else rowSeparator.split(stored).asList()
    }

    private fun nextId(rows: List<String>): Int {
        return (rows.maxOfOrNull { it.substringBefore('|').replace("CUSTOM-", "").toInt() } ?: 0)
            .coerceAtLeast(0) + 1
    }

    private fun save(rows: List<String>) {
        preferences.edit().putString(key, rows.joinToString(",")).apply()
    }

    private companion object {
        val rowSeparator: Pattern = Pattern.compile(",")
        val fieldSeparator: Pattern = Pattern.compile("\\|")
        val importFields: Pattern = Pattern.compile(":")
        val writeLock = Any()
    }
}
