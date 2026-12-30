package ui.session.sidebar


import ui.theme.rowDp
import ui.components.SidebarActionItem
import ui.components.SidebarMenu
import ui.components.SidebarActionRow
import ui.components.SidebarCard
import ui.components.SidebarGap
import ui.components.SidebarSectionTitle
import ui.components.SidebarPanelTitle
import ui.components.SidebarText
import ui.components.sidebarCardSurface
import android.graphics.Bitmap
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.resources.R
import ui.settings.CpuSelectorChip
import ui.theme.RevealSection
import ui.theme.TablerIcons
import ui.theme.controlAccentColor
import ui.uiStr

// One process row. rawName is the exact name WinHandler/Windows reports (used for the
// bring-to-front/kill calls); displayName additionally carries the " *32" suffix
// for WOW64 processes — cosmetic only, never sent back to WinHandler.
data class ProcessRowData(
    val pid: Int,
    val rawName: String,
    val displayName: String,
    val pidLabel: String,
    val memoryLabel: String,
    val affinityMask: Int,
    val iconBitmap: Bitmap?
)

interface TaskManagerCallbacks {
    val affinityCpus: List<Int>
    fun onNewTask()
    fun onBringToFront(pid: Int, name: String)
    fun onEndProcess(pid: Int, name: String)
    fun onProcessorAffinityChanged(pid: Int, affinityMask: Int)
}

// The task manager updates these properties after a metrics sample or a complete process snapshot.
class TaskManagerPanelState {
    var memoryFraction by mutableStateOf(0f)
    var memoryLabel: String by mutableStateOf("-- / --")
    internal var processCount by mutableStateOf<Int?>(null)
        private set
    internal val entries = mutableStateListOf<ProcessListEntry>()
    // Empty snapshots before the first batch must not enable row animations.
    private var hasShownProcesses = false

    // Publish rows and count together on the UI thread, before the next composition.
    internal fun updateProcesses(snapshot: List<ProcessRowData>) {
        val existing = entries.associateBy { it.identity }
        val updated = snapshot.map { row ->
            existing[row.pid to row.rawName]?.apply {
                this.row = row
                visibility.targetState = true
            } ?: ProcessListEntry(row, initiallyVisible = !hasShownProcesses)
        }.toMutableList()
        val active = updated.toSet()
        // Keep stopped processes in place until the exit transition finishes.
        entries.forEachIndexed { index, entry ->
            if (entry !in active) {
                entry.visibility.targetState = false
                updated.add(index.coerceAtMost(updated.size), entry)
            }
        }
        if (entries.toList() != updated) {
            entries.clear()
            entries.addAll(updated)
        }
        processCount = snapshot.size
        if (snapshot.isNotEmpty()) hasShownProcesses = true
    }
}

object TaskManagerPanelHost {
    @JvmStatic
    fun attach(sidebar: IngameSidebarController, panelId: Int, callbacks: TaskManagerCallbacks): TaskManagerPanelState {
        val state = TaskManagerPanelState()
        sidebar.setPanel(panelId) { TaskManagerPanel(state, callbacks) }
        return state
    }
}

internal class ProcessListEntry(row: ProcessRowData, initiallyVisible: Boolean) {
    val identity = row.pid to row.rawName
    var row by mutableStateOf(row)
    val visibility = MutableTransitionState(initiallyVisible).apply { targetState = true }
}

@Composable
private fun TaskManagerPanel(state: TaskManagerPanelState, callbacks: TaskManagerCallbacks) {
    val entries = state.entries
    val processCount = state.processCount

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        SidebarPanelTitle(uiStr(R.string.ui_task_manager))

        SidebarCard {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(uiStr(R.string.memory), Modifier.weight(1f), style = SidebarText.small(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(state.memoryLabel, style = MaterialTheme.typography.titleMedium,
                    maxLines = 1, color = controlAccentColor())
            }
            Spacer(Modifier.height(7.dp))
            Box(Modifier.fillMaxWidth().height(5.dp).clip(MaterialTheme.shapes.small)
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = .14f))) {
                Box(Modifier.fillMaxWidth(state.memoryFraction).fillMaxHeight().background(controlAccentColor()))
            }
        }

        // A null count means the first snapshot is pending. A real zero still allows New Task.
        if (processCount == null) return@Column

        Spacer(Modifier.height(14.dp))
        SidebarSectionTitle(uiStr(R.string.ui_processes, processCount))
        Spacer(Modifier.height(8.dp))

        entries.forEach { entry ->
            key(entry) {
                val visibility = entry.visibility
                LaunchedEffect(visibility.isIdle, visibility.targetState) {
                    if (visibility.isIdle && !visibility.targetState) entries.remove(entry)
                }
                RevealSection(visibility) {
                    ProcessRow(entry.row, callbacks, running = visibility.targetState)
                    SidebarGap()
                }
            }
        }
        if (processCount == 0 && entries.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxWidth().height(160.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.no_items_to_display),
                    style = SidebarText.caption(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        SidebarActionRow(label = uiStr(R.string.ui_new_task), accent = true, onClick = callbacks::onNewTask)
    }
}

