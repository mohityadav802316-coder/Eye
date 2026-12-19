package com.nexus.villaineye.gl

import android.content.Context
import android.opengl.GLES20
import android.util.Log
import com.nexus.villaineye.R
import com.nexus.villaineye.data.EyeSettings
import com.nexus.villaineye.sensor.EyeAnimationEngine
import com.nexus.villaineye.sensor.EyeMotionController
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Shared OpenGL ES 3.0 (with ES 2.0 fallback) renderer used by both the live
 * WallpaperService EGL thread and the in-app Jetpack Compose preview surface.
 *
 * Designed for mid-range devices (e.g. Moto G85): zero per-frame allocations,
 * cached uniform locations, pure AMOLED black clear color, and clean release.
 */
class VillainEyeRenderer(
    private val context: Context,
    private val motionController: EyeMotionController,
    private val animationEngine: EyeAnimationEngine = EyeAnimationEngine()
) {
    private var programId = 0
    private var positionVboId = 0
    private var isEs3Active = false

    // Cached uniform locations
    private var uResolutionLoc = -1
    private var uTimeLoc = -1
    private var uGazeLoc = -1
    private var uBlinkLoc = -1
    private var uPupilSizeLoc = -1
    private var uQualityLoc = -1
    private var uHudIntensityLoc = -1
    private var uOffsetXLoc = -1

    private var surfaceWidth = 1
    private var surfaceHeight = 1
    private var lastFrameNanos = 0L

    @Volatile
    private var offsetX = 0.5f

    private val quadBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(FULLSCREEN_QUAD.size * Float.SIZE_BYTES)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(FULLSCREEN_QUAD)
            position(0)
        }

    fun isUsingEs3(): Boolean = isEs3Active

    fun setOffsetX(offset: Float) {
        offsetX = offset.coerceIn(0f, 1f)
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

    fun onSurfaceCreated(useEs3: Boolean) {
        release()
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glDisable(GLES20.GL_DITHER)

        var builtProgram = 0
        if (useEs3) {
            val vertSrc = ShaderCompiler.loadRawText(context, R.raw.villain_eye_vert)
            val fragSrc = ShaderCompiler.loadRawText(context, R.raw.villain_eye_frag)
            builtProgram = ShaderCompiler.buildProgram(vertSrc, fragSrc)
            if (builtProgram != 0) {
                isEs3Active = true
                Log.i(TAG, "Compiled OpenGL ES 3.0 procedural eye shader")
            } else {
                Log.w(TAG, "ES 3.0 shader failed, falling back to GLSL ES 1.00")
            }
        }

        if (builtProgram == 0) {
            val vertEs2 = ShaderCompiler.loadRawText(context, R.raw.villain_eye_es2_vert)
            val fragEs2 = ShaderCompiler.loadRawText(context, R.raw.villain_eye_es2_frag)
            builtProgram = ShaderCompiler.buildProgram(vertEs2, fragEs2)
            isEs3Active = false
            if (builtProgram != 0) {
                Log.i(TAG, "Compiled OpenGL ES 2.0 fallback eye shader")
            } else {
                Log.e(TAG, "Both ES 3.0 and ES 2.0 shader compilation failed")
                return
            }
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

        uResolutionLoc = GLES20.glGetUniformLocation(programId, "uResolution")
        uTimeLoc = GLES20.glGetUniformLocation(programId, "uTime")
        uGazeLoc = GLES20.glGetUniformLocation(programId, "uGaze")
        uBlinkLoc = GLES20.glGetUniformLocation(programId, "uBlink")
        uPupilSizeLoc = GLES20.glGetUniformLocation(programId, "uPupilSize")
        uQualityLoc = GLES20.glGetUniformLocation(programId, "uQuality")
        uHudIntensityLoc = GLES20.glGetUniformLocation(programId, "uHudIntensity")
        uOffsetXLoc = GLES20.glGetUniformLocation(programId, "uOffsetX")

        lastFrameNanos = System.nanoTime()
    }

    fun onSurfaceChanged(width: Int, height: Int) {
        surfaceWidth = width.coerceAtLeast(1)
        surfaceHeight = height.coerceAtLeast(1)
        GLES20.glViewport(0, 0, surfaceWidth, surfaceHeight)
    }

    fun drawFrame(settings: EyeSettings, batterySaverActive: Boolean) {
        if (programId == 0) return

        val nowNanos = System.nanoTime()
        val dt = if (lastFrameNanos == 0L) {
            1f / 60f
        } else {
            ((nowNanos - lastFrameNanos) * 1e-9f).coerceIn(0.001f, 0.1f)
        }
        lastFrameNanos = nowNanos

        motionController.configure(
            sensitivity = settings.motionSensitivity,
            calibrationPitch = settings.calibrationPitch,
            calibrationRoll = settings.calibrationRoll
        )
        motionController.step(dt, settings.gyroscopeEnabled)

        val effectiveBatterySaver = batterySaverActive && settings.reduceOnBatterySaver
        animationEngine.step(
            dtSeconds = dt,
            sensorGazeX = motionController.gazeX,
            sensorGazeY = motionController.gazeY,
            animationEnabled = settings.animationEnabled,
            blinkingEnabled = settings.blinkingEnabled,
            touchTrackingEnabled = settings.touchTrackingEnabled,
            hudEnabled = settings.hudEnabled,
            batterySaverActive = effectiveBatterySaver
        )

        val shaderQuality = if (effectiveBatterySaver) {
            minOf(settings.quality.shaderQuality, 1f)
        } else {
            settings.quality.shaderQuality
        }

        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glUseProgram(programId)

        if (uResolutionLoc >= 0) {
            GLES20.glUniform2f(uResolutionLoc, surfaceWidth.toFloat(), surfaceHeight.toFloat())
        }
        if (uTimeLoc >= 0) {
            GLES20.glUniform1f(uTimeLoc, animationEngine.timeSeconds)
        }
        if (uGazeLoc >= 0) {
            GLES20.glUniform2f(uGazeLoc, animationEngine.gazeX, animationEngine.gazeY)
        }
        if (uBlinkLoc >= 0) {
            GLES20.glUniform1f(uBlinkLoc, animationEngine.blinkAmount)
        }
        if (uPupilSizeLoc >= 0) {
            GLES20.glUniform1f(uPupilSizeLoc, animationEngine.pupilSize)
        }
        if (uQualityLoc >= 0) {
            GLES20.glUniform1f(uQualityLoc, shaderQuality)
        }
        if (uHudIntensityLoc >= 0) {
            GLES20.glUniform1f(uHudIntensityLoc, animationEngine.hudIntensity)
        }
        if (uOffsetXLoc >= 0) {
            GLES20.glUniform1f(uOffsetXLoc, offsetX)
        }

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, positionVboId)
        GLES20.glEnableVertexAttribArray(0)
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 0, 0)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
    }

    fun resetTiming() {
        lastFrameNanos = 0L
    }

    fun release() {
        if (positionVboId != 0) {
            val ids = intArrayOf(positionVboId)
            GLES20.glDeleteBuffers(1, ids, 0)
            positionVboId = 0
        }
        if (programId != 0) {
            GLES20.glDeleteProgram(programId)
            programId = 0
        }
    }

    companion object {
        private const val TAG = "VillainEyeRenderer"

        // Fullscreen triangle-strip quad in clip space
        private val FULLSCREEN_QUAD = floatArrayOf(
            -1f, -1f,
             1f, -1f,
            -1f,  1f,
             1f,  1f
        )
    }
}
