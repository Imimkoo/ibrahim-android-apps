(() => {
  "use strict";
  if (window.__IBRAHIM_YOUTUBE_AV1__) return;
  window.__IBRAHIM_YOUTUBE_AV1__ = true;

  const AV1_RE = /\bav01\b/i;
  const COMPETING_RE = /\b(?:avc1|avc3|vp0?9|vp8|hvc1|hev1)\b/i;
  const video = document.createElement("video");
  const nativeCanPlayType = HTMLMediaElement.prototype.canPlayType;
  const nativeMediaSource = window.MediaSource;
  const nativeManagedMediaSource = window.ManagedMediaSource;

  const av1Types = [
    'video/mp4; codecs="av01.0.05M.08"',
    'video/mp4; codecs="av01.0.08M.08"',
    'video/webm; codecs="av01.0.05M.08"',
    'video/webm; codecs="av01.0.08M.08"'
  ];

  function nativeMseSupports(type) {
    try {
      if (nativeMediaSource && nativeMediaSource.isTypeSupported(type)) return true;
      if (nativeManagedMediaSource && nativeManagedMediaSource.isTypeSupported(type)) return true;
    } catch (_) {}
    return false;
  }

  function nativeCanDecodeAv1() {
    return av1Types.some((type) => {
      try {
        return nativeCanPlayType.call(video, type) !== "" || nativeMseSupports(type);
      } catch (_) {
        return false;
      }
    });
  }

  const av1ActuallyAvailable = nativeCanDecodeAv1();
  if (!av1ActuallyAvailable) {
    console.info("[Ibrahim AV1] Gecko does not expose a usable AV1 decoder; leaving codec negotiation untouched.");
    return;
  }

  HTMLMediaElement.prototype.canPlayType = function(type) {
    const nativeResult = nativeCanPlayType.call(this, type);
    if (nativeResult || !AV1_RE.test(type || "")) return nativeResult;
    return nativeMseSupports(type) ? "maybe" : nativeResult;
  };

  const nativeDecodingInfo = navigator.mediaCapabilities &&
    navigator.mediaCapabilities.decodingInfo
      ? navigator.mediaCapabilities.decodingInfo.bind(navigator.mediaCapabilities)
      : null;

  if (nativeDecodingInfo) {
    try {
      Object.defineProperty(navigator.mediaCapabilities, "decodingInfo", {
        configurable: true,
        value: async function(configuration) {
          const result = await nativeDecodingInfo(configuration);
          const contentType = configuration && configuration.video
            ? configuration.video.contentType || ""
            : "";
          if (!contentType) return result;

          if (AV1_RE.test(contentType)) {
            const confirmed = nativeMseSupports(contentType) ||
              nativeCanPlayType.call(video, contentType) !== "";
            if (!confirmed) return result;
            return { ...result, supported: true, powerEfficient: false };
          }

          if (COMPETING_RE.test(contentType)) {
            return { ...result, smooth: false, powerEfficient: false };
          }
          return result;
        }
      });
    } catch (error) {
      console.warn("[Ibrahim AV1] MediaCapabilities hook could not be installed.", error);
    }
  }

  console.info("[Ibrahim AV1] Native AV1 decoder found; AV1 preference hook installed.");
})();
