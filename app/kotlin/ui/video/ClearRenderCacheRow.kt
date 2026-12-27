package ui.video

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.resources.R
import container.Container
import container.Shortcut
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import runtime.guest.GuestProcesses
import storage.FileUtils
import ui.theme.PreferenceValue
import ui.theme.TablerIcons
import ui.uiStr
import java.nio.file.Files

@Composable
internal fun ClearRenderCacheRow(owner: Container, shortcut: Shortcut? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var clearing by remember(owner, shortcut) { mutableStateOf(false) }
    PreferenceValue(
        title = uiStr(R.string.ui_clear_render_cache),
        value = when {
            clearing -> uiStr(R.string.ui_clearing)
            shortcut == null -> uiStr(R.string.ui_desktop_and_all_games)
            else -> uiStr(R.string.ui_this_game_only)
        },
        indicator = TablerIcons.Refresh
    ) {
        if (!clearing) {
            clearing = true
            scope.launch {
                try {
                    val result = withContext(Dispatchers.IO) {
                        runCatching { clearRenderCache(owner, shortcut) }.getOrDefault(false)
                    }
                    val message = when (result) {
                        true -> uiStr(R.string.ui_render_cache_cleared)
                        false -> uiStr(R.string.ui_could_not_clear_the_render_cache)
                        null -> uiStr(R.string.ui_clear_cache_busy)
                    }
                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                } finally {
                    clearing = false
                }
            }
        }
    }
}

// Resolve the target while holding the same edit lease as shortcut moves and game launches.
// A missing shortcut path must never widen the operation to the entire container.
private fun clearRenderCache(owner: Container, shortcut: Shortcut?): Boolean? =
    GuestProcesses.withContainerEdits(owner.id) {
        val root = owner.renderCacheRoot ?: return@withContainerEdits false
        val target = if (shortcut == null) root else {
            if (shortcut.container.id != owner.id) return@withContainerEdits false
            shortcut.renderCacheDir?.takeIf { it.parentFile == root } ?: return@withContainerEdits false
        }
        !FileUtils.isSymlink(target) && (Files.notExists(target.toPath()) || FileUtils.clear(target))
    }
