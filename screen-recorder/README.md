# Ibrahim Screen Recorder

Android-native full-screen recorder based on the MIT-licensed [Captord](https://github.com/Drenzzz/Captord) project, pinned to commit `2052189c92cdc86c7fc421127f7429ccae493f72`.

## Device profile

The supplied OPPO codec report shows a Qualcomm hardware H.264 encoder (`c2.qti.avc.encoder`) supporting 1080p at 60 FPS and VBR. The same report lists HEVC and AV1 encoders as software-only and too limited for full-resolution 1080p capture. Ibrahim Recorder therefore starts with hardware H.264, 30 FPS, VBR, and a 650 kbps target video bitrate. AAC microphone audio defaults to 64 kbps mono.

The app's settings allow video bitrate adjustment from 250 kbps to 5 Mbps in 50 kbps increments. The displayed MB/hour figure is a bitrate-based estimate, not a guarantee: VBR output varies with content and encoder behavior.

## Build

GitHub Actions clones the pinned upstream source, applies `patch_captord.py`, and builds a debug APK. The APK is published as both a workflow artifact and a GitHub Release asset.

## Validation still required

The first APK must be tested on the actual OPPO device for:
- selection of `c2.qti.avc.encoder`;
- audio/video synchronization;
- file integrity and playback;
- size and visual quality for static screens, scrolling, and fast motion.

The 650 kbps target is an initial experiment, not a measured promise. The earlier post-compressed 280 MB / 90-minute recording is a comparison baseline, not a guaranteed live-recording result.

## Upstream

Captord is MIT-licensed. Upstream source and license notices remain available in the linked repository. This repository stores the reproducible customization rather than copying the entire upstream source tree.
