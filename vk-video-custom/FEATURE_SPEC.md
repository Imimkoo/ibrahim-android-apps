# Ibrahim VK Video — target build and features

Target application: the red VK Video app, package `com.vk.vkvideo`.
Device target: OPPO CPH2457, Android 14, ARM64.

## Build policy
- Use the dedicated `PerfLite/morphe-patches-vk-video` patch project, not VK-Zen for the full VK social app.
- Keep the official app intact. Build a parallel clone as `com.vk.vkvideo.morphe`.
- Use a verified ARM64-capable base bundle. Reject a build if `lib/arm64-v8a` is missing.
- Current candidate: VK Video 2.0 build 57448. Upstream Morphe patches are documented against VK Video 1.168, so 2.0 must be treated as experimental until each fingerprint is verified.
- A successful Gradle task or APK signature alone does not establish that the app launches or plays video correctly.
- Never silently count a fingerprint miss as a completed feature. Every custom patch must fail closed when its required fingerprint is absent.

## Requested changes

### 1. Ibrahim player panel and real buffer control — top priority
- Compact floating/player panel titled “إبراهيم”.
- Show actual current buffer duration, selected resolution, codec and bitrate only when available from the live player.
- Target buffer defaults to 3 seconds.
- Resume threshold defaults to 2 seconds.
- Allow both values to be edited separately.
- Optional stability period, off by default, which delays resume until buffer stays above the threshold for the selected time.
- Controls must act on the real player/load-control/data-source pipeline; a decorative overlay is not sufficient.
- Buffer control must be bounded: do not fetch beyond the configured target just to fill an arbitrary queue, and do not prefetch arbitrary future content.
- Do not persist watched media unless replay cache is explicitly enabled.
- The panel must be reachable from the actual playback screen, survive player re-creation safely, and detach listeners when playback ends.

### 2. Content discovery and recommendations — high priority
The user wants the app to surface the same kind of relevant video discovery that appears around a video in Yandex Video Search, not just a generic list of popular clips.

Implement these distinct placements:
1. **Home:** a compact “مقترحات لك” / “من نفس المحتوى” row based on recent in-app searches and watch context, with popular/trending related public topics only when personal context is unavailable.
2. **Search:** related query/topic suggestions and a relevant-video carousel alongside the app's normal VK search results. Suggestions must change with the query, not be a fixed list.
3. **Player:** “فيديوهات مشابهة” tied to the currently playing video and refreshed when the video changes.

Matching and ranking:
- Prefer VK-native recommendation, search-suggestion, catalog and related-video responses wherever the app already receives them.
- If those responses are not exposed on a screen, inspect the actual API/repository/mapper flow before adding a client-side fallback.
- Rank candidate videos using available title, description, tags, owner/channel, category, duration and query/topic signals; give stronger weight to exact title/tag/category matches than to generic popularity.
- Use recent search/watch context as ranking signals, not as a substitute for a content match.
- Exclude the current video, deduplicate by stable video ID, and show only items the signed-in account is permitted to play.
- Keep the normal VK search results intact. Do not replace them with external results.
- Public web/video search may be an optional, separately labelled source/fallback. It must use public/indexable pages only, display the source clearly, and never present a link as proof that a video is playable inside VK.
- Do not scrape private/login-only data or bypass age gates, account permissions, takedowns, DRM or playback authorization. Respect the source service's adult-content/family-safe filtering settings.
- Provide an honest empty state when no relevant, authorized matches exist. Never fabricate video cards or reuse stale recommendations after the current video/query changes.

### 3. Optional public video search
- Keep VK-native search.
- Add a separately labelled optional public video search for publicly indexed pages, only when its provider can be used reliably and lawfully.
- No private or login-only content scraping. Do not bypass age gates, account restrictions, takedowns, DRM or playback authorization.
- A returned web link is not proof the video is playable in VK.

### 4. Data-efficient codec preference
- Add Auto / AV1-first / VP9-first / AVC-first only after the actual stream-selection path and decoder capability are verified.
- Default to Auto unless the user explicitly selects a preference.
- Inspect the actual selected format and bitrate, and query Android MediaCodecList for decoder support.
- Prefer a compatible lower-data stream over a higher-bitrate stream regardless of codec label.
- Permit software AV1 only if it can decode the selected resolution/frame rate without making playback unusable.
- Fall back safely; never force AV1 when unavailable.

## Upstream features to retain
- Video ad blocking.
- Feed native ad blocking.
- Ad banner under the video player blocking.
- Quality preference only if it does not interfere with the actual stream selection.
- Signature / clone compatibility fixes.
- VPN detection and telemetry options where they remain reliable.

## Release gate
Do not label any feature completed without: (1) exact source/fingerprint match, (2) patching assertion or build log proving injection, and (3) runtime test on the target app/player surface.
The build must be arm64-valid, correctly signed, package/version verified, zip-aligned, and install/launch tested when a suitable ARM64 device/emulator is available.
A diagnostic-only APK without the Ibrahim panel and recommendation placements is not a user deliverable and must not be described as the finished build.
The player-analysis pipeline uses a verified Smali disassembly artifact to identify exact player, recommendation, and search fingerprints before custom injection.
