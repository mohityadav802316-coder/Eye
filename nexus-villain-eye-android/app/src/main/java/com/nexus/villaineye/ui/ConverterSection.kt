package com.nexus.villaineye.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.nexus.villaineye.data.EyeSettings
import com.nexus.villaineye.data.SettingsRepository
import com.nexus.villaineye.data.WallpaperMode
import com.nexus.villaineye.depth.DepthEngine
import com.nexus.villaineye.depth.PhotoAssetStore
import com.nexus.villaineye.gl.NexusGLSurfaceView
import com.nexus.villaineye.ui.components.ControlGroup
import com.nexus.villaineye.ui.components.GroupDivider
import com.nexus.villaineye.ui.components.LabeledSliderRow
import com.nexus.villaineye.ui.components.QualitySelectorRow
import com.nexus.villaineye.ui.components.SectionHeader
import com.nexus.villaineye.ui.components.SensitivitySliderRow
import com.nexus.villaineye.ui.components.ToggleControlRow
import com.nexus.villaineye.ui.theme.NexusColors
import com.nexus.villaineye.wallpaper.WallpaperHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * AI 2D-to-3D Live Wallpaper Converter tab.
 *
 * Lets users pick any gallery image (zero storage permissions via Android Photo Picker),
 * generate a real depth map + separated foreground/background layers completely offline,
 * optionally import a free MIT-licensed MiDaS v2.1 Small .tflite model, preview all
 * layers interactively with tilt/touch, tune 3D intensity & lighting, and set directly
 * as the native Android Live Wallpaper.
 */
