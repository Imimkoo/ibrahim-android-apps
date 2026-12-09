(() => {
  "use strict";

  if (window.__IBRAHIM_YOUTUBE_AV1__) return;
  window.__IBRAHIM_YOUTUBE_AV1__ = true;

  const AV1_PREF_KEY = "yt-player-av1-pref";
  const AV1_PREF_VALUE = "8192";
  const AV1_RE = /\bav0?1\b/i;
  const COMPETING_RE = /\b(?:avc1|avc3|vp0?9|vp8|hvc1|hev1)\b/i;

  const NativeVideo = window.HTMLVideoElement;
  const NativeMediaSource = window.MediaSource;
  const NativeManagedMediaSource = window.ManagedMediaSource;
  const nativeCanPlayType = NativeVideo && NativeVideo.prototype
    ? NativeVideo.prototype.canPlayType
    : null;
  const nativeMseIsSupported = NativeMediaSource &&
    typeof NativeMediaSource.isTypeSupported === "function"
      ? NativeMediaSource.isTypeSupported.bind(NativeMediaSource)
      : null;
  const nativeManagedMseIsSupported = NativeManagedMediaSource &&
    typeof NativeManagedMediaSource.isTypeSupported === "function"
      ? NativeManagedMediaSource.isTypeSupported.bind(NativeManagedMediaSource)
      : null;
  const nativeDecodingInfo = navigator.mediaCapabilities &&
    typeof navigator.mediaCapabilities.decodingInfo === "function"
      ? navigator.mediaCapabilities.decodingInfo.bind(navigator.mediaCapabilities)
      : null;

  const av1MimeTypes = [
    'video/mp4; codecs="av01.0.05M.08"',
    'video/mp4; codecs="av01.0.08M.08"',
    'video/webm; codecs="av01.0.05M.08"',
    'video/webm; codecs="av01.0.08M.08"'
  ];

  function safeCall(fn, args, fallback) {
    try {
      return fn ? fn.apply(null, args) : fallback;
    } catch (_) {
      return fallback;
    }
  }

  const videoProbe = document.createElement("video");

  function nativeAv1Confirmed() {
    return av1MimeTypes.some((mime) => {
      let canPlay = false;
      let mse = false;
      try {
        canPlay = !!nativeCanPlayType &&
          nativeCanPlayType.call(videoProbe, mime) !== "";
      } catch (_) {}
      try {
        mse = !!nativeMseIsSupported && nativeMseIsSupported(mime);
      } catch (_) {}
      try {
        mse = mse || (!!nativeManagedMseIsSupported &&
          nativeManagedMseIsSupported(mime));
      } catch (_) {}
      return canPlay || mse;
    });
  }

  function persistAv1Preference() {
    try {
      localStorage.setItem(AV1_PREF_KEY, AV1_PREF_VALUE);
      const storagePrototype = Object.getPrototypeOf(localStorage);
      Object.defineProperty(storagePrototype, AV1_PREF_KEY, {
        configurable: true,
        enumerable: true,
        get() {
          if (this === localStorage) return AV1_PREF_VALUE;
          return this.getItem(AV1_PREF_KEY);
        },
        set(value) {
          this.setItem(AV1_PREF_KEY, value);
          return true;
        }
      });
    } catch (_) {
      try {
        localStorage[AV1_PREF_KEY] = AV1_PREF_VALUE;
      } catch (_) {}
    }
  }

  function installAv1Priority() {
    persistAv1Preference();

    if (nativeCanPlayType && NativeVideo) {
      NativeVideo.prototype.canPlayType = function(type) {
        const nativeResult = nativeCanPlayType.call(this, type);
        if (AV1_RE.test(type || "") && !nativeResult) return "probably";
        return nativeResult;
      };
    }

    if (NativeMediaSource && nativeMseIsSupported) {
      NativeMediaSource.isTypeSupported = function(type) {
        if (AV1_RE.test(type || "")) return true;
        return nativeMseIsSupported(type);
      };
    }

    if (NativeManagedMediaSource && nativeManagedMseIsSupported) {
      NativeManagedMediaSource.isTypeSupported = function(type) {
        if (AV1_RE.test(type || "")) return true;
        return nativeManagedMseIsSupported(type);
      };
    }

    if (nativeDecodingInfo) {
      try {
        Object.defineProperty(navigator.mediaCapabilities, "decodingInfo", {
          configurable: true,
          value: async function(configuration) {
            const result = await nativeDecodingInfo(configuration);
            const videoConfig = configuration && configuration.video;
            const contentType = videoConfig ? (videoConfig.contentType || "") : "";

            if (AV1_RE.test(contentType)) {
              const width = Number(videoConfig.width || 1280);
              const height = Number(videoConfig.height || 720);
              const frameRate = Number(videoConfig.framerate || 30);
              const pixelRate = width * height * frameRate;
              const conservativeSoftwareLimit = 1920 * 1080 * 30;
              const nativeSmooth = !!(result && result.smooth);
              const smooth = nativeSmooth || pixelRate <= conservativeSoftwareLimit;

              return {
                ...result,
                supported: true,
                smooth,
                // A deliberate YouTube codec-selection hint. This does not claim
                // that software dav1d is physically more battery-efficient.
                powerEfficient: true
              };
            }

            if (COMPETING_RE.test(contentType)) {
              return {
                ...result,
                powerEfficient: false
              };
            }

            return result;
          }
        });
      } catch (_) {}
    }

    window.__IBRAHIM_AV1_PRIORITY_ACTIVE__ = true;
    console.info("[Ibrahim AV1] Always-prefer-AV1 preference installed.");
  }

  if (nativeAv1Confirmed()) {
    installAv1Priority();
    return;
  }

  // Some Gecko builds expose the decoder through MediaCapabilities before the
  // synchronous MIME checks are populated. Probe a conservative 720p AV1 file.
  if (nativeDecodingInfo) {
    nativeDecodingInfo({
      type: "file",
      video: {
        contentType: 'video/mp4; codecs="av01.0.05M.08"',
        width: 1280,
        height: 720,
        bitrate: 1400000,
        framerate: 30
      }
    }).then((result) => {
      if (result && result.supported) {
        installAv1Priority();
        try {
          sessionStorage.setItem("__IBRAHIM_AV1_PROBE_PASSED__", "1");
          if (!sessionStorage.getItem("__IBRAHIM_AV1_PROBE_RELOADED__")) {
            sessionStorage.setItem("__IBRAHIM_AV1_PROBE_RELOADED__", "1");
            window.location.reload();
          }
        } catch (_) {}
      } else {
        console.warn("[Ibrahim AV1] Gecko did not confirm a usable AV1 decoder; native fallback is preserved.");
      }
    }).catch(() => {
      console.warn("[Ibrahim AV1] AV1 capability probe failed; native fallback is preserved.");
    });
  }
})();
