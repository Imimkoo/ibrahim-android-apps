# Ibrahim VK customization layer

This directory is the maintained customization layer for the VK Android Morphe bundle.

## Base

- Upstream project: https://github.com/PerfLite/VK-Zen
- Upstream release/tag: v1.2.4
- Recommended target APK: VK 8.195
- The upstream project already provides VK feed/video/clips ad filters, a video-resolution preference, and VK Zen settings.

## Planned additions

1. Ibrahim video panel with independent target-buffer, resume-buffer, and optional stability-period settings.
2. Data-saving stream selection: prefer AV1, then VP9, then AVC only when the selected stream is actually available and decodable; compare bitrate and resolution instead of assuming a codec name always saves data.
3. Search improvements for public, age-appropriate material that the signed-in adult account is permitted to access.
4. Video-specific related results, using the current video's metadata and only results returned by VK or public search sources.

No planned item is marked complete until its patch is implemented and tested against VK 8.195. The build workflow currently checks that the untouched upstream v1.2.4 bundle can be reproduced.
