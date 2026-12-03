# Ibrahim Video Hub

Android 18+ video discovery prototype with a source-adapter design.

## Included in this build

- Add one or more PeerTube server origins over HTTPS.
- Search all configured servers concurrently through the documented PeerTube REST API.
- Filter strictly for PeerTube NSFW flag `2` (`EXPLICIT_SEX`), excluding generic NSFW/violent-only items. This depends on the instance publishing that metadata accurately.
- Retrieve the server's related-video recommendations and search other configured servers using the selected video's tags/title.
- Play exposed HLS/DASH/direct files in AndroidX Media3; if the provider does not expose a direct stream, fall back to its own HTTPS embed/watch page inside WebView.
- Save the configured server list locally on the device.

## Important limits

This is the first working provider adapter, not a universal crawler. PeerTube global search is controlled by each instance administrator; an instance may only return videos known to that server. Other sites need separate, documented API/feed/embed adapters. DRM, login walls, private videos, captchas, and provider playback rules are left to the provider and are not bypassed.

The age screen is a user declaration, not identity or age verification. Use only lawful content involving consenting adults and respect each source's rules and rights.
