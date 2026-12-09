const assert = require("node:assert/strict");
const fs = require("node:fs");
const vm = require("node:vm");

class StorageMock {
  constructor() {
    this.values = new Map();
  }
  getItem(key) {
    return this.values.has(key) ? this.values.get(key) : null;
  }
  setItem(key, value) {
    this.values.set(String(key), String(value));
  }
}

async function run() {
  const localStorage = new StorageMock();
  const sessionStorage = new StorageMock();
  const videoProto = {
    canPlayType(type) {
      return /av01/i.test(type) ? "maybe" : "probably";
    }
  };
  const mse = {
    isTypeSupported(type) {
      return /av01|avc1/i.test(type);
    }
  };
  const managedMse = {
    isTypeSupported(type) {
      return /av01/i.test(type);
    }
  };
  const mediaCapabilities = {
    async decodingInfo(configuration) {
      const type = configuration.video.contentType;
      return {
        supported: /av01|avc1/i.test(type),
        smooth: true,
        powerEfficient: !/av01/i.test(type)
      };
    }
  };

  const window = {
    location: { hostname: "m.youtube.com", reload() {} },
    HTMLVideoElement: function HTMLVideoElement() {},
    MediaSource: mse,
    ManagedMediaSource: managedMse,
    __IBRAHIM_YOUTUBE_AV1__: false,
    console
  };
  window.HTMLVideoElement.prototype = videoProto;
  const document = { createElement() { return {}; } };
  const navigator = { mediaCapabilities };
  const source = fs.readFileSync(
    "app/src/main/assets/youtube-av1/av1-preference.js",
    "utf8"
  );

  vm.runInNewContext(source, {
    window,
    document,
    navigator,
    localStorage,
    sessionStorage,
    console
  });

  assert.equal(localStorage.getItem("yt-player-av1-pref"), "8192");
  assert.equal(window.__IBRAHIM_AV1_PRIORITY_ACTIVE__, true);
  assert.equal(videoProto.canPlayType('video/mp4; codecs="av01.0.05M.08"'), "maybe");
  assert.equal(mse.isTypeSupported('video/mp4; codecs="av01.0.05M.08"'), true);
  assert.equal(mse.isTypeSupported('video/mp4; codecs="avc1.640028"'), true);

  const av1Result = await mediaCapabilities.decodingInfo({
    type: "file",
    video: {
      contentType: 'video/mp4; codecs="av01.0.05M.08"',
      width: 1280,
      height: 720,
      framerate: 30
    }
  });
  assert.equal(av1Result.supported, true);
  assert.equal(av1Result.smooth, true);
  assert.equal(av1Result.powerEfficient, true);

  const h264Result = await mediaCapabilities.decodingInfo({
    type: "file",
    video: {
      contentType: 'video/mp4; codecs="avc1.640028"',
      width: 1280,
      height: 720,
      framerate: 30
    }
  });
  assert.equal(h264Result.supported, true);
  assert.equal(h264Result.powerEfficient, false);

  process.stdout.write("AV1 preference tests passed.\n");
}

run().catch((error) => {
  console.error(error);
  process.exitCode = 1;
});