// Wine can host multiple services in one executable. Match the raw process name,
// independent of startup mode and the display-only WOW64 suffix.
private fun fallbackProcessIcon(rawName: String): ImageVector {
    val executable = rawName.substringAfterLast('\\').substringAfterLast('/').lowercase()
    return when (executable) {
        "start.exe" -> TablerIcons.PlayerPlay
        "winedevice.exe" -> TablerIcons.Cpu
        "plugplay.exe" -> TablerIcons.Plug
        "rpcss.exe" -> TablerIcons.Network
        "explorer.exe", "winefile.exe", "wfm.exe" -> TablerIcons.Folder
        "wineboot.exe" -> TablerIcons.Power
        "conhost.exe", "cmd.exe", "wineconsole.exe" -> TablerIcons.Terminal
        "spoolsv.exe" -> TablerIcons.Printer
        "msiexec.exe", "winemsibuilder.exe" -> TablerIcons.Package
        "taskhost.exe", "taskhostw.exe", "taskmgr.exe" -> TablerIcons.ListDetails
        "services.exe", "svchost.exe", "winhandler.exe", "dllhost.exe", "termsv.exe",
        "winmgmt.exe", "wuauserv.exe", "presentationfontcache.exe",
        "cross86-cache-service.exe", "wineserver", "wineserver.exe" -> TablerIcons.Settings
        else -> TablerIcons.AppWindow
    }
}

@Composable
private fun ProcessRow(row: ProcessRowData, callbacks: TaskManagerCallbacks, running: Boolean) {
    var menuExpanded by remember(running) { mutableStateOf(false) }
    var affinityExpanded by remember(running) { mutableStateOf(false) }
    var affinityMask by remember { mutableStateOf(0) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = rowDp(62, 52))
            .sidebarCardSurface()
            .padding(start = 12.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val icon = row.iconBitmap
        if (icon != null) {
            Image(
                bitmap = icon.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.size(24.dp)
            )
        } else {
            Icon(
                imageVector = remember(row.rawName) { fallbackProcessIcon(row.rawName) },
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(Modifier.width(10.dp))

        // Memory moved from its own 72dp column onto the PID line, so the name gets the full
        // width; long names wrap to a second line instead of ending in "…".
        Column(modifier = Modifier.weight(1f).padding(vertical = rowDp(8, 4))) {
            Text(
                text = row.displayName,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = if (row.memoryLabel.isNotEmpty()) uiStr(R.string.ui_process_details, row.pidLabel, row.memoryLabel) else row.pidLabel,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = SidebarText.small(),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Box {
            IconButton(
                onClick = { menuExpanded = true },
                enabled = running,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = TablerIcons.DotsVertical,
                    contentDescription = uiStr(R.string.ui_more_options),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (!running) return@Box
            SidebarMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                SidebarActionItem(
                    label = stringResource(R.string.processor_affinity),
                    leadingIcon = { Icon(TablerIcons.Cpu, null) },
                    onClick = {
                        affinityMask = row.affinityMask
                        menuExpanded = false
                        affinityExpanded = true
                    }
                )
                SidebarActionItem(
                    label = stringResource(R.string.bring_to_front),
                    leadingIcon = { Icon(TablerIcons.StackFront, null) },
                    onClick = {
                        menuExpanded = false
                        callbacks.onBringToFront(row.pid, row.rawName)
                    }
                )
                SidebarActionItem(
                    label = stringResource(R.string.end_process),
                    leadingIcon = { Icon(TablerIcons.X, null) },
                    onClick = {
                        menuExpanded = false
                        callbacks.onEndProcess(row.pid, row.rawName)
                    }
                )
            }
            SidebarMenu(
                expanded = affinityExpanded,
                onDismissRequest = { affinityExpanded = false },
                modifier = Modifier.width(AffinityMenuWidth)
            ) {
                ProcessAffinityMenu(affinityMask, callbacks.affinityCpus) { bit ->
                    val newMask = affinityMask xor bit
                    if (affinityExpanded && newMask != 0) {
                        affinityMask = newMask
                        callbacks.onProcessorAffinityChanged(row.pid, newMask)
                    }
                }
            }
        }
    }
}

private const val AffinityColumns = 4
private val AffinityMenuPadding = 10.dp
private val AffinityChipWidth = 48.dp
private val AffinityChipGap = 4.dp
// Allow for the chip widths, gaps and padding rounding independently to pixels.
private val AffinityMenuWidth =
    AffinityMenuPadding * 2 + AffinityChipWidth * AffinityColumns +
        AffinityChipGap * (AffinityColumns - 1) + 8.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProcessAffinityMenu(mask: Int, hostCpus: List<Int>, onToggle: (Int) -> Unit) {
    Column(Modifier.padding(horizontal = AffinityMenuPadding, vertical = 2.dp)) {
        Text(
            text = stringResource(R.string.processor_affinity),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(2.dp))
        FlowRow(
            maxItemsInEachRow = AffinityColumns,
            horizontalArrangement = Arrangement.spacedBy(AffinityChipGap),
            verticalArrangement = Arrangement.spacedBy(AffinityChipGap)
        ) {
            hostCpus.forEachIndexed { guest, host ->
                val bit = 1 shl guest
                CpuSelectorChip(
                    index = host,
                    checked = mask and bit != 0,
                    modifier = Modifier.width(AffinityChipWidth),
                    enabled = mask != bit,
                    compact = true,
                    onClick = { onToggle(bit) }
                )
            }
        }
    }
}
