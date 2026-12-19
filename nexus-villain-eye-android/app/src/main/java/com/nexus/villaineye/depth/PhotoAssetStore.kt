package com.nexus.villaineye.depth

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.FileOutputStream

/**
 * Offline internal storage manager for user-selected gallery photos,
 * generated depth maps, separated foreground masks, inpainted backgrounds,
 * and optional user-imported MiDaS .tflite model weights.
 *
 * Keeps the unmodified original image saved separately so users can switch
 * back to "Original Unchanged" at any time.
 */
class PhotoAssetStore(private val context: Context) {

    val photoDir: File
        get() = File(context.filesDir, "photo3d").apply { if (!exists()) mkdirs() }

    val modelDir: File
        get() = File(context.filesDir, "models").apply { if (!exists()) mkdirs() }

    val originalFile: File get() = File(photoDir, "original.png")
    val workingFile: File get() = File(photoDir, "working.jpg")
    val depthFile: File get() = File(photoDir, "depth.png")
    val maskFile: File get() = File(photoDir, "fg_mask.png")
    val backgroundFile: File get() = File(photoDir, "bg_inpainted.jpg")
    val importedModelFile: File get() = File(modelDir, MODEL_FILENAME)

    fun hasCompleteAssets(): Boolean {
        return workingFile.exists() &&
            depthFile.exists() &&
            maskFile.exists() &&
            backgroundFile.exists()
    }

    fun hasImportedModel(): Boolean = importedModelFile.exists() && importedModelFile.length() > 1024L

    fun hasBundledModel(): Boolean {
        return try {
            context.assets.open(MODEL_FILENAME).use { true }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Copies a user-picked image from Android's Photo Picker into internal storage,
     * preserving EXIF rotation and keeping an untouched original copy.
     */
    fun importPhotoFromUri(uri: Uri, maxLongEdge: Int = DEFAULT_WORKING_MAX_EDGE): Bitmap? {
        return try {
            val resolver = context.contentResolver
            val orientation = resolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL

            // Decode bounds first to prevent OOM on 50MP+ Moto camera photos
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            var sampleSize = 1
            val longest = maxOf(bounds.outWidth, bounds.outHeight)
            while (longest / sampleSize > maxLongEdge * 2) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = resolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            } ?: return null

            val rotated = applyExifOrientation(decoded, orientation)
            if (rotated !== decoded) decoded.recycle()

            // Save untouched original (capped reasonably at 2400px for memory safety)
            val originalScaled = scaleDownIfNeeded(rotated, 2400)
            savePng(originalScaled, originalFile)

            // Save working texture sized smoothly for Moto G85 (1080x2400 pOLED)
            val working = scaleDownIfNeeded(originalScaled, maxLongEdge)
            saveJpeg(working, workingFile, quality = 94)

            if (originalScaled !== rotated) rotated.recycle()
            if (working !== originalScaled) originalScaled.recycle()

            working
        } catch (e: Exception) {
            Log.e(TAG, "Failed to import gallery image", e)
            null
        }
    }

    /**
     * Imports a user-supplied .tflite depth estimation model (e.g. MiDaS v2.1 Small)
     * completely offline so no internet permission is ever required.
     */
    fun importTfliteModel(uri: Uri): Boolean {
        return try {
            val tmp = File(modelDir, "$MODEL_FILENAME.tmp")
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tmp).use { output ->
                    input.copyTo(output)
                }
            } ?: return false

            if (tmp.length() < 64_000L) {
                tmp.delete()
                return false
            }
            if (importedModelFile.exists()) importedModelFile.delete()
            tmp.renameTo(importedModelFile)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to import TFLite model", e)
            false
        }
    }

    fun saveDepthAssets(
        depthBitmap: Bitmap,
        maskBitmap: Bitmap,
        inpaintedBgBitmap: Bitmap
    ) {
        savePng(depthBitmap, depthFile)
        savePng(maskBitmap, maskFile)
        saveJpeg(inpaintedBgBitmap, backgroundFile, quality = 92)
    }

    fun loadWorkingBitmap(): Bitmap? = decodeFile(workingFile)
    fun loadOriginalBitmap(): Bitmap? = decodeFile(originalFile) ?: loadWorkingBitmap()
    fun loadDepthBitmap(): Bitmap? = decodeFile(depthFile)
    fun loadMaskBitmap(): Bitmap? = decodeFile(maskFile)
    fun loadBackgroundBitmap(): Bitmap? = decodeFile(backgroundFile) ?: loadWorkingBitmap()

    fun clearAllPhotos() {
        listOf(originalFile, workingFile, depthFile, maskFile, backgroundFile).forEach {
            if (it.exists()) it.delete()
        }
    }

    private fun decodeFile(file: File): Bitmap? {
        if (!file.exists()) return null
        return try {
            BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
            })
        } catch (e: Exception) {
            Log.e(TAG, "Failed to decode ${file.name}", e)
            null
        }
    }

    private fun savePng(bitmap: Bitmap, file: File) {
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
    }

    private fun saveJpeg(bitmap: Bitmap, file: File, quality: Int) {
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
        }
    }

    private fun scaleDownIfNeeded(src: Bitmap, maxEdge: Int): Bitmap {
        val w = src.width
        val h = src.height
        val longest = maxOf(w, h)
        if (longest <= maxEdge) return src
        val ratio = maxEdge.toFloat() / longest.toFloat()
        val nw = (w * ratio).toInt().coerceAtLeast(1)
        val nh = (h * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(src, nw, nh, true)
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    companion object {
        private const val TAG = "PhotoAssetStore"
        const val MODEL_FILENAME = "midas_v2_1_small.tflite"
        const val DEFAULT_WORKING_MAX_EDGE = 1600
    }
}
