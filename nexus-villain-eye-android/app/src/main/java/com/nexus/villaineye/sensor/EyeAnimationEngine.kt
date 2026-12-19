package com.nexus.villaineye.sensor

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * Pure Kotlin real-time eye animation state machine.
 * Handles blinking, microsaccades, idle gaze wandering, pupil dilation,
 * touch tracking decay, and smooth interpolation with zero frame allocations.
 */
class EyeAnimationEngine(
    private val random: Random = Random.Default
) {
    var timeSeconds: Float = 0f
        private set

    var gazeX: Float = 0f
        private set

    var gazeY: Float = 0f
        private set

    var blinkAmount: Float = 0f
        private set

    var pupilSize: Float = BASE_PUPIL_SIZE
        private set

    var hudIntensity: Float = 0.85f
        private set

    // Internal blink state
    private var blinkTimer: Float = nextBlinkInterval()
    private var blinkPhase: Float = 0f
    private var isBlinking: Boolean = false
    private var doubleBlinkPending: Boolean = false

    // Internal idle & microsaccade target
    private var saccadeTimer: Float = 1.8f
    private var idleTargetX: Float = 0f
    private var idleTargetY: Float = 0f

    // Touch override target
    private var touchActive: Boolean = false
    private var touchTargetX: Float = 0f
    private var touchTargetY: Float = 0f
    private var touchCooldown: Float = 0f

    fun setTouchTarget(normX: Float, normY: Float, active: Boolean) {
        if (active) {
            touchActive = true
            touchTargetX = normX.coerceIn(-MAX_GAZE, MAX_GAZE)
            touchTargetY = normY.coerceIn(-MAX_GAZE, MAX_GAZE)
            touchCooldown = TOUCH_HOLD_SECONDS
        } else {
            touchActive = false
        }
    }

    fun triggerBlink() {
        if (!isBlinking) {
            isBlinking = true
            blinkPhase = 0f
        }
    }

    fun step(
        dtSeconds: Float,
        sensorGazeX: Float,
        sensorGazeY: Float,
        animationEnabled: Boolean,
        blinkingEnabled: Boolean,
        touchTrackingEnabled: Boolean,
        hudEnabled: Boolean,
        batterySaverActive: Boolean
    ) {
        val dt = dtSeconds.coerceIn(0f, 0.1f)
        val speedScale = if (batterySaverActive) 0.72f else 1.0f

        if (animationEnabled) {
            timeSeconds += dt * speedScale
        }

        // 1. Update blink state machine
        if (blinkingEnabled && animationEnabled) {
            updateBlink(dt * speedScale)
        } else {
            blinkAmount += (0f - blinkAmount) * smoothAlpha(12f, dt)
            isBlinking = false
        }

        // 2. Update idle gaze & subtle microsaccades
        if (animationEnabled) {
            saccadeTimer -= dt * speedScale
            if (saccadeTimer <= 0f) {
                idleTargetX = (random.nextFloat() * 2f - 1f) * 0.22f
                idleTargetY = (random.nextFloat() * 2f - 1f) * 0.14f
                saccadeTimer = 1.6f + random.nextFloat() * 2.8f
            }
        } else {
            idleTargetX = 0f
            idleTargetY = 0f
        }

        val breathingX = if (animationEnabled) sin(timeSeconds * 0.62f) * 0.045f else 0f
        val breathingY = if (animationEnabled) cos(timeSeconds * 0.47f) * 0.032f else 0f

        // 3. Compose final gaze target (touch overrides briefly, else gyro + idle)
        var targetX = sensorGazeX + idleTargetX + breathingX
        var targetY = sensorGazeY + idleTargetY + breathingY

        if (touchTrackingEnabled && (touchActive || touchCooldown > 0f)) {
            if (!touchActive) {
                touchCooldown = (touchCooldown - dt).coerceAtLeast(0f)
            }
            val touchWeight = if (touchActive) 1f else (touchCooldown / TOUCH_HOLD_SECONDS).coerceIn(0f, 1f)
            targetX = targetX * (1f - touchWeight) + touchTargetX * touchWeight
            targetY = targetY * (1f - touchWeight) + touchTargetY * touchWeight
        }

        targetX = targetX.coerceIn(-MAX_GAZE, MAX_GAZE)
        targetY = targetY.coerceIn(-MAX_GAZE, MAX_GAZE)

        val gazeAlpha = smoothAlpha(if (touchActive) 14f else 8.5f, dt)
        gazeX += (targetX - gazeX) * gazeAlpha
        gazeY += (targetY - gazeY) * gazeAlpha

        // 4. Reactive mechanical pupil dilation
        val pupilPulse = if (animationEnabled) sin(timeSeconds * 1.15f) * 0.022f else 0f
        val alertContraction = if (touchActive) -0.055f else 0f
        val targetPupil = (BASE_PUPIL_SIZE + pupilPulse + alertContraction).coerceIn(MIN_PUPIL_SIZE, MAX_PUPIL_SIZE)
        pupilSize += (targetPupil - pupilSize) * smoothAlpha(6.5f, dt)

        // 5. Minimal HUD opacity transition
        val targetHud = if (hudEnabled) 0.85f else 0.0f
        hudIntensity += (targetHud - hudIntensity) * smoothAlpha(6.0f, dt)
    }

    private fun updateBlink(dt: Float) {
        if (!isBlinking) {
            blinkTimer -= dt
            blinkAmount = 0f
            if (blinkTimer <= 0f) {
                isBlinking = true
                blinkPhase = 0f
                doubleBlinkPending = random.nextFloat() < 0.16f
            }
            return
        }

        blinkPhase += dt / BLINK_DURATION_SECONDS
        if (blinkPhase >= 1f) {
            blinkAmount = 0f
            isBlinking = false
            blinkTimer = if (doubleBlinkPending) {
                doubleBlinkPending = false
                0.22f
            } else {
                nextBlinkInterval()
            }
            return
        }

        // Fast sharp mechanical close (0..0.38), brief hold (0.38..0.48), slightly slower open (0.48..1.0)
        blinkAmount = when {
            blinkPhase < 0.38f -> {
                val u = blinkPhase / 0.38f
                u * u * (3f - 2f * u)
            }
            blinkPhase < 0.48f -> 1f
            else -> {
                val u = 1f - ((blinkPhase - 0.48f) / 0.52f)
                u * u * (3f - 2f * u)
            }
        }.coerceIn(0f, 1f)
    }

    private fun nextBlinkInterval(): Float = 2.8f + random.nextFloat() * 4.4f

    private fun smoothAlpha(rate: Float, dt: Float): Float {
        return (1f - exp(-rate * dt)).coerceIn(0f, 1f)
    }

    companion object {
        const val MAX_GAZE = 0.95f
        const val BASE_PUPIL_SIZE = 0.235f
        const val MIN_PUPIL_SIZE = 0.16f
        const val MAX_PUPIL_SIZE = 0.34f
        private const val BLINK_DURATION_SECONDS = 0.26f
        private const val TOUCH_HOLD_SECONDS = 1.6f
    }
}
