package ui.settings.graphics

import app.resources.R
import ui.uiStr
import container.Container

internal object WrapperChoices {
    val VKD3D_FEATURE_LEVELS = listOf(
        Container.DEFAULT_VKD3D_FEATURE_LEVEL, "12_0", "12_1", "12_2", "11_1", "11_0",
        "10_1", "10_0", "9_3", "9_2", "9_1",
    )
    val ANISOTROPY_VALUES = listOf("0", "2", "4", "8", "16")
    val ANISOTROPY_LABELS = listOf(uiStr(R.string.ui_game_default), "2x", "4x", "8x", "16x")
    val LOD_BIAS_VALUES = listOf("0", "auto", "-0.25", "-0.5", "-0.75", "-1.0")
    val LOD_BIAS_LABELS = listOf(uiStr(R.string.ui_off), uiStr(R.string.ui_auto), "-0.25", "-0.5", "-0.75", "-1.0")
}
