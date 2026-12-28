# Ibrahim One — independent video hub

This branch is a new application shell, not the Hikari-modified build.

## Components

- Independent vertical feed and unified search.
- CloudStream plugin runtime reused as a source adapter layer.
- Adult-only repository filter: active, [Adult], NSFW, HTTPS package URL, SHA-256 package hash.
- mpv/libmpv player with distinct forward-cache and rebuffer-resume controls.
- In-app WebView fallback for sources that expose only their own webpage player.
- First-run 18+ confirmation.

## Limits

No single player can play every website. DRM, logins, anti-bot systems, closed JavaScript players, expired links, and provider-side restrictions can prevent direct playback. The app does not bypass those controls. A source with no direct stream is opened in its own website player inside WebView where the site permits it.

The upstream index contained 543 total plugin entries; 69 were tagged [Adult] and NSFW, and 66 passed the basic URL/hash/metadata checks performed for this branch. This is not a claim that 66 sites have been playback-tested. Each source needs independent search and playback tests.

Third-party code and native libraries keep their respective upstream licenses and notices. mpv-android is MIT-licensed; libmpv is GPL-2.0-or-later.

The reproducible ARM64 workflow is `.github/workflows/build-ibrahim-one-independent.yml`. It builds from pinned upstream source revisions and publishes a temporary installable APK artifact only after package, ABI, native-library, and signature checks pass.
