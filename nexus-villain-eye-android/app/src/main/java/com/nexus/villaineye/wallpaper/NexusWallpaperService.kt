package com.nexus.villaineye.wallpaper

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.EGLExt
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.util.Log
import android.view.MotionEvent
import android.view.SurfaceHolder
import com.nexus.villaineye.NexusApplication
import com.nexus.villaineye.data.SettingsRepository
import com.nexus.villaineye.data.WallpaperMode
import com.nexus.villaineye.gl.PhotoParallaxRenderer
import com.nexus.villaineye.gl.VillainEyeRenderer
import com.nexus.villaineye.sensor.EyeMotionController

/**
 * Native Android Live Wallpaper Service backed by a dedicated EGL14 render
 * thread supporting BOTH:
 * 1. Procedural 3D Villain Eye GLSL shader (ES 3.0 -> 2.0 fallback)
 * 2. Layered AI 2D-to-3D Photo Parallax shader (depth + FG mask + inpainted BG)
 *
 * Battery & thermal guarantees:
 * - Zero rendering while hidden (render thread parks on monitor lock).
 * - Unregisters motion sensors immediately when wallpaper loses visibility.
 * - Reduces FPS and shader complexity automatically under Battery Saver.
 * - Releases all OpenGL, EGL, texture, sensor, and receiver resources on destroy.
 */
class NexusWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = NexusEngine()

    private inner class NexusEngine : Engine() {

        private val settingsRepository: SettingsRepository by lazy {
            (application as NexusApplication).settingsRepository
        }
        private val powerManager: PowerManager by lazy {
            getSystemService(Context.POWER_SERVICE) as PowerManager
        }
        private val motionController by lazy { EyeMotionController(this@NexusWallpaperService) }
        private val eyeRenderer by lazy { VillainEyeRenderer(this@NexusWallpaperService, motionController) }
        private val photoRenderer by lazy { PhotoParallaxRenderer(this@NexusWallpaperService, motionController) }

        private var renderThread: EglRenderThread? = null
        private var batterySaverReceiverRegistered = false

        @Volatile
        private var isBatterySaverActive = false

        @Volatile
        private var isVisibleEngine = false

        private val powerSaveReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == PowerManager.ACTION_POWER_SAVE_MODE_CHANGED) {
                    isBatterySaverActive = powerManager.isPowerSaveMode
                    renderThread?.wakeUp()
                }
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            setTouchEventsEnabled(true)
            setOffsetNotificationsEnabled(true)
            isBatterySaverActive = powerManager.isPowerSaveMode
            registerBatteryReceiver()
        }

        override fun onSurfaceCreated(holder: SurfaceHolder) {
            super.onSurfaceCreated(holder)
            stopRenderThread()
            val thread = EglRenderThread(holder)
            renderThread = thread
            thread.start()
            thread.setVisible(isVisibleEngine)
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            renderThread?.onSurfaceSizeChanged(width, height)
        }

        override fun onVisibilityChanged(visible: Boolean) {
            super.onVisibilityChanged(visible)
            isVisibleEngine = visible
            if (visible) {
                isBatterySaverActive = powerManager.isPowerSaveMode
                if (settingsRepository.current.gyroscopeEnabled) {
                    motionController.register()
                }
                eyeRenderer.resetTiming()
                photoRenderer.resetTiming()
            } else {
                motionController.unregister()
            }
            renderThread?.setVisible(visible)
        }

        override fun onOffsetsChanged(
            xOffset: Float,
            yOffset: Float,
            xOffsetStep: Float,
            yOffsetStep: Float,
            xPixelOffset: Int,
            yPixelOffset: Int
        ) {
            super.onOffsetsChanged(xOffset, yOffset, xOffsetStep, yOffsetStep, xPixelOffset, yPixelOffset)
            eyeRenderer.setOffsetX(xOffset)
            photoRenderer.setOffsetX(xOffset)
        }

        override fun onTouchEvent(event: MotionEvent) {
            val settings = settingsRepository.current
            if (settings.touchTrackingEnabled) {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN,
                    MotionEvent.ACTION_MOVE -> {
                        eyeRenderer.setTouch(event.x, event.y, true)
                        photoRenderer.setTouch(event.x, event.y, true)
                    }
                    MotionEvent.ACTION_UP,
                    MotionEvent.ACTION_CANCEL -> {
                        eyeRenderer.setTouch(event.x, event.y, false)
                        photoRenderer.setTouch(event.x, event.y, false)
                    }
                }
            }
            super.onTouchEvent(event)
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            motionController.unregister()
            stopRenderThread()
            super.onSurfaceDestroyed(holder)
        }

        override fun onDestroy() {
            motionController.unregister()
            unregisterBatteryReceiver()
            stopRenderThread()
            super.onDestroy()
        }

        private fun stopRenderThread() {
            renderThread?.requestExitAndWait()
            renderThread = null
        }

        private fun registerBatteryReceiver() {
            if (batterySaverReceiverRegistered) return
            val filter = IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(powerSaveReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                registerReceiver(powerSaveReceiver, filter)
            }
            batterySaverReceiverRegistered = true
        }

        private fun unregisterBatteryReceiver() {
            if (!batterySaverReceiverRegistered) return
            try {
                unregisterReceiver(powerSaveReceiver)
            } catch (_: IllegalArgumentException) {
                // Already unregistered by system
            }
            batterySaverReceiverRegistered = false
        }

        private inner class EglRenderThread(
            private val surfaceHolder: SurfaceHolder
        ) : Thread("NexusWallpaperEGL") {

            private val lock = Object()
            private var running = true
            private var visible = false
            private var sizeDirty = true
            private var width = 1
            private var height = 1
            private var lastGyroSetting = true

            private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
            private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
            private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
            private var useEs3 = false

            fun setVisible(isVisible: Boolean) {
                synchronized(lock) {
                    visible = isVisible
                    lock.notifyAll()
                }
            }

            fun onSurfaceSizeChanged(w: Int, h: Int) {
                synchronized(lock) {
                    width = w.coerceAtLeast(1)
                    height = h.coerceAtLeast(1)
                    sizeDirty = true
                    lock.notifyAll()
                }
            }

            fun wakeUp() {
                synchronized(lock) {
                    lock.notifyAll()
                }
            }

            fun requestExitAndWait() {
                synchronized(lock) {
                    running = false
                    visible = false
                    lock.notifyAll()
                }
                try {
                    join(2000L)
                } catch (_: InterruptedException) {
                    interrupt()
                }
            }

            override fun run() {
                if (!initEgl()) {
                    releaseEgl()
                    return
                }

                try {
                    eyeRenderer.onSurfaceCreated(useEs3)
                    photoRenderer.onSurfaceCreated(useEs3)
                    while (true) {
                        var currentWidth: Int
                        var currentHeight: Int
                        var applyResize: Boolean

                        synchronized(lock) {
                            while (running && !visible) {
                                try {
                                    lock.wait()
                                } catch (_: InterruptedException) {
                                    // Re-check exit predicate
                                }
                            }
                            if (!running) break
                            applyResize = sizeDirty
                            sizeDirty = false
                            currentWidth = width
                            currentHeight = height
                        }

                        val frameStartMs = SystemClock.elapsedRealtime()
                        val settings = settingsRepository.current

                        if (settings.gyroscopeEnabled != lastGyroSetting) {
                            lastGyroSetting = settings.gyroscopeEnabled
                            if (settings.gyroscopeEnabled && visible) {
                                motionController.register()
                            } else {
                                motionController.unregister()
                            }
                        }

                        if (applyResize) {
                            eyeRenderer.onSurfaceChanged(currentWidth, currentHeight)
                            photoRenderer.onSurfaceChanged(currentWidth, currentHeight)
                        }

                        if (settings.mode == WallpaperMode.PHOTO_3D_PARALLAX) {
                            photoRenderer.setPreviewMode(0)
                            if (!photoRenderer.drawFrame(settings, isBatterySaverActive)) {
                                eyeRenderer.drawFrame(settings, isBatterySaverActive)
                            }
                        } else {
                            eyeRenderer.drawFrame(settings, isBatterySaverActive)
                        }

                        if (!EGL14.eglSwapBuffers(eglDisplay, eglSurface)) {
                            val err = EGL14.eglGetError()
                            if (err == EGL14.EGL_CONTEXT_LOST) {
                                Log.w(TAG, "EGL context lost; exiting render loop")
                                break
                            }
                        }

                        val targetFps = if (isBatterySaverActive && settings.reduceOnBatterySaver) {
                            settings.quality.batterySaverFps
                        } else {
                            settings.quality.targetFps
                        }.coerceAtLeast(10)

                        val frameBudgetMs = 1000L / targetFps
                        val elapsedMs = SystemClock.elapsedRealtime() - frameStartMs
                        val sleepMs = frameBudgetMs - elapsedMs
                        if (sleepMs > 0L) {
                            synchronized(lock) {
                                if (running && visible) {
                                    try {
                                        lock.wait(sleepMs)
                                    } catch (_: InterruptedException) {
                                        // Re-check loop condition
                                    }
                                }
                            }
                        }
                    }
                } finally {
                    eyeRenderer.release()
                    photoRenderer.release()
                    releaseEgl()
                }
            }

            private fun initEgl(): Boolean {
                eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
                if (eglDisplay == EGL14.EGL_NO_DISPLAY) {
                    Log.e(TAG, "Unable to get EGL14 display")
                    return false
                }

                val version = IntArray(2)
                if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) {
                    Log.e(TAG, "Unable to initialize EGL14")
                    return false
                }

                val deviceSupportsEs3 = deviceSupportsGlEs3()
                var config: EGLConfig? = null

                if (deviceSupportsEs3) {
                    config = chooseConfig(es3 = true)
                    if (config != null) {
                        eglContext = createContext(config, version = 3)
                        if (eglContext != EGL14.EGL_NO_CONTEXT) {
                            useEs3 = true
                        }
                    }
                }

                if (eglContext == EGL14.EGL_NO_CONTEXT) {
                    config = chooseConfig(es3 = false)
                    if (config == null) {
                        Log.e(TAG, "No compatible EGL config found")
                        return false
                    }
                    eglContext = createContext(config, version = 2)
                    useEs3 = false
                }

                if (eglContext == EGL14.EGL_NO_CONTEXT) {
                    Log.e(TAG, "Unable to create EGL context")
                    return false
                }

                val surfaceAttribs = intArrayOf(EGL14.EGL_NONE)
                eglSurface = EGL14.eglCreateWindowSurface(
                    eglDisplay,
                    config,
                    surfaceHolder,
                    surfaceAttribs,
                    0
                )
                if (eglSurface == EGL14.EGL_NO_SURFACE) {
                    Log.e(TAG, "Unable to create EGL window surface")
                    return false
                }

                if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
                    Log.e(TAG, "eglMakeCurrent failed")
                    return false
                }

                Log.i(TAG, "EGL14 initialized (GLES ${if (useEs3) "3.0" else "2.0"})")
                return true
            }

            private fun chooseConfig(es3: Boolean): EGLConfig? {
                val renderableType = if (es3) {
                    EGL14.EGL_OPENGL_ES2_BIT or EGLExt.EGL_OPENGL_ES3_BIT_KHR
                } else {
                    EGL14.EGL_OPENGL_ES2_BIT
                }
                val attribs = intArrayOf(
                    EGL14.EGL_RENDERABLE_TYPE, renderableType,
                    EGL14.EGL_RED_SIZE, 8,
                    EGL14.EGL_GREEN_SIZE, 8,
                    EGL14.EGL_BLUE_SIZE, 8,
                    EGL14.EGL_ALPHA_SIZE, 0,
                    EGL14.EGL_DEPTH_SIZE, 0,
                    EGL14.EGL_STENCIL_SIZE, 0,
                    EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
                    EGL14.EGL_NONE
                )
                val configs = arrayOfNulls<EGLConfig>(1)
                val numConfigs = IntArray(1)
                val ok = EGL14.eglChooseConfig(
                    eglDisplay,
                    attribs,
                    0,
                    configs,
                    0,
                    configs.size,
                    numConfigs,
                    0
                )
                return if (ok && numConfigs[0] > 0) configs[0] else null
            }

            private fun createContext(config: EGLConfig, version: Int): EGLContext {
                val ctxAttribs = intArrayOf(
                    EGL14.EGL_CONTEXT_CLIENT_VERSION, version,
                    EGL14.EGL_NONE
                )
                return EGL14.eglCreateContext(
                    eglDisplay,
                    config,
                    EGL14.EGL_NO_CONTEXT,
                    ctxAttribs,
                    0
                )
            }

            private fun deviceSupportsGlEs3(): Boolean {
                val am = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                val ver = am?.deviceConfigurationInfo?.reqGlEsVersion ?: 0x20000
                return ver >= 0x30000
            }

            private fun releaseEgl() {
                if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
                    EGL14.eglMakeCurrent(
                        eglDisplay,
                        EGL14.EGL_NO_SURFACE,
                        EGL14.EGL_NO_SURFACE,
                        EGL14.EGL_NO_CONTEXT
                    )
                    if (eglSurface != EGL14.EGL_NO_SURFACE) {
                        EGL14.eglDestroySurface(eglDisplay, eglSurface)
                        eglSurface = EGL14.EGL_NO_SURFACE
                    }
                    if (eglContext != EGL14.EGL_NO_CONTEXT) {
                        EGL14.eglDestroyContext(eglDisplay, eglContext)
                        eglContext = EGL14.EGL_NO_CONTEXT
                    }
                    EGL14.eglTerminate(eglDisplay)
                    eglDisplay = EGL14.EGL_NO_DISPLAY
                }
            }
        }
    }

    companion object {
        private const val TAG = "NexusWallpaperService"
    }
}
