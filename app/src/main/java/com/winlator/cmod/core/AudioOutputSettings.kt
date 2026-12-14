package com.winlator.cmod.core

import com.winlator.cmod.container.Container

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

    @JvmStatic
    fun apply(env: EnvVars, driver: String?, api: String?, buffer: String?, latency: String?) {
        when (driver) {
            Container.AUDIO_ALSA_OBOE -> {
                when (api) {
                    OPENSL_ES -> env.put("ALSA_USE_SLES", "1")
                    AAUDIO -> env.remove("ALSA_USE_SLES")
                }
                val size = bufferSize(buffer)
                if (size > 0) env.put("ALSA_BUFFER_SIZE", size)
            }
            Container.AUDIO_PULSE_OBOE -> {
                when (api) {
                    OPENSL_ES -> env.put("PULSEAUDIO_API", "1")
                    AAUDIO -> env.put("PULSEAUDIO_API", "0")
                }
                val millis = latencyMs(latency)
                if (millis > 0) env.put("PULSE_LATENCY_MSEC", millis)
            }
        }
    }

    @JvmStatic
    fun bufferSize(value: String?): Int {
        val size = positiveValue(value, MAX_BUFFER_BYTES)
        return if (size % BUFFER_STEP_BYTES == 0) size else 0
    }

    @JvmStatic
    fun latencyMs(value: String?): Int = positiveValue(value, MAX_LATENCY_MS)

    private fun positiveValue(value: String?, max: Int): Int =
        value?.toIntOrNull()?.takeIf { it in 1..max } ?: 0
}
