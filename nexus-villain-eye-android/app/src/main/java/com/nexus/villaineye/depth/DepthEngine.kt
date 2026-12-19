package com.nexus.villaineye.depth

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel

data class DepthPipelineResult(
    val depthBitmap: Bitmap,
    val maskBitmap: Bitmap,
    val backgroundBitmap: Bitmap,
    val usedNeuralModel: Boolean,
    val engineLabel: String,
    val recommendedThreshold: Float,
    val width: Int,
    val height: Int
)

/**
 * On-device AI 2D-to-3D Depth Estimation & Foreground/Background Layer Pipeline.
 *
 * 1. Primary AI engine: Free, open-source **MiDaS v2.1 Small** (`midas_v2_1_small.tflite`,
 *    MIT License) executed completely offline via TensorFlow Lite (CPU multi-threaded).
 *    Automatically loads from `app/src/main/assets/` or user-imported local model file.
 * 2. Fallback engine: Genuine multi-cue computer-vision depth estimator
 *    (Sobel focus sharpness + contrast salience + portrait vertical/radial prior +
 *    joint bilateral edge-preserving smoothing) when no .tflite model file is installed.
 *
 * Never uses paid APIs, subscriptions, or network calls.
 */
class DepthEngine(
    private val context: Context,
    private val store: PhotoAssetStore = PhotoAssetStore(context)
) {

    /**
     * Generates the normalized depth map, separated foreground mask, and
     * disocclusion-inpainted background layer for [sourceBitmap].
     *
     * Must be invoked from a background thread (Dispatchers.Default / IO).
     */
    fun processImage(
        sourceBitmap: Bitmap,
        foregroundThresholdOverride: Float? = null
    ): DepthPipelineResult {
        // Run depth estimation at an efficient working resolution (max 256px edge for speed & low heat)
        val aspect = sourceBitmap.width.toFloat() / sourceBitmap.height.coerceAtLeast(1).toFloat()
        val estW: Int
        val estH: Int
        if (aspect >= 1f) {
            estW = ESTIMATION_SIZE
            estH = (ESTIMATION_SIZE / aspect).toInt().coerceIn(64, ESTIMATION_SIZE)
        } else {
            estH = ESTIMATION_SIZE
            estW = (ESTIMATION_SIZE * aspect).toInt().coerceIn(64, ESTIMATION_SIZE)
        }

        val small = Bitmap.createScaledBitmap(sourceBitmap, estW, estH, true)
        val argb = IntArray(estW * estH)
        small.getPixels(argb, 0, estW, 0, 0, estW, estH)

        var usedNeural = false
        var engineLabel = "Heuristic Depth (Import .tflite for MiDaS AI)"
        val depthMap: FloatArray = runMiDaSIfAvailable(sourceBitmap, estW, estH)?.also {
            usedNeural = true
            engineLabel = "AI · MiDaS v2.1 Small (Offline TFLite)"
        } ?: LayerMath.estimateHeuristicDepth(argb, estW, estH)

        // Apply subtle edge-preserving refinement on neural depth map too
        val finalDepth = if (usedNeural) {
            val luma = FloatArray(argb.size) { i ->
                val c = argb[i]
                (0.299f * ((c ushr 16) and 0xFF) + 0.587f * ((c ushr 8) and 0xFF) + 0.114f * (c and 0xFF)) / 255f
            }
            LayerMath.bilateralSmoothDepth(depthMap, luma, estW, estH, radius = 1, sigmaColor = 0.12f)
        } else {
            depthMap
        }

        val threshold = foregroundThresholdOverride?.coerceIn(0.2f, 0.85f)
            ?: LayerMath.computeOtsuThreshold(finalDepth)

        val fgMask = LayerMath.computeForegroundMask(finalDepth, threshold, feather = 0.16f)
        val inpaintedBgArgb = LayerMath.inpaintBackgroundArgb(argb, fgMask, estW, estH, iterations = 20)

        // Encode grayscale depth & mask bitmaps and upscale smoothly to working texture size
        val depthSmall = floatToGrayscaleBitmap(finalDepth, estW, estH)
        val maskSmall = floatToGrayscaleBitmap(fgMask, estW, estH)
        val bgSmall = Bitmap.createBitmap(inpaintedBgArgb, estW, estH, Bitmap.Config.ARGB_8888)

        // Target layer resolution capped for crisp quality without excessive VRAM on Moto G85
        val targetW = sourceBitmap.width.coerceAtMost(LAYER_MAX_EDGE)
        val targetH = (targetW / aspect).toInt().coerceIn(64, LAYER_MAX_EDGE)

        val depthBitmap = Bitmap.createScaledBitmap(depthSmall, targetW, targetH, true)
        val maskBitmap = Bitmap.createScaledBitmap(maskSmall, targetW, targetH, true)
        val backgroundBitmap = Bitmap.createScaledBitmap(bgSmall, sourceBitmap.width, sourceBitmap.height, true)

        if (small !== sourceBitmap) small.recycle()
        if (depthSmall !== depthBitmap) depthSmall.recycle()
        if (maskSmall !== maskBitmap) maskSmall.recycle()
        if (bgSmall !== backgroundBitmap) bgSmall.recycle()

        store.saveDepthAssets(depthBitmap, maskBitmap, backgroundBitmap)

        return DepthPipelineResult(
            depthBitmap = depthBitmap,
            maskBitmap = maskBitmap,
            backgroundBitmap = backgroundBitmap,
            usedNeuralModel = usedNeural,
            engineLabel = engineLabel,
            recommendedThreshold = threshold,
            width = sourceBitmap.width,
            height = sourceBitmap.height
        )
    }

    /**
     * Quickly regenerates only the foreground/background split and inpainted
     * background layer from the already-computed depth map (fast slider update).
     */
    fun updateLayerSplit(threshold: Float): Boolean {
        val working = store.loadWorkingBitmap() ?: return false
        val depthBmp = store.loadDepthBitmap() ?: return false

        val aspect = working.width.toFloat() / working.height.coerceAtLeast(1).toFloat()
        val estW = if (aspect >= 1f) ESTIMATION_SIZE else (ESTIMATION_SIZE * aspect).toInt().coerceIn(64, ESTIMATION_SIZE)
        val estH = if (aspect >= 1f) (ESTIMATION_SIZE / aspect).toInt().coerceIn(64, ESTIMATION_SIZE) else ESTIMATION_SIZE

        val smallWork = Bitmap.createScaledBitmap(working, estW, estH, true)
        val smallDepth = Bitmap.createScaledBitmap(depthBmp, estW, estH, true)

        val argb = IntArray(estW * estH)
        smallWork.getPixels(argb, 0, estW, 0, 0, estW, estH)

        val depthPx = IntArray(estW * estH)
        smallDepth.getPixels(depthPx, 0, estW, 0, 0, estW, estH)
        val depth = FloatArray(depthPx.size) { i -> (depthPx[i] and 0xFF) / 255f }

        val fgMask = LayerMath.computeForegroundMask(depth, threshold.coerceIn(0.2f, 0.85f), feather = 0.16f)
        val inpaintedBgArgb = LayerMath.inpaintBackgroundArgb(argb, fgMask, estW, estH, iterations = 20)

        val maskSmall = floatToGrayscaleBitmap(fgMask, estW, estH)
        val bgSmall = Bitmap.createBitmap(inpaintedBgArgb, estW, estH, Bitmap.Config.ARGB_8888)

        val maskOut = Bitmap.createScaledBitmap(maskSmall, depthBmp.width, depthBmp.height, true)
        val bgOut = Bitmap.createScaledBitmap(bgSmall, working.width, working.height, true)

        store.saveDepthAssets(depthBmp, maskOut, bgOut)

        smallWork.recycle()
        smallDepth.recycle()
        maskSmall.recycle()
        bgSmall.recycle()
        maskOut.recycle()
        bgOut.recycle()
        depthBmp.recycle()
        working.recycle()
        return true
    }

    private fun runMiDaSIfAvailable(source: Bitmap, outW: Int, outH: Int): FloatArray? {
        val modelBuffer = loadModelBuffer() ?: return null
        var interpreter: Interpreter? = null
        return try {
            val options = Interpreter.Options().apply {
                setNumThreads(4)
            }
            interpreter = Interpreter(modelBuffer, options)

            // Inspect input tensor shape dynamically to support [1, 256, 256, 3] or [1, H, W, 3]
            val inShape = interpreter.getInputTensor(0).shape()
            val modelH = if (inShape.size == 4) inShape[1] else MIDAS_SIZE
            val modelW = if (inShape.size == 4) inShape[2] else MIDAS_SIZE

            val resized = Bitmap.createScaledBitmap(source, modelW, modelH, true)
            val pixels = IntArray(modelW * modelH)
            resized.getPixels(pixels, 0, modelW, 0, 0, modelW, modelH)

            val inputBuffer = ByteBuffer.allocateDirect(modelW * modelH * 3 * Float.SIZE_BYTES)
                .order(ByteOrder.nativeOrder())

            // Standard MiDaS v2.1 Small ImageNet normalization
            for (p in pixels) {
                val r = (((p ushr 16) and 0xFF) / 255f - 0.485f) / 0.229f
                val g = (((p ushr 8) and 0xFF) / 255f - 0.456f) / 0.224f
                val b = ((p and 0xFF) / 255f - 0.406f) / 0.225f
                inputBuffer.putFloat(r)
                inputBuffer.putFloat(g)
                inputBuffer.putFloat(b)
            }
            inputBuffer.rewind()

            val outShape = interpreter.getOutputTensor(0).shape()
            val outElemCount = outShape.fold(1) { acc, dim -> acc * dim }
            val outputBuffer = ByteBuffer.allocateDirect(outElemCount * Float.SIZE_BYTES)
                .order(ByteOrder.nativeOrder())

            interpreter.run(inputBuffer, outputBuffer)
            outputBuffer.rewind()

            val rawOut = FloatArray(outElemCount)
            outputBuffer.asFloatBuffer().get(rawOut)

            val normalized = LayerMath.normalizeDepth(rawOut)
            val depthModelH = if (outShape.size >= 3) outShape[1] else modelH
            val depthModelW = if (outShape.size >= 3) outShape[2] else modelW

            val depthModelBmp = floatToGrayscaleBitmap(normalized, depthModelW, depthModelH)
            val depthResizedBmp = Bitmap.createScaledBitmap(depthModelBmp, outW, outH, true)
            val outPx = IntArray(outW * outH)
            depthResizedBmp.getPixels(outPx, 0, outW, 0, 0, outW, outH)

            if (resized !== source) resized.recycle()
            depthModelBmp.recycle()
            depthResizedBmp.recycle()

            FloatArray(outPx.size) { i -> (outPx[i] and 0xFF) / 255f }
        } catch (e: Exception) {
            Log.w(TAG, "MiDaS TFLite execution failed; falling back to heuristic depth", e)
            null
        } finally {
            interpreter?.close()
        }
    }

    private fun loadModelBuffer(): MappedByteBuffer? {
        // 1. Prefer user-imported model file from internal storage
        val userModel = store.importedModelFile
        if (userModel.exists() && userModel.length() > 64_000L) {
            return try {
                FileInputStream(userModel).use { fis ->
                    fis.channel.map(FileChannel.MapMode.READ_ONLY, 0L, fis.channel.size())
                }
            } catch (e: Exception) {
                Log.w(TAG, "Unable to map user-imported model", e)
                null
            }
        }
        // 2. Otherwise check optional bundled asset
        return try {
            context.assets.openFd(PhotoAssetStore.MODEL_FILENAME).use { fd ->
                FileInputStream(fd.fileDescriptor).use { fis ->
                    fis.channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength)
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun floatToGrayscaleBitmap(values: FloatArray, width: Int, height: Int): Bitmap {
        val pixels = IntArray(width * height)
        for (i in pixels.indices) {
            val v = (values[i].coerceIn(0f, 1f) * 255f).toInt()
            pixels[i] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    companion object {
        private const val TAG = "NexusDepthEngine"
        private const val MIDAS_SIZE = 256
        private const val ESTIMATION_SIZE = 256
        private const val LAYER_MAX_EDGE = 512
    }
}
