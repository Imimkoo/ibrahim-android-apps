(() => {
  "use strict";

  // Run at document_start in YouTube's MAIN world, before its player code.
  if (window.__IBRAHIM_YOUTUBE_AV1__) return;
  window.__IBRAHIM_YOUTUBE_AV1__ = true;

  const KEY = "yt-player-av1-pref";
  const VALUE = "8192"; // YouTube: prefer AV1 whenever a compatible stream exists.

  // Request AV1 unconditionally. Do NOT fake decoder APIs: Gecko/dav1d must
  // truthfully report whether it can decode the selected stream.
  function persistPreference() {
    try {
      localStorage.setItem(KEY, VALUE);
      const proto = Object.getPrototypeOf(localStorage);
      const descriptor = Object.getOwnPropertyDescriptor(proto, KEY);
      if (!descriptor || descriptor.configurable) {
        Object.defineProperty(proto, KEY, {
          configurable: true,
          enumerable: true,
          get() {
            return this === localStorage ? VALUE : this.getItem(KEY);
          },
          set(value) {
            this.setItem(KEY, value);
            return true;
          }
        });
      }
    } catch (error) {
      console.warn("[Ibrahim AV1] Could not persist YouTube AV1 preference", error);
    }
  }

  persistPreference();
  window.__IBRAHIM_AV1_PRIORITY_ACTIVE__ = true;

  // Record actual decoder capability for diagnostics without changing it.
  const mimeTypes = [
    'video/mp4; codecs="av01.0.05M.08"',
    'video/mp4; codecs="av01.0.08M.08"',
    'video/webm; codecs="av01.0.05M.08"'
  ];
  const video = document.createElement("video");
  const canPlay = mimeTypes.some((mime) => {
    try { return video.canPlayType(mime) !== ""; } catch (_) { return false; }
  });
  const mse = window.MediaSource;
  const mseCanPlay = !!(mse && typeof mse.isTypeSupported === "function" &&
    mimeTypes.some((mime) => {
      try { return mse.isTypeSupported(mime); } catch (_) { return false; }
    }));
  window.__IBRAHIM_AV1_DECODER_REPORTED__ = canPlay || mseCanPlay;
  console.info("[Ibrahim AV1] AV1 preference requested; decoder reported=" +
    window.__IBRAHIM_AV1_DECODER_REPORTED__);
})();
