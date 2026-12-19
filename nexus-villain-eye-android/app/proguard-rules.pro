# Preserve WallpaperService and OpenGL renderer classes
-keep public class com.nexus.villaineye.wallpaper.NexusWallpaperService { *; }
-keep public class com.nexus.villaineye.wallpaper.NexusWallpaperService$* { *; }
-keep public class com.nexus.villaineye.ui.PreviewActivity { *; }
-keep public class com.nexus.villaineye.MainActivity { *; }
-keep class com.nexus.villaineye.gl.** { *; }
-keep class com.nexus.villaineye.depth.** { *; }
-keep class com.nexus.villaineye.data.EyeSettings { *; }
-keep class com.nexus.villaineye.data.QualityPreset { *; }
-keep class com.nexus.villaineye.data.WallpaperMode { *; }

# Keep enum values for SharedPreferences serialization
-keepclassmembers enum com.nexus.villaineye.data.QualityPreset {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keepclassmembers enum com.nexus.villaineye.data.WallpaperMode {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Preserve TensorFlow Lite JNI runtime
-keep class org.tensorflow.lite.** { *; }
-dontwarn org.tensorflow.lite.gpu.**

# Remove debug logs in release builds
-assumenosideeffects class android.util.Log {
    public static int d(...);
    public static int v(...);
}
