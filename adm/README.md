# Ibrahim ADM (personal customization workspace)

This project tracks a personal UI customization of Advanced Download Manager (ADM), package `com.dv.adm`.

## Source baseline

- ADM **14.0.44**, version code **140044**.
- APKPure lists the release as updated **11 November 2026**.
- Main package target: **ARM64** for the Oppo Reno 8Z / Android 14.
- The official Arabic resource split is taken from the same 14.0.44 release's language-complete variant and combined with the ARM64 base/configuration splits.
- ARM64 XAPK: `https://d.apkpure.net/b/XAPK/com.dv.adm?nc=arm64-v8a&sv=32&versionCode=140044`
- ARM64 XAPK SHA-1: `0d93b3161f25286d66d4d7d598180acb4e3f3c43`
- Arabic language XAPK: `https://d.apkpure.net/b/XAPK/com.dv.adm?nc=armeabi-v7a&sv=32&versionCode=140044`
- Arabic language XAPK SHA-1: `c0361342b0c7b017f75584ba4c0e19bbfd85fc2e`
- Original ADM signing-certificate SHA-1: `411186efe6ac291d8cdbdeada151ead25ba14f2e`
- Source variant reference: https://apkpure.net/ar/advanced-download-manager-app/com.dv.adm/download

The workflow verifies both archive checksums and the official signing certificate, extracts the `config.ar` split from the language-complete package, and merges it with the ARM64 package.

## Personal UI changes

- Application label: **Ibrahim ADM**.
- Android 13+ per-app language is set to **Arabic** on first launch, using the official Arabic resource split.
- A first-run welcome dialog appears once: **«مرحبًا إبراهيم»** with **«كل الحب ❤️»**.
- Tapping **«ابدأ العمل»** opens the original ADM launcher activity. Later launches skip the welcome dialog.
- Preserves ADM's original Application class.
- Disables AdMob's automatic startup provider while retaining the App ID metadata for compatibility; dormant mediation SDK classes may remain bundled.
- Adds an Android launcher long-press shortcut **«حول»**. Its page displays **«كل الحب صنع من ابراهيم»**.
- Does not unlock Pro features, bypass billing, or alter license/integrity checks.

## Build and release

The workflow runs automatically when this workflow or files under `adm/` are changed. It can also be started manually from **Actions → Build Ibrahim ADM (14.0.44 ARM64 single APK)**.

On success, the workflow publishes `Ibrahim-ADM-14.0.44.apk` as an asset in a private GitHub release. Access requires an authorized GitHub account for this private repository.

## Important installation and signing notes

- The output is re-signed with a temporary test key. It cannot update the Play Store-signed ADM installation; uninstall the original app first after backing up downloads/settings.
- The temporary key changes for each build. A later build will not update this build unless a persistent private signing key is configured and securely retained.
- The original app's developer signature is verified before modification, but the rebuilt application is no longer signed by the original developer.
- The custom welcome and Arabic locale are build-time additions; verify actual app startup on the target phone before treating the build as stable.

## Tools

- APKEditor V1.4.9 (REAndroid): https://github.com/REAndroid/APKEditor
- Android build-tools 35.0.0
