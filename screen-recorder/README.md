# Ibrahim Screen Recorder

A device-focused Android screen recorder based on [OpenRecorder](https://github.com/NoneBaiano/OpenRecorder).

## Initial profile

- Full-device Android capture through MediaProjection.
- Direct MP4 output through Android MediaCodec and MediaMuxer.
- Hardware HEVC (H.265) by default on the target OPPO Reno 8 Z; H.264 remains selectable.
- VBR is enabled only when the chosen encoder advertises support.
- Low-rate choices: automatic, 500 kbps, 750 kbps, 1 Mbps, 1.5 Mbps, 2 Mbps, and upstream higher-rate presets.
- Initial default: 1080p-class, 30 fps, HEVC, automatic bitrate, 64 kbps AAC.
- Arabic app name and low-bitrate labels.
- No post-recording re-encode.

## Validation requirement

The automatic profile is an initial test target, not a guarantee of a specific file size or visually lossless output. Results vary with screen movement, detail, audio, and the device encoder. Validate still-screen-with-speech, normal scrolling, and fast-motion recordings on the OPPO Reno 8 Z before treating the profile as final.

The supplied device codec inventory reports AV1 encoding as software-only and limited to 720×720. This build therefore uses the device's hardware HEVC encoder for the first full-resolution test.

## Upstream and license

Built from OpenRecorder commit `a88f3dbeeb07a3e30b93c6898ad61182c19799c0`. OpenRecorder is licensed under GPL-3.0. The upstream LICENSE, NOTICE, and third-party attributions remain in the built source tree. This repository stores the reproducible patch script and CI build workflow rather than duplicating upstream code.

## Build

GitHub Actions clones the pinned upstream revision, applies `apply-ibrahim-patches.py`, runs Android unit tests, builds the debug APK, and publishes the APK as a workflow artifact and GitHub Release asset.
