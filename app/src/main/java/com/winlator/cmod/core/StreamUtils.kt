package com.winlator.cmod.core

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

object StreamUtils {
    const val BUFFER_SIZE = 64 * 1024

    @JvmStatic
    fun copyToByteArray(input: InputStream?): ByteArray {
        if (input == null) return ByteArray(0)
        val output = ByteArrayOutputStream(BUFFER_SIZE)
        copy(input, output)
        return output.toByteArray()
    }

    @JvmStatic
    fun copy(input: InputStream, output: OutputStream): Boolean = try {
        input.copyTo(output, BUFFER_SIZE)
        output.flush()
        true
    } catch (_: IOException) {
        false
    }
}
