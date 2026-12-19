package com.nexus.villaineye.sensor

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.abs

/**
 * Converts Android Rotation Vector (with Game Rotation Vector and
 * Accelerometer+Magnetometer fallbacks) into smooth, bounded gaze targets.
 * Zero allocations occur inside [onSensorChanged].
 */
class EyeMotionController(context: Context) : SensorEventListener {

    private val sensorManager =
        context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as SensorManager

    private val rotationVectorSensor: Sensor? =
        sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            ?: sensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)

    private val accelSensor: Sensor? =
        if (rotationVectorSensor == null) sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) else null
    private val magSensor: Sensor? =
        if (rotationVectorSensor == null) sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD) else null

    // Pre-allocated math buffers to avoid GC churn
    private val rotationMatrix = FloatArray(9)
    private val orientation = FloatArray(3)
    private val accelData = FloatArray(3)
    private val magData = FloatArray(3)
    private var hasAccel = false
    private var hasMag = false

    @Volatile
    private var isRegistered = false

    @Volatile
    private var rawPitch = 0f

    @Volatile
    private var rawRoll = 0f

    @Volatile
    private var hasReading = false

    @Volatile
    private var calibrationPitch = 0f

    @Volatile
    private var calibrationRoll = 0f

    @Volatile
    private var sensitivity = 0.75f

    // Smoothed output coordinates updated on the render thread
    var gazeX = 0f
        private set
    var gazeY = 0f
        private set

    // Velocity estimate used to smoothly re-center when phone becomes still
    private var lastRawPitch = 0f
    private var lastRawRoll = 0f
    private var stillnessSeconds = 0f

    val hasMotionSensor: Boolean
        get() = rotationVectorSensor != null || (accelSensor != null && magSensor != null)

    fun configure(sensitivity: Float, calibrationPitch: Float, calibrationRoll: Float) {
        this.sensitivity = sensitivity.coerceIn(0.1f, 1.5f)
        this.calibrationPitch = calibrationPitch
        this.calibrationRoll = calibrationRoll
    }

    /**
     * Captures the current resting orientation as the neutral center.
     * Returns Pair(pitchRad, rollRad) for persistence.
     */
    fun calibrateToCurrent(): Pair<Float, Float> {
        if (!hasReading) {
            calibrationPitch = 0f
            calibrationRoll = 0f
            return 0f to 0f
        }
        calibrationPitch = rawPitch
        calibrationRoll = rawRoll
        stillnessSeconds = 0f
        return calibrationPitch to calibrationRoll
    }

    fun register() {
        if (isRegistered) return
        val sampling = SensorManager.SENSOR_DELAY_UI // ~16 Hz: smooth yet battery-friendly
        if (rotationVectorSensor != null) {
            isRegistered = sensorManager.registerListener(this, rotationVectorSensor, sampling)
        } else if (accelSensor != null && magSensor != null) {
            val a = sensorManager.registerListener(this, accelSensor, sampling)
            val m = sensorManager.registerListener(this, magSensor, sampling)
            isRegistered = a && m
        }
    }

    fun unregister() {
        if (!isRegistered) return
        sensorManager.unregisterListener(this)
        isRegistered = false
        hasReading = false
    }

    /**
     * Advances smooth exponential interpolation toward the latest tilt target.
     * When the device remains still, gently decays back toward center.
     */
    fun step(dtSeconds: Float, enabled: Boolean) {
        val dt = dtSeconds.coerceIn(0f, 0.1f)
        var targetX = 0f
        var targetY = 0f

        if (enabled && hasReading) {
            val deltaPitch = rawPitch - lastRawPitch
            val deltaRoll = rawRoll - lastRawRoll
            lastRawPitch = rawPitch
            lastRawRoll = rawRoll

            val motionMag = abs(deltaPitch) + abs(deltaRoll)
            if (motionMag < STILLNESS_THRESHOLD_RAD) {
                stillnessSeconds += dt
            } else {
                stillnessSeconds = 0f
            }

            // Compute calibrated tilt offsets
            val adjRoll = rawRoll - calibrationRoll
            val adjPitch = rawPitch - calibrationPitch

            // Smooth re-centering blend once held still for > 2.2 seconds
            val recenterFactor = if (stillnessSeconds > STILLNESS_DELAY_SEC) {
                (1f - (stillnessSeconds - STILLNESS_DELAY_SEC) * 0.35f).coerceIn(0f, 1f)
            } else {
                1f
            }

            targetX = mapTiltToGaze(adjRoll, sensitivity) * recenterFactor
            targetY = mapTiltToGaze(-adjPitch, sensitivity) * recenterFactor
        } else {
            stillnessSeconds = 0f
        }

        // Exponential damping — responsive without jitter
        val smoothRate = if (enabled) 7.5f else 5.0f
        val alpha = (1f - kotlin.math.exp(-smoothRate * dt)).coerceIn(0f, 1f)
        gazeX += (targetX - gazeX) * alpha
        gazeY += (targetY - gazeY) * alpha
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ROTATION_VECTOR,
            Sensor.TYPE_GAME_ROTATION_VECTOR -> {
                SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                SensorManager.getOrientation(rotationMatrix, orientation)
                rawPitch = orientation[1]
                rawRoll = orientation[2]
                hasReading = true
            }
            Sensor.TYPE_ACCELEROMETER -> {
                System.arraycopy(event.values, 0, accelData, 0, 3)
                hasAccel = true
                updateFallbackOrientation()
            }
            Sensor.TYPE_MAGNETIC_FIELD -> {
                System.arraycopy(event.values, 0, magData, 0, 3)
                hasMag = true
                updateFallbackOrientation()
            }
        }
    }

    private fun updateFallbackOrientation() {
        if (!hasAccel || !hasMag) return
        if (SensorManager.getRotationMatrix(rotationMatrix, null, accelData, magData)) {
            SensorManager.getOrientation(rotationMatrix, orientation)
            rawPitch = orientation[1]
            rawRoll = orientation[2]
            hasReading = true
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // No-op: smoothing filter handles transient noise cleanly
    }

    companion object {
        const val MAX_GAZE_BOUND = 0.92f
        const val DEADZONE_RAD = 0.025f
        private const val STILLNESS_THRESHOLD_RAD = 0.0045f
        private const val STILLNESS_DELAY_SEC = 2.2f

        /**
         * Pure helper function tested directly by unit tests.
         * Maps tilt angle (radians) with deadzone, sensitivity scaling, and hard bounds.
         */
        fun mapTiltToGaze(angleRad: Float, sensitivity: Float): Float {
            val absAngle = abs(angleRad)
            if (absAngle < DEADZONE_RAD) return 0f
            val sign = if (angleRad < 0f) -1f else 1f
            val adjusted = (absAngle - DEADZONE_RAD) * 2.2f * sensitivity
            return (sign * adjusted).coerceIn(-MAX_GAZE_BOUND, MAX_GAZE_BOUND)
        }
    }
}
