package com.winlite.ui.components

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.winlite.R
import com.winlite.ui.uiStr
import com.winlite.ui.theme.AnimatedCategoryContent
import com.winlite.ui.theme.CategoryNavColumn
import com.winlite.ui.theme.CategoryNavEntry
import com.winlite.ui.theme.CategoryNavRow
import com.winlite.ui.theme.WinZShapes
import com.winlite.ui.theme.hairlineColor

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
    content: @Composable (String) -> Unit
) {
    val order = entries.map { it.key }
    // A fresh state starts each category at the top as its transition begins.
    val pageListState = remember(selected) { LazyListState() }
    if (landscape) {
        Row(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 18.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                Modifier.width(220.dp).fillMaxHeight(),
                shape = WinZShapes.Medium,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, hairlineColor())
            ) {
                Column(
                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(8.dp)
                    )
                    CategoryNavColumn(entries, selected, onSelect, Modifier.fillMaxWidth())
                }
            }
            LazyColumn(
                Modifier.weight(1f).fillMaxHeight(),
                state = pageListState,
                contentPadding = PaddingValues(bottom = landscapeBottomPadding),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item { AnimatedCategoryContent(selected, order, vertical = true, content = content) }
            }
        }
    } else {
        Column(Modifier.fillMaxSize().padding(padding)) {
            CategoryNavRow(entries, selected, onSelect)
            LazyColumn(
                Modifier.fillMaxSize().padding(horizontal = 14.dp),
                state = pageListState,
                contentPadding = PaddingValues(bottom = portraitBottomPadding),
                verticalArrangement = Arrangement.spacedBy(12.dp)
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
