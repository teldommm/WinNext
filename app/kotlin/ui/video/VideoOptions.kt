package ui.video

import app.resources.R
import ui.uiStr
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

internal class GraphicsPanelState(
    fpsLimit: Int,
    scaling: Scaling,
    sharpnessPercent: Int,
    postEffect: Int,
    effectStrengthPercent: Int,
    val lsfg: LsfgPanelState
) {
    var fpsLimit by mutableStateOf(fpsLimit)
    var scaling by mutableStateOf(scaling)
    val filter get() = scaling.filter
    var sharpnessPercent by mutableStateOf(sharpnessPercent)
    var postEffect by mutableStateOf(postEffect)
    var effectStrengthPercent by mutableStateOf(effectStrengthPercent)
}

internal val LSFG_MULTIPLIER_LABELS = listOf("2×", "3×", "4×")
// Motion estimation scale in percent, using the Ludashi LSFG presets.
private const val LSFG_DEFAULT_QUALITY = 70
internal val LSFG_QUALITIES = listOf(40, 50, LSFG_DEFAULT_QUALITY, 100)
internal const val LSFG_TARGET_MAX = 165

class LsfgPanelState(
    enabled: Boolean,
    initialTargetRate: Int,
    multiplier: Int,
    flowScale: Int,
    savedTargetFps: Int
) {
    companion object {
        const val DEFAULT_TARGET_FPS = 120
    }

    var enabled by mutableStateOf(enabled)
    var targetMode by mutableStateOf(initialTargetRate != 0)
    var multiplier by mutableStateOf(multiplier.coerceIn(2, 4))
    var flowScale by mutableStateOf(flowScale.takeIf { it in LSFG_QUALITIES } ?: LSFG_DEFAULT_QUALITY)
    var targetFps by mutableStateOf(
        (if (targetMode) initialTargetRate else savedTargetFps).coerceIn(0, LSFG_TARGET_MAX)
    )

    // Keep the stored and native values: 0 selects a multiplier, -1 follows the display.
    val targetRate: Int
        get() = when {
            !targetMode -> 0
            targetFps == 0 -> -1
            else -> targetFps
        }
}
// The list index is the effect ID sent to the Vulkan shaders.
internal val POST_EFFECTS = listOf(
    uiStr(R.string.ui_off),
    uiStr(R.string.ui_dls),
    uiStr(R.string.ui_hdr),
    uiStr(R.string.ui_natural),
    uiStr(R.string.ui_game_clarity),
    uiStr(R.string.ui_cinematic),
    uiStr(R.string.ui_vivid),
    uiStr(R.string.ui_competitive),
    uiStr(R.string.ui_filmic),
    uiStr(R.string.ui_arcade),
    uiStr(R.string.ui_anime_edge),
    uiStr(R.string.ui_vibrance),
    uiStr(R.string.ui_curves),
    uiStr(R.string.ui_technicolor),
    uiStr(R.string.ui_levels),
    uiStr(R.string.ui_color_boost)
)

internal fun videoOptions(filter: Int, fps: Int, parent: Scaling? = null, readExtra: (String) -> String): GraphicsPanelState {
    fun readPercent(key: String, fallback: Int): Int {
        val value = readExtra(key).toFloatOrNull() ?: return fallback
        return if (value.isFinite()) Math.round(value.coerceIn(0f, 100f)) else fallback
    }

    val targetRate = readExtra("lsfgTargetRate")
    val customTargetFps = readExtra("lsfgCustomTargetFps")
    val settings = LsfgPanelState(
        enabled = readExtra("lsfgEnabled") == "1",
        initialTargetRate = if (targetRate == "-1") -1 else parsePositiveOrZero(targetRate),
        multiplier = parsePositiveOrZero(readExtra("lsfgMultiplier")),
        flowScale = parsePositiveOrZero(readExtra("lsfgFlowScale")),
        savedTargetFps = if (customTargetFps.isEmpty()) {
            LsfgPanelState.DEFAULT_TARGET_FPS
        } else {
            parsePositiveOrZero(customTargetFps)
        }
    )
    return GraphicsPanelState(
        fps.coerceIn(0, 1000), Scaling.read(filter, readExtra, parent), readPercent("graphicsSharpness", 50),
        readExtra("graphicsPostFXMode").toIntOrNull()?.takeIf { it in POST_EFFECTS.indices } ?: 0,
        readPercent("graphicsEffectStrength", 65), settings
    )
}

internal fun GraphicsPanelState.containerOptions() = lsfg.options() + (scaling.options() - "rendererFilterMode") + mapOf(
    "nativeFpsLimit" to fpsLimit.toString(),
    "graphicsSharpness" to sharpnessPercent.toString(),
    "graphicsPostFXMode" to postEffect.toString(),
    "graphicsEffectStrength" to effectStrengthPercent.toString()
)

internal fun LsfgPanelState.options() = mapOf(
    "lsfgEnabled" to if (enabled) "1" else "0",
    "lsfgMultiplier" to multiplier.toString(),
    "lsfgTargetRate" to targetRate.toString(),
    "lsfgCustomTargetFps" to targetFps.toString(),
    "lsfgFlowScale" to flowScale.toString()
)

internal fun parseFpsLimit(limit: String, preset: String, enabled: String): Int {
    if (enabled == "0") return 0
    if (limit.isNotEmpty()) return parsePositiveOrZero(limit)
    return FPS_PRESETS.getOrElse(parsePositiveOrZero(preset)) { 0 }
}

private fun parsePositiveOrZero(value: String): Int =
    value.trim { it <= ' ' }.toIntOrNull()?.coerceAtLeast(0) ?: 0

private val FPS_PRESETS = intArrayOf(0, 30, 60, 90, 120)
