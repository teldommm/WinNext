package ui.components

import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import ui.theme.shortWindow
import ui.theme.narrowWindow
import ui.theme.windowDp

import ui.theme.preferenceEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.resources.R
import ui.theme.AnimatedCategoryContent
import ui.theme.CategoryNavColumn
import ui.theme.CategoryNavEntry
import ui.theme.CategoryNavRow
import ui.theme.WinZShapes
import ui.uiStr

@Composable
internal fun EditorCategoryLayout(
    entries: List<CategoryNavEntry>,
    selected: String,
    onSelect: (String) -> Unit,
    landscape: Boolean,
    title: String,
    padding: PaddingValues,
    landscapeBottomPadding: Dp,
    portraitBottomPadding: Dp,
    hasFooter: Boolean = false,
    content: @Composable (String) -> Unit
) {
    val order = entries.map { it.key }
    // A fresh state starts each category at the top as its transition begins.
    val pageListState = remember(selected) { LazyListState() }
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val sidebarWidth = (if (shortWindow()) 182.dp else 220.dp) * scale
    if (landscape && !narrowWindow() && LocalConfiguration.current.screenWidthDp.dp >= sidebarWidth + 360.dp) {
        Row(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = windowDp(18, 10), vertical = windowDp(10, 4)),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                Modifier.width(sidebarWidth).fillMaxHeight(),
                shape = WinZShapes.Large,
                color = MaterialTheme.colorScheme.surface,
                border = preferenceEdge()
            ) {
                val navigation = rememberScrollState()
                Column(
                    modifier = Modifier.fillMaxSize()
                        .scrollEdgeFade(navigation, bottom = true, color = MaterialTheme.colorScheme.surface)
                        .verticalScroll(navigation).padding(windowDp(10, 4)),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        title,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(8.dp)
                    )
                    CategoryNavColumn(entries, selected, onSelect, Modifier.fillMaxWidth())
                }
            }
            LazyColumn(
                Modifier.weight(1f).fillMaxHeight().scrollEdgeFade(pageListState, bottom = hasFooter),
                state = pageListState,
                contentPadding = PaddingValues(bottom = landscapeBottomPadding),
                verticalArrangement = Arrangement.spacedBy(windowDp(12, 6))
            ) {
                item { AnimatedCategoryContent(selected, order, vertical = true, content = content) }
            }
        }
    } else {
        Column(Modifier.fillMaxSize().padding(padding)) {
            CategoryNavRow(entries, selected, onSelect)
            LazyColumn(
                Modifier.fillMaxSize().padding(horizontal = 14.dp).scrollEdgeFade(pageListState, bottom = hasFooter),
                state = pageListState,
                contentPadding = PaddingValues(bottom = if (landscape) landscapeBottomPadding else portraitBottomPadding),
                verticalArrangement = Arrangement.spacedBy(windowDp(12, 6))
            ) {
                item { AnimatedCategoryContent(selected, order, vertical = false, content = content) }
            }
        }
    }
}

internal fun editorCategoryLabel(category: String): String = when (category) {
    "General" -> uiStr(R.string.ui_cat_general)
    "Video" -> uiStr(R.string.ui_cat_video)
    "Compatibility" -> uiStr(R.string.ui_cat_compatibility)
    "Input" -> uiStr(R.string.ui_cat_input)
    "Storage" -> uiStr(R.string.ui_cat_storage)
    "Environment" -> uiStr(R.string.ui_cat_environment)
    "Advanced" -> uiStr(R.string.ui_cat_advanced)
    else -> category
}
