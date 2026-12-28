package ui.components

import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Apply to the viewport, before verticalScroll. Scroll offsets are read only while drawing.
@Composable
internal fun Modifier.scrollEdgeFade(
    state: ScrollableState,
    bottom: Boolean = false,
    color: Color = MaterialTheme.colorScheme.background,
    maxFadeHeight: Dp = 16.dp
): Modifier = drawWithCache {
    val limit = minOf(maxFadeHeight.toPx(), if (bottom) size.height / 2f else size.height)
    val topHeight = minOf(12.dp.toPx(), limit)
    val bottomHeight = minOf(16.dp.toPx(), limit)
    val solid = color.copy(alpha = 1f)
    val clear = color.copy(alpha = 0f)
    val topBrush = Brush.verticalGradient(listOf(solid, clear), endY = topHeight)
    val bottomBrush = if (bottom) {
        Brush.verticalGradient(listOf(clear, solid), startY = size.height - bottomHeight, endY = size.height)
    } else null
    onDrawWithContent {
        drawContent()
        if (topHeight > 0f && state.canScrollBackward) {
            drawRect(
                brush = topBrush,
                size = Size(size.width, topHeight),
                alpha = edgeAlpha(state.distanceFromTop(), topHeight)
            )
        }
        if (bottomBrush != null && bottomHeight > 0f && state.canScrollForward) {
            drawRect(
                brush = bottomBrush,
                topLeft = Offset(0f, size.height - bottomHeight),
                size = Size(size.width, bottomHeight),
                alpha = edgeAlpha(state.distanceFromBottom(), bottomHeight)
            )
        }
    }
}

private fun edgeAlpha(distance: Int, height: Float) = (distance / height).coerceIn(0f, 1f)

private fun ScrollableState.distanceFromTop(): Int = when (this) {
    is ScrollState -> value
    is LazyListState -> if (firstVisibleItemIndex == 0) firstVisibleItemScrollOffset else Int.MAX_VALUE
    is LazyGridState -> if (firstVisibleItemIndex == 0) firstVisibleItemScrollOffset else Int.MAX_VALUE
    else -> Int.MAX_VALUE
}

private fun ScrollableState.distanceFromBottom(): Int {
    if (this is ScrollState) return maxValue - value
    if (this !is LazyListState) return Int.MAX_VALUE
    val info = layoutInfo
    val last = info.visibleItemsInfo.lastOrNull() ?: return 0
    if (last.index != info.totalItemsCount - 1) return Int.MAX_VALUE
    return last.offset + last.size + info.afterContentPadding - info.viewportEndOffset
}

// Mask the viewport, not its moving content. This also works over translucent sheets.
internal fun Modifier.horizontalEdgeFade(state: ScrollableState): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithCache {
        val width = minOf(12.dp.toPx(), size.width / 4f)
        val left = Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), endX = width)
        val right = Brush.horizontalGradient(listOf(Color.Transparent, Color.Black),
            startX = size.width - width, endX = size.width)
        val strip = Size(width, size.height)
        val rtl = layoutDirection == LayoutDirection.Rtl
        onDrawWithContent {
            drawContent()
            if (width > 0f) {
                if (if (rtl) state.canScrollForward else state.canScrollBackward) {
                    drawRect(left, size = strip, blendMode = BlendMode.DstOut)
                }
                if (if (rtl) state.canScrollBackward else state.canScrollForward) {
                    drawRect(right, Offset(size.width - width, 0f), strip, blendMode = BlendMode.DstOut)
                }
            }
        }
    }
