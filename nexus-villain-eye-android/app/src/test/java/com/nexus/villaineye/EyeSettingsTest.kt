package com.nexus.villaineye

import com.nexus.villaineye.data.EyeSettings
import com.nexus.villaineye.data.QualityPreset
import com.nexus.villaineye.data.WallpaperMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EyeSettingsTest {

    @Test
    fun qualityPresetFallbackReturnsMedium() {
        assertEquals(QualityPreset.MEDIUM, QualityPreset.fromName(null))
        assertEquals(QualityPreset.MEDIUM, QualityPreset.fromName("UNKNOWN_PRESET"))
        assertEquals(QualityPreset.LOW, QualityPreset.fromName("LOW"))
        assertEquals(QualityPreset.HIGH, QualityPreset.fromName("HIGH"))
    }

    @Test
    fun wallpaperModeFallbackReturnsVillainEye() {
        assertEquals(WallpaperMode.VILLAIN_EYE_3D, WallpaperMode.fromName(null))
        assertEquals(WallpaperMode.VILLAIN_EYE_3D, WallpaperMode.fromName("INVALID"))
        assertEquals(WallpaperMode.PHOTO_3D_PARALLAX, WallpaperMode.fromName("PHOTO_3D_PARALLAX"))
    }

    @Test
    fun batterySaverFpsIsStrictlyLowerOrEqual() {
        QualityPreset.entries.forEach { preset ->
            assertTrue(
                "${preset.name} batterySaverFps should be <= targetFps",
                preset.batterySaverFps <= preset.targetFps
            )
            assertTrue(preset.targetFps in 15..60)
        }
    }

    @Test
    fun clampedConstrainsOutOfRangeValues() {
        val raw = EyeSettings(
            motionSensitivity = 9.0f,
            calibrationPitch = -5.0f,
            calibrationRoll = 5.0f,
            photoParallaxIntensity = 8.0f,
            photoAnimationSpeed = -2.0f,
            photoForegroundThreshold = 1.5f
        )
        val clamped = raw.clamped()
        assertEquals(EyeSettings.MAX_SENSITIVITY, clamped.motionSensitivity, 0.0001f)
        assertEquals(-EyeSettings.MAX_CALIBRATION_RAD, clamped.calibrationPitch, 0.0001f)
        assertEquals(EyeSettings.MAX_CALIBRATION_RAD, clamped.calibrationRoll, 0.0001f)
        assertEquals(EyeSettings.MAX_PARALLAX, clamped.photoParallaxIntensity, 0.0001f)
        assertEquals(EyeSettings.MIN_ANIM_SPEED, clamped.photoAnimationSpeed, 0.0001f)
        assertEquals(EyeSettings.MAX_FG_THRESHOLD, clamped.photoForegroundThreshold, 0.0001f)
    }
}
