package com.nexus.villaineye.data

enum class WallpaperMode(val displayName: String) {
    VILLAIN_EYE_3D("Villain Eye"),
    PHOTO_3D_PARALLAX("2D → 3D Photo");

    companion object {
        fun fromName(name: String?): WallpaperMode {
            return entries.firstOrNull { it.name == name } ?: VILLAIN_EYE_3D
        }
    }
}

enum class QualityPreset(
    val displayName: String,
    val shaderQuality: Float,
    val targetFps: Int,
    val batterySaverFps: Int,
    val resolutionScale: Float,
    val description: String
) {
    LOW(
        displayName = "Low",
        shaderQuality = 0f,
        targetFps = 24,
        batterySaverFps = 15,
        resolutionScale = 0.72f,
        description = "Light shader · 24 FPS cap · Best battery"
    ),
    MEDIUM(
        displayName = "Medium",
        shaderQuality = 1f,
        targetFps = 40,
        batterySaverFps = 15,
        resolutionScale = 0.88f,
        description = "Balanced · 40 FPS cap · Tuned for Moto G85"
    ),
    HIGH(
        displayName = "High",
        shaderQuality = 2f,
        targetFps = 60,
        batterySaverFps = 20,
        resolutionScale = 1.0f,
        description = "Full relief depth & smoke · 60 FPS cap"
    );

    companion object {
        fun fromName(name: String?): QualityPreset {
            return entries.firstOrNull { it.name == name } ?: MEDIUM
        }
    }
}

data class EyeSettings(
    val mode: WallpaperMode = WallpaperMode.VILLAIN_EYE_3D,
    val gyroscopeEnabled: Boolean = true,
    val motionSensitivity: Float = 0.75f,
    val animationEnabled: Boolean = true,
    val blinkingEnabled: Boolean = true,
    val touchTrackingEnabled: Boolean = true,
    val hudEnabled: Boolean = true,
    val quality: QualityPreset = QualityPreset.MEDIUM,
    val reduceOnBatterySaver: Boolean = true,
    val calibrationPitch: Float = 0f,
    val calibrationRoll: Float = 0f,
    // 2D-to-3D AI Photo Parallax settings
    val photoHasAssets: Boolean = false,
    val photoKeepOriginal: Boolean = false,
    val photoParallaxIntensity: Float = 0.85f,
    val photoAnimationSpeed: Float = 1.0f,
    val photoCinematicLighting: Boolean = true,
    val photoDepthMotion: Boolean = true,
    val photoSubtleEyeAnim: Boolean = false,
    val photoForegroundThreshold: Float = 0.50f,
    val photoEngineLabel: String = "No image loaded yet",
    val photoAssetVersion: Long = 0L
) {
    fun clamped(): EyeSettings = copy(
        motionSensitivity = motionSensitivity.coerceIn(MIN_SENSITIVITY, MAX_SENSITIVITY),
        calibrationPitch = calibrationPitch.coerceIn(-MAX_CALIBRATION_RAD, MAX_CALIBRATION_RAD),
        calibrationRoll = calibrationRoll.coerceIn(-MAX_CALIBRATION_RAD, MAX_CALIBRATION_RAD),
        photoParallaxIntensity = photoParallaxIntensity.coerceIn(MIN_PARALLAX, MAX_PARALLAX),
        photoAnimationSpeed = photoAnimationSpeed.coerceIn(MIN_ANIM_SPEED, MAX_ANIM_SPEED),
        photoForegroundThreshold = photoForegroundThreshold.coerceIn(MIN_FG_THRESHOLD, MAX_FG_THRESHOLD)
    )

    companion object {
        const val MIN_SENSITIVITY = 0.1f
        const val MAX_SENSITIVITY = 1.5f
        const val MAX_CALIBRATION_RAD = 1.2f
        const val MIN_PARALLAX = 0.0f
        const val MAX_PARALLAX = 1.5f
        const val MIN_ANIM_SPEED = 0.0f
        const val MAX_ANIM_SPEED = 2.0f
        const val MIN_FG_THRESHOLD = 0.25f
        const val MAX_FG_THRESHOLD = 0.80f
        val DEFAULT = EyeSettings()
    }
}
