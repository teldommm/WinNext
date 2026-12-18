package com.winlite.runtime.guest

import android.graphics.Bitmap
import java.nio.ByteBuffer

/** Decoded guest record retained for as long as its guest data and icon stay unchanged. */
internal class ProcessInfo private constructor(
    val pid: Int,
    val name: String,
    val memory: Long,
    val affinity: Int,
    val wow64: Boolean,
    val icon: Bitmap?,
) {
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
