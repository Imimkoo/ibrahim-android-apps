#!/usr/bin/env python3
"""Deterministic Ibrahim Recorder customization for the pinned Captord source."""
from __future__ import annotations
import sys
from pathlib import Path

def replace_once(root: Path, relative: str, old: str, new: str) -> None:
    path = root / relative
    if not path.is_file():
        raise SystemExit(f"Required upstream file is missing: {relative}")
    data = path.read_text(encoding="utf-8")
    count = data.count(old)
    if count != 1:
        raise SystemExit(f"Expected exactly one patch point in {relative}; found {count}. Upstream source changed; refusing unsafe patch.")
    path.write_text(data.replace(old, new, 1), encoding="utf-8")

def main() -> None:
    if len(sys.argv) != 2:
        raise SystemExit("Usage: patch_captord.py /path/to/Captord")
    root = Path(sys.argv[1]).resolve()
    if not (root / "settings.gradle.kts").is_file():
        raise SystemExit(f"Not a Captord project: {root}")

    replace_once(root, "app/build.gradle.kts",
        'applicationId = "com.captord.screenrecorder"',
        'applicationId = "com.ibrahim.recorder"')
    replace_once(root, "app/src/main/res/values/strings.xml",
        '<string name="app_name">Captord</string>',
        '<string name="app_name">Ibrahim Recorder</string>')
    replace_once(root, "app/src/main/res/values/strings.xml",
        '<string name="notif_title_recording">Captord · Recording</string>',
        '<string name="notif_title_recording">Ibrahim Recorder · Recording</string>')
    replace_once(root, "app/src/main/res/values/strings.xml",
        '<string name="notif_title_paused">Captord · Paused</string>',
        '<string name="notif_title_paused">Ibrahim Recorder · Paused</string>')
    replace_once(root, "app/src/main/res/values/strings.xml",
        '<string name="notif_saved_text">Tap to open Captord</string>',
        '<string name="notif_saved_text">Tap to open Ibrahim Recorder</string>')
    replace_once(root, "app/src/main/java/com/captord/screenrecorder/core/storage/PendingOutputStore.kt",
        'private const val CAPTORD_DIR_NAME = "Captord"',
        'private const val CAPTORD_DIR_NAME = "IbrahimRecorder"')
    replace_once(root, "app/src/main/java/com/captord/screenrecorder/core/settings/AppSettings.kt",
        'const val SAVE_LOCATION_DISPLAY = "Movies/Captord"',
        'const val SAVE_LOCATION_DISPLAY = "Movies/IbrahimRecorder"')
    replace_once(root, "app/src/main/res/xml/file_paths.xml",
        'name="captord_movies"\n        path="Movies/Captord/"',
        'name="ibrahim_recorder_movies"\n        path="Movies/IbrahimRecorder/"')

    replace_once(root, "app/src/main/java/com/captord/screenrecorder/core/settings/AppSettings.kt",
        'val engineType: Int = RecordingConfig.ENGINE_STANDARD,\n'
        '    val frameRate: Int = 30,\n'
        '    val videoBitrate: Int = 8_000_000,',
        'val engineType: Int = RecordingConfig.ENGINE_ADVANCED,\n'
        '    val frameRate: Int = 30,\n'
        '    val videoBitrate: Int = 650_000,')
    replace_once(root, "app/src/main/java/com/captord/screenrecorder/core/settings/AppSettings.kt",
        'val audioBitrate: Int = 128_000,\n'
        '    val sampleRate: Int = 44_100,',
        'val audioBitrate: Int = 64_000,\n'
        '    val sampleRate: Int = 48_000,')
    replace_once(root, "app/src/main/java/com/captord/screenrecorder/core/settings/AppSettings.kt",
        'val filePrefix: String = "Captord",',
        'val filePrefix: String = "Ibrahim",')
    replace_once(root, "app/src/main/java/com/captord/screenrecorder/feature/recorder/model/RecordingConfig.kt",
        'val engineType: Int = ENGINE_STANDARD,\n'
        '    val frameRate: Int = 30,\n'
        '    val videoBitrate: Int = 8_000_000,',
        'val engineType: Int = ENGINE_ADVANCED,\n'
        '    val frameRate: Int = 30,\n'
        '    val videoBitrate: Int = 650_000,')
    replace_once(root, "app/src/main/java/com/captord/screenrecorder/feature/recorder/model/RecordingConfig.kt",
        'val audioBitrate: Int = 128_000,\n'
        '    val sampleRate: Int = 44_100,',
        'val audioBitrate: Int = 64_000,\n'
        '    val sampleRate: Int = 48_000,')
    replace_once(root, "app/src/main/java/com/captord/screenrecorder/feature/recorder/model/RecordingConfig.kt",
        'const val MIN_VIDEO_BITRATE = 2_000_000\n'
        '        const val MAX_VIDEO_BITRATE = 40_000_000',
        'const val MIN_VIDEO_BITRATE = 250_000\n'
        '        const val MAX_VIDEO_BITRATE = 5_000_000')

    replace_once(root, "app/src/main/java/com/captord/screenrecorder/ui/settings/SettingsScreen.kt",
        'var lastBitrateHapticValue by remember { mutableIntStateOf((settings.videoBitrate / 1_000_000).toInt()) }',
        'var lastBitrateHapticValue by remember { mutableIntStateOf(settings.videoBitrate / 50_000) }')
    old_slider = '''                        val stepped = ((it / 1_000_000f).roundToInt() * 1_000_000)
                            .coerceIn(RecordingConfig.MIN_VIDEO_BITRATE, RecordingConfig.MAX_VIDEO_BITRATE)
                        
                        val mbps = stepped / 1_000_000
                        if (mbps != lastBitrateHapticValue) {
                            lastBitrateHapticValue = mbps
'''
    new_slider = '''                        val stepped = (
                            ((it - RecordingConfig.MIN_VIDEO_BITRATE) / 50_000f).roundToInt() * 50_000 +
                                RecordingConfig.MIN_VIDEO_BITRATE
                            ).coerceIn(RecordingConfig.MIN_VIDEO_BITRATE, RecordingConfig.MAX_VIDEO_BITRATE)

                        val bitrateStep = stepped / 50_000
                        if (bitrateStep != lastBitrateHapticValue) {
                            lastBitrateHapticValue = bitrateStep
'''
    replace_once(root, "app/src/main/java/com/captord/screenrecorder/ui/settings/SettingsScreen.kt", old_slider, new_slider)
    replace_once(root, "app/src/main/java/com/captord/screenrecorder/ui/settings/SettingsScreen.kt",
        'valueRange = RecordingConfig.MIN_VIDEO_BITRATE.toFloat()..RecordingConfig.MAX_VIDEO_BITRATE.toFloat(),\n'
        '                steps = 37,',
        'valueRange = RecordingConfig.MIN_VIDEO_BITRATE.toFloat()..RecordingConfig.MAX_VIDEO_BITRATE.toFloat(),\n'
        '                steps = 94,')
    replace_once(root, "app/src/main/java/com/captord/screenrecorder/ui/settings/SettingsScreen.kt",
        '"${settings.videoBitrate / 1_000_000} Mbps",',
        '''if (settings.videoBitrate < 1_000_000) {
                            "${settings.videoBitrate / 1_000} Kbps"
                        } else {
                            "${settings.videoBitrate / 1_000_000} Mbps"
                        },''')
    estimate_anchor = '''            Spacer(modifier = Modifier.height(8.dp))
            ModernClickRow(
                title = "Resolution short-side",'''
    estimate_insert = '''            val estimatedAudioBitrate = if (settings.audioEnabled) settings.audioBitrate else 0
            val estimatedMegabytesPerHour =
                ((settings.videoBitrate.toLong() + estimatedAudioBitrate.toLong()) * 3600L) / 8_000_000L
            Text(
                text = "Estimated storage: about $estimatedMegabytesPerHour MB/hour at the selected target bitrate. Actual VBR size depends on screen content.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
            )

            Spacer(modifier = Modifier.height(8.dp))
            ModernClickRow(
                title = "Resolution short-side",'''
    replace_once(root, "app/src/main/java/com/captord/screenrecorder/ui/settings/SettingsScreen.kt", estimate_anchor, estimate_insert)

    replace_once(root, "app/src/main/java/com/captord/screenrecorder/core/capability/CapabilityChecker.kt",
        'val encoders = codecList.codecInfos.filter { it.isEncoder }',
        'val encoders = codecList.codecInfos.filter { it.isEncoder && it.isHardwareAccelerated }')

    replace_once(root, "app/src/main/java/com/captord/screenrecorder/core/engine/AdvancedRecorderEngine.kt",
        'import android.media.MediaCodecInfo\nimport android.media.MediaFormat',
        'import android.media.MediaCodecInfo\nimport android.media.MediaCodecList\nimport android.media.MediaFormat')
    replace_once(root, "app/src/main/java/com/captord/screenrecorder/core/engine/AdvancedRecorderEngine.kt",
        '''            videoEncoder = MediaCodec.createEncoderByType(mime)
            videoEncoder?.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
''',
        '''            videoEncoder = createConfiguredVideoEncoder(
                mime = mime,
                width = alignedWidth,
                height = alignedHeight,
                frameRate = config.frameRate,
                format = format,
            )
''')
    helper = '''    private fun createConfiguredVideoEncoder(
        mime: String,
        width: Int,
        height: Int,
        frameRate: Int,
        format: MediaFormat,
    ): MediaCodec {
        val hardwareInfo = MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.firstOrNull { info ->
            if (!info.isEncoder || !info.isHardwareAccelerated ||
                info.supportedTypes.none { it.equals(mime, ignoreCase = true) }
            ) {
                false
            } else {
                runCatching {
                    val caps = info.getCapabilitiesForType(mime)
                    val videoCaps = caps.videoCapabilities ?: return@runCatching false
                    videoCaps.areSizeAndRateSupported(width, height, frameRate.toDouble()) &&
                        caps.encoderCapabilities.isBitrateModeSupported(
                            MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR,
                        )
                }.getOrDefault(false)
            }
        }

        if (hardwareInfo != null) {
            val hardwareCodec = MediaCodec.createByCodecName(hardwareInfo.name)
            try {
                hardwareCodec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                Log.i(TAG, "Selected hardware screen encoder: ${hardwareInfo.name}")
                return hardwareCodec
            } catch (error: Exception) {
                runCatching { hardwareCodec.release() }
                Log.w(TAG, "Hardware encoder ${hardwareInfo.name} rejected the format; using platform fallback", error)
            }
        } else {
            Log.w(TAG, "No compatible hardware encoder found for $mime at ${width}x${height}@${frameRate}; using platform fallback")
        }

        return MediaCodec.createEncoderByType(mime).apply {
            configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            Log.w(TAG, "Platform fallback encoder selected: $name")
        }
    }

'''
    replace_once(root, "app/src/main/java/com/captord/screenrecorder/core/engine/AdvancedRecorderEngine.kt",
        '    override fun stop() {\n', helper + '    override fun stop() {\n')


    # Fit very tall phone panels within the reported 1920x1920 AVC encoder bounds.
    replace_once(root, "app/src/main/java/com/captord/screenrecorder/core/engine/AdvancedRecorderEngine.kt",
        '        val alignedWidth = targetSize.width\n        val alignedHeight = targetSize.height',
        '        val fittedSize = fitWithinEncoderBounds(targetSize.width, targetSize.height)\n'
        '        val alignedWidth = fittedSize.width\n        val alignedHeight = fittedSize.height')
    size_helper = '''    private fun fitWithinEncoderBounds(width: Int, height: Int): TargetSize {
        val maxDimension = 1920
        val longestSide = maxOf(width, height)
        if (longestSide <= maxDimension) return TargetSize(width, height)
        val scale = maxDimension.toFloat() / longestSide.toFloat()
        return TargetSize(
            width = alignDown((width * scale).toInt(), 16),
            height = alignDown((height * scale).toInt(), 16),
        )
    }

'''
    replace_once(root, "app/src/main/java/com/captord/screenrecorder/core/engine/AdvancedRecorderEngine.kt",
        '    private fun resolveTargetSize(\n', size_helper + '    private fun resolveTargetSize(\n')
    replace_once(root, "app/src/main/java/com/captord/screenrecorder/core/capability/CapabilityChecker.kt",
        'val ranges = videoCaps.supportedFrameRates',
        'val ranges = runCatching { videoCaps.getSupportedFrameRatesFor(864, 1920) }.getOrNull()\n                ?: videoCaps.supportedFrameRates')


    # Build against API 36, the highest SDK platform installed on the hosted runner;
    # the app still targets API 36 and does not require API 37 compile-time symbols.
    replace_once(root, "app/build.gradle.kts",
        'version = release(37)', 'version = release(36)')


    # Keep AndroidX dependencies compatible with compileSdk 36; upstream's latest
    # Core/Lifecycle artifacts require API 37 and are not needed by this recorder.
    replace_once(root, "gradle/libs.versions.toml",
        'coreKtx = "1.19.0"', 'coreKtx = "1.18.0"')
    replace_once(root, "gradle/libs.versions.toml",
        'lifecycleRuntimeKtx = "2.11.0"', 'lifecycleRuntimeKtx = "2.9.4"')
    replace_once(root, "gradle/libs.versions.toml",
        'composeBom = "2026.02.01"', 'composeBom = "2026.06.01"')
    replace_once(root, "gradle/libs.versions.toml",
        'navigationCompose = "2.9.6"', 'navigationCompose = "2.9.5"')

    print("Ibrahim Recorder profile applied successfully.")
    print("Advanced MediaCodec, hardware AVC preferred, VBR, 30 FPS, 650 kbps target, AAC 64 kbps mono.")
    print("Actual VBR size and visual quality still require real-device testing.")

if __name__ == "__main__":
    main()
