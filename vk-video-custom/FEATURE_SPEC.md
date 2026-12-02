# Ibrahim VK Video — target build and features

Target application: the red VK Video app, package `com.vk.vkvideo`.
Device target: OPPO CPH2457, Android 14, ARM64.

## Build policy
- Use the dedicated `PerfLite/morphe-patches-vk-video` patch project, not VK-Zen for the full VK social app.
- Keep the official app intact. Build a parallel clone as `com.vk.vkvideo.morphe`.
- Use a verified ARM64-capable base bundle. Reject a build if `lib/arm64-v8a` is missing.
- Current candidate: VK Video 2.0 build 57448. Upstream Morphe patches are documented against VK Video 1.168, so 2.0 must be treated as experimental until each fingerprint is verified.
- A successful Gradle task or APK signature alone does not establish that the app launches or plays video correctly.
- Never silently count a fingerprint miss as a completed feature.

## Requested changes

### 1. Ibrahim player panel and real buffer control
- Compact floating/player panel titled “إبراهيم”.
- Show actual current buffer duration, selected resolution, codec and bitrate only when available from the live player.
- Target buffer defaults to 3 seconds.
- Resume threshold defaults to 2 seconds.
- Allow both values to be edited separately.
- Optional stability period, off by default, which delays resume until buffer stays above the threshold for the selected time.
- Controls must act on the real player/load-control/data-source pipeline; a decorative overlay is not sufficient.
- Do not prefetch arbitrary future content and do not persist watched media unless replay cache is explicitly enabled.

### 2. Data-efficient codec preference
- Add Auto / AV1-first / VP9-first / AVC-first.
- Default ordering: AV1, then VP9, then AVC, subject to actual stream bitrate and decoder capability.
- Inspect the actual selected format and bitrate, and query Android MediaCodecList for decoder support.
- Prefer a compatible lower-data stream over a higher-bitrate stream regardless of codec label.
- Permit software AV1 only if it can decode the selected resolution/frame rate without making playback unusable.
- Fall back safely; do not force AV1 when unavailable.

### 3. Public web search
- Keep VK-native search.
- Add a separately labelled optional public web search for search-engine indexed public VK/VK Video pages.
- No private or login-only content scraping. Do not bypass age gates, account restrictions, takedowns, or playback authorization.
- A returned web link is not proof the video is playable.

### 4. Similar videos
- Add a “Similar to this video” area linked to the currently watched video.
- Prefer VK-native related items. Otherwise use public title, tags, owner/channel, category and duration as search signals.
- Exclude the current video, deduplicate by ID, and retain only videos the signed-in account can play.
- Show an honest empty state when no grounded match exists.

## Upstream features to retain
- Video ad blocking.
- Feed native ad blocking.
- Ad banner under the video player blocking.
- Quality preference.
- Signature / clone compatibility fixes.
- VPN detection and telemetry options where they remain reliable.

## Release gate
Do not label any feature completed without: (1) source/fingerprint match, (2) patching assertion or build log proving injection, and (3) runtime test on the target player surface. The build must be arm64-valid, correctly signed, package/version verified, zip-aligned, and install/launch tested when a suitable ARM64 device/emulator is available.
