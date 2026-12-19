package com.nexus.villaineye.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexus.villaineye.BuildConfig
import com.nexus.villaineye.ui.theme.NexusColors

@Composable
fun LicensesDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = NexusColors.Surface,
        titleContentColor = NexusColors.TextPrimary,
        textContentColor = NexusColors.TextSecondary,
        title = {
            Text(
                text = "NEXUS — VILLAIN EYE 3D",
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                letterSpacing = 1.sp
            )
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = "Version ${BuildConfig.VERSION_NAME} · Apache License 2.0",
                    color = NexusColors.CrimsonBright,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "100% offline, open-source live wallpaper built with Kotlin, Jetpack Compose, Android WallpaperService, and procedural OpenGL ES 3.0 GLSL shaders (with ES 2.0 fallback).\n\nNo accounts. No ads. No internet permission. No analytics or telemetry.",
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider(color = NexusColors.Border)
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Open Source Libraries",
                    color = NexusColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "• AndroidX Core KTX, Lifecycle, Activity Compose, ExifInterface\n  Apache License 2.0\n• Jetpack Compose & Material 3\n  Apache License 2.0\n• TensorFlow Lite Runtime (org.tensorflow:tensorflow-lite)\n  Apache License 2.0 — offline on-device depth inference\n• Kotlin Standard Library\n  Apache License 2.0\n• JUnit 4 (Unit Tests)\n  Eclipse Public License 1.0",
                    fontSize = 12.sp,
                    lineHeight = 18.sp
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Architectural & Model References",
                    color = NexusColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "• MiDaS v2.1 Small (Intel ISL — MIT License; optional local .tflite import supported offline)\n• Android WallpaperService & Platform Samples (Apache 2.0)\n• markusfisch/ShaderEditor (MIT License — lifecycle & sensor reference only; no source copied)\n• Paul-Hi/Tiles (conceptual OpenGL ES reference; no source copied)",
                    fontSize = 12.sp,
                    lineHeight = 18.sp
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = "CLOSE",
                    color = NexusColors.CrimsonBright,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    )
}
