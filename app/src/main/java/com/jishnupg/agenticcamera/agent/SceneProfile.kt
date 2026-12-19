package com.jishnupg.agenticcamera.agent

/**
 * Scene classification profiles driving exposure targets, clip tolerances,
 * handheld shutter/ISO limits, burst lengths, and tone-mapping strength.
 */
enum class SceneProfile(
    val label: String,
    val targetBrightness: Float,
    val clipTolerancePct: Float,
    val maxIso: Int,
    val minShutterNs: Long,
    val burstLength: Int,
    val toneStrength: Float
) {
    NIGHT_LIGHTS("NIGHT_LIGHTS", 72f, 6.0f, 1200, 1_000_000_000L / 30L, 6, 0.85f),
    BACKLIT("BACKLIT", 105f, 4.0f, 800, 1_000_000_000L / 60L, 6, 0.80f),
    DAYLIGHT("DAYLIGHT", 125f, 2.5f, 400, 1_000_000_000L / 120L, 4, 0.35f),
    INDOOR("INDOOR", 110f, 3.0f, 1000, 1_000_000_000L / 30L, 5, 0.55f),
    TEXT_MACRO("TEXT_MACRO", 130f, 2.0f, 600, 1_000_000_000L / 60L, 4, 0.30f);

    companion object {
        fun classify(
            meanBrightness: Float,
            clippedWhitesPct: Float,
            crushedBlacksPct: Float,
            sharpnessScore: Float
        ): SceneProfile = when {
            sharpnessScore > 1400f && meanBrightness in 60f..190f -> TEXT_MACRO
            meanBrightness < 70f && clippedWhitesPct >= 1.5f -> NIGHT_LIGHTS
            clippedWhitesPct > 4.0f && crushedBlacksPct > 15.0f -> BACKLIT
            meanBrightness > 145f -> DAYLIGHT
            else -> INDOOR
        }
    }
}
