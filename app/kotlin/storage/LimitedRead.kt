package com.winlite.storage

import java.io.ByteArrayOutputStream
import java.io.InputStream

/** Returns null on overflow. The caller owns the stream and the error policy. */
internal fun InputStream.readLimited(limit: Int): ByteArray? {
    require(limit >= 0)
    val output = ByteArrayOutputStream(minOf(limit, 16 * 1024))
    val buffer = ByteArray(8192)
    while (true) {
        val remaining = limit - output.size()
        val count = read(buffer, 0, if (remaining < buffer.size) remaining + 1 else buffer.size)
        if (count < 0) return output.toByteArray()
        if (count > remaining) return null
        output.write(buffer, 0, count)
    }
}
