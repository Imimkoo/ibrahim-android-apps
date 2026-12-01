# Technical research notes

## Confirmed upstream implementation

- VK Zen v1.2.4 is a Morphe patch project for `com.vkontakte.android`.
- Its compatibility declaration includes VK 8.195, 8.200, and 8.201.
- It includes video ad filtering and a video-quality patch. The existing quality helper sets resolution (Auto, 1080, 720, 480, 360); it does not choose AV1/VP9/AVC.
- The VK Zen README mentions `:patches:bundleRelease`, but the actual Morphe build-template workflow for current patch projects uses `./gradlew buildAndroid`; the generated bundle is under `patches/build/libs/patches-*.mpp`.
- Upstream `gradle/wrapper/gradle-wrapper.properties` pins Gradle 9.8.2 but carried a stale SHA-256. The build workflow replaces it with the official Gradle 9.8.2 checksum `21bd5da2de49b642904077f38c0efdc7778e92b3ed0889392dca61b97e389607` before invoking the wrapper.

## Adult video search research

- The archived `anatolykopyl/vk-adult` browser extension injects `adult=1` into POST requests to `/method/catalog.getVideoSearchWeb2` using Chrome DevTools Protocol `Fetch.continueRequest`. Its code is browser-only and cannot be copied directly into an Android/Morphe patch.
- That is browser-extension code, not an Android/Morphe patch; it cannot be copied as-is.
- VK publicly confirmed in September 2024 that the safe-search-off option had been removed. The old flag must be tested against current server behavior; a patch must not claim that changing the client can override a server-side restriction.
- A viable fallback is discovery of public VK video pages already indexed by general search engines, without claiming those results are playable or bypassing account/region/age controls.

## Implementation constraints

- Buffer control requires locating the actual player buffering/load-control objects in the target APK. Upstream currently only exposes a preferred-resolution hook.
- Codec preference requires inspecting available stream formats and decoder capabilities. Preference order alone is insufficient; select by bitrate/resolution and fall back safely when AV1 is unavailable or software decoding is too costly.
- Related-video ranking can only reorder videos the client can obtain, or add a separate metadata-based search section. The server's private recommendation model cannot be retrained by an APK patch.
- APK-specific fingerprints and method signatures must be validated against the user's exact VK 8.195 APK before bytecode hooks are added.

## Safety and validation

- Keep age-gated/region-gated behavior under the platform's own account and regional rules.
- Preserve the upstream GPL-3.0 license and attribution when redistributing derived source or bundles.
- Do not ship an APK or MPP as "working" until the corresponding build and runtime checks pass.
