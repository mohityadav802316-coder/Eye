# NEXUS — Villain Eye 3D Live Wallpaper

A free, open-source, 100% offline native Android Live Wallpaper built with **Kotlin**, **Android WallpaperService**, **OpenGL ES 3.0** (with automatic **ES 2.0** fallback), **procedural 3D GLSL shaders**, **Android Rotation Vector sensors**, and **Jetpack Compose**.

- **Dual Live Wallpaper Modes:**
  1. **Villain Eye 3D:** Pure AMOLED black (`#000000`), real 3D ray–sphere eyeball geometry, corneal refraction parallax, glowing deep-red iris fibers, octagonal pupil, dark metallic eyelids, subtle smoke, and minimal AI HUD.
  2. **AI 2D → 3D Photo Converter:** Pick any gallery photo (zero storage permissions via Android Photo Picker), generate a depth map offline (MiDaS v2.1 Small `.tflite` AI model + built-in multi-cue computer-vision fallback), separate foreground & background layers with disocclusion background inpainting, inspect 3D View / Depth Map / Layers / Original live, adjust 3D intensity, motion sensitivity, animation speed, foreground separation, cinematic lighting, depth-based motion, optional subtle eye animations, and keep the original image unchanged as an option.
- **No paid APIs, no subscriptions, zero internet permission, zero ads, zero accounts, zero analytics.**

> **Android Compatibility:** Android 9.0 (API 28) and above. Aspect-fill UV scaling and quality presets are tuned specifically for mid-range pOLED displays such as the **Moto G85 (1080 × 2400, 20:9)**.

---

## Honest Notes & Limitations

- **APK compilation environment:** This repository contains the complete Android Studio source code and automated GitHub Actions CI workflow. If generated inside a web container without JDK/Android SDK, compile the actual installable APK via **GitHub Actions** (steps below) or **Android Studio**.
- **Gradle wrapper binary:** `gradle/wrapper/gradle-wrapper.jar` is not committed as a raw binary. GitHub Actions automatically uses pinned **Gradle 8.9** via `gradle/actions/setup-gradle@v6`, and you can generate the local wrapper jar once by running `gradle wrapper --gradle-version 8.9` (or opening in Android Studio).
- **Unsigned vs. Signed Release APKs:** By default, GitHub Actions produces an immediately installable **`nexus-villain-eye-3d-debug.apk`** and an unsigned **`nexus-villain-eye-3d-release-unsigned.apk`**. To publish a signed release APK in CI, add your keystore secrets (`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`) in GitHub repository settings.
- **Lock Screen support:** Setting a live wallpaper on the Lock Screen depends on Android OEM software support (many launchers allow **Home Screen and Lock Screen** from the system preview dialog, while some ROMs restrict live wallpapers to Home Screen only).
- **Battery & performance:** Continuous 3D live wallpapers consume GPU power while visible on screen. This app minimizes impact by pausing completely when hidden, clamping FPS (`24 / 40 / 60`), lowering detail under Battery Saver, and turning outer AMOLED pixels completely off (`#000000`). It does not claim zero battery usage.

---

## 1. How to Open the Project

1. Install **Android Studio** (Ladybug or newer recommended) with **JDK 17** and **Android SDK 35**.
2. Extract or clone this repository into a local folder.
3. In Android Studio, click **Open** and select the project root directory (containing `settings.gradle.kts`).
4. Wait for Gradle Sync to finish downloading AndroidX, Compose, and Material 3 dependencies.
5. *(Optional)* Generate `gradle/wrapper/gradle-wrapper.jar` via Android Studio Terminal:
   ```bash
   gradle wrapper --gradle-version 8.9
   ```

---

## 2. How to Build Locally

With JDK 17 and Android SDK configured (`ANDROID_HOME` set):

```bash
# Run unit tests
./gradlew testDebugUnitTest

# Run Android Lint checks
./gradlew lintDebug

# Build installable Debug APK
./gradlew assembleDebug

# Build Release APK (unsigned unless KEYSTORE_* env vars are set)
./gradlew assembleRelease
```

If `gradle-wrapper.jar` is not generated yet, replace `./gradlew` with `gradle` (Gradle 8.9).

**APK output paths:**
- Debug APK: `app/build/outputs/apk/debug/app-debug.apk`
- Release APK: `app/build/outputs/apk/release/app-release-unsigned.apk` (or `app-release.apk` when signing env vars are set)

---

## 3. How to Upload to GitHub

1. Sign in to GitHub and create a **new empty repository** (e.g. `nexus-villain-eye-3d`). Do **not** initialize with README or license if uploading these files directly.
2. Push this project directory as the root of your repository:
   ```bash
   git init -b main
   git add .
   git commit -m "Initial commit: NEXUS Villain Eye 3D Live Wallpaper"
   git remote add origin https://github.com/<your-username>/nexus-villain-eye-3d.git
   git push -u origin main
   ```

