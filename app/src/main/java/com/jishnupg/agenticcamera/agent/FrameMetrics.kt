package com.jishnupg.agenticcamera.agent

data class FrameMetrics(
    val meanBrightness: Float,
    val clippedWhitesPct: Float,
    val crushedBlacksPct: Float,
    val sharpnessScore: Float,
    val centerClippedPct: Float = 0f,
    val shadowMean: Float = 0f,
    val scene: SceneProfile = SceneProfile.INDOOR,
    val tickMs: Long = 0L
)
