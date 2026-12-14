package com.winlator.cmod.winhandler

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import com.winlator.cmod.XServerDisplayActivity
import com.winlator.cmod.core.CPUStatus
import com.winlator.cmod.core.NativeMetrics
import com.winlator.cmod.ui.ProcessRowData
import com.winlator.cmod.ui.TaskManagerPanelState
import com.winlator.cmod.widget.NativeX11View
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.LongBuffer
import java.util.Locale
import java.util.concurrent.ScheduledFuture

class TaskManagerSidebar(
    private val activity: XServerDisplayActivity,
    private val state: TaskManagerPanelState,
) {
    @Volatile private var active: Run? = null
    private var timer: ScheduledFuture<*>? = null

    fun start() {
        if (active != null) return
        val run = Run()
        active = run
        activity.winHandler.setOnGetProcessInfoListener(run)
        timer = NativeMetrics.every(1000, run::tick)
    }

    fun stop() {
        if (active == null) return
        active = null
        timer!!.cancel(false)
        timer = null
        activity.winHandler.setOnGetProcessInfoListener(null)
    }

    fun updateNow() {
        active?.let { activity.winHandler.listProcesses(it) }
    }

    // Only the serial metrics worker touches these caches. Each opening owns a separate listener.
    private inner class Run : OnGetProcessInfoListener {
        private val metrics = LongArray(NativeMetrics.COUNT)
        private var previousKeys = LongArray(0)
        private var icons = HashMap<LongBuffer, Bitmap>()
        private var rows = HashMap<Int, ProcessInfo>()
        private var previous: List<ProcessRowData>? = null
        private var lastCpu: String? = null
        private var lastMemory: String? = null

        fun tick() {
            if (active !== this) return
            activity.winHandler.listProcesses(this)
            NativeMetrics.read(NativeMetrics.CPU or NativeMetrics.MEMORY or NativeMetrics.FREQUENCY, metrics)
            val cpu = CPUStatus.panelLabel(metrics)
            val total = metrics[NativeMetrics.TOTAL_KIB]
            val available = metrics[NativeMetrics.AVAILABLE_KIB]
            val memory = if (total > 0 && available >= 0) {
                formatMemoryPair((total - available) * 1024, total * 1024)
            } else {
                androidMemory()
            }
            if (cpu == lastCpu && memory == lastMemory) return
            lastCpu = cpu
            lastMemory = memory
            activity.runOnUiThread {
                if (active !== this) return@runOnUiThread
                state.cpuLabel = cpu
                state.memoryLabel = memory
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
            if (count > 0 && view != null) nativeIcons(view.nativeDisplayHandle(), records, previousKeys, keys, images)

            val nextIcons = HashMap<LongBuffer, Bitmap>()
            val nextRows = HashMap<Int, ProcessInfo>()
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
                val item = ProcessInfo.read(data, offset, pid, icon, rows[pid])
                if (nextRows.put(pid, item) != null) return
                next.add(item.row)
            }
            previousKeys = keys
            icons = nextIcons
            rows = nextRows
            if (next == previous) return
            previous = next
            activity.runOnUiThread {
                if (active === this) state.processes = next
            }
        }
    }

    private fun formatMemoryPair(usedBytes: Long, totalBytes: Long): String {
        val gib = 1024.0 * 1024.0 * 1024.0
        if (totalBytes >= gib) {
            return String.format(Locale.US, "%.1f / %.1f GB", usedBytes / gib, totalBytes / gib)
        }
        val mib = 1024.0 * 1024.0
        return String.format(Locale.US, "%.0f / %.0f MB", usedBytes / mib, totalBytes / mib)
    }

    private fun androidMemory(): String {
        val manager = activity.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memory = ActivityManager.MemoryInfo()
        manager.getMemoryInfo(memory)
        return formatMemoryPair(memory.totalMem - memory.availMem, memory.totalMem)
    }

    companion object {
        init {
            System.loadLibrary("ludashix11")
        }

        @JvmStatic
        private external fun nativeIcons(
            display: Long, records: ByteArray, previousKeys: LongArray, keys: LongArray, images: Array<ByteArray?>,
        )
    }
}
