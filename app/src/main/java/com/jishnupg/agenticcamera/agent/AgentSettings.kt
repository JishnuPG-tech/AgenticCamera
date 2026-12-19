package com.jishnupg.agenticcamera.agent

/**
 * Runtime feature toggles for A/B testing every pipeline upgrade
 * against the previous behavior.
 */
data class AgentSettings(
    val useNewAgent: Boolean = true,
    val useDirectAeControl: Boolean = false,
    val useMultiFrameMerge: Boolean = true,
    val useLocalToneMap: Boolean = true,
    val useZoomSuperRes: Boolean = true,
    val useNeuralPreview: Boolean = false,
    val keepOriginal: Boolean = true,
    val shadowLiftStrength: Float = 0.55f
)
