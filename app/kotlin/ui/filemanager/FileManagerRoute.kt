package ui.filemanager

import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import ui.theme.findActivity
import java.io.File

// Keep the directory, clipboard and pending transfers alive across detail pops.
@Composable
internal fun rememberFileManager(): Lazy<FileManagerController> {
    val context = LocalContext.current
    val manager = remember(context) {
        lazy { FileManagerController(context.findActivity() as AppCompatActivity) }
    }
    DisposableEffect(manager) {
        onDispose { if (manager.isInitialized()) manager.value.setActive(false) }
    }
    return manager
}

@Composable
internal fun FileManagerRoute(controller: FileManagerController, directory: File?, onBack: () -> Unit) {
    val callbacks = remember(controller) { controller.createCallbacks() }
    var loaded by remember(controller, directory) { mutableStateOf(false) }
    LaunchedEffect(controller, directory) {
        controller.setActive(true)
        controller.refresh(directory)
        loaded = true
    }
    if (loaded) controller.model?.let { FileManagerScreen(it, callbacks, onBack) }
}
