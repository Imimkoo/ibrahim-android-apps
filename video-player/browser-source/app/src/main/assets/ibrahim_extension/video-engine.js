// ==UserScript==
// @name         Universal Video Engine V12
// @namespace    universal-buffer-engine
// @version      12.0
// @description  Universal video buffer monitor, MSE controller and full diagnostics
// @match        *://*/*
// @run-at       document-start
// @inject-into  page
// @grant        none
// ==/UserScript==

(() => {
  'use strict';

  if (window.__UNIVERSAL_BUFFER_V12__) return;
  window.__UNIVERSAL_BUFFER_V12__ = true;

  const TARGET = 3;
  const RESUME = 2;
  const MAX_QUEUE = 32;

  const states = new WeakMap();
  const sourceURLs = new WeakMap();
  const sourceBuffers = new Set();
  const mediaSources = new Set();
  const videos = new Set();
  const observedRoots = new WeakSet();
  const videoErrors = new WeakMap();

  let activeVideo = null;
  let pausedByLimit = false;
  let blocked = 0;
  let passed = 0;
  let errors = 0;
  let bypass = 0;
  let queueCount = 0;
  let appendedBytes = 0;
  let linked = false;
  let host = null;
  let shadow = null;
  let panel = null;
  let infoButton = null;
  let copyButton = null;
  let expanded = false;
  let fpsValue = null;
  let previousFrames = null;
  let previousFrameTime = 0;
  let draining = false;
  let lastCapabilityProbe = 0;
  let av1Capability = {
    browser: 'لم يتم الفحص',
    mse: 'لم يتم الفحص',
    mediaCapabilities: 'غير متاح',
    smooth: '—',
    powerEfficient: '—'
  };

  const safe = (fn, fallback = null) => {
    try { return fn(); } catch (_) { return fallback; }
  };

  const isAV1 = value => /av01|av1/i.test(String(value || ''));

  function scanRoot(root) {
    if (!root) return;
    if (root.tagName === 'VIDEO') registerVideo(root);

    const elements = safe(() => root.querySelectorAll('*'), []);
    for (const el of elements) {
      if (el.tagName === 'VIDEO') registerVideo(el);
      if (el.shadowRoot) observeRoot(el.shadowRoot);
      if (el.tagName === 'IFRAME') {
        const doc = safe(() => el.contentDocument);
        if (doc) observeRoot(doc);
      }
    }
  }

  function registerVideo(video) {
    if (!video || videos.has(video)) return;
    videos.add(video);
    video.addEventListener('error', () => {
      videoErrors.set(video, safe(() => ({
        code: video.error.code,
        message: video.error.message || ''
      }), { code: 'unknown', message: '' }));
    });
  }

  function observeRoot(root) {
    if (!root || observedRoots.has(root)) return;
    observedRoots.add(root);
    scanRoot(root);
    new MutationObserver(records => {
      for (const record of records) {
        for (const node of record.addedNodes) scanRoot(node);
      }
    }).observe(root, { childList: true, subtree: true });
  }

  const originalAttachShadow = Element.prototype.attachShadow;
  Element.prototype.attachShadow = function(init) {
    const root = originalAttachShadow.call(this, init);
    if (init && init.mode === 'open') observeRoot(root);
    return root;
  };

  function getAhead(video) {
    if (!video) return 0;
    const time = safe(() => video.currentTime, 0);
    const ranges = safe(() => video.buffered, null);
    if (!ranges) return 0;
    let end = time;
    for (let i = 0; i < ranges.length; i++) {
      const start = safe(() => ranges.start(i), 0);
      const stop = safe(() => ranges.end(i), 0);
      if (time >= start - 0.2 && time <= stop + 0.2) end = Math.max(end, stop);
    }
    return Math.max(0, end - time);
  }

  function selectVideo() {
    const all = [...videos].filter(v =>
      safe(() => v.isConnected && v.readyState > 0, false)
    );

    for (const video of all) {
      const src = safe(() => video.currentSrc || video.src, '');
      for (const ms of mediaSources) {
        if (src && sourceURLs.get(ms) === src) {
          activeVideo = video;
          linked = true;
          return;
        }
      }
    }

    const playing = all.filter(v => safe(() => !v.paused && !v.ended, false));
    playing.sort((a, b) =>
      b.clientWidth * b.clientHeight - a.clientWidth * a.clientHeight
    );
    activeVideo = playing[0] || all[0] || null;
    linked = false;
  }

  function registerBuffer(sb, ms, type) {
    if (states.has(sb)) return;
    const state = { source: ms, type: type || '', queue: [], queueBytes: 0 };
    states.set(sb, state);
    sourceBuffers.add(sb);
    sb.addEventListener('updateend', processQueue);
    sb.addEventListener('error', () => errors++);
    sb.addEventListener('abort', processQueue);
  }

  function patchMediaSource(Constructor) {
    if (!Constructor || !Constructor.prototype) return;
    const proto = Constructor.prototype;
    if (proto.__v12Patched) return;
    const original = proto.addSourceBuffer;
    if (typeof original !== 'function') return;

    Object.defineProperty(proto, '__v12Patched', { value: true });
    proto.addSourceBuffer = function(type) {
      const sb = original.call(this, type);
      mediaSources.add(this);
      registerBuffer(sb, this, type);
      return sb;
    };
  }

  if (window.MediaSource) patchMediaSource(window.MediaSource);
  if (window.ManagedMediaSource) patchMediaSource(window.ManagedMediaSource);

  const NativeAppend = window.SourceBuffer && SourceBuffer.prototype.appendBuffer;
  const NativeCreateURL = URL.createObjectURL;

  URL.createObjectURL = function(object) {
    const url = NativeCreateURL.call(this, object);
    const isMS =
      safe(() => window.MediaSource && object instanceof window.MediaSource, false) ||
      safe(() => window.ManagedMediaSource && object instanceof window.ManagedMediaSource, false);
    if (isMS) {
      mediaSources.add(object);
      sourceURLs.set(object, url);
    }
    return url;
  };

  function queueAppend(sb, data) {
    const state = states.get(sb);
    if (!state) return false;
    if (state.queue.length >= MAX_QUEUE) {
      bypass++;
      return false;
    }
    const size = safe(() => data.byteLength, 0);
    state.queue.push({ data, size });
    state.queueBytes += size;
    queueCount++;
    blocked++;
    return true;
  }

  function processQueue() {
    if (draining || !NativeAppend) return;
    const video = activeVideo;
    if (!video) return;

    const ahead = getAhead(video);
    if (pausedByLimit) {
      if (ahead > RESUME) return;
      pausedByLimit = false;
    }

    for (const sb of sourceBuffers) {
      const state = states.get(sb);
      if (!state || !state.queue.length || sb.updating) continue;
      if (getAhead(video) >= TARGET) {
        pausedByLimit = true;
        return;
      }

      const item = state.queue.shift();
      state.queueBytes -= item.size;
      queueCount--;
      try {
        draining = true;
        NativeAppend.call(sb, item.data);
        passed++;
        appendedBytes += item.size;
      } catch (_) {
        state.queue.unshift(item);
        state.queueBytes += item.size;
        queueCount++;
        errors++;
      } finally {
        draining = false;
      }
      return;
    }
  }

  if (NativeAppend) {
    SourceBuffer.prototype.appendBuffer = function(data) {
      const state = states.get(this);
      if (!state) return NativeAppend.call(this, data);
      const video = activeVideo;
      if (!video) return NativeAppend.call(this, data);
      const ahead = getAhead(video);

      if (state.queue.length || pausedByLimit || ahead >= TARGET) {
        if (ahead >= TARGET) pausedByLimit = true;
        if (queueAppend(this, data)) return;
      }

      const result = NativeAppend.call(this, data);
      passed++;
      appendedBytes += safe(() => data.byteLength, 0);
      return result;
    };
  }

  function bytes(value) {
    if (!Number.isFinite(value) || value <= 0) return 'غير متاح';
    if (value < 1048576) return (value / 1024).toFixed(1) + ' KB';
    if (value < 1073741824) return (value / 1048576).toFixed(2) + ' MB';
    return (value / 1073741824).toFixed(2) + ' GB';
  }

  function getFileSize(video) {
    const src = safe(() => video.currentSrc || video.src, '');
    if (!src || src.startsWith('blob:')) return null;
    const entries = safe(() => performance.getEntriesByName(src, 'resource'), []);
    const entry = entries[entries.length - 1];
    return entry && entry.encodedBodySize > 0 ? entry.encodedBodySize : null;
  }

  function getSourceTypes(video) {
    const found = [];
    for (const source of safe(() => video.querySelectorAll('source'), [])) {
      const type = source.getAttribute('type') || '';
      const src = source.getAttribute('src') || '';
      if (type || src) found.push({ type, src });
    }
    return found;
  }

  function getCodecs() {
    const result = [];
    for (const sb of sourceBuffers) {
      const state = states.get(sb);
      if (state && state.type) result.push(state.type);
    }
    return [...new Set(result)];
  }

  function classifyPlayback(video) {
    if (!video) return 'لا يوجد فيديو نشط';
    const src = safe(() => video.currentSrc || video.src, '').toLowerCase();
    if (linked || src.startsWith('blob:') && mediaSources.size) return 'MSE / MediaSource';
    if (/\.m3u8(?:$|\?)/i.test(src)) return 'HLS (مصدر مباشر أو مخصص)';
    if (/\.mpd(?:$|\?)/i.test(src)) return 'DASH (مصدر مباشر أو مخصص)';
    if (/\.mp4(?:$|\?)/i.test(src)) return 'Native / Direct MP4';
    if (/\.webm(?:$|\?)/i.test(src)) return 'Native / Direct WebM';
    if (src) return 'مصدر مباشر أو مشغل مخصص (غير محدد)';
    return 'مصدر غير معروف';
  }

  function getNetworkInfo(video) {
    const src = safe(() => video.currentSrc || video.src, '');
    const entries = safe(() => performance.getEntriesByType('resource'), []);
    const matches = entries.filter(e => {
      const name = String(e.name || '');
      return name === src || /\.(m3u8|mpd|m4s|mp4|webm|ts|m4a)(?:$|\?)/i.test(name);
    }).slice(-30);

    let transfer = 0;
    let encoded = 0;
    let known = 0;
    for (const e of matches) {
      if (e.transferSize > 0) transfer += e.transferSize;
      if (e.encodedBodySize > 0) encoded += e.encodedBodySize;
      if (e.transferSize > 0 || e.encodedBodySize > 0) known++;
    }
    return { matches, transfer, encoded, known };
  }

  function updateFPS(video) {
    const quality = safe(() => video.getVideoPlaybackQuality(), null);
    if (!quality) return;
    const frames = quality.totalVideoFrames;
    const now = performance.now();
    if (previousFrames !== null && now > previousFrameTime) {
      const elapsed = (now - previousFrameTime) / 1000;
      if (elapsed > 0) fpsValue = (frames - previousFrames) / elapsed;
    }
    previousFrames = frames;
    previousFrameTime = now;
  }

  async function probeAV1(force = false) {
    const now = Date.now();
    if (!force && now - lastCapabilityProbe < 30000) return;
    lastCapabilityProbe = now;

    const mime = 'video/mp4; codecs="av01.0.08M.08"';
    av1Capability.browser = safe(() => {
      const v = document.createElement('video');
      const answer = v.canPlayType(mime);
      return answer || 'غير مؤكد';
    }, 'تعذر الفحص');

    av1Capability.mse = safe(() => {
      if (!window.MediaSource || !MediaSource.isTypeSupported) return 'غير متاح';
      return MediaSource.isTypeSupported(mime) ? 'مدعوم' : 'غير مدعوم';
    }, 'تعذر الفحص');

    if (navigator.mediaCapabilities && navigator.mediaCapabilities.decodingInfo) {
      try {
        const result = await navigator.mediaCapabilities.decodingInfo({
          type: 'file',
          video: {
            contentType: mime,
            width: 1920,
            height: 1080,
            bitrate: 5000000,
            framerate: 30
          }
        });
        av1Capability.mediaCapabilities = result.supported ? 'مدعوم' : 'غير مدعوم';
        av1Capability.smooth = String(result.smooth);
        av1Capability.powerEfficient = String(result.powerEfficient);
      } catch (_) {
        av1Capability.mediaCapabilities = 'تعذر الفحص';
      }
    } else {
      av1Capability.mediaCapabilities = 'غير متاح';
    }
  }

  function av1Evidence(video) {
    const codecs = getCodecs();
    const sourceTypes = getSourceTypes(video).map(x => x.type).filter(Boolean);
    const all = [...codecs, ...sourceTypes];
    if (all.some(isAV1)) return 'تم العثور على AV1 في نوع مصدر معلن؛ لا يثبت وحده أن هذا هو المسار الذي يعرضه حاليًا';
    if (all.length) return 'لم يظهر AV1 في أنواع المصادر/SourceBuffer المرصودة؛ لا يكفي ذلك لنفي وجوده في مسار آخر';
    return 'غير معروف: لا توجد بيانات ترميز فعلية مكشوفة';
  }

  function getAheadStatus(video) {
    const ahead = getAhead(video);
    const method = classifyPlayback(video);
    if (method.startsWith('MSE')) {
      return ahead <= TARGET + 0.5
        ? 'ضمن الهدف حاليًا (قياس لحظي)'
        : 'أعلى من الهدف؛ افحص طابور MSE';
    }
    return 'مراقبة فقط؛ لا يوجد تحكم مضمون في التحميل الأصلي';
  }

  function buildReport() {
    selectVideo();
    const video = activeVideo;
    const url = safe(() => location.href, 'غير متاح');
    const codecs = getCodecs();
    const network = video ? getNetworkInfo(video) : { matches: [], transfer: 0, encoded: 0, known: 0 };
    const ahead = video ? getAhead(video) : 0;
    const src = video ? safe(() => video.currentSrc || video.src, '') : '';
    const duration = video ? safe(() => video.duration, NaN) : NaN;
    const sourceTypes = video ? getSourceTypes(video) : [];
    const quality = video ? safe(() => video.getVideoPlaybackQuality(), null) : null;
    const err = video ? videoErrors.get(video) : null;

    const lines = [
      'UNIVERSAL VIDEO ENGINE V12 — FULL DIAGNOSTIC',
      '================================================',
      '',
      'PAGE',
      'URL: ' + url,
      'Domain: ' + safe(() => location.hostname, 'غير متاح'),
      'User Agent: ' + navigator.userAgent,
      'Language: ' + (navigator.language || 'غير متاح'),
      'Online: ' + navigator.onLine,
      '',
      'ENGINE SETTINGS',
      'Buffer target: ' + TARGET + ' seconds',
      'Resume threshold: ' + RESUME + ' seconds',
      'MSE controller: ' + (NativeAppend ? 'Available' : 'Unavailable'),
      'AV1 policy: capability detection only; no codec spoofing or forced selection',
      '',
      'VIDEO STATUS',
      'Video detected: ' + Boolean(video),
      'Video count: ' + videos.size,
      'Playback method: ' + (video ? classifyPlayback(video) : '—'),
      'Linked to MSE: ' + linked,
      'Playing: ' + (video ? !video.paused && !video.ended : false),
      'Paused: ' + (video ? video.paused : '—'),
      'Ready state: ' + (video ? video.readyState : '—'),
      'Network state: ' + (video ? video.networkState : '—'),
      'Current source: ' + (src || '—'),
      'Position: ' + (video ? safe(() => video.currentTime.toFixed(2), '—') : '—'),
      'Duration: ' + (Number.isFinite(duration) ? duration.toFixed(2) : '—'),
      'Video error: ' + (err ? ('code=' + err.code + ' message=' + err.message) : 'none reported'),
      '',
      'BUFFER DIAGNOSTICS',
      'Current ahead: ' + ahead.toFixed(2) + ' seconds',
      'Target: ' + TARGET + ' seconds',
      'Resume: ' + RESUME + ' seconds',
      'Compliance: ' + (video ? getAheadStatus(video) : 'لا يوجد فيديو'),
      'Controller status: ' + (classifyPlayback(video).startsWith('MSE') ? (pausedByLimit ? 'QUEUE PAUSED' : 'MSE QUEUE ACTIVE') : 'OBSERVE ONLY'),
      'Buffered ranges: ' + (video ? safe(() => {
        const r = video.buffered;
        const a = [];
        for (let i = 0; i < r.length; i++) a.push(r.start(i).toFixed(2) + '-' + r.end(i).toFixed(2));
        return a.join(', ') || 'none';
      }, 'unavailable') : '—'),
      '',
      'AV1 DIAGNOSTICS',
      'AV1 actual selection: ' + (video ? av1Evidence(video) : 'غير معروف'),
      'Browser canPlayType: ' + av1Capability.browser,
      'MSE isTypeSupported: ' + av1Capability.mse,
      'MediaCapabilities supported: ' + av1Capability.mediaCapabilities,
      'MediaCapabilities smooth: ' + av1Capability.smooth,
      'MediaCapabilities powerEfficient: ' + av1Capability.powerEfficient,
      'Observed SourceBuffer codecs: ' + (codecs.join(' | ') || 'none detected'),
      'Declared <source> types: ' + (sourceTypes.map(x => x.type || '(type missing)').join(' | ') || 'none detected'),
      '',
      'VIDEO QUALITY',
      'Resolution: ' + (video && video.videoWidth ? video.videoWidth + 'x' + video.videoHeight : '—'),
      'Measured FPS: ' + (fpsValue !== null ? fpsValue.toFixed(2) : '—'),
      'Total frames: ' + (quality ? quality.totalVideoFrames : '—'),
      'Dropped frames: ' + (quality ? quality.droppedVideoFrames : '—'),
      'Video file size: ' + (video ? bytes(getFileSize(video)) : '—'),
      'Network transfer measurable: ' + bytes(network.transfer),
      'Encoded body measurable: ' + bytes(network.encoded),
      'Measured media resources: ' + network.matches.length,
      'Resources with measurable byte sizes: ' + network.known,
      'Appended data: ' + bytes(appendedBytes),
      '',
      'MSE DIAGNOSTICS',
      'MediaSources: ' + mediaSources.size,
      'SourceBuffers: ' + sourceBuffers.size,
      'Blocked appends: ' + blocked,
      'Passed appends: ' + passed,
      'Queue count: ' + queueCount,
      'Queue memory: ' + bytes([...sourceBuffers].reduce((sum, sb) => {
        const state = states.get(sb);
        return sum + (state ? state.queueBytes : 0);
      }, 0)),
      'Bypass: ' + bypass,
      'Errors: ' + errors,
      '',
      'MEDIA RESOURCES (last observed)',
      ...(network.matches.slice(-20).map(e =>
        e.name + ' | transfer=' + bytes(e.transferSize) +
        ' | encoded=' + bytes(e.encodedBodySize) +
        ' | duration=' + (Number.isFinite(e.duration) ? e.duration.toFixed(0) + 'ms' : '—')
      )),
      '',
      'SOURCE ELEMENTS',
      ...(sourceTypes.length ? sourceTypes.map(x => 'type=' + x.type + ' src=' + x.src) : ['none']),
      '',
      'END OF REPORT',
      'Note: Browser capability does not prove the website selected AV1.',
      'Note: Native/direct media buffering is observed but not forcibly throttled by this script.'
    ];
    return lines.join('\n');
  }

  async function copyReport() {
    const report = buildReport();
    try {
      if (navigator.clipboard && navigator.clipboard.writeText) {
        await navigator.clipboard.writeText(report);
        copyButton.textContent = 'تم النسخ ✓';
        setTimeout(() => { if (copyButton) copyButton.textContent = 'نسخ التشخيص الكامل'; }, 1800);
        return;
      }
    } catch (_) {}

    try {
      const area = document.createElement('textarea');
      area.value = report;
      area.setAttribute('readonly', '');
      Object.assign(area.style, {
        position: 'fixed',
        left: '-9999px',
        top: '0',
        opacity: '0'
      });
      shadow.appendChild(area);
      area.select();
      area.setSelectionRange(0, area.value.length);
      const ok = document.execCommand('copy');
      area.remove();
      copyButton.textContent = ok ? 'تم النسخ ✓' : 'تعذر النسخ';
    } catch (_) {
      copyButton.textContent = 'تعذر النسخ';
    }
    setTimeout(() => { if (copyButton) copyButton.textContent = 'نسخ التشخيص الكامل'; }, 1800);
  }

  function createUI() {
    if (host && host.isConnected) return;

    host = document.createElement('div');
    host.id = 'universal-video-engine-v12';
    Object.assign(host.style, {
      position: 'fixed',
      right: '8px',
      bottom: '12px',
      zIndex: '2147483647',
      direction: 'ltr'
    });

    shadow = host.attachShadow({ mode: 'closed' });
    const style = document.createElement('style');
    style.textContent = `
      *{box-sizing:border-box}
      #wrap{font:12px/1.5 monospace;color:#eee}
      #panel{display:none;width:min(330px,88vw);max-height:58vh;overflow:auto;
        margin-bottom:7px;padding:11px;border:1px solid #555;border-radius:12px;
        background:rgba(15,17,20,.97);box-shadow:0 5px 22px #0008}
      #status{font-weight:bold;margin-bottom:7px;color:#9ee7b0}
      #details{white-space:pre-wrap;overflow-wrap:anywhere;font-size:11px}
      button{cursor:pointer;color:#fff;border:1px solid #777;background:#252a30;
        border-radius:8px;padding:8px 10px;font:12px monospace}
      #copy{width:100%;margin-top:9px;background:#155e42;border-color:#27865f}
      #info{width:28px;height:28px;padding:0;border-radius:50%;opacity:.65;
        background:#17191dcc;font-weight:bold}
      button:active{transform:scale(.97)}
    `;
    const wrap = document.createElement('div');
    wrap.id = 'wrap';
    const panelEl = document.createElement('div');
    panelEl.id = 'panel';
    const status = document.createElement('div');
    status.id = 'status';
    status.textContent = 'UNIVERSAL VIDEO ENGINE V12';
    const details = document.createElement('div');
    details.id = 'details';
    copyButton = document.createElement('button');
    copyButton.id = 'copy';
    copyButton.textContent = 'نسخ التشخيص الكامل';
    copyButton.addEventListener('click', copyReport);
    panelEl.append(status, details, copyButton);

    infoButton = document.createElement('button');
    infoButton.id = 'info';
    infoButton.textContent = 'i';
    infoButton.addEventListener('click', () => {
      expanded = !expanded;
      panelEl.style.display = expanded ? 'block' : 'none';
      infoButton.textContent = expanded ? '×' : 'i';
      infoButton.style.opacity = expanded ? '1' : '.65';
      if (expanded) updateUI();
    });

    wrap.append(panelEl, infoButton);
    shadow.append(style, wrap);
    panel = { element: panelEl, details };
    (document.body || document.documentElement).appendChild(host);
  }

  function updateUI() {
    selectVideo();
    if (!activeVideo) {
      if (host) host.style.display = 'none';
      return;
    }
    createUI();
    host.style.display = 'block';
    if (!expanded) return;

    updateFPS(activeVideo);
    const ahead = getAhead(activeVideo);
    const method = classifyPlayback(activeVideo);
    const codecs = getCodecs();
    const network = getNetworkInfo(activeVideo);
    const queueMemory = [...sourceBuffers].reduce((sum, sb) => {
      const state = states.get(sb);
      return sum + (state ? state.queueBytes : 0);
    }, 0);

    panel.details.textContent = [
      'Playback: ' + method,
      'Forward buffer: ' + ahead.toFixed(1) + ' s',
      'Target / resume: ' + TARGET + ' / ' + RESUME + ' s',
      'Buffer mode: ' + (method.startsWith('MSE') ? 'MSE CONTROL' : 'OBSERVE ONLY'),
      'AV1 actual: ' + av1Evidence(activeVideo),
      'AV1 browser: ' + av1Capability.browser,
      'AV1 MSE: ' + av1Capability.mse,
      'AV1 MediaCapabilities: ' + av1Capability.mediaCapabilities,
      'Codec hints: ' + (codecs.join(', ') || 'غير معروف'),
      'Resolution: ' + (activeVideo.videoWidth ? activeVideo.videoWidth + 'x' + activeVideo.videoHeight : '—'),
      'FPS: ' + (fpsValue !== null ? fpsValue.toFixed(1) : '—'),
      'Network measured: ' + bytes(network.transfer),
      'MSE buffers: ' + sourceBuffers.size,
      'Queued: ' + queueCount + ' (' + bytes(queueMemory) + ')',
      'Blocked / passed: ' + blocked + ' / ' + passed,
      'Errors: ' + errors
    ].join('\n');
  }

  observeRoot(document);
  probeAV1(true);

  setInterval(() => {
    selectVideo();
    processQueue();
    updateUI();
    probeAV1(false);
  }, 700);
})();