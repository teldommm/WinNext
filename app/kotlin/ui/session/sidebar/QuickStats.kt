package ui.session.sidebar

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import platform.metrics.NativeMetrics
import runtime.x11.NativeX11View
import ui.hud.HudFrameMeter
import ui.hud.HudSensors
import ui.hud.HudView
import ui.theme.controlAccentColor

@Composable
internal fun PanelStats(renderer: NativeX11View) {
    var reading by remember { mutableStateOf(HudSensors.Reading()) }
    var fps by remember { mutableStateOf<Int?>(null) }
    DisposableEffect(renderer) {
        val context = renderer.context
        val sensors = HudSensors(context, context.getSharedPreferences(HudView.PREFS, 0))
        val meter = HudFrameMeter()
        renderer.setQuickMeter(meter)
        val job = NativeMetrics.every(1000) {
            val result = sensors.read(HudView.SHOW_CPU_USAGE or HudView.SHOW_GPU_USAGE)
            renderer.post {
                reading = result
                fps = meter.sample(System.nanoTime())?.fps
            }
        }
        onDispose {
            job.cancel()
            renderer.setQuickMeter(null)
            NativeMetrics.afterSamples(NativeMetrics::stopGpu)
        }
    }
    val values = listOf("FPS" to fps?.toString(), "CPU" to reading.cpu, "GPU" to reading.gpu)
        .filter { it.second != null && it.second != "N/A" && !it.second.isNullOrBlank() }
    if (values.isNotEmpty()) {
        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            for ((label, value) in values) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(value.orEmpty(), color = controlAccentColor(), style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.width(4.dp))
                    Text(label, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
