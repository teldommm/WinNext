package ui.hud

import app.resources.R
import ui.uiStr
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.BatteryManager
import platform.metrics.NativeMetrics
import runtime.cpu.CPUStatus
import java.util.Locale
import kotlin.math.abs
import ui.hud.HudView.Companion as Options

/** Reads native metrics on the shared sampler and publishes a complete reading to the view. */
internal class HudSensors(
    private val context: Context,
    prefs: SharedPreferences,
    private val dualCell: () -> Boolean = { false }
) {
    data class Reading(
        val gpu: String = UNAVAILABLE,
        val cpu: String = "",
        val cpuTemp: String = "",
        val ram: String = UNAVAILABLE,
        val power: String = UNAVAILABLE,
        val batteryTemp: String = "",
        val charging: Boolean = false,
    )

    private val metrics = LongArray(NativeMetrics.COUNT)
    private val batteryManager = context.getSystemService(BatteryManager::class.java)
    private val batteryFilter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
    private val batteryCurrent = HudBatteryCurrent(prefs)
    private var last = Reading()
    private var gpuFailures = 0
    private var batteryFailures = 0

    fun read(mask: Int): Reading {
        var fields = 0
        if (mask and Options.SHOW_CPU_USAGE != 0) fields = fields or NativeMetrics.CPU
        if (mask and Options.SHOW_CPU_TEMP != 0) fields = fields or NativeMetrics.TEMPERATURE
        if (mask and Options.SHOW_RAM != 0) fields = fields or NativeMetrics.MEMORY
        if (mask and Options.SHOW_GPU_USAGE != 0) fields = fields or NativeMetrics.GPU
        if (mask and Options.SHOW_POWER != 0) fields = fields or NativeMetrics.POWER
        if (fields != 0) NativeMetrics.read(fields, metrics)

        var current = last
        if (fields and NativeMetrics.GPU != 0) {
            val gpu = metrics[NativeMetrics.BUSY].toInt()
            if (gpu >= 0) {
                gpuFailures = 0
                current = current.copy(gpu = uiStr(R.string.ui_percent_value, gpu))
            } else if (++gpuFailures >= FAILURES_BEFORE_UNAVAILABLE) {
                current = current.copy(gpu = UNAVAILABLE)
            }
        }
        if (fields and NativeMetrics.CPU != 0) {
            current = current.copy(cpu = CPUStatus.label(metrics))
        }
        if (fields and NativeMetrics.TEMPERATURE != 0) {
            current = current.copy(cpuTemp = temperature(metrics[NativeMetrics.CELSIUS].toInt()).takeUnless { it == UNAVAILABLE }.orEmpty())
        }
        if (fields and NativeMetrics.MEMORY != 0) {
            val total = metrics[NativeMetrics.TOTAL_KIB]
            val available = metrics[NativeMetrics.AVAILABLE_KIB]
            val label = if (total > 0 && available >= 0) uiStr(R.string.ui_percent_value, 100L * (total - available) / total) else UNAVAILABLE
            current = current.copy(ram = label)
        }
        if (mask and BATTERY_METRICS != 0) {
            current = try {
                val intent = context.registerReceiver(null, batteryFilter)
                if (intent != null) {
                    readBattery(current, intent, fields and NativeMetrics.POWER != 0).also { batteryFailures = 0 }
                } else current
            } catch (_: RuntimeException) {
                if (++batteryFailures >= FAILURES_BEFORE_UNAVAILABLE) {
                    current.copy(power = UNAVAILABLE, batteryTemp = UNAVAILABLE)
                } else current
            }
        }
        last = current
        return current
    }

    private fun readBattery(previous: Reading, intent: Intent, showPower: Boolean): Reading {
        val rawTemp = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0)
        val temp = temperature(Math.round(rawTemp / 10f))
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val onExternalPower = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING
        val discharging = status == BatteryManager.BATTERY_STATUS_DISCHARGING
        val showCharge = onExternalPower || charging || status == BatteryManager.BATTERY_STATUS_FULL
        if (!showPower) return previous.copy(batteryTemp = temp, charging = showCharge)

        val reportedVoltage = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)
        val voltageMv = if (reportedVoltage > 0) reportedVoltage else (abs(metrics[NativeMetrics.VOLTAGE]) / 1000).toInt()
        val reportedCurrent = batteryManager?.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
            ?: Long.MIN_VALUE
        val amps = batteryCurrent.amps(
            reportedCurrent, metrics[NativeMetrics.CURRENT], onExternalPower, discharging, charging,
        )
        var watts = if (voltageMv > 0) voltageMv / 1000f * amps else Float.NaN
        if (watts.isNaN() && metrics[NativeMetrics.WATTS] != 0L) {
            watts = abs(metrics[NativeMetrics.WATTS]) / 1_000_000f
        }
        if (dualCell()) watts *= 2f
        val power = if (watts.isNaN()) UNAVAILABLE else {
            val mw = Math.round(watts * 1000f)
            val sign = when {
                abs(mw) < 50 -> ""
                charging -> "+"
                !onExternalPower || discharging -> "−"
                else -> ""
            }
            sign + String.format(Locale.US, "%.1fW", abs(mw) / 1000f)
        }
        return previous.copy(power = power, batteryTemp = temp, charging = showCharge)
    }

    private fun temperature(value: Int): String = if (value > 0) "$value°C" else UNAVAILABLE

    companion object {
        const val BATTERY_METRICS = Options.SHOW_POWER or Options.SHOW_BATTERY_TEMP or Options.SHOW_CHARGE_STATE
        const val MASK = Options.SHOW_GPU_USAGE or Options.SHOW_CPU_USAGE or Options.SHOW_CPU_TEMP or
            Options.SHOW_RAM or BATTERY_METRICS
        private val UNAVAILABLE = uiStr(R.string.ui_n_a)
        private const val FAILURES_BEFORE_UNAVAILABLE = 3
    }
}

