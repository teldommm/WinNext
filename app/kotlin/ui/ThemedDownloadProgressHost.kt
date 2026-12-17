package com.winlite.ui

import com.winlite.ui.theme.ThemedDialogActionRow
import com.winlite.ui.theme.ThemedDialogButton
import com.winlite.ui.theme.ThemedDialogTitle
import com.winlite.ui.theme.WinZProgressBar
import com.winlite.R
import androidx.compose.ui.res.stringResource
import com.winlite.ui.theme.DialogScrimColor
import com.winlite.ui.theme.tabularNumbers
import android.app.Activity
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.winlite.ui.theme.ThemedDialogSurface
import com.winlite.ui.theme.WinZOverlayTheme

// Presents download and installation progress in a Compose overlay.
object ThemedDownloadProgressHost {
    private data class ProgressState(val message: String, val percent: Int)

    @JvmStatic
    fun show(activity: Activity, message: String, onCancel: Runnable?): View {
        val root = activity.findViewById<ViewGroup>(android.R.id.content)
        val state = mutableStateOf(ProgressState(message, 0))
        lateinit var composeView: ComposeView
        composeView = ComposeView(activity).apply {
            tag = state
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                WinZOverlayTheme {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(DialogScrimColor),
                        contentAlignment = Alignment.Center
                    ) {
                        ThemedDialogSurface(cardWidth = 300.dp) {
                            val progress = state.value
                            ThemedDialogTitle(progress.message, showDivider = false)
                            Text(
                                "${progress.percent}%",
                                modifier = Modifier.align(Alignment.CenterHorizontally),
                                style = MaterialTheme.typography.titleMedium.tabularNumbers(),
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(Modifier.height(8.dp))
                            WinZProgressBar(progress.percent / 100f, Modifier.fillMaxWidth().height(6.dp))
                            if (onCancel != null) {
                                Spacer(Modifier.height(16.dp))
                                ThemedDialogActionRow(single = true) { button ->
                                    ThemedDialogButton(stringResource(R.string.cancel), button) {
                                        (composeView.parent as? ViewGroup)?.removeView(composeView)
                                        onCancel.run()
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        root.addView(
            composeView,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        return composeView
    }

    @JvmStatic
    @Suppress("UNCHECKED_CAST")
    fun setProgress(view: View?, percent: Int) {
        (view?.tag as? MutableState<ProgressState>)?.let { it.value = it.value.copy(percent = percent.coerceIn(0, 100)) }
    }

    @JvmStatic
    @Suppress("UNCHECKED_CAST")
    fun setMessage(view: View?, message: String) {
        (view?.tag as? MutableState<ProgressState>)?.let { it.value = it.value.copy(message = message) }
    }

    @JvmStatic
    fun dismiss(view: View?) {
        if (view == null) return
        (view.parent as? ViewGroup)?.removeView(view)
    }

    @JvmStatic
    fun isShowing(view: View?): Boolean = view != null && view.parent != null
}
