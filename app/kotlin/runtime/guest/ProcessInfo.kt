package com.winlator.cmod.winhandler

import android.graphics.Bitmap
import com.winlator.cmod.core.StringUtils
import com.winlator.cmod.ui.ProcessRowData
import java.nio.ByteBuffer

/** Immutable row retained for as long as its guest data and icon stay unchanged. */
internal class ProcessInfo private constructor(
    pid: Int,
    private val name: String,
    private val memory: Long,
    private val affinity: Int,
    private val wow64: Boolean,
    private val icon: Bitmap?,
) {
    val row = ProcessRowData(
        pid,
        name,
        if (wow64) "$name *32" else name,
        "PID: $pid",
        if (memory < 0 || memory >= (1L shl 50)) "—" else StringUtils.formatBytes(memory),
        affinity,
        icon,
    )

    companion object {
        const val SIZE = 58

        fun read(data: ByteBuffer, offset: Int, pid: Int, icon: Bitmap?, old: ProcessInfo?): ProcessInfo {
            val memory = data.getLong(offset + 13)
            val affinity = data.getInt(offset + 21)
            val wow64 = data.get(offset + 25) == 1.toByte()
            val start = offset + 26
            var end = start
            while (end < offset + SIZE && data.get(end) != 0.toByte()) end++
            val name = String(data.array(), start, end - start, Charsets.UTF_8)
            if (old != null && old.memory == memory && old.affinity == affinity &&
                old.wow64 == wow64 && old.icon === icon && old.name == name
            ) return old
            return ProcessInfo(pid, name, memory, affinity, wow64, icon)
        }
    }
}
