package com.jishnupg.agenticcamera.util

import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.util.Log

/**
 * Step 4: Thermal guard that throttles burst length and neural preview
 * when PowerManager.currentThermalStatus rises, logging every event to AgenticPerf.
 */
object ThermalGuard {

    data class Policy(
        val allowNeuralPreview: Boolean,
        val maxBurstFrames: Int,
        val statusLabel: String
    )

    fun currentPolicy(context: Context, requestedBurst: Int): Policy {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return Policy(true, requestedBurst, "N/A")
        }
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            ?: return Policy(true, requestedBurst, "UNAVAILABLE")

        return when (val status = pm.currentThermalStatus) {
            PowerManager.THERMAL_STATUS_NONE,
            PowerManager.THERMAL_STATUS_LIGHT -> Policy(true, requestedBurst, if (status == 0) "NONE" else "LIGHT")
            PowerManager.THERMAL_STATUS_MODERATE -> {
                val capped = requestedBurst.coerceAtMost(4)
                Log.w(AgentPerf.TAG, "[ThermalGuard] MODERATE -> burst capped to $capped")
                Policy(true, capped, "MODERATE")
            }
            else -> {
                val capped = requestedBurst.coerceAtMost(2)
                Log.w(AgentPerf.TAG, "[ThermalGuard] SEVERE+ ($status) -> neural preview bypassed, burst=$capped")
                Policy(false, capped, "SEVERE+")
            }
        }
    }
}
