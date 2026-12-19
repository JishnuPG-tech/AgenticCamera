package com.jishnupg.agenticcamera.agent

data class FrameMetrics(
    val meanBrightness: Float,
    val clippedWhitesPct: Float,
    val crushedBlacksPct: Float,
    val sharpnessScore: Float
)
