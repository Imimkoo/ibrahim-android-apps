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

function makeEnvironment({ av1NativeSupport }) {
  const localStorage = new StorageMock();
  const sessionStorage = new StorageMock();
  const videoProto = {
    canPlayType(type) {
      return /av01/i.test(type) && av1NativeSupport ? "maybe" : "";
    }
  };
  const mse = {
    isTypeSupported(type) {
      return /av01/i.test(type) ? av1NativeSupport : /avc1/i.test(type);
    }
  };
  const mediaCapabilities = {
    async decodingInfo(configuration) {
      const av1 = /av01/i.test(configuration.video.contentType);
      return {
        supported: av1 ? av1NativeSupport : true,
        smooth: true,
        powerEfficient: !av1
      };
    }
  };
  const window = {
    location: { hostname: "m.youtube.com", reload() {} },
    HTMLVideoElement: function HTMLVideoElement() {},
    MediaSource: mse,
    ManagedMediaSource: undefined,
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

  return { window, localStorage, videoProto, mse, mediaCapabilities };
}

async function run() {
  const supported = makeEnvironment({ av1NativeSupport: true });
  assert.equal(supported.localStorage.getItem("yt-player-av1-pref"), "8192");
  assert.equal(supported.window.__IBRAHIM_AV1_PRIORITY_ACTIVE__, true);
  assert.equal(
    supported.videoProto.canPlayType('video/mp4; codecs="av01.0.05M.08"'),
    "maybe"
  );
  assert.equal(
    supported.mse.isTypeSupported('video/mp4; codecs="av01.0.05M.08"'),
    true
  );

  const nativeAv1Result = await supported.mediaCapabilities.decodingInfo({
    type: "file",
    video: {
      contentType: 'video/mp4; codecs="av01.0.05M.08"',
      width: 1280,
      height: 720,
      framerate: 30
    }
  });
  assert.equal(nativeAv1Result.supported, true);
  assert.equal(nativeAv1Result.powerEfficient, false);

  const unsupported = makeEnvironment({ av1NativeSupport: false });
  await new Promise((resolve) => setImmediate(resolve));
  assert.equal(unsupported.localStorage.getItem("yt-player-av1-pref"), null);
  assert.equal(unsupported.window.__IBRAHIM_AV1_PRIORITY_ACTIVE__, undefined);
  assert.equal(
    unsupported.mse.isTypeSupported('video/mp4; codecs="av01.0.05M.08"'),
    false
  );

  process.stdout.write("AV1 preference tests passed; decoder support is never spoofed.\n");
}

run().catch((error) => {
  console.error(error);
  process.exitCode = 1;
});
