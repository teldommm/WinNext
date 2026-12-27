package ui.session.sidebar

import app.resources.R
import ui.uiStr
import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import kotlinx.coroutines.Job
import platform.metrics.NativeMetrics
import platform.util.StringUtils
import runtime.guest.OnGetProcessInfoListener
import runtime.guest.ProcessInfo
import runtime.process.ProcessIcons
import runtime.x11.NativeX11View
import ui.session.XServerDisplayActivity
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.LongBuffer
import java.util.Locale

class TaskManagerSidebar(
    private val activity: XServerDisplayActivity,
    private val state: TaskManagerPanelState,
) {
    @Volatile private var active: Run? = null
    private var timer: Job? = null

    fun start() {
        if (active != null) return
        val run = Run()
        active = run
        activity.winHandler?.setOnGetProcessInfoListener(run)
        timer = NativeMetrics.every(1000, run::tick)
    }

    fun stop() {
        if (active == null) return
        active = null
        timer?.cancel()
        timer = null
        activity.winHandler?.setOnGetProcessInfoListener(null)
    }

    fun updateNow() {
        active?.let { activity.winHandler?.listProcesses(it) }
    }

    private class CachedRow(val info: ProcessInfo, val row: ProcessRowData = info.toRow())

    // Only the serial metrics worker touches these caches. Each opening owns a separate listener.
    private inner class Run : OnGetProcessInfoListener {
        private val metrics = LongArray(NativeMetrics.COUNT)
        private var previousKeys = LongArray(0)
        private var icons = HashMap<LongBuffer, Bitmap>()
        private var rows = HashMap<Int, CachedRow>()
        private var previous: List<ProcessRowData>? = null
        private var lastMemory: Pair<String, Float>? = null

        fun tick() {
            if (active !== this) return
            activity.winHandler?.listProcesses(this)
            NativeMetrics.read(NativeMetrics.MEMORY, metrics)
            val total = metrics[NativeMetrics.TOTAL_KIB]
            val available = metrics[NativeMetrics.AVAILABLE_KIB]
            val memory = if (total > 0 && available >= 0) {
                formatMemoryPair((total - available) * 1024, total * 1024)
            } else {
                androidMemory()
            }
            if (memory == lastMemory) return
            lastMemory = memory
            activity.runOnUiThread {
                if (active !== this) return@runOnUiThread
                state.memoryLabel = memory.first
                state.memoryFraction = memory.second
            }
        }

        override fun onProcesses(records: ByteArray) {
            if (active === this) NativeMetrics.afterSamples { publish(records) }
        }

        private fun publish(records: ByteArray) {
            if (active !== this) return
            val count = records.size / ProcessInfo.SIZE
            val data = ByteBuffer.wrap(records).order(ByteOrder.LITTLE_ENDIAN)
            val keys = LongArray(4 * count)
            val images = arrayOfNulls<ByteArray>(count)
            val view = activity.xServerView as? NativeX11View
            if (count > 0 && view != null) ProcessIcons.nativeIcons(view.nativeDisplayHandle(), records, previousKeys, keys, images)

            val nextIcons = HashMap<LongBuffer, Bitmap>()
            val nextRows = HashMap<Int, CachedRow>()
            val next = ArrayList<ProcessRowData>(count)
            for (index in 0 until count) {
                val icon = if (keys[index * 4] != 0L) {
                    val key = LongBuffer.wrap(keys, index * 4, 4).slice()
                    val bitmap = icons[key] ?: nextIcons[key] ?: images[index]?.let { image ->
                        val pixels = ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN)
                        Bitmap.createBitmap(pixels.int, pixels.int, Bitmap.Config.ARGB_8888).apply {
                            copyPixelsFromBuffer(pixels.slice())
                        }
                    }
                    if (bitmap != null) nextIcons[key] = bitmap
                    bitmap
                } else {
                    null
                }
                val offset = index * ProcessInfo.SIZE
                val pid = data.getInt(offset + 9)
                val old = rows[pid]
                val info = ProcessInfo.read(data, offset, pid, icon, old?.info)
                val item = if (old != null && old.info === info) old else CachedRow(info)
                if (nextRows.put(pid, item) != null) return
                next.add(item.row)
            }
            previousKeys = keys
            icons = nextIcons
            rows = nextRows
            if (next == previous) return
            previous = next
            activity.runOnUiThread {
                if (active === this) state.updateProcesses(next)
            }
        }
    }

    private fun formatMemoryPair(usedBytes: Long, totalBytes: Long): Pair<String, Float> {
        if (totalBytes <= 0L) return "—" to 0f
        val fraction = (usedBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
        val gib = 1024.0 * 1024.0 * 1024.0
        if (totalBytes >= gib) {
            return String.format(Locale.US, uiStr(R.string.ui_memory_gb), usedBytes / gib, totalBytes / gib) to fraction
        }
        val mib = 1024.0 * 1024.0
        return String.format(Locale.US, uiStr(R.string.ui_memory_mb), usedBytes / mib, totalBytes / mib) to fraction
    }

    private fun androidMemory(): Pair<String, Float> {
        val manager = activity.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memory = ActivityManager.MemoryInfo()
        manager.getMemoryInfo(memory)
        return formatMemoryPair(memory.totalMem - memory.availMem, memory.totalMem)
    }
}

private fun ProcessInfo.toRow() = ProcessRowData(
    pid,
    name,
    if (wow64) "$name *32" else name,
    uiStr(R.string.ui_process_id, pid),
    if (memory < 0 || memory >= (1L shl 50)) "—" else StringUtils.formatBytes(memory),
    affinity,
    icon,
)
