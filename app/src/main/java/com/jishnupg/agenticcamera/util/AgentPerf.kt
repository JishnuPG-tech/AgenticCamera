package com.jishnupg.agenticcamera.util

import android.app.ActivityManager
import android.content.Context
import android.util.Log
import com.jishnupg.agenticcamera.processing.LiteRtBenchmark

/**
 * Centralized performance & telemetry logger (logcat tag: "AgenticPerf").
 * Tracks timing (ms), RAM budget, and thermal status for every pipeline stage.
 */
object AgentPerf {
    const val TAG = "AgenticPerf"

    @Volatile
    var lastOverlayLine: String = ""
        private set

    fun logStage(context: Context?, stage: String, elapsedMs: Long, extra: String = "") {
        val ramText = if (context != null) ramSummary(context) else "RAM=N/A"
        val thermalText = if (context != null) LiteRtBenchmark.thermalStatusLabel(context) else "N/A"
        val suffix = if (extra.isNotEmpty()) " | $extra" else ""
        val line = "[$stage] ${elapsedMs}ms | Thermal=$thermalText | $ramText$suffix"
        lastOverlayLine = line
        Log.i(TAG, line)
    }

    fun ramSummary(context: Context): String {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            ?: return "RAM=N/A"
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        val availMb = info.availMem / (1024L * 1024L)
        return "AvailRAM=${availMb}MB"
    }

    fun availableRamMb(context: Context): Long {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            ?: return 512L
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        return info.availMem / (1024L * 1024L)
    }
}
