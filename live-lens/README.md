# Xcology Live Lens for Android

A standalone portrait-effects camera inspired by [iperov/DeepFaceLive](https://github.com/iperov/DeepFaceLive). Choose a front-facing portrait, move in front of the camera, then compare the result, save a photo, or record a silent MP4. The app targets portrait use on Android 10 and newer, including the Pixel 9 Pro.

## Use the camera

1. Open Live Lens and allow camera access. Tap **Choose portrait** and select a sharp photo showing one face. Use a neutral expression, even lighting and an unobstructed face.
2. When **Portrait ready** appears, bring your face into view. **Strength** blends from the camera image to the portrait texture. **Face shape** transfers some of the reference nose and cheek geometry. **Soft edges** controls how far blending reaches toward the center of the face.
3. Start with **Strength** at 100%, **Face shape** at 65%, and **Soft edges** near 35%. Raise **Match light** if the portrait looks pasted on. Lower it to keep the portrait closer to its original brightness. Tap **Compare** to see the live camera, then **Show effect** to switch back.
4. **Save photo** writes a JPEG to Pictures/Xcology. **Record clip** and **Stop clip** write a silent H.264 MP4 to Movies/Xcology. Switching away finalizes an active recording. Photos and clips capture the selected comparison state. The front preview and its exports are mirrored.

## Get an APK

Open the extracted project root (the folder containing `settings.gradle`) in Android Studio with JDK 17, Android SDK Platform 36, and Build Tools 35.0.0. Select the **app** configuration and press **Run** with your phone connected, or build from that folder:

```sh
./gradlew :app:assembleDebug
```

On Windows, run `gradlew.bat :app:assembleDebug`. The first build downloads the pinned Gradle distribution and dependencies. The output is `app/build/outputs/apk/debug/app-debug.apk`.

The **Android APK** workflow in `.github/workflows/android.yml` can also run in your GitHub repository. On a successful run, open **Actions → Android APK → Artifacts → Xcology-Live-Lens-Android**. Extract the APK from the downloaded artifact. In this repository the Android Studio project is in the live-lens directory.

## How the effect works

CameraX supplies the latest frame. ML Kit estimates a 468-point face mesh from a reduced copy while the renderer retains the larger camera image. The camera texture and landmarks come from the same frame. A motion-responsive filter stabilizes landmarks and resets after a tracking gap. Zero or multiple detected faces show the camera image.

The reference mesh supplies texture coordinates for an OpenGL ES renderer. Bounded shape transfer uses the eye line for scale and roll. The renderer feathers the true face outline, skips folded triangles and triangles inside eye and mouth openings, and can match cheek brightness. The strength control also varies a small sharpening pass on the imported texture. Portrait selection uses the Android document picker. The bundled AI model performs inference on-device.

The original desktop project also supports learned DFM identity models. This Android version implements photo-based texture and shape transfer. It does not load DFM or InsightFace swap models, synthesize hidden profile views, replace hair, or provide a system-wide virtual camera. A sharp front-facing reference generally works better than a profile. Recording speed follows the processed camera frames and the device encoder.

## Verification

Run `sh tests/run.sh` with a full JDK to check geometry, eye openings, outline weights, motion filtering and folded-triangle rejection. The distributed project was checked with host geometry and shader tests. Run `python3 tests/render_test.py` on Linux with Mesa EGL/GLES to repeat the shader checks. The Android emulator test runs the bundled ML model on a portrait and an empty frame, renders the result, checks face pixels against the original, and checks that the background is preserved. Run it with `./gradlew :app:connectedDebugAndroidTest` on a connected Android device or emulator. Physical camera behavior, encoder compatibility and Pixel frame rates require a device test.

The instrumentation test uses the U.S. Navy portrait of Grace Hopper, photograph NH 96919-KN, distributed with Matplotlib sample data. This fixture is packaged only in the test APK.

## Technical references

- [Original DeepFaceLive project](https://github.com/iperov/DeepFaceLive)
- [Google ML Kit face mesh on Android](https://developers.google.com/ml-kit/vision/face-mesh-detection/android)
- [Google's ML Kit Android artifact versions](https://developers.google.com/ml-kit/release-notes#latest_version_population)
- [CameraX image analysis](https://developer.android.com/media/camera/camerax/analyze)
- [Gradle wrapper distribution checksums](https://gradle.org/release-checksums/)

The Android application code and shaders were written independently for this project. The distribution includes Gradle's standard wrapper from v8.11.1. ML Kit and CameraX are resolved from Google's Maven repository at build time.
