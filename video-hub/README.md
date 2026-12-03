# Ibrahim Video Hub 2.0

Standalone Android client backed by the public PeerTube global search index.

## Sources are preconfigured

The app uses the SepiaSearch global PeerTube index directly:
- Catalog: `https://sepiasearch.org/api/v1/search/videos`
- Video detail and media: the exact canonical HTTPS origin returned for each public indexed video.
- No manual server entry, account, API key, or instance list is required.

SepiaSearch is the global index promoted by the PeerTube project. It allows the app to search across indexed PeerTube instances instead of asking users to register individual server URLs.

## Safety and content filtering

- First-launch age confirmation (18+).
- Only results with `nsfw=true`, `nsfwFlags & 2 != 0` (`EXPLICIT_SEX`), public privacy id 1, and published state id 1 are shown.
- Video details are re-checked at the origin before native playback.
- No arbitrary URL input, scraping of unrelated websites, account bypass, DRM bypass, or private/unlisted video resolution.
- Use only lawful content involving consenting adults and respect origin server policies.

## Playback

Media3 is used for public HLS, DASH, and direct media files exposed by the origin API. If no usable direct media URL is exposed, the origin's HTTPS embed/watch page is opened in an in-app WebView.

## Build identity

Application ID: `com.ibrahim.videohub.global` so it installs alongside the first prototype rather than attempting an update signed with a different temporary debug certificate.
