# Gully Cricket Pro — Android
Independent Android app for [gc-be](https://github.com/YeragorlaChandrababu/gc-be).
Kotlin, Jetpack Compose, Material 3, Room, REST and WebSockets.
Java 17, Android SDK 36, Gradle 8.11.1. Build with gradle :app:assembleDebug.
See ROADMAP.md. Build with -PGC_API_URL=https://your-server.example (HTTPS origin, no path). No default server is assumed. TLS certificate must be trusted by Android. Never embed secrets in build configuration.

## Android test installation

Download GullyCricket-Test from a successful main Android CI run. Extract the ZIP and install GullyCricket-Test.apk on Android 8.0 or later. The test package uses com.gullycricket.app.testing. Hosted CI runners generate temporary debug signing keys, so a later APK may require a fresh installation. Synchronize pending deliveries before removing an installation. This build is for private testing only.

If no GC_API_URL was supplied, connect to your private network and enter your trusted HTTPS origin on first launch. The setup checks the public matches endpoint before saving it locally. The origin is fixed for this installation to keep credentials and scoring data isolated. Registration requires backend verification mail. A blank public list is valid when no matches have been published.

See [Google Play launch checklist](docs/PLAY_RELEASE.md) for the first release, signing and test evidence.

## Cloud Android development

Run the Android emulator in a private GitHub Codespace, build and install the test APK, capture screenshots and run instrumented tests. See [Cloud Android development](docs/CLOUD_ANDROID.md) for setup, commands and billing limits.