/** Learns CURRENT_NOW units separately for BatteryManager and sysfs. */
internal class HudBatteryCurrent(private val prefs: SharedPreferences) {
    private var learnKey: String? = null
    private var learnCount = 0

    fun amps(batteryManager: Long, sysfs: Long, external: Boolean, discharging: Boolean, charging: Boolean): Float {
        val useSysfs = (batteryManager == Long.MIN_VALUE || (batteryManager == 0L && !external)) && sysfs != 0L
        val raw = if (useSysfs) sysfs else batteryManager
        if (raw == Long.MIN_VALUE) return Float.NaN
        if (raw == 0L) return if (external) 0f else Float.NaN

        val key = if (useSysfs) KEY_UNIT_SYSFS else KEY_UNIT_BM
        val magnitude = abs(raw)
        var unit = prefs.getInt(key, UNIT_UNKNOWN)
        if (magnitude >= 20_000L) {
            learnCount = 0
            if (unit != UNIT_MICRO) prefs.edit().putInt(key, UNIT_MICRO).apply()
            return magnitude / 1_000_000f
        }

        if (unit == UNIT_UNKNOWN && !external && discharging && magnitude >= 50L) {
            learnCount = if (learnKey == key) learnCount + 1 else 1
            learnKey = key
            if (learnCount >= 2) {
                unit = UNIT_MILLI
                prefs.edit().putInt(key, unit).apply()
                learnCount = 0
            }
        } else {
            learnCount = 0
        }

        // A small ambiguous reading on external power may be near-zero bypass current.
        val milli = when (unit) {
            UNIT_MICRO -> false
            UNIT_MILLI -> true
            else -> !external || charging
        }
        return magnitude / if (milli) 1_000f else 1_000_000f
    }

    companion object {
        const val KEY_UNIT_BM = "hud_current_unit_bm"
        const val KEY_UNIT_SYSFS = "hud_current_unit_sysfs"
        private const val UNIT_UNKNOWN = 0
        private const val UNIT_MICRO = 1
        private const val UNIT_MILLI = 2
    }
}
