# Ibrahim Screen Recorder

Arabic-first Android screen recorder based on [OpenRecorder](https://github.com/NoneBaiano/OpenRecorder), with English available from the in-app language selector.

## Recording defaults

- Full-device screen capture through Android MediaProjection.
- Video is encoded during recording with Android MediaCodec and written directly to MP4 with MediaMuxer; there is no second compression pass after recording.
- Hardware HEVC/H.265 is the default on the target OPPO Reno 8 Z; H.264 remains selectable.
- Default profile: 720p, 30 fps, 500 kbps target video bitrate, and 64 kbps AAC audio.
- Audio source choices: microphone, internal device playback, both mixed together, or no audio. Microphone is selected on first launch.
- Existing installations that were silently set to "No audio" by the first build are migrated once to microphone; a deliberate later choice of "No audio" is preserved.
- VBR is enabled only when the selected encoder advertises support.
- Video bitrate choices include 500/750 kbps, 1/1.5/2 Mbps, and higher rates.

At the default target rates, 500 kbps video plus 64 kbps audio corresponds to approximately 254 MB per hour before MP4/container overhead. This is a rate target, not a guaranteed file size: hardware encoders may differ, and complex or fast-moving screens can require more bits or show reduced detail at low rates.

The "Auto" bitrate option is resolution/frame-rate based; it does not detect motion or dynamically switch presets. VBR lets a compatible encoder vary its allocation, but does not guarantee intelligent motion-aware quality changes.

## Audio notes

Internal audio capture uses Android playback-capture APIs. It depends on the other app allowing its audio to be captured; some streaming, calling, banking, and protected-content apps block it. Microphone recording requires the Android microphone permission.

## Validation

This is a new low-space starting profile, not yet verified on the target phone by a user recording. Validate a still screen with speech, ordinary scrolling, and fast movement on the OPPO Reno 8 Z. Compare actual MB/hour and inspect text clarity before settling on a higher or lower bitrate.

The supplied device codec inventory reports AV1 encoding as software-only and limited to 720×720, so the default full-device recording path uses hardware HEVC instead.

## Upstream and license

Built from OpenRecorder commit `a88f3dbeeb07a3e30b93c6898ad61182c19799c0`. OpenRecorder is licensed under GPL-3.0. The upstream LICENSE, NOTICE, and third-party attributions remain in the built source tree. This repository stores the reproducible patch script, Arabic resources, and CI build workflow rather than duplicating upstream code.

## Build

GitHub Actions clones the pinned upstream revision, applies `apply-ibrahim-patches.py`, runs Android unit tests, builds the debug APK, and publishes the APK as a GitHub Release asset.
