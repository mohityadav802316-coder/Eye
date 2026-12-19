package com.nexus.villaineye.gl

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.Context
import android.opengl.GLSurfaceView
import android.os.PowerManager
import android.os.SystemClock
import android.view.MotionEvent
import com.nexus.villaineye.data.EyeSettings
import com.nexus.villaineye.data.WallpaperMode
import com.nexus.villaineye.sensor.EyeMotionController
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * Unified interactive GLSurfaceView supporting both procedural Villain Eye 3D
 * and layered depth-based 2D-to-3D Photo Parallax preview modes.
 */
@SuppressLint("ViewConstructor")
class NexusGLSurfaceView(
    context: Context,
    private val settingsProvider: () -> EyeSettings,
    private val forceMode: WallpaperMode? = null,
    val motionController: EyeMotionController = EyeMotionController(context)
) : GLSurfaceView(context) {

    private val eyeRenderer = VillainEyeRenderer(context, motionController)
    private val photoRenderer = PhotoParallaxRenderer(context, motionController)
    private val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    private val useEs3: Boolean = detectEs3Support(context)
    private var lastDrawTimeMs = 0L

    @Volatile
    private var photoPreviewMode: Int = 0 // 0=3D, 1=Depth, 2=Mask, 3=Original

    init {
        setEGLContextClientVersion(if (useEs3) 3 else 2)
        preserveEGLContextOnPause = false
        setRenderer(SurfaceRenderer())
        renderMode = RENDERMODE_CONTINUOUSLY
    }

    fun setPhotoPreviewMode(mode: Int) {
        photoPreviewMode = mode.coerceIn(0, 3)
        photoRenderer.setPreviewMode(photoPreviewMode)
    }

    override fun onResume() {
        super.onResume()
        eyeRenderer.resetTiming()
        photoRenderer.resetTiming()
        if (settingsProvider().gyroscopeEnabled) {
            motionController.register()
        }
    }

    override fun onPause() {
        motionController.unregister()
        queueEvent {
            eyeRenderer.release()
            photoRenderer.release()
        }
        super.onPause()
    }

    override fun onDetachedFromWindow() {
        motionController.unregister()
        super.onDetachedFromWindow()
    }

    fun syncSensorRegistration(enabled: Boolean) {
        if (enabled) {
            motionController.register()
        } else {
            motionController.unregister()
        }
    }

    fun triggerBlink() {
        eyeRenderer.triggerBlink()
        photoRenderer.triggerBlink()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val settings = settingsProvider()
        if (!settings.touchTrackingEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN,
            MotionEvent.ACTION_MOVE -> {
                eyeRenderer.setTouch(event.x, event.y, true)
                photoRenderer.setTouch(event.x, event.y, true)
                return true
            }
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> {
                eyeRenderer.setTouch(event.x, event.y, false)
                photoRenderer.setTouch(event.x, event.y, false)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private inner class SurfaceRenderer : Renderer {
        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            eyeRenderer.onSurfaceCreated(useEs3)
            photoRenderer.onSurfaceCreated(useEs3)
            photoRenderer.setPreviewMode(photoPreviewMode)
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            eyeRenderer.onSurfaceChanged(width, height)
            photoRenderer.onSurfaceChanged(width, height)
        }

        override fun onDrawFrame(gl: GL10?) {
            val settings = settingsProvider()
            val batterySaver = powerManager.isPowerSaveMode
            val targetFps = if (batterySaver && settings.reduceOnBatterySaver) {
                settings.quality.batterySaverFps
            } else {
                settings.quality.targetFps
            }.coerceAtLeast(10)

            val frameIntervalMs = 1000L / targetFps
            val now = SystemClock.elapsedRealtime()
            val elapsed = now - lastDrawTimeMs
            if (elapsed < frameIntervalMs) {
                try {
                    Thread.sleep(frameIntervalMs - elapsed)
                } catch (_: InterruptedException) {
                    return
                }
            }
            lastDrawTimeMs = SystemClock.elapsedRealtime()

            val activeMode = forceMode ?: settings.mode
            if (activeMode == WallpaperMode.PHOTO_3D_PARALLAX) {
                photoRenderer.setPreviewMode(photoPreviewMode)
                if (!photoRenderer.drawFrame(settings, batterySaver)) {
                    // Clean fallback to Villain Eye if user hasn't picked a photo yet
                    eyeRenderer.drawFrame(settings, batterySaver)
                }
            } else {
                eyeRenderer.drawFrame(settings, batterySaver)
            }
        }
    }

    companion object {
        private fun detectEs3Support(context: Context): Boolean {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val glVersion = am?.deviceConfigurationInfo?.reqGlEsVersion ?: 0x20000
            return glVersion >= 0x30000
        }
    }
}
