package com.nexus.villaineye.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Offline-only SharedPreferences repository shared between the Compose UI
 * and the running WallpaperService engine. No network or tracking involved.
 */
class SettingsRepository(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(loadFromPrefs())
    val settings: StateFlow<EyeSettings> = _settings.asStateFlow()

    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        _settings.value = loadFromPrefs()
    }

    init {
        prefs.registerOnSharedPreferenceChangeListener(preferenceListener)
    }

    val current: EyeSettings
        get() = _settings.value

    fun update(transform: (EyeSettings) -> EyeSettings) {
        val next = transform(_settings.value).clamped()
        _settings.value = next
        saveToPrefs(next)
    }

    fun setMode(mode: WallpaperMode) = update { it.copy(mode = mode) }
    fun setGyroscopeEnabled(enabled: Boolean) = update { it.copy(gyroscopeEnabled = enabled) }
    fun setMotionSensitivity(value: Float) = update { it.copy(motionSensitivity = value) }
    fun setAnimationEnabled(enabled: Boolean) = update { it.copy(animationEnabled = enabled) }
    fun setBlinkingEnabled(enabled: Boolean) = update { it.copy(blinkingEnabled = enabled) }
    fun setTouchTrackingEnabled(enabled: Boolean) = update { it.copy(touchTrackingEnabled = enabled) }
    fun setHudEnabled(enabled: Boolean) = update { it.copy(hudEnabled = enabled) }
    fun setQuality(preset: QualityPreset) = update { it.copy(quality = preset) }
    fun setReduceOnBatterySaver(enabled: Boolean) = update { it.copy(reduceOnBatterySaver = enabled) }

    // 2D-to-3D Converter setters
    fun setPhotoKeepOriginal(keep: Boolean) = update { it.copy(photoKeepOriginal = keep) }
    fun setPhotoParallaxIntensity(value: Float) = update { it.copy(photoParallaxIntensity = value) }
    fun setPhotoAnimationSpeed(value: Float) = update { it.copy(photoAnimationSpeed = value) }
    fun setPhotoCinematicLighting(enabled: Boolean) = update { it.copy(photoCinematicLighting = enabled) }
    fun setPhotoDepthMotion(enabled: Boolean) = update { it.copy(photoDepthMotion = enabled) }
    fun setPhotoSubtleEyeAnim(enabled: Boolean) = update { it.copy(photoSubtleEyeAnim = enabled) }
    fun setPhotoForegroundThreshold(value: Float) = update { it.copy(photoForegroundThreshold = value) }

    fun markPhotoAssetsReady(engineLabel: String, threshold: Float) {
        update {
            it.copy(
                photoHasAssets = true,
                photoEngineLabel = engineLabel,
                photoForegroundThreshold = threshold,
                photoAssetVersion = System.currentTimeMillis()
            )
        }
    }

    fun bumpPhotoAssetVersion() {
        update { it.copy(photoAssetVersion = System.currentTimeMillis()) }
    }

    fun clearPhotoAssetsState() {
        update {
            it.copy(
                photoHasAssets = false,
                photoEngineLabel = "No image loaded yet",
                photoAssetVersion = System.currentTimeMillis(),
                mode = if (it.mode == WallpaperMode.PHOTO_3D_PARALLAX) WallpaperMode.VILLAIN_EYE_3D else it.mode
            )
        }
    }

    fun saveCalibration(pitchRad: Float, rollRad: Float) {
        update { it.copy(calibrationPitch = pitchRad, calibrationRoll = rollRad) }
    }

    fun resetSettings() {
        val currentHasAssets = _settings.value.photoHasAssets
        val currentEngineLabel = _settings.value.photoEngineLabel
        val currentAssetVersion = _settings.value.photoAssetVersion
        val defaults = EyeSettings.DEFAULT.copy(
            photoHasAssets = currentHasAssets,
            photoEngineLabel = currentEngineLabel,
            photoAssetVersion = currentAssetVersion
        )
        _settings.value = defaults
        saveToPrefs(defaults)
    }

    private fun loadFromPrefs(): EyeSettings {
        return EyeSettings(
            mode = WallpaperMode.fromName(prefs.getString(KEY_MODE, WallpaperMode.VILLAIN_EYE_3D.name)),
            gyroscopeEnabled = prefs.getBoolean(KEY_GYRO_ENABLED, true),
            motionSensitivity = prefs.getFloat(KEY_SENSITIVITY, 0.75f),
            animationEnabled = prefs.getBoolean(KEY_ANIM_ENABLED, true),
            blinkingEnabled = prefs.getBoolean(KEY_BLINK_ENABLED, true),
            touchTrackingEnabled = prefs.getBoolean(KEY_TOUCH_ENABLED, true),
            hudEnabled = prefs.getBoolean(KEY_HUD_ENABLED, true),
            quality = QualityPreset.fromName(prefs.getString(KEY_QUALITY, QualityPreset.MEDIUM.name)),
            reduceOnBatterySaver = prefs.getBoolean(KEY_BATTERY_SAVER, true),
            calibrationPitch = prefs.getFloat(KEY_CAL_PITCH, 0f),
            calibrationRoll = prefs.getFloat(KEY_CAL_ROLL, 0f),
            photoHasAssets = prefs.getBoolean(KEY_PHOTO_HAS_ASSETS, false),
            photoKeepOriginal = prefs.getBoolean(KEY_PHOTO_KEEP_ORIG, false),
            photoParallaxIntensity = prefs.getFloat(KEY_PHOTO_PARALLAX, 0.85f),
            photoAnimationSpeed = prefs.getFloat(KEY_PHOTO_ANIM_SPEED, 1.0f),
            photoCinematicLighting = prefs.getBoolean(KEY_PHOTO_CINEMATIC, true),
            photoDepthMotion = prefs.getBoolean(KEY_PHOTO_DEPTH_MOTION, true),
            photoSubtleEyeAnim = prefs.getBoolean(KEY_PHOTO_EYE_ANIM, false),
            photoForegroundThreshold = prefs.getFloat(KEY_PHOTO_FG_THRESHOLD, 0.50f),
            photoEngineLabel = prefs.getString(KEY_PHOTO_ENGINE, "No image loaded yet") ?: "No image loaded yet",
            photoAssetVersion = prefs.getLong(KEY_PHOTO_ASSET_VER, 0L)
        ).clamped()
    }

    private fun saveToPrefs(s: EyeSettings) {
        prefs.edit()
            .putString(KEY_MODE, s.mode.name)
            .putBoolean(KEY_GYRO_ENABLED, s.gyroscopeEnabled)
            .putFloat(KEY_SENSITIVITY, s.motionSensitivity)
            .putBoolean(KEY_ANIM_ENABLED, s.animationEnabled)
            .putBoolean(KEY_BLINK_ENABLED, s.blinkingEnabled)
            .putBoolean(KEY_TOUCH_ENABLED, s.touchTrackingEnabled)
            .putBoolean(KEY_HUD_ENABLED, s.hudEnabled)
            .putString(KEY_QUALITY, s.quality.name)
            .putBoolean(KEY_BATTERY_SAVER, s.reduceOnBatterySaver)
            .putFloat(KEY_CAL_PITCH, s.calibrationPitch)
            .putFloat(KEY_CAL_ROLL, s.calibrationRoll)
            .putBoolean(KEY_PHOTO_HAS_ASSETS, s.photoHasAssets)
            .putBoolean(KEY_PHOTO_KEEP_ORIG, s.photoKeepOriginal)
            .putFloat(KEY_PHOTO_PARALLAX, s.photoParallaxIntensity)
            .putFloat(KEY_PHOTO_ANIM_SPEED, s.photoAnimationSpeed)
            .putBoolean(KEY_PHOTO_CINEMATIC, s.photoCinematicLighting)
            .putBoolean(KEY_PHOTO_DEPTH_MOTION, s.photoDepthMotion)
            .putBoolean(KEY_PHOTO_EYE_ANIM, s.photoSubtleEyeAnim)
            .putFloat(KEY_PHOTO_FG_THRESHOLD, s.photoForegroundThreshold)
            .putString(KEY_PHOTO_ENGINE, s.photoEngineLabel)
            .putLong(KEY_PHOTO_ASSET_VER, s.photoAssetVersion)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "nexus_villain_eye_prefs"
        private const val KEY_MODE = "wallpaper_mode"
        private const val KEY_GYRO_ENABLED = "gyro_enabled"
        private const val KEY_SENSITIVITY = "motion_sensitivity"
        private const val KEY_ANIM_ENABLED = "animation_enabled"
        private const val KEY_BLINK_ENABLED = "blinking_enabled"
        private const val KEY_TOUCH_ENABLED = "touch_tracking_enabled"
        private const val KEY_HUD_ENABLED = "hud_enabled"
        private const val KEY_QUALITY = "quality_preset"
        private const val KEY_BATTERY_SAVER = "reduce_on_battery_saver"
        private const val KEY_CAL_PITCH = "calibration_pitch"
        private const val KEY_CAL_ROLL = "calibration_roll"
        private const val KEY_PHOTO_HAS_ASSETS = "photo_has_assets"
        private const val KEY_PHOTO_KEEP_ORIG = "photo_keep_original"
        private const val KEY_PHOTO_PARALLAX = "photo_parallax_intensity"
        private const val KEY_PHOTO_ANIM_SPEED = "photo_anim_speed"
        private const val KEY_PHOTO_CINEMATIC = "photo_cinematic_lighting"
        private const val KEY_PHOTO_DEPTH_MOTION = "photo_depth_motion"
        private const val KEY_PHOTO_EYE_ANIM = "photo_subtle_eye_anim"
        private const val KEY_PHOTO_FG_THRESHOLD = "photo_fg_threshold"
        private const val KEY_PHOTO_ENGINE = "photo_engine_label"
        private const val KEY_PHOTO_ASSET_VER = "photo_asset_version"
    }
}
