package com.winlator.cmod.contentdialog

import android.app.Activity
import android.view.View
import com.winlator.cmod.core.Callback
import com.winlator.cmod.core.DebugLogFile
import com.winlator.cmod.ui.DebugLogDialogHost
import com.winlator.cmod.ui.DebugLogState
import java.io.BufferedWriter
import java.io.FileWriter
import java.io.IOException

/** Shows the live game log and mirrors new lines to disk. */
class DebugDialog(private val activity: Activity) : Callback<String>, AutoCloseable {
    private val state = DebugLogState()
    private var overlayView: View? = null
    private var writer: BufferedWriter? = try {
        BufferedWriter(FileWriter(DebugLogFile.getLogFile(activity)))
    } catch (failure: IOException) {
        throw IllegalStateException("Unable to open the game log", failure)
    }

    fun show() {
        if (overlayView == null) {
            overlayView = DebugLogDialogHost.show(activity, state) { overlayView = null }
        }
    }

    @Synchronized
    override fun call(line: String) {
        val output = writer ?: return
        state.append(line)
        try {
            output.write("$line\n")
            output.flush()
        } catch (failure: IOException) {
            throw IllegalStateException("Unable to write the game log", failure)
        }
    }

    @Synchronized
    override fun close() {
        val output = writer ?: return
        writer = null
        try {
            output.close()
        } catch (failure: IOException) {
            android.util.Log.w("DebugDialog", "Unable to close the game log", failure)
        }
    }
}
