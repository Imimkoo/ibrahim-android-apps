# Ibrahim ADM (research workspace)

This folder tracks a personal Android customization study of the official Advanced Download Manager (ADM), package `com.dv.adm`.

## Target baseline

- Latest version located during this research: **14.0.44**, version code **140044** (November 2026).
- Package: `com.dv.adm`.
- Official listing: https://play.google.com/store/apps/details?id=com.dv.adm
- Version history: https://apkpure.net/advanced-download-manager-app/com.dv.adm/versions
- A third-party catalog lists an ARM64 APKS package of about 44.3 MB and reports the developer signing certificate SHA-1 as `411186EFE6AC291D8CDBDEADA151EAD25BA14F2E`. Treat third-party download pages as untrusted until the downloaded file's signature and hash are checked.

## Scope

This workspace supports:
- Inspecting APK metadata, manifest, resources, dependencies, and signing information.
- Changing the displayed app label and, later, launcher icon assets.
- Rebuilding and signing a personal test APK with a new key.
- Recording compatibility and test results.

It does not patch license/subscription checks, unlock paid Pro features, circumvent DRM or integrity checks, or redistribute the proprietary application. Paid ad-free entitlements remain governed by the developer's licensing.

## Current implementation

- `tools/rename-apk.sh`: resource-only app-label change, rebuild, zipalign, and test-sign.
- `.github/workflows/build-ibrahim-adm.yml`: manual GitHub Actions workflow. It accepts a direct HTTPS URL to an APK/APKS/XAPK, extracts the base APK, runs the rename script, and publishes the result as a short-lived Actions artifact.
- The workflow has been committed but **has not yet been run**. No modified APK has been produced or device-tested.

## Build through GitHub

1. Open the repository's **Actions** tab.
2. Select **Build Ibrahim ADM (resource rename only)** and choose **Run workflow**.
3. Paste a direct HTTPS download URL for the official ADM APK/APKS/XAPK. A normal webpage URL is not sufficient; use the actual file URL.
4. Optionally enter the SHA-256 of the downloaded archive. Leave it blank if the host does not publish a verified archive checksum.
5. After the run succeeds, open the run and download the artifact named `Ibrahim-ADM-resource-rename`.

The generated APK is signed with a temporary test key. It will install as a separate signature identity and cannot update the Play Store-signed ADM installation. Back up downloads/settings before testing. GitHub retains the artifact for seven days.

## Local workflow

See [tools/rename-apk.sh](tools/rename-apk.sh). It decodes an APK with Apktool, changes the `app_name` resource when it is exposed as a normal string resource, rebuilds, aligns, and signs the output. If the resource is obfuscated or stored differently, the script stops rather than guessing.

## Device target

Oppo Reno 8Z, Android 14. The ARM64 package is the likely target, but confirm the device ABI before selecting a split package. The current workflow expects a downloadable archive containing a base APK, or a standalone APK.
