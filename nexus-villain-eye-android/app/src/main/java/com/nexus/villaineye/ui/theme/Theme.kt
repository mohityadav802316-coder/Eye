package com.nexus.villaineye.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object NexusColors {
    val Black = Color(0xFF000000)
    val Obsidian = Color(0xFF09090B)
    val Surface = Color(0xFF101014)
    val SurfaceRaised = Color(0xFF16161C)
    val Border = Color(0xFF23232B)
    val BorderCrimson = Color(0xFF4A1016)
    val Crimson = Color(0xFFE50914)
    val CrimsonBright = Color(0xFFFF2433)
    val CrimsonDim = Color(0xFF5A090F)
    val TextPrimary = Color(0xFFECECF0)
    val TextSecondary = Color(0xFF8E8E99)
    val TextTertiary = Color(0xFF5E5E68)
}

private val NexusColorScheme = darkColorScheme(
    primary = NexusColors.Crimson,
    onPrimary = Color.White,
    primaryContainer = NexusColors.CrimsonDim,
    onPrimaryContainer = NexusColors.TextPrimary,
    secondary = NexusColors.CrimsonBright,
    onSecondary = Color.White,
    background = NexusColors.Black,
    onBackground = NexusColors.TextPrimary,
    surface = NexusColors.Obsidian,
    onSurface = NexusColors.TextPrimary,
    surfaceVariant = NexusColors.SurfaceRaised,
    onSurfaceVariant = NexusColors.TextSecondary,
    outline = NexusColors.Border
)

@Composable
fun NexusTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = NexusColorScheme,
        content = content
    )
}
