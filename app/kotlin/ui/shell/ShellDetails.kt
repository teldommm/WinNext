package ui.shell

import ui.theme.windowDp

import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import ui.theme.WinZSpinner
import ui.PortraitMainHeader
import ui.LandscapeScreenHeader
import kotlinx.coroutines.delay
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import android.content.res.Configuration
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.resources.R
import container.Shortcut
import java.io.File
import ui.container.ContainerEditor
import ui.filemanager.FileManagerController
import ui.filemanager.FileManagerRoute
import ui.filemanager.rememberFileManager
import ui.library.GameDetailRoute
import ui.library.GameImportRoute
import ui.library.GameStorageAccess
import ui.filemanager.GameFileBrowser
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import ui.settings.ComponentManagerRoute
import ui.settings.ContainersSettingsRoute
import ui.settings.PreferencePage
import ui.settings.SettingsScreen
import ui.settings.SettingsScreenState
import ui.theme.TablerIcons
import ui.theme.ThemeManager
import ui.uiStr

// Detail screens — everything that used to be pushed as a Fragment onto FLFragmentContainer's
// back stack. They now live in MainShell's own stack, drawn above the tabs:
//  - entries below the top stay composed (like a fragment back stack keeping its entries), so
//    Containers keeps its scroll/state while the container editor is open on top of it;
//  - push/pop is a short horizontal shared-axis motion (slide 1/10 of the width + fade), the
//    standard "go deeper / come back" transition — replacing the full-height slide-up the
//    fragments used;
//  - system back pops the top entry (MainShell's BackHandler).
sealed class ShellDetail {
    class GameDetail(shortcut: Shortcut) : ShellDetail() {
        var shortcut by mutableStateOf(shortcut)
    }
    internal class SettingsPage(val page: PreferencePage, val state: SettingsScreenState) : ShellDetail()
    data class FileManager(val directory: File?) : ShellDetail()
    internal class GamePicker(val foldersOnly: Boolean) : ShellDetail() {
        val selected = mutableStateMapOf<File, Boolean>()
        val covers = mutableStateMapOf<File, File>()
    }
    internal class GameImport(val picker: GamePicker? = null, val folder: File? = null) : ShellDetail()
    object Containers : ShellDetail()
    data class ContainerEditor(val editContainerId: Int?, val initialName: String?) : ShellDetail()
    object ComponentManager : ShellDetail()
}

internal class DetailEntry(val detail: ShellDetail, val id: Long) {
    // Starts hidden with target=visible, so AnimatedVisibility animates the entrance on its
    // first composition. Popping flips the target; the entry is removed once the exit settles.
    val transition = MutableTransitionState(false).apply { targetState = true }
    val active: Boolean get() = transition.targetState
}

private const val DETAIL_ENTER_MS = 220
private const val DETAIL_EXIT_MS = 160
private const val LANDSCAPE_GAME_EXIT_MS = 180

@Composable
internal fun DetailLayer(controller: MainShellController) {
    val fileManager = rememberFileManager()
    val entries = controller.detailEntries
    val topActiveIndex = entries.indexOfLast { it.active }
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    entries.forEachIndexed { index, entry ->
        key(entry.id) {
            val isTop = index == topActiveIndex
            val enter = if (ThemeManager.reducedMotion) EnterTransition.None
            else
                fadeIn(tween(DETAIL_ENTER_MS, easing = LinearOutSlowInEasing)) +
                    slideInHorizontally(tween(DETAIL_ENTER_MS, easing = LinearOutSlowInEasing)) { it / 10 }
            val exit = if (ThemeManager.reducedMotion) ExitTransition.None
            else if (landscape && entry.detail is ShellDetail.GameDetail)
                fadeOut(tween(LANDSCAPE_GAME_EXIT_MS, easing = FastOutSlowInEasing))
            else
                fadeOut(tween(DETAIL_EXIT_MS, easing = FastOutLinearInEasing)) +
                    slideOutHorizontally(tween(DETAIL_EXIT_MS, easing = FastOutLinearInEasing)) { it / 10 }
            AnimatedVisibility(
                visibleState = entry.transition,
                enter = enter,
                exit = exit
            ) {
                // Theme comes from MainShell's single WinZTheme root.
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        // Being a pointer-input node makes this the hit target, so touches
                        // never fall through to the tab (or lower detail) underneath.
                        .pointerInput(Unit) { }
                        .then(
                            if (isTop) Modifier
                            else Modifier
                                .clearAndSetSemantics { }
                                .focusProperties { onEnter = { cancelFocusChange() } }
                                .focusGroup()
                        )
                ) {
                    DetailContent(controller, entry.detail, isTop, fileManager)
                }
            }

            LaunchedEffect(entry.transition.currentState, entry.transition.isIdle) {
                if (!entry.transition.targetState && entry.transition.isIdle && !entry.transition.currentState) {
                    controller.detailEntries.remove(entry)
                }
            }
        }
    }
}

