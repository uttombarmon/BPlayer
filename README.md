# BPlayer

[![Download BPlayer APK](https://img.shields.io/badge/Download-BPlayer%20APK-2E7D32?style=for-the-badge&logo=android&logoColor=white)](../../releases/latest/download/BPlayer.apk)

BPlayer is a native Android media player for local and network media. It uses Jetpack Compose for the interface and Media3/ExoPlayer for playback.

The release APK is stored in [`release-artifacts/BPlayer.apk`](./release-artifacts/BPlayer.apk). Publish that file as a `BPlayer.apk` asset on GitHub Releases for the download button above to work.

## App Information

- **Package:** `com.barmon.bplayer`
- **Minimum Android:** 7.0 (API 24)
- **Target Android:** API 36
- **Version:** 1.0 (`versionCode` 1)
- **Languages and UI:** Kotlin and Jetpack Compose

## Features

- Play local video and audio files from the device library
- Stream HTTP, HTTPS, RTSP, HLS, DASH, and other supported network media
- Gesture-based playback controls
- Background audio playback with media notifications
- Picture-in-Picture video playback
- Audio track and subtitle selection
- External `.srt`, `.vtt`, and `.ass` subtitle support
- Resume, search, sorting, and folder browsing
- Android MediaStore integration with scoped storage support

## Requirements

- Android Studio
- Android SDK 36
- An Android 7.0 (API 24) or newer device or emulator
- A network connection for network streams

## Run Locally

1. Open Android Studio.
2. Select **Open** and choose this project directory.
3. Allow Gradle to download dependencies and Android Studio to finish syncing the project.
4. Connect a physical device or start an Android emulator.
5. Run the `app` configuration.

No API key is required for media playback. The project includes `.env.example` as an optional template for integrations created through Google AI Studio. Do not commit secrets or real API keys.

## Project Structure

- `app/src/main/java/com/example/` - application, UI, playback, data, and domain code
- `app/src/main/res/` - Android resources
- `app/src/test/` - local unit tests
- `app/src/androidTest/` - Android instrumentation tests
- `release-artifacts/` - signed or distributable APK builds

## Contributing

Contributions, bug reports, and feature requests are welcome. Please open an issue to discuss larger changes before submitting a pull request.

When contributing:

1. Fork the repository and create a focused feature branch.
2. Make and test your changes locally.
3. Follow the existing Kotlin, Compose, and package conventions.
4. Open a pull request that explains the problem, implementation, and test coverage.

Please do not submit copyrighted media, credentials, signing keys, or private API configuration.

## License

BPlayer is licensed under the [MIT License](./LICENSE).

## Third-Party Technology and Licenses

BPlayer uses open-source Android and Kotlin libraries, including:

- AndroidX and Jetpack Compose
- Media3 / ExoPlayer
- Coil
- Kotlin Coroutines
- Android Gradle Plugin

Each dependency remains subject to its own license and terms.
