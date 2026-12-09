# Third-party notices

## mpv-android

- Upstream: https://github.com/mpv-android/mpv-android
- Pinned source tag: `2026-09-17`
- License: MIT
- The upstream application source, native build scripts, notices and licenses are retained in the upstream repository.

## libmpv / mpv

- Upstream: https://github.com/mpv-player/mpv
- License: GPL-2.0-or-later (see the exact license and build notices for the pinned upstream build).

## FFmpeg and codec components

The matching native libraries are taken from the upstream mpv-android 2026-09-17 release and are not modified by this app customization. Their licenses depend on each configured component and build option. Consult the exact upstream build metadata and included notices:
https://github.com/mpv-android/mpv-android/releases/tag/2026-09-17

## Android libraries

AndroidX and Material Components are distributed under the Apache License 2.0:
https://www.apache.org/licenses/LICENSE-2.0

The app's home screen branding, Arabic strings, theme colors and Android application ID are Ibrahim customizations. The upstream package namespace used by the JNI bridge is retained to preserve native compatibility.

## Browser and script engine

- GeckoView: https://github.com/mozilla/geckoview — Mozilla Public License 2.0 (MPL-2.0).
- Rhino JavaScript engine: https://github.com/mozilla/rhino — Mozilla Public License 2.0 (MPL-2.0).

## Site media extraction and downloads

- youtubedl-android / yt-dlp wrapper: https://github.com/yausername/youtubedl-android — GPL-3.0.
- The embedded FFmpeg and Aria2c packages are distributed by youtubedl-android; retain their respective upstream license and notice files.
- yt-dlp itself is GPL-3.0-or-later. Site support depends on the upstream extractor and the site's access restrictions.
