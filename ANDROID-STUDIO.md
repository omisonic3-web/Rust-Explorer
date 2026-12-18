# Rust Explorer — Android Studio source package

This branch is a source-only Android Studio project extracted from the main repository. It contains the Android app, resources, Gradle build files, tests, and Rust engine source. It does not contain GitHub Actions configuration, release APKs, or unrelated repository files.

## Open in Android Studio

1. Download this branch as ZIP: https://github.com/omisonic3-web/Rust-Explorer/archive/refs/heads/android-studio-source.zip
2. Extract the ZIP.
3. In Android Studio choose **Open** and select the extracted project root (the folder containing `settings.gradle.kts`).
4. Use **JDK 17**, **Android SDK Platform 35**, and **Android Build Tools 35.0.0**.
5. The project uses **Gradle 8.9**. This source package does not include the Gradle wrapper, so configure Android Studio to use a local Gradle 8.9 installation (Settings → Build, Execution, Deployment → Build Tools → Gradle).

## Build the app

From the project root, run:

```bash
gradle --no-daemon testDebugUnitTest
gradle --no-daemon assembleDebug
```

The APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.

## Include the native Rust engine

The Kotlin app can compile without prebuilt Rust libraries, but the Rust acceleration engine is only packaged when its Android libraries have been built first. For the complete native build install Rust 1.85+, Android NDK 27.2.12479018, the Android Rust targets (`aarch64-linux-android`, `armv7-linux-androideabi`, `x86_64-linux-android`) and `cargo-ndk`. Then run:

```bash
cd core
cargo test --release
bash build-android.sh
cd ..
gradle --no-daemon assembleDebug
```

This produces native libraries for ARM64, ARMv7 and x86_64.

## Project settings

- Application ID: `com.rusty.filexplorer`
- Namespace: `com.example.filexplorer`
- Minimum Android: API 30
- Compile / target SDK: 35
- Java / Kotlin target: 17

The source corresponds to commit `d90b4b7bde0d3369afdfaeda4d50e65fb9320504` from branch `feature/media-ui-accessibility`.
