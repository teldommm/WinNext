package ui.settings

import ui.theme.rowDp
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.resources.R
import container.Container
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import platform.util.StringUtils
import runtime.guest.GuestProcesses
import storage.FileUtils
import storage.NativeFileIndex
import ui.theme.TablerIcons
import ui.theme.ThemedDialog
import ui.theme.ThemedDialogActionRow
import ui.theme.ThemedDialogScrollBody
import ui.theme.ThemedDialogTitle
import ui.theme.WinZSpinner
import ui.theme.controlAccentColor
import ui.theme.dividerColor
import ui.theme.hairlineColor
import ui.theme.tabularNumbers
import ui.toast.WinToast
import ui.uiStr
import java.io.File

@Composable
internal fun ContainerPropertiesDialog(container: Container, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var refreshKey by remember(container.id) { mutableIntStateOf(0) }
    var loading by remember(container.id) { mutableStateOf(true) }
    var clearing by remember(container.id) { mutableStateOf(false) }
    var driveSize by remember(container.id) { mutableStateOf(0L) }
    var renderSize by remember(container.id) { mutableStateOf(0L) }
    var pipelineSize by remember(container.id) { mutableStateOf(0L) }
    var cacheSize by remember(container.id) { mutableStateOf(0L) }
    var totalSize by remember(container.id) { mutableStateOf(0L) }

    val rootDir = container.rootDir
    val driveCDir = remember(rootDir) { rootDir?.let { File(it, ".wine/drive_c") } }

    LaunchedEffect(container.id, refreshKey) {
        loading = true
        val sizes = withContext(Dispatchers.IO) {
            listOf(driveCDir, container.cacheDir, container.wrapperPipelineCacheRoot,
                container.renderCacheRoot, rootDir).map { dir -> dir?.takeIf { it.isDirectory }?.let(::directorySize) ?: 0L }
        }
        driveSize = sizes[0]
        cacheSize = sizes[1]
        pipelineSize = sizes[2]
        renderSize = sizes[3]
        totalSize = sizes[4] + renderSize
        loading = false
    }

    val storageSize = FileUtils.getInternalStorageSize().coerceAtLeast(1L)
    val usedPercent = ((totalSize.toDouble() / storageSize.toDouble()) * 100.0)
        .toInt()
        .coerceIn(0, 100)

    ThemedDialog(onDismissRequest = onDismiss) {
        ThemedDialogTitle(uiStr(R.string.ui_container_properties), leading = { Icon(TablerIcons.Database, null) })
        ThemedDialogScrollBody(verticalArrangement = Arrangement.spacedBy(rowDp(14, 7))) {
            Text(
                container.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            HorizontalDivider(color = dividerColor())
            // Spinner -> values cross-fade (and the dialog eases to the new height) instead of swapping.
            AnimatedContent(
                targetState = loading,
                transitionSpec = {
                    fadeIn(tween(240, delayMillis = 60)) togetherWith fadeOut(tween(120)) using SizeTransform()
                },
                label = "containerStorage"
            ) { isLoading ->
            if (isLoading) {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 18.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    WinZSpinner(28.dp, 3.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(uiStr(R.string.ui_calculating_storage), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(rowDp(10, 5))) {
                        StorageValue(uiStr(R.string.ui_drive_c), driveSize)
                        StorageValue(uiStr(R.string.ui_container_cache), cacheSize)
                        StorageValue(uiStr(R.string.ui_wrapper_pipeline_cache), pipelineSize)
                        StorageValue(uiStr(R.string.ui_render_cache), renderSize)
                        StorageValue(uiStr(R.string.ui_total), totalSize, emphasize = true)
                    }
                    Surface(
                        modifier = Modifier.size(90.dp),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(1.dp, hairlineColor())
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(uiStr(R.string.ui_percent_value, usedPercent), style = MaterialTheme.typography.headlineSmall.tabularNumbers(), fontWeight = FontWeight.SemiBold)
                                Text(uiStr(R.string.ui_storage), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            }
        }
        Spacer(Modifier.height(18.dp))
        ThemedDialogActionRow { button ->
            OutlinedButton(
                modifier = button,
                onClick = onDismiss,
                colors = ButtonDefaults.outlinedButtonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onSurface),
                border = BorderStroke(1.dp, hairlineColor())
            ) { Text(uiStr(R.string.ui_close)) }
            Button(
                modifier = button,
                enabled = !clearing,
                onClick = {
                    if (!clearing) {
                        clearing = true
                        scope.launch {
                            val error = withContext(Dispatchers.IO) {
                                if (!GuestProcesses.acquireContainerEdit(container.id)) {
                                    R.string.ui_clear_cache_busy
                                } else {
                                    try {
                                        if (container.clearCaches()) null else R.string.ui_clear_cache_failed
                                    } finally {
                                        GuestProcesses.releaseContainerEdit(container.id)
                                    }
                                }
                            }
                            clearing = false
                            refreshKey++
                            if (error != null) WinToast.show(context, uiStr(error), Toast.LENGTH_SHORT)
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = controlAccentColor(), contentColor = MaterialTheme.colorScheme.onPrimary)
            ) {
                if (clearing) {
                    WinZSpinner(16.dp, 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    Spacer(Modifier.width(8.dp))
                    Text(uiStr(R.string.ui_clearing), fontWeight = FontWeight.SemiBold)
                } else {
                    Text(uiStr(R.string.ui_clear_cache), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun StorageValue(label: String, bytes: Long, emphasize: Boolean = false) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            StringUtils.formatBytes(bytes),
            style = if (emphasize) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
            fontWeight = if (emphasize) FontWeight.Bold else FontWeight.SemiBold
        )
    }
}

private fun directorySize(root: File): Long = NativeFileIndex.measure(root, 0, 0L, null).bytes
