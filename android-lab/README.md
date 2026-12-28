# Ibrahim Android Lab

A reusable build-and-test lane for Android apps in this repository.

## What happens when a job is added

A new JSON job file under `android-lab/jobs/` triggers `.github/workflows/android-lab.yml`. The workflow can either:

1. Build an Android project from a public GitHub repository (or a project already inside this workspace), or
2. Download an APK from a direct HTTPS URL.

It then verifies the APK signature/package metadata, starts an Android emulator on a GitHub Actions Linux runner, installs the APK, launches the app, captures a screenshot and Logcat, and checks whether the app process stays alive or reports a fatal crash/ANR. A successful smoke test creates a prerelease with a direct APK download and a test report. Failed runs still upload diagnostic artifacts.

## Job file contract

The agent creates one file per task in `android-lab/jobs/<job-id>.json`. Supported fields:

- `job_id`: lowercase letters, digits and hyphens.
- `app_name`: friendly app name.
- `source_repo`: optional public GitHub repository in `owner/repo` format. Omit to build from this repository.
- `source_ref`: branch or tag; defaults to `main`.
- `project_dir`: path to the Gradle project; relative to the checked-out source.
- `gradle_task`: Gradle task; defaults to `assembleDebug`.
- `gradle_version`: Gradle distribution for projects without a wrapper; defaults to `8.9`.
- `apk_path`: optional APK path relative to the project directory. Otherwise the workflow finds a debug APK.
- `patch_file`: optional unified diff stored under `android-lab/patches/`; applied to the checked-out source before building.
- `test_script`: optional Bash test stored under `android-lab/tests/`; executed against the running emulator after the default launch check. The script can use `adb` and should return a non-zero code on failure.
- `audit_script`: optional static APK audit stored under `android-lab/audits/`; executed after package/signature checks and before emulator installation. It receives the APK path, package ID, and report output path.
- `apk_url`: alternatively, a direct HTTPS URL to an APK. Use this instead of `source_repo`.
- `package_name`: optional application ID override; otherwise read from the APK.
- `api_level`: emulator API level; defaults to `35`.
- `compile_sdk`: SDK platform used by Gradle; defaults to `api_level`. Android 17 API 37 uses the `android-37.0` platform package and Build Tools 37.0.0.
- `emulator_arch`: `x86_64` (default) or `arm64-v8a`.
- `publish_release`: whether to create a test prerelease after the emulator smoke test; defaults to `true`.

Example job files are created by the agent; the user does not need to write JSON or trigger a workflow manually.

## What this test proves

A passing run proves that the selected APK can be installed and launched on the configured emulator image, stayed alive during the short smoke window, and did not log a detected fatal crash or ANR. It also stores the emulator screenshot, system details and Logcat.

It does **not** prove every screen, account flow, network service, hardware feature, codec or device-specific behavior works. Those need app-specific test steps and, where relevant, testing on the actual OPPO device. An x86_64 emulator cannot run every ARM-only native APK; such jobs may need a compatible ABI build or a different test target.

## Source and privacy

The workspace repo is public. Do not commit credentials, private signing keys, user data, private APKs or licensed source that cannot be redistributed. Public upstream sources can be checked out during the workflow. Private projects need a separately authorized source-access method; never place a password or token in a job JSON file.

The emulator runs in GitHub Actions, not on the user's phone. The APK and reports are retained as a GitHub prerelease/artifact for download.