*(Alternatively, on GitHub you can use **Add file → Upload files**, ensuring the hidden `.github/workflows/android-build.yml` directory is included via Git CLI or GitHub Desktop.)*

---

## 4. How to Enable GitHub Actions

1. Open your repository on GitHub.
2. Go to the **Actions** tab.
3. If prompted, click **I understand my workflows, go ahead and enable them**.
4. Ensure **Settings → Actions → General → Workflow permissions** is set to **Read and write permissions** (required so version tags can automatically publish GitHub Releases).

---

## 5. How to Run a Manual Build

Every push to `main` triggers the build automatically. To run it manually:

1. Open the **Actions** tab in your GitHub repository.
2. Select **Android CI & APK Release** in the left sidebar.
3. Click **Run workflow**, keep branch `main`, and click **Run workflow**.

To create an official **GitHub Release** with attached APKs:

```bash
git tag v1.0.0
git push origin v1.0.0
```

---

## 6. How to Download the Generated APK

- **From a workflow run:** Open **Actions → latest green run → Artifacts → `nexus-villain-eye-3d-apks`** and unzip to get `nexus-villain-eye-3d-debug.apk`, the release APK, and `SHA256SUMS.txt`.
- **From a tagged Release:** Open your repository's **Releases** page and download the `.apk` directly.

---

## 7. How to Install the APK on Android

1. Copy **`nexus-villain-eye-3d-debug.apk`** (or your signed release APK) to your Android phone.
2. Tap the APK file in your File Manager.
3. When prompted, allow **Install unknown apps** for your file manager/browser.
4. Tap **Install**.

*(Or via USB with `adb`: `adb install -r nexus-villain-eye-3d-debug.apk`.)*

---

## 8. How to Activate the Live Wallpaper

1. Open **NEXUS — Villain Eye 3D** from your app drawer.
2. Adjust settings while testing the interactive **Live Preview** (tilt or touch the eye, press **BLINK**).
3. Tap **APPLY WALLPAPER** to launch Android's system wallpaper preview.
4. Tap **Set wallpaper** and choose **Home screen** or **Home screen and lock screen** (if supported by your device).

You can also select it anytime from Android's system picker: **Settings → Wallpaper → Live wallpapers → NEXUS — Villain Eye 3D**.

---

## 9. How to Modify the Eye's Appearance & Animation

- **Iris color, glow intensity, sclera weave, smoke & HUD reticles:**
  Edit `app/src/main/res/raw/villain_eye_frag.glsl` (ES 3.0) and `villain_eye_es2_frag.glsl` (ES 2.0 fallback). Look for `irisOuter`, `irisMid`, `irisHot`, `irisEmber`, `computeSmoke`, `shadeEyelids`, and `computeHud`.
- **Blink timing, double-blink chance, idle saccades & pupil dilation:**
  Edit `app/src/main/java/com/nexus/villaineye/sensor/EyeAnimationEngine.kt` (`nextBlinkInterval()`, `BLINK_DURATION_SECONDS`, `BASE_PUPIL_SIZE`, `MAX_GAZE`).
- **Gyroscope sensitivity, deadzone, stillness re-centering & bounds:**
  Edit `app/src/main/java/com/nexus/villaineye/sensor/EyeMotionController.kt` (`DEADZONE_RAD`, `MAX_GAZE_BOUND`, `STILLNESS_DELAY_SEC`).
- **Quality presets & FPS limits (Moto G85 tuning):**
  Edit `app/src/main/java/com/nexus/villaineye/data/EyeSettings.kt` (`QualityPreset`).
- **Settings UI colors & layout:**
  Edit `app/src/main/java/com/nexus/villaineye/ui/theme/Theme.kt` and `SettingsScreen.kt`.

---

## 10. Optional: Enabling Full Neural AI Depth (MiDaS v2.1 Small)

The 2D → 3D Photo Converter works **completely offline out of the box** using a built-in multi-cue computer-vision depth estimator (focus/Sobel sharpness + salience + vertical/radial prior + edge-preserving bilateral smoothing). Because binary model weights are ~60 MB and not committed to Git, you can unlock full neural AI depth estimation for free in either of two ways:

1. **In-app import (recommended):** Open the **2D → 3D PHOTO** tab in the app, tap **IMPORT .TFLITE MODEL**, and pick a local MIT-licensed **`midas_v2_1_small.tflite`** file (input `[1, 256, 256, 3]` float32 RGB, output `[1, 256, 256]` float32). No internet permission is required.
2. **Bundle inside APK:** Place `midas_v2_1_small.tflite` into `app/src/main/assets/midas_v2_1_small.tflite` before building. `androidResources { noCompress += "tflite" }` is already configured so it memory-maps directly.

---

## License & Attribution

Released under the **Apache License 2.0**. See `LICENSE` and `NOTICE` for full details on architectural references (Android `WallpaperService` samples under Apache 2.0, `markusfisch/ShaderEditor` under MIT, TensorFlow Lite under Apache 2.0, and MiDaS v2.1 Small under MIT). No third-party source code was copied wholesale.
