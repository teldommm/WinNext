package com.winlite.ui.inputcontrols

import android.content.Context
import androidx.compose.ui.graphics.toArgb
import com.winlite.ui.theme.WinLiteThemeManager
import com.winlite.ui.theme.WinLiteThemeType
import com.winlite.ui.theme.controlAccentFor
import com.winlite.ui.theme.winLiteColorScheme

// Colors the controls-editor canvas (InputControlsView in edit mode) paints with, taken from
// WinZTheme.
//
// The canvas stands in for the game screen and the controls on it are drawn light (white
// strokes, blue icons), so the White theme deliberately gets the Dark canvas — a white grid
// would make white buttons invisible. The floating toolbar/panel over it still follow White.
class EditorCanvasColors private constructor(
    @JvmField val background: Int,
    @JvmField val gridLine: Int,
    @JvmField val gridCenter: Int,
    @JvmField val cursor: Int,
    @JvmField val guide: Int
) {
    companion object {
        @JvmStatic
        fun resolve(context: Context): EditorCanvasColors {
            val theme = WinLiteThemeManager.currentTheme(context)
            val canvasTheme = if (theme == WinLiteThemeType.WHITE) WinLiteThemeType.BLACK else theme
            val scheme = winLiteColorScheme(canvasTheme)
            val accent = controlAccentFor(theme).toArgb()
            return EditorCanvasColors(
                background = scheme.background.toArgb(),
                gridLine = scheme.outlineVariant.toArgb(),
                gridCenter = scheme.outline.toArgb(),
                cursor = accent,
                guide = accent
            )
        }
    }
}