@Composable
fun ConverterSection(
    settings: EyeSettings,
    repository: SettingsRepository,
    glSurfaceView: NexusGLSurfaceView,
    snackbarHostState: SnackbarHostState
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember(context) { PhotoAssetStore(context) }
    val depthEngine = remember(context, store) { DepthEngine(context, store) }

    var isProcessing by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("") }
    var previewTab by remember { mutableIntStateOf(0) } // 0=3D, 1=Depth, 2=Mask, 3=Original
    var hasLocalModel by remember { mutableStateOf(store.hasImportedModel() || store.hasBundledModel()) }

    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        isProcessing = true
        statusText = "Decoding photo & running depth estimation…"
        scope.launch {
            val result = withContext(Dispatchers.Default) {
                val bitmap = store.importPhotoFromUri(uri) ?: return@withContext null
                val pipeline = depthEngine.processImage(bitmap)
                bitmap.recycle()
                pipeline.depthBitmap.recycle()
                pipeline.maskBitmap.recycle()
                pipeline.backgroundBitmap.recycle()
                pipeline.engineLabel to pipeline.recommendedThreshold
            }
            isProcessing = false
            statusText = ""
            if (result != null) {
                repository.markPhotoAssetsReady(result.first, result.second)
                repository.setMode(WallpaperMode.PHOTO_3D_PARALLAX)
                previewTab = 0
                glSurfaceView.setPhotoPreviewMode(0)
                snackbarHostState.showSnackbar("3D depth map & layers ready (${result.first}).")
            } else {
                snackbarHostState.showSnackbar("Could not read selected image.")
            }
        }
    }

    val modelPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        isProcessing = true
        statusText = "Importing offline .tflite depth model…"
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                store.importTfliteModel(uri)
            }
            hasLocalModel = store.hasImportedModel() || store.hasBundledModel()
            if (ok && store.hasCompleteAssets()) {
                statusText = "Recomputing AI depth with MiDaS…"
                val recomputed = withContext(Dispatchers.Default) {
                    val work = store.loadWorkingBitmap() ?: return@withContext null
                    val res = depthEngine.processImage(work)
                    work.recycle()
                    res.depthBitmap.recycle()
                    res.maskBitmap.recycle()
                    res.backgroundBitmap.recycle()
                    res.engineLabel to res.recommendedThreshold
                }
                if (recomputed != null) {
                    repository.markPhotoAssetsReady(recomputed.first, recomputed.second)
                }
            }
            isProcessing = false
            statusText = ""
            snackbarHostState.showSnackbar(
                if (ok) "Offline MiDaS .tflite model imported successfully."
                else "Invalid model file. Select a valid MiDaS .tflite model."
            )
        }
    }

    // Interactive Layered 3D Preview Card
    Surface(
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, NexusColors.BorderCrimson),
        color = NexusColors.Black,
        modifier = Modifier
            .fillMaxWidth()
            .height(310.dp)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (settings.photoHasAssets) {
                AndroidView(
                    factory = {
                        (glSurfaceView.parent as? android.view.ViewGroup)?.removeView(glSurfaceView)
                        glSurfaceView
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(18.dp))
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "AI 2D → 3D DEPTH ENGINE",
                        color = NexusColors.CrimsonBright,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.6.sp
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Pick any photo from your phone gallery to generate a depth map, separate foreground & background layers, and render real layered 3D parallax.",
                        color = NexusColors.TextSecondary,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(
                        onClick = {
                            imagePickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = NexusColors.Crimson),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = "UPLOAD PHOTO",
                            color = Color.White,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            if (isProcessing) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(NexusColors.Black.copy(alpha = 0.82f)),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        CircularProgressIndicator(
                            color = NexusColors.CrimsonBright,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = statusText.ifEmpty { "Processing…" },
                            color = NexusColors.TextPrimary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }
    }

    // Layer inspection view tabs (3D / Depth / Mask / Original)
    if (settings.photoHasAssets) {
        Spacer(modifier = Modifier.height(10.dp))
        val tabs = listOf("3D VIEW", "DEPTH MAP", "LAYERS", "ORIGINAL")
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(NexusColors.Surface)
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            tabs.forEachIndexed { idx, label ->
                val selected = previewTab == idx
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(7.dp))
                        .background(if (selected) NexusColors.Crimson else Color.Transparent)
                        .clickable {
                            previewTab = idx
                            glSurfaceView.setPhotoPreviewMode(idx)
                        }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        color = if (selected) Color.White else NexusColors.TextSecondary,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.4.sp
                    )
                }
            }
        }
    }

    Spacer(modifier = Modifier.height(12.dp))

    // Primary Upload + Set Live Wallpaper actions
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        OutlinedButton(
            onClick = {
                imagePickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            },
            enabled = !isProcessing,
            border = BorderStroke(1.dp, NexusColors.BorderCrimson),
            shape = RoundedCornerShape(12.dp),
            contentPadding = PaddingValues(vertical = 14.dp),
            modifier = Modifier.weight(1f)
        ) {
            Text(
                text = if (settings.photoHasAssets) "CHANGE PHOTO" else "UPLOAD PHOTO",
                color = NexusColors.TextPrimary,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                fontSize = 11.sp
            )
        }

        Button(
            onClick = {
                if (settings.photoHasAssets) {
                    repository.setMode(WallpaperMode.PHOTO_3D_PARALLAX)
                }
                val ok = WallpaperHelper.openWallpaperPicker(context)
                if (!ok) {
                    scope.launch {
                        snackbarHostState.showSnackbar("Unable to open system wallpaper picker on this device.")
                    }
                }
            },
            enabled = settings.photoHasAssets && !isProcessing,
            colors = ButtonDefaults.buttonColors(
                containerColor = NexusColors.Crimson,
                disabledContainerColor = NexusColors.SurfaceRaised
            ),
            shape = RoundedCornerShape(12.dp),
            contentPadding = PaddingValues(vertical = 14.dp),
            modifier = Modifier.weight(1.35f)
        ) {
            Text(
                text = "SET AS LIVE WALLPAPER",
                color = if (settings.photoHasAssets) Color.White else NexusColors.TextTertiary,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                letterSpacing = 0.6.sp
            )
        }
    }

    if (settings.photoHasAssets) {
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedButton(
            onClick = {
                repository.setMode(WallpaperMode.PHOTO_3D_PARALLAX)
                context.startActivity(Intent(context, PreviewActivity::class.java))
            },
            border = BorderStroke(1.dp, NexusColors.Border),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "FULLSCREEN INTERACTIVE PREVIEW",
                color = NexusColors.TextSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }

    // Active AI Depth Engine Status & Local Model Importer
    SectionHeader("On-Device Depth Engine")
    ControlGroup {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Text(
                text = settings.photoEngineLabel,
                color = NexusColors.TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = if (hasLocalModel) {
                    "Offline MiDaS v2.1 Small .tflite model installed. No paid API or internet used."
                } else {
                    "Built-in multi-cue computer-vision depth active. Import a free MIT-licensed MiDaS v2.1 Small .tflite model for full neural depth."
                },
                color = NexusColors.TextSecondary,
                fontSize = 12.sp,
                lineHeight = 16.sp
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = { modelPickerLauncher.launch(arrayOf("*/*")) },
                    enabled = !isProcessing,
                    border = BorderStroke(1.dp, NexusColors.BorderCrimson),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = if (hasLocalModel) "REPLACE .TFLITE" else "IMPORT .TFLITE MODEL",
                        color = NexusColors.CrimsonBright,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (settings.photoHasAssets) {
                    OutlinedButton(
                        onClick = {
                            isProcessing = true
                            statusText = "Regenerating depth map & layers…"
                            scope.launch {
                                val res = withContext(Dispatchers.Default) {
                                    val work = store.loadWorkingBitmap() ?: return@withContext null
                                    val out = depthEngine.processImage(work)
                                    work.recycle()
                                    out.depthBitmap.recycle()
                                    out.maskBitmap.recycle()
                                    out.backgroundBitmap.recycle()
                                    out.engineLabel to out.recommendedThreshold
                                }
                                isProcessing = false
                                statusText = ""
                                if (res != null) {
                                    repository.markPhotoAssetsReady(res.first, res.second)
                                    snackbarHostState.showSnackbar("Depth map & layers rebuilt.")
                                }
                            }
                        },
                        enabled = !isProcessing,
                        border = BorderStroke(1.dp, NexusColors.Border),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = "REBUILD",
                            color = NexusColors.TextSecondary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp
                        )
                    }
                }
            }
        }
    }

    // 3D Depth & Motion Controls
    SectionHeader("3D Depth & Motion")
    ControlGroup {
        ToggleControlRow(
            title = "Keep Original Unchanged",
            subtitle = "Display unmodified uploaded image without warp, lighting, or animation",
            checked = settings.photoKeepOriginal,
            onCheckedChange = repository::setPhotoKeepOriginal
        )
        GroupDivider()
        LabeledSliderRow(
            title = "3D Parallax Intensity",
            valueText = "${(settings.photoParallaxIntensity * 100f).roundToInt()}%",
            value = settings.photoParallaxIntensity,
            enabled = !settings.photoKeepOriginal,
            valueRange = EyeSettings.MIN_PARALLAX..EyeSettings.MAX_PARALLAX,
            onValueChange = repository::setPhotoParallaxIntensity
        )
        GroupDivider()
        SensitivitySliderRow(
            value = settings.motionSensitivity,
            enabled = settings.gyroscopeEnabled && !settings.photoKeepOriginal,
            valueRange = EyeSettings.MIN_SENSITIVITY..EyeSettings.MAX_SENSITIVITY,
            onValueChange = repository::setMotionSensitivity
        )
        GroupDivider()
        LabeledSliderRow(
            title = "Animation Speed",
            valueText = String.format(java.util.Locale.US, "%.1fx", settings.photoAnimationSpeed),
            value = settings.photoAnimationSpeed,
            enabled = !settings.photoKeepOriginal && settings.animationEnabled,
            valueRange = EyeSettings.MIN_ANIM_SPEED..EyeSettings.MAX_ANIM_SPEED,
            onValueChange = repository::setPhotoAnimationSpeed
        )
        GroupDivider()
        LabeledSliderRow(
            title = "Foreground Separation",
            valueText = "${(settings.photoForegroundThreshold * 100f).roundToInt()}%",
            value = settings.photoForegroundThreshold,
            enabled = settings.photoHasAssets && !isProcessing,
            valueRange = EyeSettings.MIN_FG_THRESHOLD..EyeSettings.MAX_FG_THRESHOLD,
            onValueChange = repository::setPhotoForegroundThreshold,
            onValueChangeFinished = {
                if (!settings.photoHasAssets || isProcessing) return@LabeledSliderRow
                isProcessing = true
                statusText = "Separating foreground & background…"
                val split = repository.current.photoForegroundThreshold
                scope.launch {
                    val ok = withContext(Dispatchers.Default) {
                        depthEngine.updateLayerSplit(split)
                    }
                    isProcessing = false
                    statusText = ""
                    if (ok) {
                        repository.bumpPhotoAssetVersion()
                    }
                }
            }
        )
    }

    // Optional Cinematic Effects
    SectionHeader("Optional Cinematic Effects")
    ControlGroup {
        ToggleControlRow(
            title = "Cinematic Lighting",
            subtitle = "Normal-mapped rim & key highlights computed from real depth map",
            checked = settings.photoCinematicLighting,
            onCheckedChange = repository::setPhotoCinematicLighting
        )
        GroupDivider()
        ToggleControlRow(
            title = "Depth-Based Motion",
            subtitle = "Subtle breathing camera drift scaling near vs. far planes",
            checked = settings.photoDepthMotion,
            onCheckedChange = repository::setPhotoDepthMotion
        )
        GroupDivider()
        ToggleControlRow(
            title = "Subtle Eye Animations",
            subtitle = "Gentle focal crimson glint and soft atmospheric blink vignette",
            checked = settings.photoSubtleEyeAnim,
            onCheckedChange = repository::setPhotoSubtleEyeAnim
        )
    }

    // Performance & Cleanup
    SectionHeader("Display & Battery")
    ControlGroup {
        QualitySelectorRow(
            selected = settings.quality,
            onSelect = repository::setQuality
        )
        if (settings.photoHasAssets) {
            GroupDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        store.clearAllPhotos()
                        repository.clearPhotoAssetsState()
                        previewTab = 0
                        glSurfaceView.setPhotoPreviewMode(0)
                        scope.launch {
                            snackbarHostState.showSnackbar("Uploaded photo & generated layers cleared.")
                        }
                    }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Clear Uploaded Photo",
                    color = NexusColors.CrimsonBright,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = "DELETE",
                    color = NexusColors.TextTertiary,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
    }
}
