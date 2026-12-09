(() => {
  "use strict";

  if (window.__IBRAHIM_YOUTUBE_AV1__) return;
  window.__IBRAHIM_YOUTUBE_AV1__ = true;

  const AV1_PREF_KEY = "yt-player-av1-pref";
  const AV1_PREF_VALUE = "8192";
  const AV1_RE = /\\bav0?1\\b/i;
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

  const videoProbe = document.createElement("video");

  function nativeAv1Confirmed() {
    return av1MimeTypes.some((mime) => {
      try {
        if (nativeCanPlayType &&
            nativeCanPlayType.call(videoProbe, mime) !== "") return true;
      } catch (_) {}
      try {
        if (nativeMseIsSupported && nativeMseIsSupported(mime)) return true;
      } catch (_) {}
      try {
        if (nativeManagedMseIsSupported &&
            nativeManagedMseIsSupported(mime)) return true;
      } catch (_) {}
      return false;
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
        localStorage.setItem(AV1_PREF_KEY, AV1_PREF_VALUE);
      } catch (_) {}
    }
  }

  function installAv1Preference() {
    persistAv1Preference();
    window.__IBRAHIM_AV1_PRIORITY_ACTIVE__ = true;
    console.info("[Ibrahim AV1] AV1 preference enabled; native decoder support confirmed.");
  }

  if (nativeAv1Confirmed()) {
    installAv1Preference();
    return;
  }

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
        installAv1Preference();
        try {
          sessionStorage.setItem("__IBRAHIM_AV1_PROBE_PASSED__", "1");
          if (!sessionStorage.getItem("__IBRAHIM_AV1_PROBE_RELOADED__")) {
            sessionStorage.setItem("__IBRAHIM_AV1_PROBE_RELOADED__", "1");
            window.location.reload();
          }
        } catch (_) {}
      } else {
        console.warn("[Ibrahim AV1] No native AV1 decoder confirmed; YouTube's normal codec selection is preserved.");
      }
    }).catch(() => {
      console.warn("[Ibrahim AV1] AV1 capability probe failed; YouTube's normal codec selection is preserved.");
    });
  } else {
    console.warn("[Ibrahim AV1] AV1 capability APIs are unavailable; normal codec selection is preserved.");
  }
})();
