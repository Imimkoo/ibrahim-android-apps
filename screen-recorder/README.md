# إبراهيم لتسجيل الشاشة — Ibrahim Screen Recorder Studio

An Arabic-first Android screen recorder based on [OpenRecorder](https://github.com/NoneBaiano/OpenRecorder), with English available from the in-app language selector.

## Recording experience

- Capture the full device display through Android MediaProjection.
- A floating control bar stays above other apps: pause/resume, draw, and stop.
- Drawing mode supports red/yellow/green ink, undo, clear, and close.
- Notification controls remain available if overlay permission is declined.
- Recording continues in a foreground service if the app is moved to the background.
- Recordings are listed in the app with playback, sharing, sorting, and deletion.

## Live compression pipeline

Screen frames are delivered to a hardware MediaCodec encoder through a Surface. The encoder runs asynchronously and writes compressed H.265/H.264 samples directly into MP4 through MediaMuxer. The app does not create an uncompressed screen-video file and does not wait until the end to compress the whole recording.

The asynchronous encoder output callback continues draining already-submitted frames when capture is paused. No new screen frames are added while paused. This avoids an unbounded raw-frame queue; it is preferable to recording huge files and launching a second app to compress them.

VBR is enabled only when the selected hardware encoder advertises support. VBR is not a motion detector or a guarantee of a particular file size.

## Default profile

- Hardware HEVC/H.265 where supported; H.264 remains selectable.
- 720p, 30 fps.
- 500 kbps target video bitrate.
- 64 kbps AAC audio.
- Microphone selected by default.
- Audio sources: microphone, internal playback, both as independent AAC tracks, or no audio.
- Space-saving video bitrate choices: 350 kbps (maximum saving), 500 kbps, 750 kbps, 1 Mbps, 1.5 Mbps, 2 Mbps, and higher rates.

At 350 kbps video + 64 kbps audio, the mathematical estimate is about 186 MB/hour before container overhead. The 500 kbps default is about 254 MB/hour. The actual result depends on the device encoder, screen content, motion, and audio. Very low rates can blur small text or fast movement; test before treating the estimate as guaranteed.

## Audio limitations

Microphone recording requires Android's microphone permission. Internal playback capture is subject to Android policy and the source app's capture policy; some apps block it. When both sources are selected, the app stores separate AAC tracks rather than silently mixing them into one track.

## Device target

Test target: OPPO Reno 8 Z (CPH2457), Android 14, Snapdragon 695. The available device codec inventory reports hardware H.264/H.265 encoding; AV1 encoding is software-only and limited, so it is not selected for screen recording.

## Build and validation

GitHub Actions checks the upstream unit tests, builds the debug APK, uploads a 30-day artifact, and publishes a release. CI success validates compilation and unit tests, not real-world quality, audio permissions, thermal behavior, or exact MB/hour on the target phone. Those still require a device test.

## Upstream and license

Built from OpenRecorder commit `a88f3dbeeb07a3e30b93c6898ad61182c19799c0`. OpenRecorder is GPL-3.0. Its license and attribution files are retained in the build source tree. The floating annotation controller is original project code.
