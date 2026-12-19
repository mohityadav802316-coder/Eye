package com.nexus.villaineye.gl

import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLES20
import android.opengl.GLUtils
import android.util.Log
import com.nexus.villaineye.R
import com.nexus.villaineye.data.EyeSettings
import com.nexus.villaineye.depth.PhotoAssetStore
import com.nexus.villaineye.sensor.EyeAnimationEngine
import com.nexus.villaineye.sensor.EyeMotionController
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * OpenGL ES 3.0 (with ES 2.0 fallback) renderer for true layered depth-based
 * 2D-to-3D parallax wallpapers.
 *
 * Binds four GPU textures:
 * - unit 0: Working/Original user image
 * - unit 1: Normalized AI/heuristic depth map
 * - unit 2: Soft-feathered foreground alpha mask
 * - unit 3: Disocclusion-inpainted background layer
 *
 * Automatically hot-reloads textures on the GL thread whenever a user picks
 * a new photo or adjusts foreground/background layer separation.
 */
class PhotoParallaxRenderer(
    private val context: Context,
    private val motionController: EyeMotionController,
    private val assetStore: PhotoAssetStore = PhotoAssetStore(context),
    private val animationEngine: EyeAnimationEngine = EyeAnimationEngine()
) {
    private var programId = 0
    private var positionVboId = 0
    private var texImageId = 0
    private var texDepthId = 0
    private var texMaskId = 0
    private var texBgId = 0

    private var loadedAssetVersion = -1L
    private var loadedKeepOriginal = false
    private var imageWidth = 1080f
    private var imageHeight = 2400f
    private var hasTextures = false

    private var surfaceWidth = 1
    private var surfaceHeight = 1
    private var lastFrameNanos = 0L
    private var animTime = 0f

    @Volatile
    private var offsetX = 0.5f

    @Volatile
    private var previewMode = 0f // 0=3D, 1=Depth heatmap, 2=Layer mask, 3=Original

    // Cached uniform locations
    private var uImageTexLoc = -1
    private var uDepthTexLoc = -1
    private var uMaskTexLoc = -1
    private var uBgTexLoc = -1
    private var uResolutionLoc = -1
    private var uImageSizeLoc = -1
    private var uGazeLoc = -1
    private var uTimeLoc = -1
    private var uParallaxStrengthLoc = -1
    private var uBlinkLoc = -1
    private var uQualityLoc = -1
    private var uKeepOriginalLoc = -1
    private var uCinematicLightLoc = -1
    private var uDepthMotionLoc = -1
    private var uEyeAnimLoc = -1
    private var uPreviewModeLoc = -1
    private var uOffsetXLoc = -1

    private val quadBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(FULLSCREEN_QUAD.size * Float.SIZE_BYTES)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(FULLSCREEN_QUAD)
            position(0)
        }

    fun setOffsetX(offset: Float) {
        offsetX = offset.coerceIn(0f, 1f)
    }

    fun setPreviewMode(mode: Int) {
        previewMode = mode.coerceIn(0, 3).toFloat()
    }

    fun setTouch(rawX: Float, rawY: Float, active: Boolean) {
        if (surfaceWidth <= 0 || surfaceHeight <= 0) return
        val nx = (rawX / surfaceWidth.toFloat()) * 2f - 1f
        val ny = -((rawY / surfaceHeight.toFloat()) * 2f - 1f)
        animationEngine.setTouchTarget(nx, ny, active)
    }

    fun triggerBlink() {
        animationEngine.triggerBlink()
    }

    fun hasReadyTextures(): Boolean = hasTextures

    fun onSurfaceCreated(useEs3: Boolean) {
        release()
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDisable(GLES20.GL_BLEND)

        var builtProgram = 0
        if (useEs3) {
            val vertSrc = ShaderCompiler.loadRawText(context, R.raw.photo_parallax_vert)
            val fragSrc = ShaderCompiler.loadRawText(context, R.raw.photo_parallax_frag)
            builtProgram = ShaderCompiler.buildProgram(vertSrc, fragSrc)
            if (builtProgram == 0) {
                Log.w(TAG, "ES 3.0 photo parallax shader failed, falling back to ES 2.0")
            }
        }
        if (builtProgram == 0) {
            val vertEs2 = ShaderCompiler.loadRawText(context, R.raw.photo_parallax_es2_vert)
            val fragEs2 = ShaderCompiler.loadRawText(context, R.raw.photo_parallax_es2_frag)
            builtProgram = ShaderCompiler.buildProgram(vertEs2, fragEs2)
        }
        if (builtProgram == 0) {
            Log.e(TAG, "Failed to build photo parallax shader program")
            return
        }
        programId = builtProgram

        val vbo = IntArray(1)
        GLES20.glGenBuffers(1, vbo, 0)
        positionVboId = vbo[0]
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, positionVboId)
        quadBuffer.position(0)
        GLES20.glBufferData(
            GLES20.GL_ARRAY_BUFFER,
            FULLSCREEN_QUAD.size * Float.SIZE_BYTES,
            quadBuffer,
            GLES20.GL_STATIC_DRAW
        )
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)

        uImageTexLoc = GLES20.glGetUniformLocation(programId, "uImageTex")
        uDepthTexLoc = GLES20.glGetUniformLocation(programId, "uDepthTex")
        uMaskTexLoc = GLES20.glGetUniformLocation(programId, "uMaskTex")
        uBgTexLoc = GLES20.glGetUniformLocation(programId, "uBgTex")
        uResolutionLoc = GLES20.glGetUniformLocation(programId, "uResolution")
        uImageSizeLoc = GLES20.glGetUniformLocation(programId, "uImageSize")
        uGazeLoc = GLES20.glGetUniformLocation(programId, "uGaze")
        uTimeLoc = GLES20.glGetUniformLocation(programId, "uTime")
        uParallaxStrengthLoc = GLES20.glGetUniformLocation(programId, "uParallaxStrength")
        uBlinkLoc = GLES20.glGetUniformLocation(programId, "uBlink")
        uQualityLoc = GLES20.glGetUniformLocation(programId, "uQuality")
        uKeepOriginalLoc = GLES20.glGetUniformLocation(programId, "uKeepOriginal")
        uCinematicLightLoc = GLES20.glGetUniformLocation(programId, "uCinematicLight")
        uDepthMotionLoc = GLES20.glGetUniformLocation(programId, "uDepthMotion")
        uEyeAnimLoc = GLES20.glGetUniformLocation(programId, "uEyeAnim")
        uPreviewModeLoc = GLES20.glGetUniformLocation(programId, "uPreviewMode")
        uOffsetXLoc = GLES20.glGetUniformLocation(programId, "uOffsetX")

        loadedAssetVersion = -1L
        lastFrameNanos = System.nanoTime()
    }

    fun onSurfaceChanged(width: Int, height: Int) {
        surfaceWidth = width.coerceAtLeast(1)
        surfaceHeight = height.coerceAtLeast(1)
        GLES20.glViewport(0, 0, surfaceWidth, surfaceHeight)
    }

    fun drawFrame(settings: EyeSettings, batterySaverActive: Boolean): Boolean {
        if (programId == 0) return false

        // Hot-reload textures if a new photo/layer split was generated or original mode toggled
        if (loadedAssetVersion != settings.photoAssetVersion || loadedKeepOriginal != settings.photoKeepOriginal) {
            reloadTextures(settings.photoKeepOriginal)
            loadedAssetVersion = settings.photoAssetVersion
            loadedKeepOriginal = settings.photoKeepOriginal
        }
        if (!hasTextures) return false

        val nowNanos = System.nanoTime()
        val dt = if (lastFrameNanos == 0L) 1f / 60f else ((nowNanos - lastFrameNanos) * 1e-9f).coerceIn(0.001f, 0.1f)
        lastFrameNanos = nowNanos

        val effectiveSpeed = if (settings.animationEnabled) settings.photoAnimationSpeed else 0f
        animTime += dt * effectiveSpeed * (if (batterySaverActive && settings.reduceOnBatterySaver) 0.7f else 1f)

        motionController.configure(
            sensitivity = settings.motionSensitivity,
            calibrationPitch = settings.calibrationPitch,
            calibrationRoll = settings.calibrationRoll
        )
        motionController.step(dt, settings.gyroscopeEnabled && !settings.photoKeepOriginal)

        animationEngine.step(
            dtSeconds = dt,
            sensorGazeX = motionController.gazeX,
            sensorGazeY = motionController.gazeY,
            animationEnabled = settings.animationEnabled,
            blinkingEnabled = settings.photoSubtleEyeAnim && settings.blinkingEnabled,
            touchTrackingEnabled = settings.touchTrackingEnabled && !settings.photoKeepOriginal,
            hudEnabled = false,
            batterySaverActive = batterySaverActive && settings.reduceOnBatterySaver
        )

        val quality = if (batterySaverActive && settings.reduceOnBatterySaver) {
            minOf(settings.quality.shaderQuality, 1f)
        } else {
            settings.quality.shaderQuality
        }

        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glUseProgram(programId)

        bindTexture(GLES20.GL_TEXTURE0, texImageId, uImageTexLoc, 0)
        bindTexture(GLES20.GL_TEXTURE1, texDepthId, uDepthTexLoc, 1)
        bindTexture(GLES20.GL_TEXTURE2, texMaskId, uMaskTexLoc, 2)
        bindTexture(GLES20.GL_TEXTURE3, texBgId, uBgTexLoc, 3)

        if (uResolutionLoc >= 0) GLES20.glUniform2f(uResolutionLoc, surfaceWidth.toFloat(), surfaceHeight.toFloat())
        if (uImageSizeLoc >= 0) GLES20.glUniform2f(uImageSizeLoc, imageWidth, imageHeight)
        if (uGazeLoc >= 0) GLES20.glUniform2f(uGazeLoc, animationEngine.gazeX, animationEngine.gazeY)
        if (uTimeLoc >= 0) GLES20.glUniform1f(uTimeLoc, animTime)
        if (uParallaxStrengthLoc >= 0) GLES20.glUniform1f(uParallaxStrengthLoc, settings.photoParallaxIntensity)
        if (uBlinkLoc >= 0) GLES20.glUniform1f(uBlinkLoc, animationEngine.blinkAmount)
        if (uQualityLoc >= 0) GLES20.glUniform1f(uQualityLoc, quality)
        if (uKeepOriginalLoc >= 0) GLES20.glUniform1f(uKeepOriginalLoc, if (settings.photoKeepOriginal) 1f else 0f)
        if (uCinematicLightLoc >= 0) GLES20.glUniform1f(uCinematicLightLoc, if (settings.photoCinematicLighting) 1f else 0f)
        if (uDepthMotionLoc >= 0) GLES20.glUniform1f(uDepthMotionLoc, if (settings.photoDepthMotion && settings.animationEnabled) 1f else 0f)
        if (uEyeAnimLoc >= 0) GLES20.glUniform1f(uEyeAnimLoc, if (settings.photoSubtleEyeAnim) 1f else 0f)
        if (uPreviewModeLoc >= 0) GLES20.glUniform1f(uPreviewModeLoc, previewMode)
        if (uOffsetXLoc >= 0) GLES20.glUniform1f(uOffsetXLoc, offsetX)

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, positionVboId)
        GLES20.glEnableVertexAttribArray(0)
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 0, 0)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        return true
    }

    private fun reloadTextures(preferOriginal: Boolean) {
        deleteTextures()
        if (!assetStore.hasCompleteAssets()) {
            hasTextures = false
            return
        }

        val imageBmp = if (preferOriginal) assetStore.loadOriginalBitmap() else assetStore.loadWorkingBitmap()
        val depthBmp = assetStore.loadDepthBitmap()
        val maskBmp = assetStore.loadMaskBitmap()
        val bgBmp = assetStore.loadBackgroundBitmap()

        if (imageBmp == null || depthBmp == null || maskBmp == null || bgBmp == null) {
            imageBmp?.recycle()
            depthBmp?.recycle()
            maskBmp?.recycle()
            bgBmp?.recycle()
            hasTextures = false
            return
        }

        imageWidth = imageBmp.width.toFloat().coerceAtLeast(1f)
        imageHeight = imageBmp.height.toFloat().coerceAtLeast(1f)

        texImageId = uploadTexture(imageBmp)
        texDepthId = uploadTexture(depthBmp)
        texMaskId = uploadTexture(maskBmp)
        texBgId = uploadTexture(bgBmp)

        imageBmp.recycle()
        depthBmp.recycle()
        maskBmp.recycle()
        bgBmp.recycle()

        hasTextures = texImageId != 0 && texDepthId != 0 && texMaskId != 0 && texBgId != 0
    }

    private fun uploadTexture(bitmap: Bitmap): Int {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        val id = ids[0]
        if (id == 0) return 0
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        return id
    }

    private fun bindTexture(unit: Int, texId: Int, uniformLoc: Int, unitIndex: Int) {
        if (uniformLoc < 0 || texId == 0) return
        GLES20.glActiveTexture(unit)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
        GLES20.glUniform1i(uniformLoc, unitIndex)
    }

    private fun deleteTextures() {
        val list = intArrayOf(texImageId, texDepthId, texMaskId, texBgId)
        GLES20.glDeleteTextures(list.size, list, 0)
        texImageId = 0
        texDepthId = 0
        texMaskId = 0
        texBgId = 0
        hasTextures = false
    }

    fun resetTiming() {
        lastFrameNanos = 0L
    }

    fun release() {
        deleteTextures()
        if (positionVboId != 0) {
            GLES20.glDeleteBuffers(1, intArrayOf(positionVboId), 0)
            positionVboId = 0
        }
        if (programId != 0) {
            GLES20.glDeleteProgram(programId)
            programId = 0
        }
    }

    companion object {
        private const val TAG = "PhotoParallaxRenderer"
        private val FULLSCREEN_QUAD = floatArrayOf(
            -1f, -1f,
             1f, -1f,
            -1f,  1f,
             1f,  1f
        )
    }
}
