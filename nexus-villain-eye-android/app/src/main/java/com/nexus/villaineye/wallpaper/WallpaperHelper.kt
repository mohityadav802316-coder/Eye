package com.nexus.villaineye.wallpaper

import android.app.WallpaperManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent

/**
 * Safely launches the Android system Live Wallpaper picker focused directly
 * on NEXUS — Villain Eye 3D. Falls back to the general chooser if a vendor
 * launcher does not support ACTION_CHANGE_LIVE_WALLPAPER.
 *
 * Note: Android allows setting Home Screen (and Lock Screen on supported ROMs)
 * directly inside the system preview screen launched by this intent.
 */
object WallpaperHelper {

    fun openWallpaperPicker(context: Context): Boolean {
        val component = ComponentName(context, NexusWallpaperService::class.java)

        val directIntent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
            putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, component)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (tryStart(context, directIntent)) return true

        val chooserIntent = Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return tryStart(context, chooserIntent)
    }

    private fun tryStart(context: Context, intent: Intent): Boolean {
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }
}
