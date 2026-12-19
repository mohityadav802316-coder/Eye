package com.nexus.villaineye

import com.nexus.villaineye.depth.LayerMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LayerMathTest {

    @Test
    fun normalizeDepthMapsToUnitInterval() {
        val raw = floatArrayOf(10f, 30f, 50f, Float.NaN)
        val norm = LayerMath.normalizeDepth(raw)
        assertEquals(0.0f, norm[0], 0.0001f)
        assertEquals(0.5f, norm[1], 0.0001f)
        assertEquals(1.0f, norm[2], 0.0001f)
        assertEquals(0.0f, norm[3], 0.0001f)
    }

    @Test
    fun otsuThresholdSeparatesBimodalDepth() {
        val bimodal = FloatArray(100) { i -> if (i < 55) 0.15f else 0.85f }
        val threshold = LayerMath.computeOtsuThreshold(bimodal)
        assertTrue("Expected threshold between clusters, got $threshold", threshold in 0.28f..0.78f)
    }

    @Test
    fun foregroundMaskFeathersSmoothly() {
        val depth = floatArrayOf(0.0f, 0.5f, 1.0f)
        val mask = LayerMath.computeForegroundMask(depth, threshold = 0.5f, feather = 0.2f)
        assertEquals(0.0f, mask[0], 0.0001f)
        assertEquals(0.5f, mask[1], 0.02f)
        assertEquals(1.0f, mask[2], 0.0001f)
    }

    @Test
    fun heuristicDepthProducesFiniteNormalizedOutput() {
        val w = 16
        val h = 16
        val argb = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            if (x in 5..10 && y in 5..10) 0xFFFFEEEE.toInt() else 0xFF101820.toInt()
        }
        val depth = LayerMath.estimateHeuristicDepth(argb, w, h)
        assertEquals(w * h, depth.size)
        for (v in depth) {
            assertTrue("Expected finite depth in [0, 1], got $v", v.isFinite() && v in 0f..1f)
        }
    }

    @Test
    fun inpaintBackgroundFillsOccludedForegroundHole() {
        val w = 5
        val h = 5
        val bgColor = 0xFF204080.toInt()
        val fgColor = 0xFFFF0000.toInt()
        val argb = IntArray(w * h) { bgColor }
        val mask = FloatArray(w * h) { 0f }
        // Place a foreground pixel in the center
        argb[12] = fgColor
        mask[12] = 1f

        val filled = LayerMath.inpaintBackgroundArgb(argb, mask, w, h, iterations = 6)
        assertEquals(
            "Expected occluded hole to be filled with surrounding background color",
            bgColor,
            filled[12]
        )
    }
}
