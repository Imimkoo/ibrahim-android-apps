# Ibrahim ADM (research workspace)

This folder tracks a personal Android reverse-engineering study of the official Advanced Download Manager (ADM), package `com.dv.adm`.

## Target baseline

- Current version identified during research: **14.0.44** (November 2026).
- Official package: `com.dv.adm`.
- Official listing: https://play.google.com/store/apps/details?id=com.dv.adm
- Version history: https://apkpure.net/advanced-download-manager-app/com.dv.adm/versions

## Scope

Allowed work in this workspace:
- Inspect APK metadata, manifest, resources, dependencies, and signing information.
- Change the displayed app label and replace launcher icon assets in a locally supplied APK.
- Rebuild and sign a personal test APK with a new signing key.
- Document compatibility and test results.

Not included:
- Patching license/subscription checks or unlocking paid Pro features.
- Circumventing DRM, integrity checks, or paid ad-free entitlements.
- Publishing or redistributing the proprietary APK.

## Current status

No APK has been downloaded into this repository and no build has been run yet. The official app is proprietary; this is a tooling/work-notes folder, not an upstream source-code fork. A locally supplied APK is required before resource edits can be validated.

## Local workflow

See [tools/rename-apk.sh](tools/rename-apk.sh). It decodes an APK with Apktool, changes only the application label resource where possible, rebuilds, and signs the output. The script intentionally does not modify advertising, billing, subscription, or integrity logic.

## Device target

Oppo Reno 8Z, Android 14. Confirm ABI and Android version from the device before selecting a compatible APK split.
