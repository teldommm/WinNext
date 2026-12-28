package ui.session.sidebar

import ui.theme.shortWindow

import ui.video.VideoInputFocus
import ui.video.POST_EFFECTS
import ui.video.LsfgCard
import ui.video.FpsLimiterCard
import ui.video.ScalingControls
import ui.video.GraphicsPanelState
import ui.components.SidebarDropdownField
import ui.components.SidebarSlider
import ui.components.SidebarCard
import ui.components.SidebarGap
import ui.components.SidebarPanelTitle
import ui.components.SidebarSectionTitle
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.resources.R
import ui.theme.RevealSection
import ui.uiStr
import kotlin.math.roundToInt

interface GraphicsPanelCallbacks {
    fun onFpsLimitChanged(fps: Int)
    fun onFilterChanged()
    fun onSharpnessChanged()
    fun onSharpnessCommitted(percent: Int)
    fun onPostEffectChanged(effect: Int)
    fun onEffectStrengthChanged()
    fun onEffectStrengthCommitted(percent: Int)
    fun onLsfgChanged()
}

internal object GraphicsSidebarPanelHost {
    @JvmStatic
    fun attach(
        sidebar: IngameSidebarController,
        panelId: Int,
        state: GraphicsPanelState,
        callbacks: GraphicsPanelCallbacks
    ) {
        sidebar.setPanel(panelId) {
            fun changeLimit(fps: Int) {
                if (state.fpsLimit == fps) return
                state.fpsLimit = fps
                callbacks.onFpsLimitChanged(fps)
            }
            Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                if (!shortWindow()) SidebarPanelTitle(uiStr(R.string.ui_graphics))
                FpsLimiterCard(state.fpsLimit, input = sidebar.videoInput, onFpsChanged = ::changeLimit)
            }
            GraphicsSidebarPanel(state, callbacks, sidebar.videoInput)
        }
    }
}

@Composable
private fun GraphicsSidebarPanel(
    state: GraphicsPanelState,
    callbacks: GraphicsPanelCallbacks,
    input: VideoInputFocus
) {
    Column(Modifier.fillMaxWidth()) {
        SidebarCard {
            ScalingControls(state, callbacks::onFilterChanged)
            RevealSection(visible = state.scaling.enabled) {
                Spacer(Modifier.height(12.dp))
                SidebarSlider(
                    label = uiStr(R.string.ui_sharpness),
                    valueText = uiStr(R.string.ui_percent_value, state.sharpnessPercent),
                    value = state.sharpnessPercent.toFloat(),
                    onValueChange = {
                        state.sharpnessPercent = it.roundToInt()
                        callbacks.onSharpnessChanged()
                    },
                    onValueChangeFinished = { callbacks.onSharpnessCommitted(state.sharpnessPercent) },
                    valueRange = 0f..100f
                )
            }
        }

        SidebarGap()
        SidebarCard {
            SidebarSectionTitle(uiStr(R.string.ui_post_effect))
            Spacer(Modifier.height(10.dp))
            SidebarDropdownField(
                caption = uiStr(R.string.ui_effect),
                options = POST_EFFECTS,
                selectedIndex = state.postEffect,
                onSelect = { index ->
                    state.postEffect = index
                    callbacks.onPostEffectChanged(state.postEffect)
                }
            )
            RevealSection(visible = state.postEffect in 1 until POST_EFFECTS.size) {
                Spacer(Modifier.height(12.dp))
                SidebarSlider(
                    label = uiStr(R.string.ui_strength),
                    valueText = uiStr(R.string.ui_percent_value, state.effectStrengthPercent),
                    value = state.effectStrengthPercent.toFloat(),
                    onValueChange = {
                        state.effectStrengthPercent = it.roundToInt()
                        callbacks.onEffectStrengthChanged()
                    },
                    onValueChangeFinished = { callbacks.onEffectStrengthCommitted(state.effectStrengthPercent) },
                    valueRange = 0f..100f
                )
            }
        }

        SidebarGap()
        LsfgCard(state.lsfg, input = input, onChanged = callbacks::onLsfgChanged)

    }
}
