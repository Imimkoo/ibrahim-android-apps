const assert = require("node:assert/strict");
const fs = require("node:fs");
const vm = require("node:vm");

class StorageMock {
  constructor() { this.values = new Map(); }
  getItem(key) { return this.values.has(key) ? this.values.get(key) : null; }
  setItem(key, value) { this.values.set(String(key), String(value)); }
}

function runCase(supported) {
  const localStorage = new StorageMock();
  const videoProto = {
    canPlayType(type) { return /av01/i.test(type) && supported ? "maybe" : ""; }
  };
  const mse = {
    isTypeSupported(type) { return /av01/i.test(type) && supported; }
  };
  function Video() {}
  Video.prototype = videoProto;
  const window = {
    HTMLVideoElement: Video,
    MediaSource: mse,
    __IBRAHIM_YOUTUBE_AV1__: false,
    console
  };
  const document = { createElement() { return Object.create(videoProto); } };
  const source = fs.readFileSync(
    "app/src/main/assets/youtube-av1/av1-preference.js", "utf8"
  );
  vm.runInNewContext(source, { window, document, localStorage, console });
  return { window, localStorage, mse };
}

const supported = runCase(true);
assert.equal(supported.localStorage.getItem("yt-player-av1-pref"), "8192");
assert.equal(supported.window.__IBRAHIM_AV1_PRIORITY_ACTIVE__, true);
assert.equal(supported.window.__IBRAHIM_AV1_DECODER_REPORTED__, true);

const unsupported = runCase(false);
// Preference is still requested, but decoder support is never fabricated.
assert.equal(unsupported.localStorage.getItem("yt-player-av1-pref"), "8192");
assert.equal(unsupported.window.__IBRAHIM_AV1_PRIORITY_ACTIVE__, true);
assert.equal(unsupported.window.__IBRAHIM_AV1_DECODER_REPORTED__, false);
assert.equal(unsupported.mse.isTypeSupported('video/mp4; codecs="av01.0.05M.08"'), false);

process.stdout.write("AV1 preference tests passed: unconditional preference, truthful decoder reporting.\n");
