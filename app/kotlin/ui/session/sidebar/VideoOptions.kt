package ui.session.sidebar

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