@Composable
private fun DetailContent(
    controller: MainShellController,
    detail: ShellDetail,
    isTop: Boolean,
    fileManager: Lazy<FileManagerController>
) {
    val close: () -> Unit = { if (isTop) controller.popDetail() }
    when (detail) {
        is ShellDetail.GamePicker -> GameStorageAccess(close) {
            GameFileBrowser(detail.foldersOnly, isTop, close, detail.selected) { folder ->
                if (controller.detailEntries.lastOrNull { it.active }?.detail === detail) {
                    controller.pushDetail(ShellDetail.GameImport(detail, folder))
                }
            }
        }
        is ShellDetail.GameImport -> GameStorageAccess(close) {
            val picker = detail.picker
            GameImportRoute(
                folder = detail.folder, manual = picker?.foldersOnly == false,
                selected = if (picker != null && !picker.foldersOnly) picker.selected else remember { mutableStateMapOf() },
                covers = picker?.covers ?: remember { mutableStateMapOf() },
                active = isTop, onBack = close,
                onAdded = { finished ->
                    controller.requestRefresh(R.id.main_menu_shortcuts)
                    if (finished && controller.detailEntries.lastOrNull { it.active }?.detail === detail) {
                        controller.popDetail()
                        if (picker != null && controller.detailEntries.lastOrNull { it.active }?.detail === picker) {
                            controller.popDetail()
                        }
                    }
                }
            )
        }
        is ShellDetail.FileManager -> FileManagerRoute(fileManager.value, detail.directory, close)
        is ShellDetail.SettingsPage -> detail.state.model?.let { model ->
            SettingsScreen(model, detail.state, currentPage = detail.page, onBack = close)
        }
        is ShellDetail.GameDetail -> GameDetailRoute(
            shortcut = detail.shortcut,
            onMoved = { detail.shortcut = it },
            onClose = close,
            onLibraryChanged = { controller.requestRefresh(R.id.main_menu_shortcuts) }
        )
        ShellDetail.Containers -> ContainersSettingsRoute(
            // The editor flushes pending edits on disposal. Refresh after that
            // entry has left composition, not when its exit animation starts.
            isTop = isTop && controller.detailEntries.lastOrNull()?.detail == detail,
            onBack = close,
            onOpenEditor = { item -> controller.pushDetail(ShellDetail.ContainerEditor(item?.id, item?.name)) }
        )
        is ShellDetail.ContainerEditor -> ContainerEditor(
            editId = detail.editContainerId,
            initialName = detail.initialName,
            onBack = close,
            onCreated = close
        )
        ShellDetail.ComponentManager -> ComponentManagerRoute(onClose = close)
    }
}

@Composable
internal fun DetailHeader(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {}
) {
    val tint = MaterialTheme.colorScheme.onBackground
    Row(
        modifier.fillMaxWidth().heightIn(min = windowDp(64, 48)).padding(start = 4.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack) {
            Icon(TablerIcons.ArrowLeft, uiStr(R.string.ui_back), tint = tint)
        }
        Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
            Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        actions()
    }
}

// Fast reads finish during the transition. Only show progress for slower ones.
@Composable
internal fun LoadingBody(modifier: Modifier = Modifier) {
    val show by produceState(false) {
        delay(220)
        value = true
    }
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (show) WinZSpinner(28.dp, 3.dp)
    }
}

@Composable
internal fun EditorLoading(title: String, onBack: () -> Unit) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { DetailHeader(title, onBack) }
    ) { padding -> LoadingBody(Modifier.padding(padding)) }
}

@Composable
internal fun MainTabLoading(title: String) {
    val config = LocalConfiguration.current
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (config.screenWidthDp > config.screenHeightDp) LandscapeScreenHeader()
        else PortraitMainHeader(title)
        LoadingBody()
    }
}
