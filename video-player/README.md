# Ibrahim Player — Android / ARM64

A native Android video player built around VideoLAN LibVLC 3.7.8. The app is intentionally local-first: it has no account, ads, analytics SDK, tracking endpoint, or embedded web browser.

## Included in v1.0.0

- Media library with search, folders, video duration/size, thumbnails, and favourites.
- SAF file picker for opening one or many videos, including files outside shared-media indexing.
- LibVLC playback engine with hardware decoding when supported and software fallback.
- Queue playback with automatic next/previous and a remembered resume position for each URI.
- Transport controls, seek bar, 15-second back / 30-second forward, playback speed, aspect-ratio modes.
- Audio and subtitle track selection, external subtitle file loading, audio/subtitle delay controls.
- Optional damaged-stream tolerance mode, with decoder error-resilience and frame-skip options.
- Picture-in-picture, immersive playback, and rotation control.
- Android file-manager “Open with” support for video/*.

## Device target

The first APK is built for **arm64-v8a** and Android 6.0+ (API 23+), including the OPPO Reno 8 Z / Android 14 environment.

## Build

The GitHub Actions workflow at `.github/workflows/build-ibrahim-player.yml` builds a debug APK and publishes it as a private GitHub Release asset. The APK is named `Ibrahim-Player-1.0.0-ARM64.apk`.

## Honest playback limits

No player can reconstruct bytes that are physically missing from a file. LibVLC is used because it supports a broad set of containers, codecs and damaged-stream recovery behaviours; the optional tolerance mode may keep playable sections going by skipping some bad frames. A file with a missing essential index/header, an unsupported encryption scheme, or unrecoverable corruption may still fail or seek incorrectly. Hardware decoding is selected when compatible; the engine may use software decoding for formats the phone cannot decode in hardware.

## Privacy

No app analytics, advertising, login, cloud sync, or background data collection is included. Network permission is present solely so LibVLC can open a video URL that the user deliberately sends to the app. Local files are opened through Android MediaStore or the system file picker.

## Third-party components

See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). The LibVLC Android engine is distributed under LGPL-2.1; the application source and the exact dependency version are published in this repository.
