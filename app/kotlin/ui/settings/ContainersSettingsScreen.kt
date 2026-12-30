package ui.settings

import ui.components.scrollEdgeFade
import androidx.compose.runtime.mutableIntStateOf
import ui.shell.LoadingBody
import ui.shell.DetailHeader
import ui.theme.rowDp
import ui.theme.rowMotion
import ui.theme.rememberInitialListFade
import ui.theme.PreferenceIcon
import ui.theme.preferenceEdge
import android.content.Intent
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.resources.R
import container.Container
import container.ContainerManager
import container.ShortcutBatch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ui.ThemedAlertHost
import ui.library.HomeShortcuts
import ui.session.XServerDisplayActivity
import ui.theme.TablerIcons
import ui.theme.WinZShapes
import ui.theme.controlAccentColor
import ui.theme.destructiveListColor
import ui.theme.findActivity
import ui.theme.fitSingleLineLabels
import ui.toast.WinToast
import ui.uiStr

// Containers list as a MainShell detail entry (replaces ContainersSettingsFragment). The
// container editor opens as another detail entry on top (onOpenEditor); when it closes and this
// screen is on top again, the list reloads (isTop), as the fragment's onResume used to.
@Composable
fun ContainersSettingsRoute(
    isTop: Boolean,
    onBack: (() -> Unit)?,
    onOpenEditor: (Container?) -> Unit,
    query: String = "",
    bottomPadding: Dp = 12.dp,
    onCountChanged: (Int) -> Unit = {}
) {
    val activity = LocalContext.current.findActivity() as AppCompatActivity
    val scope = rememberCoroutineScope()
    var containers by remember(activity) { mutableStateOf<List<Container>?>(null) }
    var propertiesContainer by remember { mutableStateOf<Container?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    val refresh: () -> Unit = { revision++ }

    // One read per visible resume or mutation. Retain the last list during refresh.
    LifecycleResumeEffect(isTop, revision) {
        val job = if (isTop) scope.launch {
            containers = withContext(Dispatchers.IO) { ContainerManager(activity).containers }
        } else null
        onPauseOrDispose { job?.cancel() }
    }
    val items = containers
    LaunchedEffect(items?.size) { if (items != null) onCountChanged(items.size) }
    ContainersSettingsScreen(
        containers = if (query.isBlank()) items else items?.filter { it.name.contains(query, true) },
        searching = query.isNotBlank(),
        bottomPadding = bottomPadding,
        propertiesContainer = propertiesContainer,
        onBack = onBack,
        onAdd = {
            propertiesContainer = null
            onOpenEditor(null)
        },
        onEdit = { id ->
            propertiesContainer = null
            items?.firstOrNull { it.id == id }?.let(onOpenEditor)
        },
        onProperties = { id -> propertiesContainer = items?.firstOrNull { it.id == id } },
        onDismissProperties = { propertiesContainer = null },
        onRun = { id ->
            activity.startActivity(Intent(activity, XServerDisplayActivity::class.java).putExtra("container_id", id))
        },
        onDuplicate = { id -> duplicateContainer(activity, scope, id, refresh) },
        onRemove = { id -> removeContainer(activity, scope, id, refresh) }
    )
}

private fun duplicateContainer(activity: AppCompatActivity, scope: CoroutineScope, id: Int, refresh: () -> Unit) {
    val manager = ContainerManager(activity)
    val container = manager.getContainerById(id) ?: return
    ThemedAlertHost.confirm(
        activity,
        uiStr(R.string.ui_duplicate_container),
        uiStr(R.string.ui_a_copy_of_and_its_container_files_will_be, container.name),
        uiStr(R.string.duplicate),
        onConfirm = {
            manager.duplicateContainerAsync(scope, container) { result ->
                if (result == ContainerManager.ChangeResult.SUCCESS) refresh()
                val message = when (result) {
                    ContainerManager.ChangeResult.SUCCESS -> R.string.ui_container_duplicated
                    ContainerManager.ChangeResult.BUSY -> R.string.ui_container_operation_busy
                    ContainerManager.ChangeResult.FAILED -> R.string.ui_container_duplicate_failed
                }
                WinToast.show(activity, uiStr(message), Toast.LENGTH_SHORT)
            }
        }
    )
}

private fun removeContainer(activity: AppCompatActivity, scope: CoroutineScope, id: Int, refresh: () -> Unit) {
    val manager = ContainerManager(activity)
    val container = manager.getContainerById(id) ?: return
    scope.launch {
        val names = try {
            withContext(Dispatchers.IO) { ShortcutBatch.names(container.desktopDir) }
        } catch (_: java.io.IOException) {
            WinToast.show(activity, uiStr(R.string.ui_shortcuts_unreadable), Toast.LENGTH_LONG)
            return@launch
        }
        confirmRemoval(activity, scope, manager, container, names, refresh)
    }
}

private fun confirmRemoval(
    activity: AppCompatActivity,
    scope: CoroutineScope,
    manager: ContainerManager,
    container: Container,
    shortcuts: Set<String>,
    refresh: () -> Unit,
) {
    val others = manager.containers.filter { it.id != container.id }

    fun doRemove(target: Container? = null) {
        manager.removeContainerAsync(scope, container, target, shortcuts, HomeShortcuts::onRelocated) { result, conflict ->
            refresh()
            if (conflict) {
                WinToast.show(activity, uiStr(R.string.ui_shortcut_move_conflict), Toast.LENGTH_LONG)
                return@removeContainerAsync
            }
            if (result == ContainerManager.ChangeResult.SUCCESS && target != null) {
                WinToast.show(activity, uiStr(R.string.ui_games_moved_to, shortcuts.size, target.name), Toast.LENGTH_SHORT)
                return@removeContainerAsync
            }
            val message = when (result) {
                ContainerManager.ChangeResult.SUCCESS -> R.string.ui_container_removed
                ContainerManager.ChangeResult.BUSY -> R.string.ui_container_operation_busy
                ContainerManager.ChangeResult.FAILED -> R.string.ui_container_remove_failed
            }
            WinToast.show(activity, uiStr(message), Toast.LENGTH_SHORT)
        }
    }

    ThemedAlertHost.confirm(
        activity,
        uiStr(R.string.ui_remove_container),
        uiStr(R.string.ui_and_its_container_files_will_be_deleted, container.name),
        uiStr(R.string.remove),
        onConfirm = {
            // Games installed on shared drives (D:/Downloads, F:/...) survive the container;
            // only their shortcuts live in it. Offer to salvage them into another container
            // instead of silently deleting the library entries with it.
            if (shortcuts.isEmpty() || others.isEmpty()) {
                doRemove()
                return@confirm
            }
            ThemedAlertHost.choice(
                activity,
                uiStr(R.string.ui_container_has_games, container.name),
                uiStr(R.string.ui_move_games_before_removal, shortcuts.size),
                others.map { target ->
                    ThemedAlertHost.Option(target.name, Runnable {
                        doRemove(target)
                    })
                } + ThemedAlertHost.Option(uiStr(R.string.ui_delete_games_with_container), Runnable {
                    doRemove()
                }, destructive = true)
            )
        },
        destructive = true
    )
}

@Composable
private fun ContainersSettingsScreen(
    containers: List<Container>?,
    propertiesContainer: Container?,
    onBack: (() -> Unit)?,
    searching: Boolean,
    bottomPadding: Dp,
    onAdd: () -> Unit,
    onEdit: (Int) -> Unit,
    onProperties: (Int) -> Unit,
    onDismissProperties: () -> Unit,
    onRun: (Int) -> Unit,
    onDuplicate: (Int) -> Unit,
    onRemove: (Int) -> Unit
) {
    Scaffold(
        contentWindowInsets = if (onBack == null) androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0)
            else androidx.compose.material3.ScaffoldDefaults.contentWindowInsets,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            if (onBack != null) DetailHeader(uiStr(R.string.ui_containers), onBack)
        },
        floatingActionButton = {
            if (onBack != null) FloatingActionButton(
                onClick = onAdd,
                containerColor = controlAccentColor(),
                contentColor = MaterialTheme.colorScheme.onPrimary
            ) { Icon(TablerIcons.Plus, uiStr(R.string.ui_new_container)) }
        }
    ) { padding ->
        val initialFade = rememberInitialListFade(containers != null)
        if (containers == null) {
            LoadingBody(Modifier.padding(padding))
        } else {
            val listState = rememberLazyListState()
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().padding(padding).then(initialFade).scrollEdgeFade(listState),
                contentPadding = if (onBack == null) PaddingValues(top = 8.dp, bottom = bottomPadding)
                    else PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(rowDp(10, 5))
            ) {
                // Keep one list alive across the first insertion and the last removal.
                if (containers.isEmpty()) item(key = "empty") {
                    Box(rowMotion().fillParentMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Surface(
                                modifier = Modifier.size(74.dp),
                                shape = WinZShapes.ExtraLarge,
                                color = MaterialTheme.colorScheme.surfaceVariant
                            ) {
                                Box(contentAlignment = Alignment.Center) { Icon(TablerIcons.Server, null, modifier = Modifier.size(36.dp)) }
                            }
                            Spacer(Modifier.height(14.dp))
                            Text(if (searching) uiStr(R.string.ui_no_matching_containers) else uiStr(R.string.ui_no_containers), style = MaterialTheme.typography.titleLarge)
                            if (!searching) Text(uiStr(R.string.ui_create_a_windows_environment_for_your_gam), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                items(containers, key = { it.id }) { container ->
                    SettingsContainerCard(container, onEdit, onProperties, onRun, onDuplicate, onRemove, rowMotion())
                }
            }
        }
    }

    propertiesContainer?.let {
        ContainerPropertiesDialog(it, onDismissProperties)
    }
}

@Composable
private fun SettingsContainerCard(
    container: Container,
    onEdit: (Int) -> Unit,
    onProperties: (Int) -> Unit,
    onRun: (Int) -> Unit,
    onDuplicate: (Int) -> Unit,
    onRemove: (Int) -> Unit,
    modifier: Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = WinZShapes.Medium,
        color = MaterialTheme.colorScheme.surface,
        border = preferenceEdge()
    ) {
        Column {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = rowDp(14, 7)), verticalAlignment = Alignment.CenterVertically) {
                PreferenceIcon(TablerIcons.Server)
                Spacer(Modifier.width(13.dp))
                Column(Modifier.weight(1f)) {
                    Text(container.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(container.wineVersion, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Surface(
                    onClick = { onRun(container.id) },
                    modifier = Modifier.size(46.dp),
                    shape = WinZShapes.Medium,
                    color = controlAccentColor(),
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ) {
                    Box(contentAlignment = Alignment.Center) { Icon(TablerIcons.PlayerPlayAccent, uiStr(R.string.ui_run_container)) }
                }
            }
            BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
                val edit = uiStr(R.string.ui_edit)
                val properties = uiStr(R.string.ui_properties)
                val more = uiStr(R.string.ui_more)
                val fit = fitSingleLineLabels(
                    listOf(edit, properties, more), MaterialTheme.typography.bodyLarge,
                    regularBudget = maxWidth - 123.dp,
                    compactBudget = maxWidth - 81.dp,
                    maxHeight = Dp.Infinity
                )
                val chrome = if (fit.compact) 27.dp else 41.dp
                val weights = fit.cellWeights(maxWidth, chrome)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    ActionButton(TablerIcons.Pencil, edit, fit.style, fit.compact, Modifier.weight(weights[0])) {
                        onEdit(container.id)
                    }
                    ActionButton(TablerIcons.InfoCircle, properties, fit.style, fit.compact, Modifier.weight(weights[1])) {
                        onProperties(container.id)
                    }
                    ContainerMoreButton(
                        label = more, labelStyle = fit.style, compact = fit.compact,
                        modifier = Modifier.weight(weights[2]),
                        onDuplicate = { onDuplicate(container.id) },
                        onRemove = { onRemove(container.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ActionButton(
    icon: ImageVector,
    label: String,
    labelStyle: TextStyle,
    compact: Boolean,
    modifier: Modifier,
    action: () -> Unit
) {
    Surface(
        onClick = action,
        modifier = modifier,
        color = Color.Transparent,
        shape = WinZShapes.Small
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = if (compact) 4.dp else 8.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(if (compact) 16.dp else 19.dp))
            Spacer(Modifier.width(if (compact) 3.dp else 6.dp))
            Text(label, style = labelStyle, maxLines = 1, softWrap = false)
        }
    }
}

@Composable
private fun ContainerMoreButton(
    label: String,
    labelStyle: TextStyle,
    compact: Boolean,
    modifier: Modifier,
    onDuplicate: () -> Unit,
    onRemove: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        ActionButton(TablerIcons.DotsVertical, label, labelStyle, compact, Modifier.fillMaxWidth()) { expanded = true }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            shape = WinZShapes.Medium,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            DropdownMenuItem(
                text = { Text(uiStr(R.string.duplicate)) },
                leadingIcon = { Icon(TablerIcons.Copy, null) },
                onClick = {
                    expanded = false
                    onDuplicate()
                }
            )
            DropdownMenuItem(
                text = { Text(uiStr(R.string.remove), color = destructiveListColor()) },
                leadingIcon = { Icon(TablerIcons.Trash, null, tint = destructiveListColor()) },
                onClick = {
                    expanded = false
                    onRemove()
                }
            )
        }
    }
}
