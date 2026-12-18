package com.winlite.audio

import com.winlite.runtime.EnvVars

/** Optional overrides for the audio backend used by the guest. */
object AudioOutputSettings {
    const val API = "alsaAudioApi"
    const val BUFFER = "alsaBufferSize"
    const val LATENCY = "pulseLatencyMs"
    const val AUTO = "auto"
    const val AAUDIO = "aaudio"
    const val OPENSL_ES = "opensles"
    const val BUFFER_STEP_BYTES = 512
    const val MAX_BUFFER_BYTES = 65536
    const val MAX_LATENCY_MS = 120

    init {
        System.loadLibrary("winlite_core")
    }

    @JvmStatic
    fun apply(env: EnvVars, driver: String?, api: String?, buffer: String?, latency: String?) {
        env.replaceEntries(nativeApplyAudio(env.toStringArray(), driver, api, buffer, latency))
    }

    @JvmStatic
    fun bufferSize(value: String?): Int = nativeBufferSize(value)

    @JvmStatic
    fun latencyMs(value: String?): Int = nativeLatencyMs(value)

    @JvmStatic private external fun nativeApplyAudio(
        environment: Array<String>, driver: String?, api: String?, buffer: String?, latency: String?
    ): Array<String>
    @JvmStatic private external fun nativeBufferSize(value: String?): Int
    @JvmStatic private external fun nativeLatencyMs(value: String?): Int
}
