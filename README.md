# Live Translate v3 (Android / Kotlin / Jetpack Compose)

Floating real-time screen translation overlay with:
- Primary `AccessibilityService` leaf-node extraction (excluding own app & SystemUI)
- Reliable on-demand `MediaProjection` + ML Kit OCR fallback (arms frame capture before hiding overlay, caches latest clean frame for static screens, and triggers an initial scan on start)
- 100% opaque rounded background pills with auto-sizing text
- ML Kit on-device translation with model-download indicator, LRU cache, and `TextNoiseFilter`

## Build APK via GitHub Actions
1. Unzip `live-translate-android-v3.zip` and replace the files in your GitHub repository (keeping `.github/`, `gradle/`, `app/`, `settings.gradle.kts`, and `build.gradle.kts` at the root).
2. Open the **Actions** tab and run **Build Live Translate APK**.
3. Download the `live-translate-debug-apk` artifact, extract `app-debug.apk`, and install it on your Android device.
