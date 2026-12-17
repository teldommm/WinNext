package com.winlite.ui

import com.winlite.ui.theme.DialogButtonTone
import com.winlite.ui.theme.ThemedDialogActionRow
import com.winlite.ui.theme.ThemedDialogButton
import com.winlite.ui.theme.ThemedDialogMessage
import com.winlite.ui.theme.ThemedDialogScrollBody
import com.winlite.ui.theme.WinZProgressBar
import android.view.ViewGroup
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.winlite.ui.theme.ThemedDialog
import com.winlite.ui.theme.ThemedDialogTitle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.fragment.app.Fragment
import com.winlite.R
import com.winlite.ui.theme.WinZTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Shared destructive action UI; filesystem work stays off the UI thread. */
object ConfirmActionDialog {
    @JvmStatic fun show(fragment: Fragment, title: String, message: String, confirm: String, action: Runnable, success: Runnable) =
        show(fragment.requireActivity(), title, message, confirm, action, success)

    @JvmStatic fun show(activity: android.app.Activity, title: String, message: String, confirm: String, action: Runnable, success: Runnable) {
        val root = activity.findViewById<ViewGroup>(android.R.id.content)
        val tag = "confirm-destructive-action"
        if (root.findViewWithTag<android.view.View>(tag) != null) return
        val view = ComposeView(activity).apply { this.tag = tag; setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed) }
        val close = { view.disposeComposition(); root.removeView(view) }
        view.setContent { WinZTheme {
            var busy by remember { mutableStateOf(false) }
            var error by remember { mutableStateOf("") }
            val scope = rememberCoroutineScope()
            ThemedDialog(onDismissRequest = { if (!busy) close() }, cardWidth = 320.dp) {
                com.winlite.ui.theme.DialogSystemBarsPolicy()
                ThemedDialogTitle(title, showDivider = false)
                ThemedDialogScrollBody {
                    ThemedDialogMessage(message)
                    if (busy) { Spacer(Modifier.height(10.dp)); WinZProgressBar(null) }
                    if (error.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        ThemedDialogMessage(error, color = MaterialTheme.colorScheme.error)
                    }
                }
                Spacer(Modifier.height(12.dp))
                ThemedDialogActionRow { button ->
                    ThemedDialogButton(uiStr(R.string.steam_ui_cancel), button, enabled = !busy, onClick = close)
                    ThemedDialogButton(confirm, button, DialogButtonTone.Destructive, enabled = !busy) {
                        busy = true
                        scope.launch {
                            val result = withContext(Dispatchers.IO) { runCatching { action.run() } }
                            busy = false
                            result.onSuccess { close(); if (!activity.isFinishing && !activity.isDestroyed) success.run() }.onFailure { error = it.message.orEmpty() }
                        }
                    }
                }
            }
        } }
        root.addView(view)
    }
}
