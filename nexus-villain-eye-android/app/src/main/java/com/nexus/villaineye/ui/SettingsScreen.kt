package com.nexus.villaineye.ui

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexus.villaineye.data.EyeSettings
import com.nexus.villaineye.data.SettingsRepository
import com.nexus.villaineye.data.WallpaperMode
import com.nexus.villaineye.gl.NexusGLSurfaceView
import com.nexus.villaineye.ui.components.ControlGroup
import com.nexus.villaineye.ui.components.GroupDivider
import com.nexus.villaineye.ui.components.LicensesDialog
import com.nexus.villaineye.ui.components.QualitySelectorRow
import com.nexus.villaineye.ui.components.SectionHeader
import com.nexus.villaineye.ui.components.SensitivitySliderRow
import com.nexus.villaineye.ui.components.ToggleControlRow
import com.nexus.villaineye.ui.theme.NexusColors
import com.nexus.villaineye.wallpaper.WallpaperHelper
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(repository: SettingsRepository) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val settings by repository.settings.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var showLicenses by remember { mutableStateOf(false) }

    val glSurfaceView = remember(context) {
        NexusGLSurfaceView(
            context = context,
            settingsProvider = { repository.current }
        )
    }

    LaunchedEffect(settings.gyroscopeEnabled) {
        glSurfaceView.syncSensorRegistration(settings.gyroscopeEnabled)
    }

    DisposableEffect(lifecycleOwner, glSurfaceView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> glSurfaceView.onResume()
                Lifecycle.Event.ON_PAUSE -> glSurfaceView.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            glSurfaceView.onPause()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(NexusColors.Black)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 32.dp)
        ) {
            // Minimal header
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "NEXUS",
                color = NexusColors.CrimsonBright,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                letterSpacing = 3.2.sp
            )
            Text(
                text = "Villain Eye 3D",
                color = NexusColors.TextPrimary,
                fontSize = 26.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.5).sp
            )
            Spacer(modifier = Modifier.height(14.dp))

            // Dual-Mode Switcher: Villain Eye 3D vs AI 2D-to-3D Photo Converter
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(NexusColors.Surface)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                WallpaperMode.entries.forEach { mode ->
                    val isSelected = settings.mode == mode
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (isSelected) NexusColors.Crimson else Color.Transparent)
                            .clickable {
                                repository.setMode(mode)
                                if (mode == WallpaperMode.PHOTO_3D_PARALLAX) {
                                    glSurfaceView.setPhotoPreviewMode(0)
                                }
                            }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = mode.displayName.uppercase(),
                            color = if (isSelected) Color.White else NexusColors.TextSecondary,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            if (settings.mode == WallpaperMode.PHOTO_3D_PARALLAX) {
                ConverterSection(
                    settings = settings,
                    repository = repository,
                    glSurfaceView = glSurfaceView,
                    snackbarHostState = snackbarHostState
                )
            } else {
                // Live OpenGL Villain Eye Preview Card
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, NexusColors.BorderCrimson),
                    color = NexusColors.Black,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(270.dp)
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        AndroidView(
                            factory = {
                                (glSurfaceView.parent as? android.view.ViewGroup)?.removeView(glSurfaceView)
                                glSurfaceView
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(18.dp))
                        )
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "LIVE PREVIEW · TOUCH OR TILT",
                                color = NexusColors.TextSecondary,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                letterSpacing = 1.1.sp
                            )
                            Text(
                                text = "BLINK",
                                color = NexusColors.CrimsonBright,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                letterSpacing = 1.2.sp,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(NexusColors.Black.copy(alpha = 0.72f))
                                    .clickable { glSurfaceView.triggerBlink() }
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            repository.setMode(WallpaperMode.VILLAIN_EYE_3D)
                            val launched = WallpaperHelper.openWallpaperPicker(context)
                            if (!launched) {
                                scope.launch {
                                    snackbarHostState.showSnackbar("Unable to open system wallpaper picker on this device.")
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = NexusColors.Crimson,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(vertical = 14.dp),
                        modifier = Modifier.weight(1.4f)
                    ) {
                        Text(
                            text = "SET AS LIVE WALLPAPER",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            letterSpacing = 0.8.sp
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            context.startActivity(Intent(context, PreviewActivity::class.java))
                        },
                        border = BorderStroke(1.dp, NexusColors.BorderCrimson),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(vertical = 14.dp),
                        modifier = Modifier.weight(0.9f)
                    ) {
                        Text(
                            text = "FULLSCREEN",
                            color = NexusColors.TextPrimary,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 11.sp,
                            letterSpacing = 0.6.sp
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Set Home Screen (and Lock Screen where supported by Android) inside the system preview.",
                    color = NexusColors.TextTertiary,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )

                // Motion & Sensors Section
                SectionHeader("Motion & Sensors")
                ControlGroup {
                    ToggleControlRow(
                        title = "Gyroscope Tracking",
                        subtitle = if (glSurfaceView.motionController.hasMotionSensor) {
                            "Eye rotates smoothly as you tilt the phone"
                        } else {
                            "No rotation sensor detected on this device"
                        },
                        checked = settings.gyroscopeEnabled,
                        onCheckedChange = repository::setGyroscopeEnabled
                    )
                    GroupDivider()
                    SensitivitySliderRow(
                        value = settings.motionSensitivity,
                        enabled = settings.gyroscopeEnabled,
                        valueRange = EyeSettings.MIN_SENSITIVITY..EyeSettings.MAX_SENSITIVITY,
                        onValueChange = repository::setMotionSensitivity
                    )
                    GroupDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val (pitch, roll) = glSurfaceView.motionController.calibrateToCurrent()
                                repository.saveCalibration(pitch, roll)
                                scope.launch {
                                    snackbarHostState.showSnackbar("Neutral eye angle calibrated to current hold.")
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Calibrate Center Angle",
                                color = NexusColors.TextPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "Re-center neutral gaze to your current resting posture",
                                color = NexusColors.TextSecondary,
                                fontSize = 12.sp
                            )
                        }
                        Text(
                            text = "SET",
                            color = NexusColors.CrimsonBright,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(start = 12.dp)
                        )
                    }
                }

                // Animation & Visuals Section
                SectionHeader("Eye Behavior")
                ControlGroup {
                    ToggleControlRow(
                        title = "Eye Animation",
                        subtitle = "Idle gaze wander, subtle iris rotation, and pupil breathing",
                        checked = settings.animationEnabled,
                        onCheckedChange = repository::setAnimationEnabled
                    )
                    GroupDivider()
                    ToggleControlRow(
                        title = "Natural Blinking",
                        subtitle = "Randomized mechanical eyelid blinks with occasional double-blinks",
                        checked = settings.blinkingEnabled,
                        onCheckedChange = repository::setBlinkingEnabled
                    )
                    GroupDivider()
                    ToggleControlRow(
                        title = "Touch Eye Tracking",
                        subtitle = "Eye follows screen touches briefly, then smoothly returns",
                        checked = settings.touchTrackingEnabled,
                        onCheckedChange = repository::setTouchTrackingEnabled
                    )
                    GroupDivider()
                    ToggleControlRow(
                        title = "Minimal AI HUD",
                        subtitle = "Subtle crimson reticle rings around the outer socket",
                        checked = settings.hudEnabled,
                        onCheckedChange = repository::setHudEnabled
                    )
                }

                // Performance & Battery Section
                SectionHeader("Performance & Battery")
                ControlGroup {
                    QualitySelectorRow(
                        selected = settings.quality,
                        onSelect = repository::setQuality
                    )
                    GroupDivider()
                    ToggleControlRow(
                        title = "Battery Saver Throttle",
                        subtitle = "Automatically lowers FPS and shader detail when Battery Saver is active",
                        checked = settings.reduceOnBatterySaver,
                        onCheckedChange = repository::setReduceOnBatterySaver
                    )
                }
            }

            // Shared System Section
            SectionHeader("System")
            ControlGroup {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            repository.resetSettings()
                            glSurfaceView.motionController.configure(
                                sensitivity = EyeSettings.DEFAULT.motionSensitivity,
                                calibrationPitch = 0f,
                                calibrationRoll = 0f
                            )
                            scope.launch {
                                snackbarHostState.showSnackbar("All settings reset to default.")
                            }
                        }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Reset Settings",
                        color = NexusColors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "DEFAULT",
                        color = NexusColors.TextSecondary,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
                GroupDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showLicenses = true }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "About & Open Source Licenses",
                        color = NexusColors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "APACHE 2.0",
                        color = NexusColors.TextSecondary,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(16.dp)
        )
    }

    if (showLicenses) {
        LicensesDialog(onDismiss = { showLicenses = false })
    }
}
