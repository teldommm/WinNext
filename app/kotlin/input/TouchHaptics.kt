package com.winlator.cmod.widget

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.VibrationEffect.Composition
import android.os.Vibrator
import android.os.VibratorManager
import kotlin.math.sqrt

/** Owns the phone actuator for touch feedback and game rumble. */
class TouchHaptics private constructor(context: Context) {
    private data class Touch(val effect: VibrationEffect, val durationMs: Long)

    private val motor = findMotor(context)
    private val amplitudeControl = motor?.hasAmplitudeControl() == true
    private val clickPrimitive = supports(Composition.PRIMITIVE_CLICK)
    private val thudPrimitive = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && supports(Composition.PRIMITIVE_THUD)
    private val press = touchEffect(Composition.PRIMITIVE_CLICK, 0.85f, VibrationEffect.EFFECT_CLICK, 16, 190, 30)
    private val tick = touchEffect(Composition.PRIMITIVE_TICK, 0.7f, VibrationEffect.EFFECT_TICK, 8, 120, 15)
    private val handler = Handler(Looper.getMainLooper())

    private var lastTickAt = 0L
    private var rumbleSlot = -1
    private var rumbleAmplitude = 0
    private var rumbleEndAt = 0L
    private var rumbleGeneration = 0

    private fun supports(primitive: Int): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && motor?.areAllPrimitivesSupported(primitive) == true

    private fun touchEffect(
        primitive: Int,
        scale: Float,
        predefined: Int,
        fallbackMs: Long,
        fallbackAmplitude: Int,
        estimatedDuration: Long,
    ): Touch? {
        val vibrator = motor ?: return null
        val supported = supports(primitive)
        val effect = when {
            supported -> VibrationEffect.startComposition().addPrimitive(primitive, scale).compose()
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> VibrationEffect.createPredefined(predefined)
            else -> VibrationEffect.createOneShot(
                fallbackMs, if (amplitudeControl) fallbackAmplitude else VibrationEffect.DEFAULT_AMPLITUDE,
            )
        }
        val duration = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && supported) {
            vibrator.getPrimitiveDurations(primitive).firstOrNull()?.takeIf { it > 0 }?.toLong()
        } else null
        return Touch(effect, duration ?: estimatedDuration)
    }

    @Synchronized
    fun play(kind: Int) {
        val vibrator = motor ?: return
        if (kind == NONE) return
        val now = SystemClock.uptimeMillis()
        if (kind == TICK) {
            if (now - lastTickAt < MIN_TICK_INTERVAL_MS) return
            lastTickAt = now
        }
        val touch = (if (kind == TICK) tick else press) ?: return
        vibrator.vibrate(touch.effect)
        if (rumbleSlot >= 0 && rumbleEndAt - now - touch.durationMs >= MIN_RESUME_MS) {
            val generation = ++rumbleGeneration
            handler.postDelayed({ resumeRumble(generation) }, touch.durationMs)
        }
    }

    @Synchronized
    private fun resumeRumble(generation: Int) {
        if (generation != rumbleGeneration || rumbleSlot < 0) return
        val remaining = rumbleEndAt - SystemClock.uptimeMillis()
        if (remaining >= MIN_RESUME_MS) {
            motor?.vibrate(VibrationEffect.createOneShot(remaining, rumbleAmplitude))
        }
    }

    /** Magnitudes are evdev values. A zero duration is a bounded hold until stopped. */
    @Synchronized
    fun rumble(slot: Int, strong: Int, weak: Int, durationMs: Int) {
        val vibrator = motor ?: return
        if (strong <= 0 && weak <= 0) {
            stopRumble(slot)
            return
        }

        val intensity = (maxOf(strong.toFloat(), weak * 0.6f) / 65535f).coerceAtMost(1f)
        val perceived = sqrt(intensity)
        val now = SystemClock.uptimeMillis()
        ++rumbleGeneration
        rumbleSlot = slot

        if (durationMs in 1..50 && (thudPrimitive || clickPrimitive)) {
            val primitive = if (thudPrimitive && (strong >= weak || !clickPrimitive)) {
                Composition.PRIMITIVE_THUD
            } else Composition.PRIMITIVE_CLICK
            vibrator.vibrate(
                VibrationEffect.startComposition().addPrimitive(primitive, maxOf(0.3f, perceived)).compose(),
            )
            rumbleAmplitude = 0
            rumbleEndAt = now
            return
        }

        val duration = if (durationMs > 0) durationMs else RUMBLE_HOLD_MS
        val amplitude = if (amplitudeControl) Math.round(40 + (255 - 40) * perceived)
        else VibrationEffect.DEFAULT_AMPLITUDE
        vibrator.vibrate(VibrationEffect.createOneShot(duration.toLong(), amplitude))
        rumbleAmplitude = amplitude
        rumbleEndAt = now + duration
    }

    @Synchronized
    fun stopRumble(slot: Int) {
        if (rumbleSlot != slot || rumbleSlot < 0) return
        stopCurrentRumble()
    }

    @Synchronized
    fun stopAllRumble() {
        if (rumbleSlot >= 0) stopCurrentRumble()
    }

    private fun stopCurrentRumble() {
        val playing = SystemClock.uptimeMillis() < rumbleEndAt
        ++rumbleGeneration
        rumbleSlot = -1
        rumbleAmplitude = 0
        rumbleEndAt = 0
        if (playing) motor?.cancel()
    }

    companion object {
        const val NONE = -1
        const val PRESS = 0
        const val TICK = 1
        private const val MIN_TICK_INTERVAL_MS = 35L
        private const val MIN_RESUME_MS = 20L
        private const val RUMBLE_HOLD_MS = 10_000
        private var instance: TouchHaptics? = null

        @JvmStatic
        @Synchronized
        fun shared(context: Context): TouchHaptics =
            instance ?: TouchHaptics(context.applicationContext).also { instance = it }

        private fun findMotor(context: Context): Vibrator? {
            val managed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else null
            return (managed ?: context.getSystemService(Vibrator::class.java))?.takeIf { it.hasVibrator() }
        }
    }
}
