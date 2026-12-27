# Ibrahim One — Unified Adult Video Platform

Independent Android app based on the open-source Hikari Android platform.

- Home and search are populated from active CloudStream providers explicitly marked [Adult] and NSFW.
- Provider packages are fetched on first launch and refreshed when their upstream SHA-256 changes.
- Internal playback uses Hikari's existing MPV/Media3 players and its existing WebView/embedded-page fallback when a source cannot be played as a direct stream.
- The MPV buffer button is available in the internal player and persists 15 / 30 / 60 / 120 second cache targets.
- A website-owned embedded player keeps its own buffering policy; the app cannot force every website player to honour an external cache setting.

The bootstrap accepts only entries with status == 1, an explicit [Adult] name prefix, NSFW in tvTypes, no separately declared external JAR, and a valid published SHA-256 checksum. Clearly exploitative, non-consensual or underage-related labels are rejected. A repository status is not a live-site guarantee; individual sites may be offline, blocked or may have changed their player.

GitHub Actions clones current Hikari source, applies patch_hikari.py, downloads the upstream dependency required by Hikari, and builds an ARM64 debug APK. The corresponding patched Hikari source is attached to the same GitHub release to satisfy the upstream GPL-3.0 source-distribution requirements.

Upstream Hikari: https://github.com/codegeasse1/hikari (GPL-3.0)
Community providers: https://github.com/admknight/CloudstreamExtensions

An APK is not considered ready until GitHub Actions succeeds and package/signature checks pass. Real-device tests of individual third-party websites remain separate from a successful APK build.
