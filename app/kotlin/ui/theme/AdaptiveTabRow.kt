package ui.theme

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.animation.core.tween
import ui.components.horizontalEdgeFade

// Work in pixels to avoid rounding each cell independently and creating a 1px scroll range.
internal fun tabWidths(available: Int, minimums: List<Int>): List<Int> {
    if (minimums.isEmpty()) return emptyList()
    val count = minimums.size
    val uniform = minimums.all { it <= available / count }
    val space = if (uniform) available else (available - minimums.sum()).coerceAtLeast(0)
    return minimums.mapIndexed { index, minimum ->
        (if (uniform) 0 else minimum) + space / count + (if (index < space % count) 1 else 0)
    }
}

// Logical coordinates from the start edge work for both LTR and RTL.
internal fun revealOffset(current: Int, viewport: Int, start: Int, end: Int): Int = when {
    viewport <= 0 -> current
    end - start > viewport -> start
    start < current -> start
    end > current + viewport -> end - viewport
    else -> current
}

@Composable
internal fun AdaptiveTabRow(
    keys: List<Any>,
    selected: Any?,
    labels: List<String>,
    labelStyle: TextStyle,
    modifier: Modifier = Modifier,
    padding: Dp = 12.dp,
    minimum: Dp = 48.dp,
    extraWidth: (Int) -> Dp = { 0.dp },
    expandTabs: Boolean = true,
    cell: @Composable (Int, Modifier, SlidingPillState) -> Unit
) {
    if (keys.isEmpty()) return
    val indicator = rememberSlidingPillState()
    val scroll = rememberScrollState()
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val bold = labelStyle.copy(fontWeight = FontWeight.Bold)
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val minimums = labels.mapIndexed { index, text ->
            val label = measurer.measure(text, bold, softWrap = false, maxLines = 1).size.width
            with(density) { maxOf(minimum.roundToPx(), label + padding.roundToPx() * 2 + extraWidth(index).roundToPx() + 2) }
        }
        val widths = if (expandTabs) tabWidths(constraints.maxWidth, minimums) else minimums
        val index = keys.indexOf(selected)
        val viewport = scroll.viewportSize
        // Do not observe the scroll offset as an effect key. A manual swipe stays where it ends.
        LaunchedEffect(index, widths, viewport) {
            if (index >= 0 && viewport > 0) {
                val start = widths.take(index).sum()
                val offset = revealOffset(scroll.value, viewport, start, start + widths[index])
                if (offset != scroll.value) {
                    if (ThemeManager.reducedMotion) scroll.scrollTo(offset)
                    else scroll.animateScrollTo(offset, tween(WinZMotion.DurationPill))
                }
            }
        }
        SlidingPillHost(indicator, selected, controlAccentColor(), 2.dp,
            Modifier.horizontalEdgeFade(scroll).horizontalScroll(scroll).selectableGroup()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                widths.forEachIndexed { i, width ->
                    cell(i, Modifier.width(with(density) { width.toDp() }), indicator)
                }
            }
        }
    }
}
