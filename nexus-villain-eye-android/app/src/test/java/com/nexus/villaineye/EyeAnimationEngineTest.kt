package com.nexus.villaineye

import com.nexus.villaineye.sensor.EyeAnimationEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class EyeAnimationEngineTest {

    @Test
    fun gazeStaysWithinBoundsUnderExtremeInput() {
        val engine = EyeAnimationEngine(Random(42))
        repeat(60) {
            engine.step(
                dtSeconds = 0.016f,
                sensorGazeX = 5.0f,
                sensorGazeY = -5.0f,
                animationEnabled = true,
                blinkingEnabled = true,
                touchTrackingEnabled = false,
                hudEnabled = true,
                batterySaverActive = false
            )
        }
        assertTrue(engine.gazeX <= EyeAnimationEngine.MAX_GAZE)
        assertTrue(engine.gazeY >= -EyeAnimationEngine.MAX_GAZE)
    }

    @Test
    fun triggerBlinkClosesAndReopensSmoothly() {
        val engine = EyeAnimationEngine(Random(7))
        engine.triggerBlink()

        var peakBlink = 0f
        repeat(30) {
            engine.step(
                dtSeconds = 0.016f,
                sensorGazeX = 0f,
                sensorGazeY = 0f,
                animationEnabled = true,
                blinkingEnabled = true,
                touchTrackingEnabled = false,
                hudEnabled = true,
                batterySaverActive = false
            )
            if (engine.blinkAmount > peakBlink) peakBlink = engine.blinkAmount
        }

        assertTrue("Expected blink to peak near closed", peakBlink > 0.9f)
        assertEquals("Expected blink to finish open", 0f, engine.blinkAmount, 0.05f)
    }

    @Test
    fun touchTrackingFollowsTargetAndContractsPupil() {
        val engine = EyeAnimationEngine(Random(11))
        val initialPupil = engine.pupilSize
        engine.setTouchTarget(0.8f, -0.5f, active = true)

        repeat(45) {
            engine.step(
                dtSeconds = 0.016f,
                sensorGazeX = 0f,
                sensorGazeY = 0f,
                animationEnabled = true,
                blinkingEnabled = false,
                touchTrackingEnabled = true,
                hudEnabled = true,
                batterySaverActive = false
            )
        }

        assertTrue("Eye should track positive X touch target", engine.gazeX > 0.6f)
        assertTrue("Eye should track negative Y touch target", engine.gazeY < -0.35f)
        assertTrue("Pupil should contract slightly while tracking touch", engine.pupilSize < initialPupil)
    }

    @Test
    fun disabledAnimationFreezesTimeAndOpensEyelids() {
        val engine = EyeAnimationEngine(Random(3))
        engine.triggerBlink()
        engine.step(0.05f, 0f, 0f, animationEnabled = true, blinkingEnabled = true, touchTrackingEnabled = false, hudEnabled = true, batterySaverActive = false)
        val frozenTime = engine.timeSeconds

        repeat(30) {
            engine.step(
                dtSeconds = 0.016f,
                sensorGazeX = 0f,
                sensorGazeY = 0f,
                animationEnabled = false,
                blinkingEnabled = true,
                touchTrackingEnabled = false,
                hudEnabled = false,
                batterySaverActive = false
            )
        }

        assertEquals(frozenTime, engine.timeSeconds, 0.0001f)
        assertTrue("Eyelids should re-open when animation is disabled", engine.blinkAmount < 0.05f)
        assertTrue("HUD should fade out when disabled", engine.hudIntensity < 0.25f)
    }
}
