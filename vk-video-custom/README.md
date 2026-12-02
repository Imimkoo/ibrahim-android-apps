# VK Video customizations

This directory holds version-specific APK patch scripts and injected source for the VK Video 2.0 ARM64 build.

The build remains based on the upstream Morphe VK Video patch set. Any custom player changes must be applied against the inspected player implementation and validated after rebuilding:
- package: com.vk.vkvideo.morphe
- version: 2.0 (57448)
- ABI: arm64-v8a

Do not treat UI-only controls as a working buffer implementation.

Build integration now resolves the player and load-control DEX dynamically and targets exact method bodies. The user-facing panel must be validated from the final signed APK, not inferred from source generation alone.

Smali patch strings now use actual line-break escapes so the exact player setter and load-control instructions are matched safely.

Codec selection is wired to the inspected VK OneVideoExoPlayer track API (`h0`, `I0`, `E`) and checks the device decoder before switching.
