package ui

import android.content.Context
import androidx.annotation.StringRes

// Also used by callbacks and background tasks outside composition.
@Volatile
private lateinit var applicationContext: Context

internal fun installUiStrings(app: Context) {
    applicationContext = app.applicationContext
}

fun uiStr(@StringRes id: Int, vararg args: Any?): String =
    if (args.isEmpty()) applicationContext.getString(id) else applicationContext.getString(id, *args)
