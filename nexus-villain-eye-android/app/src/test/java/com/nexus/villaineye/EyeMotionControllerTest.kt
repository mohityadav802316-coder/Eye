package com.nexus.villaineye

import com.nexus.villaineye.sensor.EyeMotionController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EyeMotionControllerTest {

    @Test
    fun deadzoneSuppressesMicroJitter() {
        val result = EyeMotionController.mapTiltToGaze(0.01f, sensitivity = 1.0f)
        assertEquals(0f, result, 0.0001f)
    }

    @Test
    fun tiltDirectionPreservesSign() {
        val left = EyeMotionController.mapTiltToGaze(-0.25f, sensitivity = 0.8f)
        val right = EyeMotionController.mapTiltToGaze(0.25f, sensitivity = 0.8f)
        assertTrue(left < 0f)
        assertTrue(right > 0f)
        assertEquals(-left, right, 0.0001f)
    }

    @Test
    fun extremeTiltClampsToMaxGazeBound() {
        val high = EyeMotionController.mapTiltToGaze(2.0f, sensitivity = 1.5f)
        val low = EyeMotionController.mapTiltToGaze(-2.0f, sensitivity = 1.5f)
        assertEquals(EyeMotionController.MAX_GAZE_BOUND, high, 0.0001f)
        assertEquals(-EyeMotionController.MAX_GAZE_BOUND, low, 0.0001f)
    }

    @Test
    fun higherSensitivityIncreasesDisplacement() {
        val lowSens = EyeMotionController.mapTiltToGaze(0.18f, sensitivity = 0.4f)
        val highSens = EyeMotionController.mapTiltToGaze(0.18f, sensitivity = 1.2f)
        assertTrue(highSens > lowSens)
    }
}
