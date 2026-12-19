package com.nexus.villaineye.depth

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Pure-Kotlin depth normalization, adaptive foreground/background thresholding,
 * soft alpha mask feathering, and push-pull disocclusion background inpainting.
 *
 * Kept free of Android framework dependencies so core math is unit-testable.
 */
object LayerMath {

    /**
     * Min-max normalizes a raw depth float array to [0f, 1f], where 1.0 = nearest
     * foreground and 0.0 = farthest background.
     */
    fun normalizeDepth(raw: FloatArray): FloatArray {
        if (raw.isEmpty()) return FloatArray(0)
        var minVal = Float.POSITIVE_INFINITY
        var maxVal = Float.NEGATIVE_INFINITY
        for (v in raw) {
            if (v.isFinite()) {
                if (v < minVal) minVal = v
                if (v > maxVal) maxVal = v
            }
        }
        if (!minVal.isFinite() || !maxVal.isFinite()) {
            return FloatArray(raw.size) { 0.5f }
        }
        val range = maxVal - minVal
        if (range < 1e-6f) {
            return FloatArray(raw.size) { 0.5f }
        }
        val out = FloatArray(raw.size)
        for (i in raw.indices) {
            val v = raw[i]
            out[i] = if (v.isFinite()) ((v - minVal) / range).coerceIn(0f, 1f) else 0f
        }
        return out
    }

    /**
     * Computes an automatic Otsu foreground/background split threshold from
     * normalized [0, 1] depth values. Clamped to a safe practical range.
     */
    fun computeOtsuThreshold(depth: FloatArray): Float {
        if (depth.isEmpty()) return 0.5f
        val bins = 64
        val hist = IntArray(bins)
        for (v in depth) {
            val idx = (v.coerceIn(0f, 1f) * (bins - 1)).toInt()
            hist[idx]++
        }
        val total = depth.size.toDouble()
        var sumAll = 0.0
        for (i in 0 until bins) sumAll += i * hist[i]

        var sumB = 0.0
        var weightB = 0.0
        var maxVariance = -1.0
        var bestBin = bins / 2

        for (i in 0 until bins) {
            weightB += hist[i]
            if (weightB == 0.0) continue
            val weightF = total - weightB
            if (weightF == 0.0) break
            sumB += i * hist[i]
            val meanB = sumB / weightB
            val meanF = (sumAll - sumB) / weightF
            val diff = meanB - meanF
            val between = weightB * weightF * diff * diff
            if (between > maxVariance) {
                maxVariance = between
                bestBin = i
            }
        }
        val rawThreshold = bestBin.toFloat() / (bins - 1).toFloat()
        return rawThreshold.coerceIn(0.28f, 0.78f)
    }

    /**
     * Produces a smooth feathered foreground alpha mask in [0, 1] centered around
     * [threshold] with transition width [feather].
     */
    fun computeForegroundMask(
        depth: FloatArray,
        threshold: Float,
        feather: Float = 0.14f
    ): FloatArray {
        val low = (threshold - feather * 0.5f).coerceIn(0f, 0.99f)
        val high = (threshold + feather * 0.5f).coerceIn(low + 0.01f, 1f)
        val invRange = 1f / (high - low)
        val out = FloatArray(depth.size)
        for (i in depth.indices) {
            val t = ((depth[i] - low) * invRange).coerceIn(0f, 1f)
            out[i] = t * t * (3f - 2f * t)
        }
        return out
    }

    /**
     * Fast edge-preserving joint bilateral filter over a normalized depth buffer.
     * Snaps noisy depth predictions to sharp image edges while keeping smooth surfaces clean.
     */
    fun bilateralSmoothDepth(
        depth: FloatArray,
        luma: FloatArray,
        width: Int,
        height: Int,
        radius: Int = 2,
        sigmaColor: Float = 0.14f
    ): FloatArray {
        val out = FloatArray(depth.size)
        val invTwoSigmaColorSq = 1f / (2f * sigmaColor * sigmaColor)
        val invTwoSigmaSpaceSq = 1f / (2f * max(radius.toFloat(), 1f) * max(radius.toFloat(), 1f))

        for (y in 0 until height) {
            val rowOff = y * width
            for (x in 0 until width) {
                val cIdx = rowOff + x
                val cLuma = luma[cIdx]
                var sumW = 0f
                var sumD = 0f
                val y0 = max(0, y - radius)
                val y1 = min(height - 1, y + radius)
                val x0 = max(0, x - radius)
                val x1 = min(width - 1, x + radius)

                for (ny in y0..y1) {
                    val dy = (ny - y).toFloat()
                    val nRow = ny * width
                    for (nx in x0..x1) {
                        val dx = (nx - x).toFloat()
                        val nIdx = nRow + nx
                        val dc = luma[nIdx] - cLuma
                        val w = exp(-(dx * dx + dy * dy) * invTwoSigmaSpaceSq - (dc * dc) * invTwoSigmaColorSq)
                        sumW += w
                        sumD += depth[nIdx] * w
                    }
                }
                out[cIdx] = if (sumW > 1e-6f) sumD / sumW else depth[cIdx]
            }
        }
        return out
    }

