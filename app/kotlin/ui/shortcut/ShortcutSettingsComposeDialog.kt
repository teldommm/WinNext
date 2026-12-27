package ui.shortcut

import ui.shell.EditorLoading
import steam.SteamGames
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.ComponentDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.WindowCompat
import container.Shortcut
import ui.theme.ApplySystemBarsPolicy
import ui.theme.WinZSystemBars
import ui.theme.WinZTheme

object ShortcutSettingsComposeDialog {
    // onShortcutsChanged: called after an edit that changes what the Library shows (rename,
    // container switch) — the Library reloads, GameDetail asks MainActivity to.
    // The game page can switch to the relocated shortcut without a second disk scan.
    @JvmStatic
    @JvmOverloads
    fun show(activity: AppCompatActivity, shortcut: Shortcut, onShortcutsChanged: Runnable, onMoved: ((Shortcut) -> Unit)? = null) {
        val dialog = ComponentDialog(activity)
        dialog.show()
        dialog.window?.apply {
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
            decorView.setPadding(0, 0, 0, 0)
            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            WindowCompat.setDecorFitsSystemWindows(this, false)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                attributes = attributes.apply {
                    layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            // Portrait keeps the status bar visible, landscape is immersive; the composable
            // below keeps it that way across rotation.
            WinZSystemBars.apply(this, WinZSystemBars.isPortrait(activity.resources.configuration))
        }
        dialog.setContentView(ComposeView(activity).apply {
            setContent {
                val data = rememberShortcutEditorData(activity, shortcut)
                WinZTheme {
                    ApplySystemBarsPolicy(dialog.window)
                    if (data == null) {
                        EditorLoading(SteamGames.displayName(shortcut), dialog::dismiss)
                    } else {
                        ShortcutEditor(activity, shortcut, data.first, data.second, { onShortcutsChanged.run() }, dialog::dismiss, onMoved)
                    }
                }
            }
        })
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }
}
