# Ibrahim VK — feature specification

Target: VK Android 8.195, Morphe / VK Zen 1.2.4 base.

## 1. Player buffer control

The player panel must be compact and show only actionable state:

- Current buffered seconds.
- Current video quality / stream codec / bitrate when available.
- Current transfer estimate when the player exposes it.

User controls:

- Target buffer: default 3 seconds.
- Resume threshold: default 2 seconds.
- Optional stability period: off by default; when enabled, require the buffer to remain above the resume threshold for the chosen period before restarting playback.
- Manual values must be independent and editable.

Design constraints:

- Do not prefetch arbitrary future segments beyond the configured target.
- Do not write watched media to persistent cache unless the user explicitly enables replay cache.
- Preserve the app's original retry and network error handling.
- The patch must bind to the real VK player/load-control pipeline, not only display preference controls.
- Exact hook points remain unverified until the target VK 8.195 APK is analyzed.

## 2. Data-saving codec selection

Default codec priority:

1. AV1
2. VP9
3. H.264 / AVC

Selection must not rely on codec labels alone:

- Enumerate actual streams returned for the current video.
- Read codec, bitrate, dimensions, frame rate, and container when exposed.
- Query Android decoder capabilities with MediaCodecList for the actual codec/profile/level.
- Distinguish hardware and software decoders. Permit software AV1 only where it is usable; avoid choosing a stream that causes severe decode load.
- Compare bitrate at the requested quality. A lower-bitrate AVC stream may use less data than a higher-bitrate AV1 stream.
- Fall back safely when the preferred codec or decoder is unavailable.
- Keep a user override for Auto / AV1-first / VP9-first / AVC-first.

The VK Zen upstream quality patch controls resolution only. It does not currently select a codec.

## 3. Search: native results and public web index

Keep VK's native search as the primary source. Do not claim that setting the historical `adult=1` parameter restores adult search: VK removed the safe-search-off capability server-side in September 2024, and browser extensions that only restore the toggle are no longer effective.

Add a distinct, opt-in "Public web search" path for pages that search engines have already indexed, such as public VK/VK Video video pages. This path must:

- Search only public, indexed links and show the source/domain.
- Respect VK account sign-in, age gates, regional restrictions, takedowns, and playback permissions.
- Never claim a public search result is playable until VK itself accepts it.
- Clearly separate external search results from VK-native search results.
- Avoid scraping private content, login-only data, or restricted media.

A first implementation can open a web search for the user's query using a site-scoped search URL. Embedding/parsing search-engine result pages into VK's native result list is a separate, fragile enhancement and requires additional testing.

## 4. Video-specific related results

Add a "Similar to this video" area tied to the currently playing video, not the global recommendation feed.

Preferred data sources:

- VK-provided related results for the current video, when exposed.
- Public video metadata: title, description, tags/category, channel/owner, duration, and media type.
- A title-based VK catalog search as a fallback.

Ranking should favor shared topic and entities, then creator/channel and format. Deduplicate by video ID, exclude the currently playing video, and retain only items that VK says the signed-in account can access. If no reliable candidates are available, show an explicit empty state instead of unrelated recommendations.

## 5. Existing VK Zen features

Retain the upstream ad filters, VK video quality setting, and other selected useful VK Zen features. Do not import YouTube-specific patches from the separate Morphe repository.

## 6. Required validation

- Build the .mpp bundle from source using `./gradlew buildAndroid`.
- Verify the bundle contains the required Morphe classes and passes Morphe's bundle checks.
- Apply it to the exact VK 8.195 APK and confirm every fingerprint resolves.
- Test install, launch, feed, search, VK Video playback, clips, audio, notifications, and clone behavior.
- For codecs, log selected codec, bitrate, resolution, decoder name, and whether the decoder is software or hardware.
- For buffering, test stable Wi-Fi, variable Wi-Fi, and a bandwidth-limited connection.
- Do not publish a feature as implemented until both patch-build and runtime checks pass.