    /**
     * Builds a real multi-cue computer-vision depth estimate when no neural .tflite
     * model is installed. Combines:
     * 1. Sobel focus/sharpness cue (sharper subjects tend to sit in front of bokeh)
     * 2. Luminance/contrast salience
     * 3. Gentle portrait vertical + radial center prior
     * 4. Edge-preserving joint bilateral smoothing
     */
    fun estimateHeuristicDepth(
        argb: IntArray,
        width: Int,
        height: Int
    ): FloatArray {
        val count = width * height
        val luma = FloatArray(count)
        for (i in 0 until count) {
            val c = argb[i]
            val r = ((c ushr 16) and 0xFF) / 255f
            val g = ((c ushr 8) and 0xFF) / 255f
            val b = (c and 0xFF) / 255f
            luma[i] = 0.299f * r + 0.587f * g + 0.114f * b
        }

        // Compute mean image luma for salience contrast
        var sumLuma = 0f
        for (v in luma) sumLuma += v
        val meanLuma = sumLuma / max(count, 1)

        // Sobel gradient magnitude (focus/texture cue)
        val raw = FloatArray(count)
        val grad = FloatArray(count)
        var maxGrad = 0.001f

        for (y in 1 until height - 1) {
            val rPrev = (y - 1) * width
            val rCurr = y * width
            val rNext = (y + 1) * width
            for (x in 1 until width - 1) {
                val tl = luma[rPrev + x - 1]
                val tc = luma[rPrev + x]
                val tr = luma[rPrev + x + 1]
                val ml = luma[rCurr + x - 1]
                val mr = luma[rCurr + x + 1]
                val bl = luma[rNext + x - 1]
                val bc = luma[rNext + x]
                val br = luma[rNext + x + 1]

                val gx = -tl + tr - 2f * ml + 2f * mr - bl + br
                val gy = -tl - 2f * tc - tr + bl + 2f * bc + br
                val mag = sqrt(gx * gx + gy * gy)
                grad[rCurr + x] = mag
                if (mag > maxGrad) maxGrad = mag
            }
        }

        // Combine multi-cue depth signals
        for (y in 0 until height) {
            val ny = y.toFloat() / max(height - 1, 1)
            val verticalPrior = (ny * ny) * 0.42f // ground/foreground lower, sky higher
            val rowOff = y * width
            for (x in 0 until width) {
                val nx = (x.toFloat() / max(width - 1, 1)) * 2f - 1f
                val distCenter = sqrt(nx * nx * 0.85f + (ny - 0.56f) * (ny - 0.56f) * 1.45f)
                val centerPrior = (1f - (distCenter * 0.92f).coerceIn(0f, 1f)) * 0.44f
                val idx = rowOff + x
                val focusCue = (grad[idx] / maxGrad).coerceIn(0f, 1f) * 0.34f
                val salienceCue = abs(luma[idx] - meanLuma) * 0.22f
                raw[idx] = verticalPrior + centerPrior + focusCue + salienceCue
            }
        }

        val normalized = normalizeDepth(raw)
        return bilateralSmoothDepth(normalized, luma, width, height, radius = 3, sigmaColor = 0.16f)
    }

    /**
     * Inpaints background pixels hidden beneath the foreground mask using iterative
     * valid-neighbor diffusion (zero holes or black seams when parallax shifts).
     */
    fun inpaintBackgroundArgb(
        argb: IntArray,
        fgMask: FloatArray,
        width: Int,
        height: Int,
        iterations: Int = 18
    ): IntArray {
        val count = width * height
        val r = FloatArray(count)
        val g = FloatArray(count)
        val b = FloatArray(count)
        val valid = BooleanArray(count)

        for (i in 0 until count) {
            val c = argb[i]
            r[i] = ((c ushr 16) and 0xFF).toFloat()
            g[i] = ((c ushr 8) and 0xFF).toFloat()
            b[i] = (c and 0xFF).toFloat()
            // Treat strong foreground (> 0.55) as occluded hole to fill from background boundary
            valid[i] = fgMask[i] < 0.55f
        }

        val nextR = r.copyOf()
        val nextG = g.copyOf()
        val nextB = b.copyOf()
        val nextValid = valid.copyOf()

        for (iter in 0 until iterations) {
            var changed = false
            for (y in 0 until height) {
                val rowOff = y * width
                for (x in 0 until width) {
                    val idx = rowOff + x
                    if (valid[idx]) continue

                    var sr = 0f
                    var sg = 0f
                    var sb = 0f
                    var wSum = 0f

                    val y0 = max(0, y - 1)
                    val y1 = min(height - 1, y + 1)
                    val x0 = max(0, x - 1)
                    val x1 = min(width - 1, x + 1)

                    for (ny in y0..y1) {
                        val nRow = ny * width
                        for (nx in x0..x1) {
                            val nIdx = nRow + nx
                            if (valid[nIdx]) {
                                val w = if (nx == x || ny == y) 1.0f else 0.7f
                                sr += r[nIdx] * w
                                sg += g[nIdx] * w
                                sb += b[nIdx] * w
                                wSum += w
                            }
                        }
                    }

                    if (wSum > 0f) {
                        nextR[idx] = sr / wSum
                        nextG[idx] = sg / wSum
                        nextB[idx] = sb / wSum
                        nextValid[idx] = true
                        changed = true
                    }
                }
            }
            if (!changed) break
            System.arraycopy(nextR, 0, r, 0, count)
            System.arraycopy(nextG, 0, g, 0, count)
            System.arraycopy(nextB, 0, b, 0, count)
            System.arraycopy(nextValid, 0, valid, 0, count)
        }

        val out = IntArray(count)
        for (i in 0 until count) {
            val ri = r[i].toInt().coerceIn(0, 255)
            val gi = g[i].toInt().coerceIn(0, 255)
            val bi = b[i].toInt().coerceIn(0, 255)
            out[i] = (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
        }
        return out
    }
}
