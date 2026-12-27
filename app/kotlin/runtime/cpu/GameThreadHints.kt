package runtime.cpu

import android.annotation.TargetApi
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PerformanceHintManager
import android.os.PowerManager
import android.util.Log
import androidx.core.content.ContextCompat

/** Forwards Android power events to the native thread placement controller. */
@TargetApi(31)
class GameThreadHints private constructor(
    private val context: Context,
    private val power: PowerManager,
    private val controller: ThreadPlacementController,
) : AutoCloseable {
    private val thermal = PowerManager.OnThermalStatusChangedListener { updatePower() }
    private val saver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = updatePower()
    }
    private var registered = false
    private var listening = false
    private var closed = false

    private fun limited(): Boolean =
        power.isPowerSaveMode || power.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE

    @Synchronized
    private fun updatePower() {
        if (closed) return
        try {
            controller.setPowerLimited(limited())
        } catch (error: RuntimeException) {
            controller.setPowerLimited(true)
            Log.w(TAG, "Power state unavailable", error)
        }
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        controller.setHints(0, false)
        if (listening) {
            try {
                power.removeThermalStatusListener(thermal)
            } catch (error: RuntimeException) {
                Log.w(TAG, "Thermal listener removal failed", error)
            }
        }
        if (registered) {
            try {
                context.unregisterReceiver(saver)
            } catch (error: RuntimeException) {
                Log.w(TAG, "Power receiver removal failed", error)
            }
        }
    }

    companion object {
        const val EXTRA_ENABLED = "threadHints"
        private const val TAG = "GameThreadHints"

        @JvmStatic
        fun isSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

        @JvmStatic
        fun create(context: Context, controller: ThreadPlacementController, display: Long): GameThreadHints? {
            if (!isSupported() || display == 0L) return null
            val power = context.getSystemService(PowerManager::class.java) ?: return null
            val bridge = GameThreadHints(context, power, controller)
            return try {
                val manager = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    context.applicationContext.getSystemService(PerformanceHintManager::class.java)
                        ?: return null
                } else null
                if (!ThreadAffinity.hintsAvailable(manager)) return null
                ContextCompat.registerReceiver(
                    context,
                    bridge.saver,
                    IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
                    ContextCompat.RECEIVER_NOT_EXPORTED,
                )
                bridge.registered = true
                power.addThermalStatusListener(context.mainExecutor, bridge.thermal)
                bridge.listening = true
                controller.setHints(display, bridge.limited())
                bridge
            } catch (error: RuntimeException) {
                Log.w(TAG, "Thread hints unavailable", error)
                bridge.close()
                null
            }
        }
    }
}
