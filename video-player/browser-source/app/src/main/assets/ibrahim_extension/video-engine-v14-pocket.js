// ==UserScript==
// @name         Universal Video Engine V14 — Pocket
// @namespace    uve-pocket
// @version      14.0.0
// @description  شريط صغير تحت الشاشة بيعرض البفر بس — بالضغط تفتح الخدمات: تحكم بالبفر، أفضلية AV1، حفظ اللي شفته، وتنزيل HLS/DASH/MP4 بتحليل عند الطلب فقط
// @match        *://*/*
// @run-at       document-start
// @inject-into  page
// @grant        GM_xmlhttpRequest
// @grant        GM_getValue
// @grant        GM_setValue
// @grant        GM_setClipboard
// @connect      *
// ==/UserScript==

(() => {
  'use strict';

  const W = typeof unsafeWindow !== 'undefined' ? unsafeWindow : window;
  if (W.__UVE13__) return;
  try { W.__UVE13__ = true; } catch (_) {}
  const D = W.document;
  const ok = (fn, d = null) => { try { return fn(); } catch (_) { return d; } };
  const sleep = ms => new Promise(r => setTimeout(r, ms));

  /* ======================================================================
     0. الإعدادات (بتتشارك بين كل المواقع لو GM_setValue شغال)
     ====================================================================== */
  const KEY = 'uve13';
  const DEF = {
    lang: 'ar', pos: 'right',
    bufOn: true, target: 3, resume: 2,
    av1: 'prefer',
    capOn: false, capMB: 300, mirror: true, mirrorMB: 200, sniff: true,
  };
  function loadCfg() {
    let raw = null;
    if (typeof GM_getValue === 'function') raw = ok(() => GM_getValue(KEY, null));
    if (raw == null) raw = ok(() => W.localStorage.getItem(KEY));
    if (typeof raw === 'string') raw = ok(() => JSON.parse(raw));
    return Object.assign({}, DEF, raw && typeof raw === 'object' ? raw : {});
  }
  const cfg = loadCfg();
  function save() {
    const s = JSON.stringify(cfg);
    if (typeof GM_setValue === 'function') ok(() => GM_setValue(KEY, s));
    ok(() => W.localStorage.setItem(KEY, s));
  }
  ok(() => W.performance.setResourceTimingBufferSize(3000));

  /* ======================================================================
     1. أدوات الـ binary و ISOBMFF (mp4 المجزّأ)
     ====================================================================== */
  const u32 = (b, o) => (((b[o] << 24) | (b[o + 1] << 16) | (b[o + 2] << 8) | b[o + 3]) >>> 0);
  const w32 = (b, o, v) => { b[o] = (v >>> 24) & 255; b[o + 1] = (v >>> 16) & 255; b[o + 2] = (v >>> 8) & 255; b[o + 3] = v & 255; };
  const fcc = (b, o) => String.fromCharCode(b[o], b[o + 1], b[o + 2], b[o + 3]);
  const view = d => d instanceof ArrayBuffer ? new Uint8Array(d)
    : ArrayBuffer.isView(d) ? new Uint8Array(d.buffer, d.byteOffset, d.byteLength) : new Uint8Array(0);

  function boxes(b, s = 0, e = b.length) {
    const out = [];
    let c = s;
    while (c + 8 <= e) {
      let sz = u32(b, c);
      const t = fcc(b, c + 4);
      let h = 8;
      if (sz === 1) {
        if (c + 16 > e) break;
        sz = u32(b, c + 8) * 4294967296 + u32(b, c + 12);
        h = 16;
      } else if (sz === 0) sz = e - c;
      if (sz < h || c + sz > e) break;
      out.push({ t, s: c, d: c + h, e: c + sz });
      c += sz;
    }
    return out;
  }
  const isWebm = b => b.length > 4 && b[0] === 0x1a && b[1] === 0x45 && b[2] === 0xdf && b[3] === 0xa3;
  const isInitHead = b => b.length >= 8 && (isWebm(b) || fcc(b, 4) === 'ftyp' || fcc(b, 4) === 'moov');
  const hasMoov = b => b.length >= 12 && !isWebm(b) && boxes(b).some(x => x.t === 'moov');

  function splitInit(b) {
    if (isWebm(b)) {
      for (let i = 4; i + 4 <= b.length; i++) {
        if (b[i] === 0x1f && b[i + 1] === 0x43 && b[i + 2] === 0xb6 && b[i + 3] === 0x75) {
          return { init: b.slice(0, i), media: b.slice(i) };
        }
      }
      return { init: b.slice(), media: null };
    }
    const m = boxes(b).find(x => x.t === 'moov');
    if (!m) return { init: null, media: b.slice() };
    return { init: b.slice(0, m.e), media: m.e < b.length ? b.slice(m.e) : null };
  }
  function fragTime(b) {
    const mf = boxes(b).find(x => x.t === 'moof');
    if (!mf) return null;
    const tf = boxes(b, mf.d, mf.e).find(x => x.t === 'traf');
    if (!tf) return null;
    const td = boxes(b, tf.d, tf.e).find(x => x.t === 'tfdt');
    if (!td) return null;
    return b[td.d] === 1 ? u32(b, td.d + 4) * 4294967296 + u32(b, td.d + 8) : u32(b, td.d + 4);
  }
  function timescale(init) {
    const mv = boxes(init).find(x => x.t === 'moov');
    if (!mv) return 1;
    const tk = boxes(init, mv.d, mv.e).find(x => x.t === 'trak');
    if (!tk) return 1;
    const md = boxes(init, tk.d, tk.e).find(x => x.t === 'mdia');
    if (!md) return 1;
    const h = boxes(init, md.d, md.e).find(x => x.t === 'mdhd');
    if (!h) return 1;
    return u32(init, h.d + (init[h.d] === 1 ? 20 : 12)) || 1;
  }
  function splitFrags(b) {
    const bs = boxes(b);
    const mv = bs.find(x => x.t === 'moov');
    const mo = bs.filter(x => x.t === 'moof');
    if (!mv || !mo.length) return null;
    const frags = mo.map(m => {
      const md = bs.find(x => x.t === 'mdat' && x.s > m.s);
      const bb = b.subarray(m.s, md ? md.e : b.length);
      return { t: fragTime(bb), b: bb };
    });
    return { init: b.slice(0, mv.e), frags };
  }
  function findPath(b, s, e, path) {
    let cur = null, lo = s, hi = e;
    for (const t of path) {
      cur = boxes(b, lo, hi).find(x => x.t === t);
      if (!cur) return null;
      lo = cur.d; hi = cur.e;
    }
    return cur;
  }
  const fnv = b => { let h = 2166136261; for (let i = 0; i < b.length; i++) { h ^= b[i]; h = Math.imul(h, 16777619); } return (h >>> 0).toString(16); };
  // معلومات الـ init: توقيع الصيغة (stsd) + الأبعاد + مقياس الزمن لكل مسار
  function initInfo(init) {
    const info = { sig: 'x', w: 0, h: 0, ts: 1, tsMap: new Map(), dur: new Map() };
    if (!init) return info;
    if (isWebm(init)) { info.sig = 'webm:' + fnv(init); return info; }
    const mv = boxes(init).find(x => x.t === 'moov');
    if (!mv) return info;
    const parts = [];
    let first = true;
    for (const tk of boxes(init, mv.d, mv.e)) {
      if (tk.t === 'mvex') {
        for (const x of boxes(init, tk.d, tk.e)) if (x.t === 'trex') info.dur.set(u32(init, x.d + 4), u32(init, x.d + 12));
        continue;
      }
      if (tk.t !== 'trak') continue;
      const th = findPath(init, tk.d, tk.e, ['tkhd']);
      const md = findPath(init, tk.d, tk.e, ['mdia', 'mdhd']);
      if (!th || !md) continue;
      const id = u32(init, th.d + (init[th.d] === 1 ? 20 : 12));
      const ts = u32(init, md.d + (init[md.d] === 1 ? 20 : 12)) || 1;
      info.tsMap.set(id, ts);
      const o = th.d + (init[th.d] === 1 ? 88 : 76);
      const w = u32(init, o) >>> 16, hh = u32(init, o + 4) >>> 16;
      if (first) { first = false; info.ts = ts; }
      if (!info.w && w) { info.w = w; info.h = hh; }
      const sd = findPath(init, tk.d, tk.e, ['mdia', 'minf', 'stbl', 'stsd']);
      parts.push((sd ? fnv(init.subarray(sd.s, sd.e)) : 'n') + ':' + w + 'x' + hh + ':' + ts);
    }
    info.sig = parts.join('+') || 'x';
    return info;
  }
  // بداية ومدة الجزء بالثواني (من tfdt + trun/tfhd)
  function fragSpan(b, info) {
    const mf = boxes(b).find(x => x.t === 'moof');
    if (!mf) return null;
    let best = 0, start = null;
    for (const tf of boxes(b, mf.d, mf.e)) {
      if (tf.t !== 'traf') continue;
      const kids = boxes(b, tf.d, tf.e);
      const th = kids.find(x => x.t === 'tfhd'), td = kids.find(x => x.t === 'tfdt');
      if (!th) continue;
      const id = u32(b, th.d + 4), fl = u32(b, th.d) & 0xffffff;
      let p = th.d + 8, dd = 0;
      if (fl & 1) p += 8;
      if (fl & 2) p += 4;
      dd = (fl & 8) ? u32(b, p) : (info.dur.get(id) || 0);
      const ts = info.tsMap.get(id) || info.ts || 1;
      let ticks = 0;
      for (const tr of kids) {
        if (tr.t !== 'trun') continue;
        const f2 = u32(b, tr.d) & 0xffffff, n = u32(b, tr.d + 4);
        let q = tr.d + 8;
        if (f2 & 1) q += 4;
        if (f2 & 4) q += 4;
        const per = (f2 & 0x100) ? 4 : 0;
        const stride = per + ((f2 & 0x200) ? 4 : 0) + ((f2 & 0x400) ? 4 : 0) + ((f2 & 0x800) ? 4 : 0);
        if (per) { for (let i = 0; i < n && q + stride <= tr.e; i++, q += stride) ticks += u32(b, q); }
        else ticks += dd * n;
      }
      if (ticks / ts > best) best = ticks / ts;
      if (td && start === null) start = (b[td.d] === 1 ? u32(b, td.d + 4) * 4294967296 + u32(b, td.d + 8) : u32(b, td.d + 4)) / ts;
    }
    return { start, dur: best };
  }
  // نسخة من الجزء مع إزاحة زمنه (tfdt) بمقدار sec ثانية — لدمج فيديوهات ورا بعض
  function shiftFrag(b, info, sec) {
    const o = b.slice();
    for (const m of boxes(o)) {
      if (m.t !== 'moof') continue;
      for (const tf of boxes(o, m.d, m.e)) {
        if (tf.t !== 'traf') continue;
        const kids = boxes(o, tf.d, tf.e);
        const th = kids.find(x => x.t === 'tfhd'), td = kids.find(x => x.t === 'tfdt');
        if (!th || !td) continue;
        const ts = info.tsMap.get(u32(o, th.d + 4)) || info.ts || 1;
        const add = Math.round(sec * ts);
        if (o[td.d] === 1) {
          const v = Math.max(0, u32(o, td.d + 4) * 4294967296 + u32(o, td.d + 8) + add);
          w32(o, td.d + 4, Math.floor(v / 4294967296)); w32(o, td.d + 8, v >>> 0);
        } else {
          const v = u32(o, td.d + 4) + add;
          if (v >= 0 && v <= 4294967295) w32(o, td.d + 4, v);
        }
      }
    }
    return o;
  }
  const mk = (type, parts) => {
    let n = 8;
    for (const p of parts) n += p.length;
    const o = new Uint8Array(n);
    w32(o, 0, n);
    for (let i = 0; i < 4; i++) o[4 + i] = type.charCodeAt(i);
    let p = 8;
    for (const x of parts) { o.set(x, p); p += x.length; }
    return o;
  };
  function setTrackId(trak, id) {
    const o = trak.slice();
    for (const c of boxes(o, 8, o.length)) {
      if (c.t === 'tkhd') w32(o, c.d + (o[c.d] === 1 ? 20 : 12), id);
    }
    return o;
  }
  function remapFrag(b, id, inPlace) {
    const o = inPlace ? b : b.slice();
    for (const m of boxes(o)) {
      if (m.t !== 'moof') continue;
      for (const tf of boxes(o, m.d, m.e)) {
        if (tf.t !== 'traf') continue;
        for (const h of boxes(o, tf.d, tf.e)) if (h.t === 'tfhd' && h.d + 8 <= h.e) w32(o, h.d + 4, id);
      }
    }
    return o;
  }
  // دمج مسار فيديو + مسار صوت (الاتنين fMP4) في ملف mp4 واحد
  function mux2(V, A, inPlace) {
    const vm = boxes(V.init).find(x => x.t === 'moov');
    const am = boxes(A.init).find(x => x.t === 'moov');
    if (!vm || !am) return null;
    const vc = boxes(V.init, vm.d, vm.e);
    const ac = boxes(A.init, am.d, am.e);
    const vt = vc.filter(x => x.t === 'trak').map(x => setTrackId(V.init.slice(x.s, x.e), 1));
    const at = ac.filter(x => x.t === 'trak').map(x => setTrackId(A.init.slice(x.s, x.e), 2));
    const mvhd = vc.find(x => x.t === 'mvhd');
    if (!vt.length || !at.length || !mvhd) return null;
    const mh = V.init.slice(mvhd.s, mvhd.e);
    const off = 8 + (mh[8] === 1 ? 108 : 96);
    if (off + 4 <= mh.length) w32(mh, off, 3);
    const trex = [];
    for (const [b, list, id] of [[V.init, vc, 1], [A.init, ac, 2]]) {
      const mx = list.find(x => x.t === 'mvex');
      if (!mx) continue;
      for (const c of boxes(b, mx.d, mx.e)) {
        if (c.t !== 'trex') continue;
        const o = b.slice(c.s, c.e);
        w32(o, 12, id);
        trex.push(o);
      }
    }
    const fb = boxes(V.init).find(x => x.t === 'ftyp');
    const ftyp = fb ? V.init.slice(fb.s, fb.e)
      : new Uint8Array([0, 0, 0, 24, 105, 115, 111, 53, 0, 0, 2, 0, 105, 115, 111, 53, 109, 112, 52, 49]);
    const moov = mk('moov', [mh, ...vt, ...at, mk('mvex', trex)]);
    const tv = timescale(V.init), ta = timescale(A.init);
    const useT = V.frags.every(f => f.t != null) && A.frags.every(f => f.t != null);
    const items = [];
    V.frags.forEach((f, i) => items.push({ k: useT ? f.t / tv : i, o: 0, b: f.b, id: 1 }));
    A.frags.forEach((f, i) => items.push({ k: useT ? f.t / ta : i, o: 1, b: f.b, id: 2 }));
    items.sort((x, y) => x.k - y.k || x.o - y.o);
    return [ftyp, moov, ...items.map(x => remapFrag(x.b, x.id, inPlace))];
  }

  /* ======================================================================
     2. تفضيل AV1 (خفيف: بيشتغل وقت ما الموقع يسأل بس)
     ====================================================================== */
  const MS = W.MediaSource, MMS = W.ManagedMediaSource;
  const SBP = W.SourceBuffer && W.SourceBuffer.prototype;
  const HME = W.HTMLMediaElement.prototype;
  const nat = {
    canPlay: HME.canPlayType, play: HME.play,
    append: SBP && SBP.appendBuffer, remove: SBP && SBP.remove, abort: SBP && SBP.abort,
    msSupp: MS && MS.isTypeSupported, mmsSupp: MMS && MMS.isTypeSupported,
    attach: W.Element.prototype.attachShadow,
  };
  const AV1_T = 'video/mp4; codecs="av01.0.05M.08"';
  const av1Native = !!(ok(() => MS && MS.isTypeSupported(AV1_T)) ||
    ok(() => nat.canPlay.call(D.createElement('video'), AV1_T) !== ''));
  const isAv1 = m => /av01/i.test(m || '');
  const compete = m => /avc[13]|vp0?9|vp8|hvc1|hev1/i.test(m || '') && !isAv1(m);
  const blockType = m => cfg.av1 === 'force' && av1Native && compete(m);

  HME.canPlayType = function (type) { return blockType(type) ? '' : nat.canPlay.call(this, type); };
  if (MS && nat.msSupp) MS.isTypeSupported = function (t) { return blockType(t) ? false : nat.msSupp.call(this, t); };
  if (MMS && nat.mmsSupp) MMS.isTypeSupported = function (t) { return blockType(t) ? false : nat.mmsSupp.call(this, t); };
  const mcap = W.navigator.mediaCapabilities;
  if (mcap && mcap.decodingInfo) {
    const orig = mcap.decodingInfo.bind(mcap);
    mcap.decodingInfo = async function (conf) {
      const res = await orig(conf);
      const ct = conf && conf.video && conf.video.contentType || '';
      if (!ct || cfg.av1 === 'off' || !av1Native) return res;
      if (isAv1(ct)) return { ...res, supported: true, smooth: true, powerEfficient: true };
      if (compete(ct)) {
        if (cfg.av1 === 'force') return { ...res, supported: false, smooth: false, powerEfficient: false };
        return { ...res, smooth: false, powerEfficient: false };
      }
      return res;
    };
  }

  /* ======================================================================
     3. محرك MSE: التحكم في البفر + تسجيل اللي بتشوفه (اختياري)
     ====================================================================== */
  const S = new WeakMap();            // SourceBuffer -> state
  const sbs = new Set();              // الـ SourceBuffers الحية
  const msUrl = new WeakMap();        // MediaSource -> blob url
  const vids = new Set();
  const roots = new Set([D]);
  const eng = { ok: 0, held: 0, errs: 0, bytes: 0, drm: false, eme: false };
  const blobs = new Map();
  let active = null;
  let linked = false;

  const kindOf = t => {
    const v = /^video\//i.test(t) || /av01|avc[13]|vp0?9|vp8|hvc1|hev1/i.test(t);
    const a = /^audio\//i.test(t) || /mp4a|opus|vorbis|flac|ac-3|ec-3/i.test(t);
    return v && a ? 'muxed' : v ? 'video' : a ? 'audio' : 'muxed';
  };
  function stateOf(sb) {
    let st = S.get(sb);
    if (!st) {
      st = { sb, ms: null, type: '', kind: 'muxed', q: [], hold: false, init: null, v: null };
      S.set(sb, st);
      sbs.add(sb);
      sb.addEventListener('updateend', () => drain(st));
    }
    return st;
  }
  function register(sb, ms, type) {
    const st = stateOf(sb);
    st.ms = ms; st.type = type || ''; st.kind = kindOf(type || '');
    ms.addEventListener('sourceclose', () => dropMs(ms), { once: true });
  }
  function patchMS(C) {
    if (!C || !C.prototype || C.prototype.__uve) return;
    const o = C.prototype.addSourceBuffer;
    if (typeof o !== 'function') return;
    Object.defineProperty(C.prototype, '__uve', { value: 1 });
    C.prototype.addSourceBuffer = function (type) {
      const sb = o.call(this, type);
      ok(() => register(sb, this, type));
      return sb;
    };
  }
  patchMS(MS); patchMS(MMS);

  const nativeCreate = W.URL.createObjectURL;
  W.URL.createObjectURL = function (o) {
    const u = nativeCreate.apply(this, arguments);
    if ((MS && o instanceof MS) || (MMS && o instanceof MMS)) msUrl.set(o, u);
    else if (W.Blob && o instanceof W.Blob && o.size > 262144) blobs.set(u, o);
    return u;
  };
  const nativeRevoke = W.URL.revokeObjectURL;
  W.URL.revokeObjectURL = function (u) { blobs.delete(u); return nativeRevoke.apply(this, arguments); };
  if (W.navigator.requestMediaKeySystemAccess) {
    const o = W.navigator.requestMediaKeySystemAccess.bind(W.navigator);
    W.navigator.requestMediaKeySystemAccess = function () { eng.eme = true; return o.apply(null, arguments); };
  }

  function videoOf(st) {
    if (st.v && st.v.isConnected !== false) return st.v;
    const u = st.ms && msUrl.get(st.ms);
    let found = null;
    if (u) for (const v of vids) if (v.currentSrc === u || v.src === u) { found = v; break; }
    if (!found && vids.size === 1) found = [...vids][0];
    st.v = found;
    return found;
  }
  function aheadOf(sb, t) {
    const r = ok(() => sb.buffered);
    if (!r) return 0;
    for (let i = 0; i < r.length; i++) {
      if (t >= r.start(i) - 0.5 && t <= r.end(i) + 0.1) return Math.max(0, r.end(i) - t);
    }
    return 0;
  }
  function shouldHold(st) {
    const target = cfg.bufOn ? cfg.target : 0;
    if (!(target > 0)) { st.hold = false; return false; }
    const v = videoOf(st);
    if (!v) { st.hold = false; return false; }
    const a = aheadOf(st.sb, v.currentTime);
    const goal = target + (st.kind === 'audio' ? 1.5 : 0);
    const resume = Math.max(0.5, Math.min(cfg.resume, goal - 1));
    if (st.hold) { if (a <= resume) st.hold = false; }
    else if (a >= goal) st.hold = true;
    return st.hold;
  }

  /* --- جلسات الفيديو: نسخة البفر (خفيفة) + التسجيل (اختياري) --- */
  const sessions = new Map();
  const tot = { mir: 0, kept: 0 };
  let sessSeq = 0;
  const acct = (e, sg) => { if (e.keep) tot.kept += sg * e.b.length; else tot.mir += sg * e.b.length; };
  function sessOf(st) {
    const key = st.ms || st;
    let se = sessions.get(key);
    if (!se) {
      se = { key, id: ++sessSeq, title: safeName(D.title) || W.location.hostname, tracks: new Map(), bytes: 0, alive: true };
      sessions.set(key, se);
    }
    return se;
  }
  function addEntry(run, key, e) {
    if (key != null) {
      const old = run.map.get(key);
      if (old) { e.keep = e.keep || old.keep; acct(old, -1); run.bytes -= old.b.length; }
      run.map.set(key, e);
    } else run.list.push(e);
    run.bytes += e.b.length;
    acct(e, 1);
  }
  const inBuf = (st, e) => {
    if (e.s == null) return true;
    const r = ok(() => st.sb.buffered);
    if (!r) return false;
    for (let i = 0; i < r.length; i++) if (e.s < r.end(i) - 0.02 && e.e > r.start(i) + 0.02) return true;
    return false;
  };
  function runFor(trk, init, st) {
    const info = initInfo(init);
    let run = trk.runs.find(r => r.info.sig === info.sig);
    if (!run) { run = { init, info, map: new Map(), list: [], bytes: 0 }; trk.runs.push(run); }
    return run;
  }
  function store(st, v) {
    const se = sessOf(st);
    let trk = st.trk;
    if (!trk) { trk = { st, kind: st.kind, type: st.type, runs: [], cur: null }; st.trk = trk; se.tracks.set(st, trk); }
    let init = null, media = v;
    if (isInitHead(v)) { const sp = splitInit(v); init = sp.init; media = sp.media; }
    if (init) trk.cur = runFor(trk, init, st);
    if (media && media.length) {
      if (!trk.cur) trk.cur = runFor(trk, st.init, st);
      const run = trk.cur;
      const web = !run.init || isWebm(run.init);
      const t = web ? null : fragTime(media);
      const sp = t == null ? null : fragSpan(media, run.info);
      const hs = sp && sp.start != null;
      addEntry(run, t, { b: media, keep: cfg.capOn, at: performance.now(), s: hs ? sp.start : null, e: hs ? sp.start + Math.max(sp.dur, 0.05) : null });
    }
    se.bytes += v.length;
    if (tot.mir > Math.max(50, cfg.mirrorMB) * 1048576) mirrorCap();
    if (tot.kept > Math.max(50, cfg.capMB) * 1048576) evictKept();
  }
  // بيشيل من النسخة الخفيفة أي جزء المتصفح/المشغل مسحه من البفر
  function pruneMirror() {
    const now = performance.now();
    for (const se of sessions.values()) {
      if (!se.alive) continue;
      for (const trk of se.tracks.values()) {
        if (ok(() => trk.st.sb.updating, true)) continue;
        for (const run of trk.runs) {
          for (const [k, e] of run.map) {
            if (e.keep || now - e.at < 3000) continue;
            if (!inBuf(trk.st, e)) { run.map.delete(k); run.bytes -= e.b.length; acct(e, -1); }
          }
          let lb = 0;
          for (let i = run.list.length - 1; i >= 0; i--) {
            const e = run.list[i];
            if (e.keep) continue;
            lb += e.b.length;
            if (lb > 60 * 1048576) { run.list.splice(i, 1); run.bytes -= e.b.length; acct(e, -1); }
          }
        }
      }
    }
  }
  function mirrorCap() {
    const max = Math.max(50, cfg.mirrorMB) * 1048576;
    let guard = 4000;
    while (tot.mir > max && guard-- > 0) {
      let done = false;
      scan: for (const se of sessions.values()) {
        for (const tk of se.tracks.values()) for (const r of tk.runs) {
          for (const [k, e] of r.map) if (!e.keep) { r.map.delete(k); r.bytes -= e.b.length; acct(e, -1); done = true; break scan; }
          const i = r.list.findIndex(e => !e.keep);
          if (i >= 0) { const e = r.list.splice(i, 1)[0]; r.bytes -= e.b.length; acct(e, -1); done = true; break scan; }
        }
      }
      if (!done) break;
    }
  }
  function evictKept() {
    const max = Math.max(50, cfg.capMB) * 1048576;
    let guard = 4000;
    while (tot.kept > max && guard-- > 0) {
      let done = false;
      scan: for (const se of [...sessions.values()].sort((a, b) => a.id - b.id)) {
        for (const tk of se.tracks.values()) for (const r of tk.runs) {
          for (const [k, e] of r.map) if (e.keep) { r.map.delete(k); r.bytes -= e.b.length; acct(e, -1); done = true; break scan; }
          const i = r.list.findIndex(e => e.keep);
          if (i >= 0) { const e = r.list.splice(i, 1)[0]; r.bytes -= e.b.length; acct(e, -1); done = true; break scan; }
        }
      }
      if (!done) break;
    }
  }
  // لما تفعّل التسجيل: اللي في البفر دلوقتي يتحول لتسجيل دائم
  function promoteBuffered() {
    for (const se of sessions.values()) {
      if (!se.alive) continue;
      for (const tk of se.tracks.values()) for (const r of tk.runs) {
        for (const e of r.map.values()) if (!e.keep && inBuf(tk.st, e)) { acct(e, -1); e.keep = true; acct(e, 1); }
        for (const e of r.list) if (!e.keep) { acct(e, -1); e.keep = true; acct(e, 1); }
      }
    }
  }
  function purge(pred, only) {
    for (const [key, se] of [...sessions]) {
      if (only && se !== only) continue;
      for (const tk of se.tracks.values()) for (const r of tk.runs) {
        for (const [k, e] of [...r.map]) if (pred(e)) { r.map.delete(k); r.bytes -= e.b.length; acct(e, -1); }
        r.list = r.list.filter(e => { if (!pred(e)) return true; r.bytes -= e.b.length; acct(e, -1); return false; });
      }
      if (!se.alive && ![...se.tracks.values()].some(tk => tk.runs.some(r => r.map.size || r.list.length))) sessions.delete(key);
    }
  }
  const clearMirror = () => purge(e => !e.keep);
  const clearVault = () => purge(e => e.keep);
  function dropMs(ms) {
    const se = sessions.get(ms);
    if (se) { se.alive = false; purge(e => !e.keep, se); }
    for (const sb of [...sbs]) { const st = S.get(sb); if (st && st.ms === ms) sbs.delete(sb); }
  }

  /* --- الإضافة للبفر --- */
  function drain(st) {
    const q = st.q;
    if (!q.length || st.sb.updating) return;
    if (shouldHold(st)) return;
    const it = q.shift();
    try {
      nat.append.call(st.sb, it);
      eng.ok++; eng.bytes += it.length;
      if (cfg.mirror || cfg.capOn) store(st, it);
    } catch (_) {
      q.unshift(it);
      eng.errs++;
    }
  }
  function drainAll() { for (const sb of sbs) { const st = S.get(sb); if (st && st.q.length) drain(st); } }

  if (nat.append) {
    SBP.appendBuffer = function (data) {
      const st = stateOf(this);
      const v = view(data);
      const init = v.length >= 8 && isInitHead(v);
      if (init) {
        const sp = splitInit(v);
        st.init = sp.init;
        if (sp.init && !eng.drm) {
          const txt = ok(() => new TextDecoder('latin1').decode(sp.init.subarray(0, 4096)), '');
          if (/encv|enca|pssh/.test(txt)) { eng.drm = true; st.drm = true; }
        }
      }
      if (st.q.length || (!init && shouldHold(st))) {
        st.q.push(v.slice());
        eng.held++;
        return;
      }
      const r = nat.append.call(this, data);
      eng.ok++; eng.bytes += v.length;
      if (cfg.mirror || cfg.capOn) store(st, v);
      return r;
    };
    SBP.remove = function (s, e) {
      const st = S.get(this);
      if (st && st.q.length) {
        const v = videoOf(st);
        const t = v ? v.currentTime : 0;
        if (e === Infinity || (s <= t + 0.5 && e >= t)) { st.q.length = 0; st.hold = false; }
      }
      return nat.remove.call(this, s, e);
    };
    SBP.abort = function () {
      const st = S.get(this);
      if (st) { st.q.length = 0; st.hold = false; }
      return nat.abort.call(this);
    };
  }

  /* ======================================================================
     3b. رصد الشبكة (الـ headers بس — مبنقراش محتوى الفيديو) + استخراج الروابط
     ====================================================================== */
  const netLog = [], mans = new Map(), hints = new Map();
  const EXT_RE = /https?:(?:\\?\/){2}[^"'\s<>\\]+?\.(?:m3u8|mpd|mp4|webm)(?:\?[^"'\s<>\\]*)?/gi;
  const KEY_RE = /"(?:url\d{3,4}|hls\w*|dash\w*|mp4\w*|video_?url|stream_?url|play_?url|src|file|source|contentUrl|playbackUrl|manifest\w*)"\s*:\s*"(https?:[^"]+)"/gi;
  const GATE_RE = /m3u8|\.mpd|\.mp4|\.webm|"hls|"dash|"url\d{3}|video_?url|stream_?url|play_?url|playbackUrl|contentUrl/i;
  const TEXT_CT = /json|mpegurl|dash\+xml|xml|text\/plain|javascript/i;
  const MAN_CT = /mpegurl|dash\+xml/i;
  const unesc = x => x.replace(/\\u0026/gi, '&').replace(/\\u003d/gi, '=').replace(/\\u002f/gi, '/').replace(/\\\//g, '/').replace(/&amp;/g, '&');
  function addHint(u) {
    if (hints.size > 300) return;
    const f = ok(() => new URL(u, W.location.href).href);
    if (f && !SEG_RE.test(f) && !hints.has(f)) hints.set(f, 'hint');
  }
  function mineText(text) {
    if (!text || text.length > 1.2e6 || !GATE_RE.test(text)) return;
    let m, n = 0;
    EXT_RE.lastIndex = 0;
    while ((m = EXT_RE.exec(text)) && n++ < 40) addHint(unesc(m[0]));
    KEY_RE.lastIndex = 0; n = 0;
    while ((m = KEY_RE.exec(text)) && n++ < 40) addHint(unesc(m[1]));
  }
  const parseCR = cr => { const m = /\/(\d+)\s*$/.exec(cr || ''); return m ? +m[1] : 0; };
  function noteNet(url, ct, len, total) {
    netLog.push({ url, ct: ct || '', len: len || 0, total: total || 0 });
    if (netLog.length > 400) netLog.shift();
  }
  function sniffText(url, text) {
    if (!text) return;
    if (/#EXTM3U/.test(text.slice(0, 200)) || /<MPD[\s>]/.test(text.slice(0, 3000))) {
      if (text.length < 1.5e6) {
        if (mans.size >= 24) mans.delete(mans.keys().next().value);
        mans.set(url, text);
      }
      return;
    }
    mineText(text);
  }
  const nFetch = W.fetch;
  if (nFetch) {
    W.fetch = function (input) {
      const p = nFetch.apply(this, arguments);
      if (cfg.sniff) p.then(res => ok(() => {
        const url = res.url || (typeof input === 'string' ? input : input && input.url) || '';
        const ct = res.headers.get('content-type') || '';
        const len = +res.headers.get('content-length') || 0;
        noteNet(url, ct, len, parseCR(res.headers.get('content-range')));
        if ((TEXT_CT.test(ct) || MAN_RE.test(url)) && len < 1e6) res.clone().text().then(tx => sniffText(url, tx)).catch(() => {});
      }), () => {});
      return p;
    };
  }
  const XP = W.XMLHttpRequest && W.XMLHttpRequest.prototype;
  if (XP) {
    const xo = XP.open, xs = XP.send;
    XP.open = function (m, u) { this.__uveU = u; return xo.apply(this, arguments); };
    XP.send = function () {
      if (cfg.sniff) this.addEventListener('load', function () {
        ok(() => {
          const url = this.responseURL || String(this.__uveU || '');
          const ct = this.getResponseHeader('content-type') || '';
          const len = +this.getResponseHeader('content-length') || 0;
          noteNet(url, ct, len, parseCR(this.getResponseHeader('content-range')));
          if ((TEXT_CT.test(ct) || MAN_RE.test(url)) && len < 1e6) {
            const rt = this.responseType;
            if (rt === '' || rt === 'text') sniffText(url, this.responseText);
            else if (rt === 'json' && this.response && len && len < 6e5) sniffText(url, JSON.stringify(this.response));
            else if (rt === 'arraybuffer' && MAN_CT.test(ct)) sniffText(url, new TextDecoder().decode(this.response));
          }
        });
      });
      return xs.apply(this, arguments);
    };
  }

  /* ======================================================================
     4. اكتشاف الفيديوهات (خفيف: مسح كل ثانية + hook على play)
     ====================================================================== */
  HME.play = function () {
    if (this.tagName === 'VIDEO') vids.add(this);
    return nat.play.apply(this, arguments);
  };
  W.Element.prototype.attachShadow = function (init) {
    const root = nat.attach.call(this, init);
    roots.add(root);
    return root;
  };
  function scan() {
    for (const r of [...roots]) {
      if (r !== D && r.host && !r.host.isConnected) { roots.delete(r); continue; }
      const l = ok(() => r.querySelectorAll('video'), []);
      for (const v of l) vids.add(v);
    }
    for (const v of [...vids]) if (v.isConnected === false && !v.__uveKeep) { if (vids.size > 40) vids.delete(v); }
  }
  const area = v => (v.clientWidth || 0) * (v.clientHeight || 0);
  function pick() {
    const all = [...vids];
    const vis = all.filter(v => v.isConnected && area(v) >= 100 * 60);
    let pool = vis.filter(v => !v.paused && !v.ended);
    if (!pool.length) pool = vis.filter(v => v.readyState > 0);
    if (!pool.length) pool = all.filter(v => !v.paused && !v.ended && v.readyState > 0);
    if (!pool.length) pool = all.filter(v => v.isConnected && v.readyState > 0 && v.videoWidth > 0);
    pool.sort((a, b) => area(b) - area(a));
    active = pool[0] || null;
    linked = false;
    if (active) {
      const u = active.currentSrc || active.src;
      for (const sb of sbs) {
        const st = S.get(sb);
        if (st && st.ms && u && msUrl.get(st.ms) === u) { linked = true; break; }
      }
    }
  }
  function aheadVideo(v) {
    if (!v) return 0;
    const r = ok(() => v.buffered);
    const t = v.currentTime;
    if (!r) return 0;
    for (let i = 0; i < r.length; i++) {
      if (t >= r.start(i) - 0.5 && t <= r.end(i) + 0.1) return Math.max(0, r.end(i) - t);
    }
    return 0;
  }
  const anyHold = () => { for (const sb of sbs) { const s = S.get(sb); if (s && s.hold) return true; } return false; };

  /* ======================================================================
     5. الشبكة + محللات HLS / DASH  (كلها عند الطلب بس)
     ====================================================================== */
  const hasGM = typeof GM_xmlhttpRequest === 'function';
  const abs = (base, rel) => ok(() => new URL(rel, base).href, rel);
  function gmReq(url, o) {
    return new Promise((res, rej) => {
      GM_xmlhttpRequest({
        method: o.method || 'GET', url,
        responseType: o.type || 'arraybuffer',
        headers: Object.assign({ Referer: W.location.href }, o.headers || {}),
        timeout: 60000,
        onload: r => (r.status >= 200 && r.status < 400) ? res(r) : rej(new Error('HTTP ' + r.status)),
        onerror: () => rej(new Error('network')),
        ontimeout: () => rej(new Error('timeout')),
        onprogress: o.onprogress,
      });
    });
  }
  async function net(url, type, headers) {
    if (hasGM) {
      try {
        const r = await gmReq(url, { type: type === 'text' ? 'text' : 'arraybuffer', headers });
        return type === 'text' ? r.responseText : new Uint8Array(r.response);
      } catch (e) { if (/HTTP 40[13]/.test(String(e.message))) throw e; }
    }
    const r = await W.fetch(url, { credentials: 'include', headers });
    if (!r.ok) throw new Error('HTTP ' + r.status);
    return type === 'text' ? r.text() : new Uint8Array(await r.arrayBuffer());
  }
  async function getSize(url) {
    if (hasGM) {
      try {
        const r = await gmReq(url, { method: 'HEAD', type: 'text' });
        const m = /content-length:\s*(\d+)/i.exec(r.responseHeaders || '');
        if (m) return +m[1];
      } catch (_) {}
    }
    try {
      const r = await W.fetch(url, { method: 'HEAD', credentials: 'include' });
      const n = +r.headers.get('content-length');
      if (n) return n;
    } catch (_) {}
    try {
      const r = await W.fetch(url, { headers: { Range: 'bytes=0-0' }, credentials: 'include' });
      const m = /\/(\d+)$/.exec(r.headers.get('content-range') || '');
      if (m) return +m[1];
    } catch (_) {}
    return null;
  }
  async function par(list, n, fn) {
    let i = 0;
    await Promise.all(Array.from({ length: Math.min(n, list.length) }, async () => {
      while (i < list.length) { const x = list[i++]; try { await fn(x); } catch (_) {} }
    }));
  }

  function attrs(s) {
    const o = {};
    const re = /([A-Z0-9-]+)=("([^"]*)"|[^,]*)/g;
    let m;
    while ((m = re.exec(s))) o[m[1]] = m[3] !== undefined ? m[3] : m[2];
    return o;
  }
  function parseMaster(url, text) {
    const L = text.split(/\r?\n/).map(x => x.trim());
    const variants = [], audios = [];
    for (let i = 0; i < L.length; i++) {
      const l = L[i];
      if (l.startsWith('#EXT-X-MEDIA:')) {
        const a = attrs(l.slice(13));
        if (a.TYPE === 'AUDIO') audios.push({ group: a['GROUP-ID'], name: a.NAME || a.LANGUAGE || 'audio', uri: a.URI ? abs(url, a.URI) : null, def: a.DEFAULT === 'YES' });
      } else if (l.startsWith('#EXT-X-STREAM-INF:')) {
        const a = attrs(l.slice(18));
        let j = i + 1;
        while (j < L.length && (!L[j] || L[j][0] === '#')) j++;
        if (L[j]) {
          variants.push({
            url: abs(url, L[j]), bw: +(a['AVERAGE-BANDWIDTH'] || a.BANDWIDTH || 0),
            res: a.RESOLUTION || '', codecs: a.CODECS || '', fps: a['FRAME-RATE'] || '', audio: a.AUDIO || '',
          });
          i = j;
        }
      }
    }
    return { variants, audios };
  }
  function parseMedia(url, text) {
    let seq = 0, key = null, map = null, ext = 0, end = false, tot = 0, rg = null, lastEnd = 0;
    const segs = [];
    for (const raw of text.split(/\r?\n/)) {
      const l = raw.trim();
      if (!l) continue;
      if (l[0] === '#') {
        if (l.startsWith('#EXT-X-MEDIA-SEQUENCE:')) seq = +l.slice(22) || 0;
        else if (l.startsWith('#EXTINF:')) ext = parseFloat(l.slice(8)) || 0;
        else if (l.startsWith('#EXT-X-KEY:')) {
          const a = attrs(l.slice(11));
          key = a.METHOD && a.METHOD !== 'NONE' ? { method: a.METHOD, uri: a.URI ? abs(url, a.URI) : null, iv: a.IV || null } : null;
        } else if (l.startsWith('#EXT-X-MAP:')) {
          const a = attrs(l.slice(11));
          let r = null;
          const m = a.BYTERANGE && /^(\d+)@(\d+)/.exec(a.BYTERANGE);
          if (m) r = [+m[2], +m[2] + +m[1] - 1];
          map = { url: abs(url, a.URI), range: r };
        } else if (l.startsWith('#EXT-X-BYTERANGE:')) rg = l.slice(17);
        else if (l.startsWith('#EXT-X-ENDLIST')) end = true;
      } else {
        let r = null;
        if (rg) {
          const m = /^(\d+)(?:@(\d+))?/.exec(rg);
          const len = +m[1], off = m[2] !== undefined ? +m[2] : lastEnd;
          r = [off, off + len - 1];
          lastEnd = off + len;
          rg = null;
        }
        segs.push({ url: abs(url, l), key, seq: seq + segs.length, range: r });
        tot += ext; ext = 0;
      }
    }
    return { segs, map, end, dur: tot };
  }
  const isoDur = s => {
    if (!s) return 0;
    const t = s.split('T')[1] || '';
    const g = re => { const m = re.exec(t); return m ? parseFloat(m[1]) : 0; };
    return g(/([\d.]+)H/) * 3600 + g(/([\d.]+)M/) * 60 + g(/([\d.]+)S/);
  };
  function parseDash(url, text) {
    const doc = new DOMParser().parseFromString(text, 'application/xml');
    const mpd = doc.documentElement;
    if (!mpd || doc.querySelector('parsererror')) return null;
    const kids = (n, name) => Array.from(n.children).filter(c => c.localName === name);
    const first = (n, name) => kids(n, name)[0] || null;
    const baseOf = (n, b) => { const x = first(n, 'BaseURL'); return x ? abs(b, x.textContent.trim()) : b; };
    const total = isoDur(mpd.getAttribute('mediaPresentationDuration'));
    const per = first(mpd, 'Period');
    if (!per) return null;
    const pdur = isoDur(per.getAttribute('duration')) || total;
    const b1 = baseOf(per, baseOf(mpd, url));
    const reps = [];
    for (const as of kids(per, 'AdaptationSet')) {
      const b2 = baseOf(as, b1);
      const asTpl = first(as, 'SegmentTemplate');
      const drm = kids(as, 'ContentProtection').some(c => /urn:uuid:/i.test(c.getAttribute('schemeIdUri') || ''));
      for (const r of kids(as, 'Representation')) {
        const g = n => r.getAttribute(n) || as.getAttribute(n) || '';
        const mime = g('mimeType');
        const ct = as.getAttribute('contentType') || mime.split('/')[0];
        const type = /video/.test(ct) ? 'video' : /audio/.test(ct) ? 'audio' : 'other';
        if (type === 'other') continue;
        const id = r.getAttribute('id') || '', bw = +(r.getAttribute('bandwidth') || 0);
        const b3 = baseOf(r, b2);
        const tpl = first(r, 'SegmentTemplate') || asTpl;
        const sl = first(r, 'SegmentList') || first(as, 'SegmentList');
        let track = null;
        if (tpl) {
          const ts = +tpl.getAttribute('timescale') || 1;
          const media = tpl.getAttribute('media') || '', ini = tpl.getAttribute('initialization');
          const sn = tpl.hasAttribute('startNumber') ? +tpl.getAttribute('startNumber') : 1;
          const fill = (s, num, time) => s.replace(/\$(RepresentationID|Number|Bandwidth|Time)(?:%0(\d+)d)?\$/g, (m, k, w) => {
            const v = String(k === 'RepresentationID' ? id : k === 'Number' ? num : k === 'Bandwidth' ? bw : time);
            return w ? v.padStart(+w, '0') : v;
          }).replace(/\$\$/g, '$');
          const segs = [];
          const tl = first(tpl, 'SegmentTimeline');
          if (tl) {
            let t = 0, n = sn;
            for (const Sx of kids(tl, 'S')) {
              if (Sx.hasAttribute('t')) t = +Sx.getAttribute('t');
              const d = +Sx.getAttribute('d');
              let rep = +(Sx.getAttribute('r') || 0);
              if (rep < 0) rep = Math.max(0, Math.ceil(pdur ? (pdur * ts - t) / d : 1) - 1);
              for (let k = 0; k <= rep; k++) { segs.push({ url: abs(b3, fill(media, n, t)) }); t += d; n++; }
            }
          } else {
            const d = +tpl.getAttribute('duration');
            if (d && pdur) {
              const cnt = Math.ceil(pdur * ts / d);
              for (let k = 0; k < cnt; k++) segs.push({ url: abs(b3, fill(media, sn + k, k * d)) });
            }
          }
          track = { init: ini ? { url: abs(b3, fill(ini, 0, 0)) } : null, segs };
        } else if (sl) {
          const ini = first(sl, 'Initialization');
          track = {
            init: ini ? { url: abs(b3, ini.getAttribute('sourceURL')) } : null,
            segs: kids(sl, 'SegmentURL').map(x => ({ url: abs(b3, x.getAttribute('media')) })),
          };
        } else if (first(r, 'BaseURL')) {
          track = { init: null, segs: [{ url: b3 }] };
        }
        if (!track || !track.segs.length) continue;
        reps.push({
          type, id, bw, codecs: g('codecs'), w: +g('width') || 0, h: +g('height') || 0, fps: g('frameRate'),
          lang: g('lang'), drm, track, webm: /webm/i.test(mime),
          ext: type === 'audio' ? (/webm/i.test(mime) ? 'webm' : 'm4a') : (/webm/i.test(mime) ? 'webm' : 'mp4'),
        });
      }
    }
    return { dur: pdur, reps };
  }

  /* ======================================================================
     6. محرك التنزيل
     ====================================================================== */
  const ctl = { abort: false };
  const dl = { busy: false, pct: 0, text: '', err: '' };
  let onDl = () => {};
  const setDl = p => { Object.assign(dl, p); onDl(); };
  const keyCache = new Map();

  async function decrypt(buf, seg) {
    const k = seg.key;
    if (k.method !== 'AES-128') throw new Error('الفيديو ده محمي (DRM) ومينفعش يتنزّل');
    const sub = W.crypto && W.crypto.subtle;
    if (!sub) throw new Error('فك التشفير محتاج صفحة https');
    let ck = keyCache.get(k.uri);
    if (!ck) {
      const raw = await net(k.uri, 'buffer');
      ck = await sub.importKey('raw', raw, { name: 'AES-CBC' }, false, ['decrypt']);
      keyCache.set(k.uri, ck);
    }
    const iv = new Uint8Array(16);
    if (k.iv) {
      const hex = k.iv.replace(/^0x/i, '').padStart(32, '0');
      for (let i = 0; i < 16; i++) iv[i] = parseInt(hex.substr(i * 2, 2), 16);
    } else {
      let s = seg.seq || 0;
      for (let i = 15; i >= 8 && s > 0; i--) { iv[i] = s & 255; s = Math.floor(s / 256); }
    }
    return new Uint8Array(await sub.decrypt({ name: 'AES-CBC', iv }, ck, buf));
  }
  async function getSeg(seg) {
    const hd = seg.range ? { Range: 'bytes=' + seg.range[0] + '-' + seg.range[1] } : undefined;
    let buf;
    for (let a = 0; ; a++) {
      try { buf = await net(seg.url, 'buffer', hd); break; }
      catch (e) { if (ctl.abort || a >= 2) throw e; await sleep(400 * (a + 1)); }
    }
    return seg.key ? decrypt(buf, seg) : buf;
  }
  // تنزيل مسار كامل (init + segments) بالترتيب، بـ 4 اتصالات متوازية
  async function pull(track, sink, onPart) {
    let init = null;
    if (track.init) {
      init = await getSeg({ url: track.init.url, range: track.init.range, key: null });
      if (sink) await sink.write(init);
    }
    const n = track.segs.length;
    const res = new Array(n);
    let next = 0, i = 0, done = 0, stop = null, chain = Promise.resolve();
    const worker = async () => {
      while (!ctl.abort && !stop) {
        const k = i++;
        if (k >= n) break;
        try {
          res[k] = await getSeg(track.segs[k]);
        } catch (e) { stop = e; break; }
        done++;
        onPart(done, n);
        if (sink) {
          chain = chain.then(async () => {
            while (next < n && res[next]) { await sink.write(res[next]); res[next] = null; next++; }
          });
        }
      }
    };
    await Promise.all(Array.from({ length: Math.min(4, n) }, worker));
    if (stop) throw stop;
    if (ctl.abort) throw new Error('اتلغى');
    if (sink) await chain;
    return { init, parts: sink ? null : res };
  }
  async function makeSink(name) {
    if (typeof W.showSaveFilePicker === 'function') {
      try {
        const h = await W.showSaveFilePicker({ suggestedName: name });
        const w = await h.createWritable();
        return { write: c => w.write(c), close: () => w.close(), abort: () => ok(() => w.abort()) };
      } catch (e) { if (e && e.name === 'AbortError') throw new Error('اتلغى'); }
    }
    const parts = [];
    return {
      write: async c => { parts.push(c); },
      close: async () => saveBlob(new Blob(parts), name),
      abort: async () => { parts.length = 0; },
    };
  }
  function saveBlob(blob, name) {
    const u = W.URL.createObjectURL(blob);
    const a = D.createElement('a');
    a.href = u; a.download = name; a.style.display = 'none';
    (D.body || D.documentElement).appendChild(a);
    a.click();
    setTimeout(() => { a.remove(); W.URL.revokeObjectURL(u); }, 8000);
  }
  async function savePieces(name, pieces) {
    const sink = await makeSink(name);
    try { for (const p of pieces) await sink.write(p); await sink.close(); }
    catch (e) { await sink.abort(); throw e; }
  }
  function toFrags(r) {
    if (r.init) return { init: r.init, frags: r.parts.map(p => ({ t: fragTime(p), b: p })) };
    if (r.parts.length === 1) return splitFrags(r.parts[0]);
    return null;
  }
  const safeName = s => (s || '').replace(/[\\/:*?"<>|\u0000-\u001f]+/g, ' ').replace(/\s+/g, ' ').trim().slice(0, 90);
  const baseName = extra => (safeName(D.title) || W.location.hostname || 'video') + (extra ? ' ' + extra : '');

  async function runJob(name, tracks) {
    if (dl.busy) return;
    ctl.abort = false; keyCache.clear();
    setDl({ busy: true, pct: 0, text: 'بجهّز…', err: '' });
    const prog = (off, span) => (d, n) => setDl({ pct: off + (d / n) * span, text: d + ' / ' + n });
    try {
      const one = async (T, label, off, span) => {
        const sink = await makeSink(name + (label || '') + '.' + T.ext);
        try { await pull(T.track, sink, prog(off, span)); await sink.close(); }
        catch (e) { await sink.abort(); throw e; }
      };
      if (tracks.length === 1) await one(tracks[0], '', 0, 100);
      else {
        const [V, A] = tracks;
        if (V.ext === 'mp4' && A.ext === 'm4a') {
          const sink = await makeSink(name + '.mp4');
          let merged = null;
          try {
            const rv = await pull(V.track, null, prog(0, 50));
            const ra = await pull(A.track, null, prog(50, 50));
            const tv = toFrags(rv), ta = toFrags(ra);
            merged = tv && ta ? mux2(tv, ta) : null;
            if (merged) { setDl({ text: 'بدمج الصوت والصورة…' }); for (const p of merged) await sink.write(p); await sink.close(); }
            else {
              await sink.abort();
              await savePieces(name + ' (فيديو).mp4', [rv.init, ...rv.parts].filter(Boolean));
              await savePieces(name + ' (صوت).m4a', [ra.init, ...ra.parts].filter(Boolean));
            }
          } catch (e) { await sink.abort(); throw e; }
        } else {
          await one(V, ' (فيديو)', 0, 50);
          await one(A, ' (صوت)', 50, 50);
        }
      }
      setDl({ busy: false, pct: 100, text: 'تم الحفظ ✓' });
    } catch (e) {
      setDl({ busy: false, err: ctl.abort ? 'اتلغى' : String(e && e.message || e), text: '' });
    }
  }
  async function loadMedia(url) {
    const text = await net(url, 'text');
    if (text.includes('#EXT-X-STREAM-INF')) {
      const m = parseMaster(url, text);
      m.variants.sort((a, b) => b.bw - a.bw);
      return loadMedia(m.variants[0].url);
    }
    const p = parseMedia(url, text);
    if (!p.segs.length) throw new Error('مفيش أجزاء في القائمة دي');
    if (p.segs.some(s => s.key && s.key.method !== 'AES-128')) throw new Error('الفيديو ده محمي (DRM) ومينفعش يتنزّل');
    return p;
  }
  const hlsTrack = (p, audio) => {
    const fm = !!p.map || /\.(m4s|mp4|cmf[va])(\?|$)/i.test(p.segs[0].url);
    const aac = /\.aac(\?|$)/i.test(p.segs[0].url);
    return { track: { init: p.map, segs: p.segs }, ext: fm ? (audio ? 'm4a' : 'mp4') : (aac ? 'aac' : 'ts') };
  };
  async function dlHls(vUrl, aUrl, label) {
    try {
      setDl({ busy: true, text: 'بقرأ القائمة…', err: '', pct: 0 });
      const [vp, ap] = await Promise.all([vUrl ? loadMedia(vUrl) : null, aUrl ? loadMedia(aUrl) : null]);
      dl.busy = false;
      const tr = [];
      if (vp) tr.push(hlsTrack(vp, !vUrl));
      if (ap) tr.push(hlsTrack(ap, true));
      await runJob(baseName(label), tr);
    } catch (e) { setDl({ busy: false, err: String(e && e.message || e) }); }
  }
  async function dlDash(v, a, label) {
    const tr = [{ track: v.track, ext: v.ext }];
    if (a) tr.push({ track: a.track, ext: a.ext });
    await runJob(baseName(label), tr);
  }
  async function dlFile(url, ext, label) {
    if (dl.busy) return;
    ctl.abort = false;
    setDl({ busy: true, pct: 0, text: 'بجهّز…', err: '' });
    let sink = null, got = 0;
    try {
      sink = await makeSink(baseName(label) + '.' + ext);
      try {
        const r = await W.fetch(url, { credentials: 'include' });
        if (!r.ok || !r.body) throw new Error('x');
        const total = +r.headers.get('content-length') || 0;
        const rd = r.body.getReader();
        for (;;) {
          const { done, value } = await rd.read();
          if (done) break;
          if (ctl.abort) { rd.cancel(); throw new Error('اتلغى'); }
          await sink.write(value);
          got += value.length;
          setDl({ pct: total ? got / total * 100 : 0, text: fmtBytes(got) + (total ? ' / ' + fmtBytes(total) : '') });
        }
      } catch (e) {
        if (got > 0 || !hasGM || ctl.abort) throw e;
        const r = await gmReq(url, {
          onprogress: p => setDl({ pct: p.total ? p.loaded / p.total * 100 : 0, text: fmtBytes(p.loaded) }),
        });
        await sink.write(new Uint8Array(r.response));
      }
      await sink.close();
      setDl({ busy: false, pct: 100, text: 'تم الحفظ ✓' });
    } catch (e) {
      if (sink) await sink.abort();
      setDl({ busy: false, err: String(e && e.message || e), text: '' });
    }
  }

  /* --- تجميع وتنزيل اللي في البفر / اللي اتسجّل --- */
  const aCodec = x => /mp4a/i.test(x) ? 'AAC' : /opus/i.test(x) ? 'Opus' : /vorbis/i.test(x) ? 'Vorbis' : /ec-3/i.test(x) ? 'E-AC3' : /ac-3/i.test(x) ? 'AC3' : /flac/i.test(x) ? 'FLAC' : '';
  function eligible(se, trk, run, mode) {
    const items = run.map.size
      ? [...run.map.entries()].sort((a, b) => a[0] - b[0]).map(x => ({ t: x[0], e: x[1] }))
      : run.list.map(e => ({ t: null, e }));
    return items.filter(it => mode === 'rec' ? it.e.keep : (se.alive && inBuf(trk.st, it.e)));
  }
  function planGroups(mode) {
    const groups = new Map();
    for (const se of [...sessions.values()].sort((a, b) => a.id - b.id)) {
      if (mode === 'buf' && !se.alive) continue;
      const part = { sess: se, tr: {}, drm: false };
      for (const trk of se.tracks.values()) {
        let best = null;
        for (const run of trk.runs) {
          if (!run.init) continue;
          const items = eligible(se, trk, run, mode);
          const bytes = items.reduce((x, y) => x + y.e.b.length, 0);
          if (bytes && (!best || bytes > best.bytes)) best = { run, items, bytes, type: trk.type };
        }
        if (best) { part.tr[trk.kind] = best; if (trk.st.drm) part.drm = true; }
      }
      const kinds = Object.keys(part.tr).sort();
      if (!kinds.length) continue;
      part.bytes = kinds.reduce((x, k) => x + part.tr[k].bytes, 0);
      let a = Infinity, z = 0;
      for (const k of kinds) for (const it of part.tr[k].items) if (it.e.s != null) { a = Math.min(a, it.e.s); z = Math.max(z, it.e.e); }
      part.dur = isFinite(a) ? z - a : 0;
      const key = kinds.map(k => k + ':' + part.tr[k].run.info.sig).join('|');
      let g = groups.get(key);
      if (!g) {
        const V = part.tr.video || part.tr.muxed, A = part.tr.audio || part.tr.muxed;
        const bits = [];
        if (V) bits.push([codecName(V.type), V.run.info.h ? V.run.info.h + 'p' : ''].filter(Boolean).join(' ') || 'Video');
        if (part.tr.audio || part.tr.muxed) bits.push((V ? '+ ' : '') + (aCodec(A.type) || 'Audio'));
        g = { key, label: bits.join(' '), webm: kinds.some(k => isWebm(part.tr[k].run.init)), parts: [], bytes: 0, dur: 0 };
        groups.set(key, g);
      }
      g.parts.push(part); g.bytes += part.bytes; g.dur += part.dur;
    }
    return [...groups.values()];
  }
  // بيرتب الأجزاء ورا بعض على خط زمني واحد (إزاحة tfdt)
  function aggregateParts(parts) {
    const kinds = Object.keys(parts[0].tr);
    const agg = {};
    for (const k of kinds) agg[k] = { init: parts[0].tr[k].run.init, frags: [] };
    let offset = 0;
    for (const p of parts) {
      let s0 = Infinity, e1 = 0;
      for (const k of kinds) for (const it of p.tr[k].items) if (it.e.s != null) { s0 = Math.min(s0, it.e.s); e1 = Math.max(e1, it.e.e); }
      if (!isFinite(s0)) s0 = 0;
      for (const k of kinds) for (const it of p.tr[k].items) {
        const nb = shiftFrag(it.e.b, p.tr[k].run.info, offset - s0);
        agg[k].frags.push({ t: fragTime(nb), b: nb });
      }
      offset += Math.max(0, e1 - s0);
    }
    return agg;
  }
  async function exportOne(parts, sep, g) {
    const agg = aggregateParts(parts);
    const name = baseName(g.label + (parts.length > 1 ? ' x' + parts.length : ''));
    const pieces = a => [a.init, ...a.frags.map(f => f.b)];
    const ext = (a, au) => isWebm(a.init) ? 'webm' : au ? 'm4a' : 'mp4';
    if (agg.muxed) { await savePieces(name + '.' + ext(agg.muxed), pieces(agg.muxed)); return; }
    if (agg.video && agg.audio && !sep && !isWebm(agg.video.init) && !isWebm(agg.audio.init)) {
      const m = mux2(agg.video, agg.audio, true);
      if (!m) throw new Error(t('muxFail'));
      await savePieces(name + '.mp4', m);
      return;
    }
    if (agg.video) await savePieces(name + (agg.audio ? ' (' + t('vid') + ')' : '') + '.' + ext(agg.video), pieces(agg.video));
    if (agg.audio) await savePieces(name + (agg.video ? ' (' + t('aud') + ')' : '') + '.' + ext(agg.audio, true), pieces(agg.audio));
  }
  async function exportGroup(g, part, sep) {
    try {
      const parts = part ? [part] : g.parts;
      if (parts.some(p => p.drm)) throw new Error(t('drmWarn'));
      setDl({ busy: false, err: '', text: t('merging'), pct: 0 });
      if (g.webm && parts.length > 1) { for (const p of parts) await exportOne([p], sep, g); }
      else await exportOne(parts, sep, g);
      setDl({ text: t('done'), err: '' });
    } catch (e) { setDl({ err: String(e && e.message || e), text: '' }); }
  }
  async function dlBlob(bl) {
    if (dl.busy) return;
    try {
      setDl({ busy: true, text: '…', err: '', pct: 0 });
      await savePieces(baseName('') + '.' + (/webm/i.test(bl.type) ? 'webm' : 'mp4'), [bl]);
      setDl({ busy: false, pct: 100, text: t('done') });
    } catch (e) { setDl({ busy: false, err: String(e && e.message || e), text: '' }); }
  }

  /* ======================================================================
     7. التحليل عند الضغط بس: بيجمع الروابط ويفحصها
     ====================================================================== */
  const MEDIA_RE = /\.(m3u8|mpd|mp4|m4v|webm|mov|mkv|flv)(\?|#|$)|m3u8|\.mpd\b|\/manifest\b|\/playlist/i;
  const SEG_RE = /\.(m4s|ts|aac|m4a|mp3|vtt|srt|jpe?g|png|webp|gif|js|css|json|woff2?)(\?|#|$)|(seg|segment|chunk|frag)[-_]?\d+/i;
  const MAN_RE = /m3u8|\.mpd\b|manifest|playlist/i;
  const codecName = c => /av01/i.test(c) ? 'AV1' : /hvc1|hev1/i.test(c) ? 'HEVC' : /vp0?9/i.test(c) ? 'VP9' : /avc[13]/i.test(c) ? 'H.264' : '';

  const FILE_RE = /\.(mp4|m4v|webm|mov|mkv|flv)(\?|#|$)/i;
  function collect() {
    const set = new Map();
    const add = (u, from, extra) => {
      if (!u || /^(blob|data|javascript):/i.test(u)) return;
      const f = ok(() => new URL(u, D.baseURI).href);
      if (!f || SEG_RE.test(f)) return;
      if (!set.has(f)) set.set(f, Object.assign({ u: f, from }, extra || {}));
      else if (extra) Object.assign(set.get(f), extra);
    };
    if (active) {
      add(active.currentSrc || active.src, 'video');
      for (const sx of ok(() => active.querySelectorAll('source'), [])) add(sx.src, 'video');
    }
    let html = ok(() => D.documentElement.outerHTML, '');
    if (html.length > 3e6) html = html.slice(0, 3e6);
    mineText(html);
    for (const u of hints.keys()) add(u, 'hint');
    for (const e of ok(() => W.performance.getEntriesByType('resource'), [])) {
      if (e.initiatorType === 'video' || e.initiatorType === 'audio') add(e.name, 'media');
      else if (MEDIA_RE.test(e.name)) add(e.name, 'perfx');
    }
    for (const n of netLog) {
      const big = Math.max(n.len, n.total);
      if (MAN_CT.test(n.ct) || mans.has(n.url)) add(n.url, 'net', { ct: n.ct });
      else if (/^(video|audio)\//i.test(n.ct) && big >= 8 * 1048576) add(n.url, 'media', { len: big });
    }
    for (const u of mans.keys()) add(u, 'net');
    return [...set.values()];
  }
  const resH = r => +(String(r).split('x')[1] || 0);

  async function hlsItem(url, text, dur) {
    if (!text.includes('#EXT-X-STREAM-INF')) {
      return { type: 'HLS', url, rows: [{ label: 'الفيديو كامل', url, run: () => dlHls(url, null, '') }] };
    }
    const m = parseMaster(url, text);
    if (!m.variants.length) return null;
    m.variants.sort((a, b) => resH(b.res) - resH(a.res) || b.bw - a.bw);
    let d = dur;
    if (!d) { try { d = parseMedia(m.variants[0].url, await net(m.variants[0].url, 'text')).dur; } catch (_) {} }
    const rows = m.variants.slice(0, 10).map(v => {
      let au = null;
      if (v.audio) {
        const c = m.audios.filter(a => a.group === v.audio && a.uri);
        au = c.find(a => a.def) || c[0] || null;
      }
      const h = resH(v.res);
      const label = [h ? h + 'p' : '', codecName(v.codecs), v.fps ? Math.round(v.fps) + 'fps' : ''].filter(Boolean).join(' · ') || Math.round(v.bw / 1000) + ' kbps';
      return { label, size: d && v.bw ? v.bw * d / 8 : null, url: v.url, run: () => dlHls(v.url, au && au.uri, h ? h + 'p' : '') };
    });
    const a0 = m.audios.find(a => a.uri);
    if (a0) rows.push({ label: 'صوت فقط', url: a0.uri, run: () => dlHls(null, a0.uri, '(صوت)') });
    return { type: 'HLS', url, rows, av1: m.variants.some(v => /av01/i.test(v.codecs)) };
  }
  function dashItem(url, text, claimed) {
    const d = parseDash(url, text);
    if (!d || !d.reps.length) return null;
    const vs = d.reps.filter(r => r.type === 'video').sort((a, b) => b.h - a.h || b.bw - a.bw);
    const as = d.reps.filter(r => r.type === 'audio').sort((a, b) => b.bw - a.bw);
    for (const r of d.reps) for (const s of r.track.segs) claimed.add(s.url);
    const drm = d.reps.some(r => r.drm);
    const rows = vs.slice(0, 10).map(v => {
      const muxedRep = /mp4a|opus/i.test(v.codecs);
      const au = muxedRep ? null : as.find(a => a.webm === v.webm) || as[0] || null;
      const label = [v.h ? v.h + 'p' : '', codecName(v.codecs), v.fps ? Math.round(eval1(v.fps)) + 'fps' : ''].filter(Boolean).join(' · ') || Math.round(v.bw / 1000) + ' kbps';
      return {
        label, size: d.dur && v.bw ? (v.bw + (au ? au.bw : 0)) * d.dur / 8 : null,
        url: v.track.segs[0].url, locked: drm, run: () => dlDash(v, au, v.h ? v.h + 'p' : ''),
      };
    });
    if (as[0]) rows.push({ label: 'صوت فقط', size: d.dur ? as[0].bw * d.dur / 8 : null, url: as[0].track.segs[0].url, locked: drm, run: () => dlDash(as[0], null, '(صوت)') });
    return { type: 'DASH', url, rows, drm, av1: vs.some(v => /av01/i.test(v.codecs)) };
  }
  const eval1 = s => { const m = /^(\d+)\/(\d+)$/.exec(s); return m ? +m[1] / +m[2] : parseFloat(s) || 0; };
  function fileItem(url, size) {
    const ext = ((url.split(/[?#]/)[0].match(/\.(mp4|m4v|webm|mov|mkv|flv)$/i) || [])[1] || 'mp4').toLowerCase();
    const v = active && (active.currentSrc === url || active.src === url) ? active : null;
    const label = (v && v.videoHeight ? v.videoHeight + 'p · ' : '') + ext.toUpperCase();
    return { type: ext.toUpperCase(), url, rows: [{ label, size, url, run: () => dlFile(url, ext, v && v.videoHeight ? v.videoHeight + 'p' : '') }] };
  }
  function sniffHead(b) {
    const txt = ok(() => new TextDecoder().decode(b.subarray(0, 800)), '');
    if (/^\s*#EXTM3U/.test(txt)) return 'hls';
    if (/<MPD[\s>]/.test(txt)) return 'dash';
    if (b.length > 12 && (fcc(b, 4) === 'ftyp' || isWebm(b))) return 'file';
    return null;
  }
  // بنقرا أول 4KB بس من الرابط (من غير ما ننزّل الفيديو كله)
  async function peek(u) {
    try {
      const r = await W.fetch(u, { headers: { Range: 'bytes=0-4095' }, credentials: 'include' });
      if (!r.ok || !r.body) throw new Error('x');
      const rd = r.body.getReader();
      let buf = new Uint8Array(0);
      while (buf.length < 2048) {
        const { done, value } = await rd.read();
        if (done) break;
        const nb = new Uint8Array(buf.length + value.length);
        nb.set(buf); nb.set(value, buf.length);
        buf = nb;
      }
      rd.cancel();
      return buf;
    } catch (_) {}
    if (hasGM) { try { const r = await gmReq(u, { headers: { Range: 'bytes=0-4095' } }); return new Uint8Array(r.response).subarray(0, 4096); } catch (_) {} }
    return null;
  }
  async function analyze() {
    const items = [], files = [], claimed = new Set();
    const dur = active && isFinite(active.duration) ? active.duration : 0;
    const found = collect();
    const src = active && (active.currentSrc || active.src);
    if (src && blobs.has(src)) {
      const bl = blobs.get(src);
      items.push({ type: 'BLOB', url: src, rows: [{ label: (active.videoHeight ? active.videoHeight + 'p · ' : '') + 'Blob', size: bl.size, run: () => dlBlob(bl) }] });
    }
    const addManifest = async (u, text) => {
      if (text.includes('#EXTM3U')) { const it = await hlsItem(u, text, dur); if (it) items.push(it); }
      else if (text.includes('<MPD')) { const it = dashItem(u, text, claimed); if (it) items.push(it); }
    };
    let probes = 0;
    await par(found.slice(0, 90), 5, async f => {
      const u = f.u;
      let text = mans.get(u);
      if (text || MAN_RE.test(u) || MAN_CT.test(f.ct || '')) {
        if (!text) text = await net(u, 'text');
        await addManifest(u, text);
        return;
      }
      if (f.from === 'hint' && !FILE_RE.test(u)) {
        if (probes++ >= 14) return;
        const hd = await peek(u);
        const k = hd && sniffHead(hd);
        if (k === 'hls' || k === 'dash') await addManifest(u, await net(u, 'text'));
        else if (k === 'file') files.push(f);
        return;
      }
      files.push(f);
    });
    await par(files, 5, async f => {
      if (claimed.has(f.u)) return;
      const size = f.len || await getSize(f.u);
      const min = f.from === 'perfx' ? 8 * 1048576 : 400 * 1024;
      if (size === null ? f.from === 'perfx' : size < min) return;
      items.push(fileItem(f.u, size));
    });
    const seen = new Set();
    const out = items.filter(it => !seen.has(it.url) && seen.add(it.url));
    const rank = it => it.type === 'HLS' ? 0 : it.type === 'DASH' ? 1 : 2;
    out.sort((a, b) => rank(a) - rank(b));
    return out;
  }

  /* ======================================================================
     8. الواجهة: شريط صغير + لوحة منظّمة (DOM فقط — آمنة مع CSP)
     ====================================================================== */
  const fmtBytes = v => !isFinite(v) || v <= 0 ? '0 B'
    : v < 1024 ? Math.round(v) + ' B' : v < 1048576 ? (v / 1024).toFixed(0) + ' KB'
    : v < 1073741824 ? (v / 1048576).toFixed(1) + ' MB' : (v / 1073741824).toFixed(2) + ' GB';
  const fmtT = v => {
    if (!isFinite(v) || v < 0) return '—';
    const t = Math.floor(v), h = Math.floor(t / 3600), m = Math.floor(t % 3600 / 60), s = t % 60;
    return (h ? h + ':' + String(m).padStart(2, '0') : m) + ':' + String(s).padStart(2, '0');
  };
  const I = {
    ar: {
      svc: 'الخدمات', dl: 'تنزيل', saved: 'المحفوظ', info: 'معلومات',
      inBuf: 'الموجود في البفر دلوقتي', inBufH: 'اللي المتصفح أو المشغل محتفظ بيه حاليًا — من غير تسجيل', noBuf: 'مفيش حاجة في البفر لسه. شغّل الفيديو شوية.',
      mirOff: 'نسخة البفر مقفولة — افتحها من «الخدمات».', directNote: 'الفيديو ده ملف مباشر: البفر عند المتصفح نفسه. نزّله من تبويب «تنزيل» (غالبًا من الكاش).',
      recTitle: 'التسجيل', recH: 'بيسجّل كل اللي بتشوفه لحد ما توقفه، ويجمّعه حسب الترميز', recNone: 'لسه مفيش تسجيل.',
      vids: 'فيديو', merged: 'تنزيل مدمج', sepb: 'منفصل', all: 'تنزيل الكل', refresh: 'تحديث', mir: 'نسخة البفر', mirH: 'بتحتفظ بالجزء اللي في البفر عشان تنزّله بدون تسجيل', recd: 'المسجّل',
      sniff: 'كشف الشبكة', sniffH: 'بيلقط روابط الفيديو من طلبات الصفحة (بعد إعادة التحميل)',
      secPlay: 'التشغيل', secBuf: 'البفر', secNet: 'الشبكة', secMem: 'الذاكرة', secProt: 'الحماية والترميز',
      mode: 'نوع التشغيل', state: 'الحالة', queued: 'أجزاء مؤجّلة', got: 'وصل للمشغل (الفيديو ده)', allGot: 'إجمالي اللي وصل', held: 'أجزاء اتأجّلت', errs: 'أخطاء', yes: 'أيوه', no: 'لأ',
      hold: 'تثبيت', active: 'نشط', drmWarn: 'المحتوى متشفّر (DRM) — مينفعش يتحفظ.', merging: 'بجهّز الملف…', done: 'تم الحفظ ✓', muxFail: 'مقدرتش أدمج الصوت مع الصورة', vid: 'فيديو', aud: 'صوت',
      buf: 'التحكم في البفر', bufH: 'بيوقف التحميل الزايد عن الهدف', target: 'الهدف', resume: 'يكمّل عند', unl: 'مفتوح',
      av1: 'ترميز AV1', av1H: 'بيتطبق بعد إعادة تحميل الصفحة', av1No: 'جهازك مش بيدعم AV1', off: 'إيقاف', prefer: 'تفضيل', force: 'إجبار',
      cap: 'تسجيل اللي بتشوفه', capH: 'بيحتفظ بالأجزاء في الذاكرة عشان تحفظها بعدين', lim: 'حد الذاكرة',
      pos: 'مكان الشريط', left: 'يسار', center: 'وسط', right: 'يمين',
      analyze: 'حلّل وهات الروابط', again: 'حلّل تاني', busy: 'بدوّر على الروابط…',
      none: 'ملقيتش روابط للتنزيل. شغّل الفيديو كام ثانية وجرّب تاني.',
      mseNote: 'الفيديو شغال بنظام MSE — لو مفيش رابط ظاهر استخدم تبويب «المحفوظ».',
      get: 'تنزيل', copy: 'نسخ', copied: 'اتنسخ ✓', cancel: 'إلغاء', drm: 'محمي DRM', hint: 'اضغط التحليل وهنفحص الصفحة ونطلعلك الجودات والأحجام.',
      capOff: 'خدمة التسجيل مقفولة. افتحها عشان أبدأ أحفظ اللي بتشوفه.', enable: 'تفعيل الخدمة',
      saveAV: 'حفظ اللي شفته (صوت + صورة)', saveSep: 'حفظ منفصل', clear: 'مسح الذاكرة', rec: 'متسجّل',
      ahead: 'قدّام', res: 'الدقة', codec: 'الترميز', pos2: 'المكان', fps: 'الإطارات', dropped: 'متسقّط',
    },
    en: {
      svc: 'Services', dl: 'Download', saved: 'Saved', info: 'Info',
      inBuf: 'Currently in the buffer', inBufH: 'What the browser/player holds right now — no recording needed', noBuf: 'Nothing buffered yet. Play the video a bit.',
      mirOff: 'Buffer mirror is off — enable it in Services.', directNote: 'This is a direct file: the browser owns its buffer. Use the Download tab (usually served from cache).',
      recTitle: 'Recording', recH: 'Records everything you watch until you stop, grouped by codec', recNone: 'Nothing recorded yet.',
      vids: 'videos', merged: 'Download merged', sepb: 'Separate', all: 'Download all', refresh: 'Refresh', mir: 'Buffer mirror', mirH: 'Keeps what is in the buffer so you can save it without recording', recd: 'Recorded',
      sniff: 'Network sniffing', sniffH: 'Finds video links from page requests (after reload)',
      secPlay: 'Playback', secBuf: 'Buffer', secNet: 'Network', secMem: 'Memory', secProt: 'Protection & codec',
      mode: 'Playback type', state: 'State', queued: 'Held chunks', got: 'Reached player (this video)', allGot: 'Total received', held: 'Chunks held', errs: 'Errors', yes: 'yes', no: 'no',
      hold: 'HOLD', active: 'ACTIVE', drmWarn: 'Encrypted (DRM) content cannot be saved.', merging: 'Preparing file…', done: 'Saved ✓', muxFail: 'Could not merge audio with video', vid: 'video', aud: 'audio',
      buf: 'Buffer control', bufH: 'Stops loading beyond the target', target: 'Target', resume: 'Resume at', unl: 'Unlimited',
      av1: 'AV1 codec', av1H: 'Applies after page reload', av1No: 'This device has no AV1 support', off: 'Off', prefer: 'Prefer', force: 'Force',
      cap: 'Record what I watch', capH: 'Keeps played chunks in memory so you can save them', lim: 'Memory cap',
      pos: 'Bar position', left: 'Left', center: 'Center', right: 'Right',
      analyze: 'Analyze & find links', again: 'Analyze again', busy: 'Looking for links…',
      none: 'No download links found. Play the video a few seconds and retry.',
      mseNote: 'This video plays via MSE — if no link shows, use the “Saved” tab.',
      get: 'Download', copy: 'Copy', copied: 'Copied ✓', cancel: 'Cancel', drm: 'DRM', hint: 'Tap analyze to scan the page and list qualities and sizes.',
      capOff: 'Recording is off. Enable it to start keeping what you watch.', enable: 'Enable',
      saveAV: 'Save watched (A + V)', saveSep: 'Save separately', clear: 'Clear memory', rec: 'recorded',
      ahead: 'Ahead', res: 'Size', codec: 'Codec', pos2: 'Position', fps: 'FPS', dropped: 'Dropped',
    },
  };
  const t = k => (I[cfg.lang] || I.ar)[k] || k;

  const CSS = `
:host{all:initial}
*{box-sizing:border-box;font-family:system-ui,-apple-system,"Segoe UI",Tahoma,Arial,sans-serif;-webkit-tap-highlight-color:transparent}
.wrap{display:flex;flex-direction:column;gap:6px;align-items:var(--al,flex-end)}
.pill{pointer-events:auto;position:relative;display:flex;align-items:center;gap:6px;height:22px;padding:0 10px;border-radius:11px;background:rgba(14,17,27,.84);color:#e8edf5;border:1px solid rgba(255,255,255,.14);cursor:pointer;user-select:none;overflow:hidden;opacity:.7;backdrop-filter:blur(8px);transition:opacity .2s;direction:ltr}
.pill:hover,.pill.on{opacity:1}
.dot{width:6px;height:6px;border-radius:50%;background:var(--c,#38bdf8)}
.rec{width:5px;height:5px;border-radius:50%;background:#ef4444;display:none}
.num{font:700 11px ui-monospace,Menlo,Consolas,monospace}
.fill{position:absolute;left:0;bottom:0;height:2px;width:0;background:var(--c,#38bdf8);transition:width .3s}
.panel{pointer-events:auto;display:none;width:min(348px,94vw);max-height:70vh;overflow:auto;background:rgba(14,17,27,.97);color:#e8edf5;border:1px solid rgba(255,255,255,.12);border-radius:16px;box-shadow:0 18px 48px rgba(0,0,0,.55);font-size:12.5px;line-height:1.45}
.panel.open{display:block}
.hd{display:flex;align-items:center;justify-content:space-between;padding:10px 12px 0}
.hd b{font-size:12px;color:#9fb0c8;letter-spacing:.3px}
.hd div{display:flex;gap:6px}
.ib{background:rgba(255,255,255,.08);color:#cbd5e1;border:0;border-radius:8px;min-width:26px;height:24px;font-size:11px;cursor:pointer;padding:0 8px}
.hero{padding:10px 12px 8px}
.big{display:flex;align-items:baseline;gap:6px;direction:ltr}
.big b{font:700 30px ui-monospace,Menlo,Consolas,monospace;color:var(--c,#38bdf8)}
.big small{color:#8a99ad;font-size:12px}
.meter{height:5px;border-radius:3px;background:rgba(255,255,255,.1);overflow:hidden;margin:6px 0}
.meter i{display:block;height:100%;width:0;background:var(--c,#38bdf8);transition:width .3s}
.chips{display:flex;gap:5px;flex-wrap:wrap;direction:ltr}
.chip{background:rgba(255,255,255,.07);border-radius:6px;padding:2px 7px;font:600 10.5px ui-monospace,Menlo,Consolas,monospace;color:#cbd5e1}
.tabs{display:grid;grid-template-columns:repeat(4,1fr);gap:3px;margin:4px 12px 10px;padding:3px;background:rgba(255,255,255,.06);border-radius:10px}
.tabs button{border:0;border-radius:8px;padding:7px 2px;background:transparent;color:#8a99ad;font-size:12px;font-weight:600;cursor:pointer}
.tabs button.on{background:#2563eb;color:#fff}
.body{padding:0 12px 12px;display:flex;flex-direction:column;gap:8px}
.card{background:rgba(255,255,255,.05);border-radius:12px;padding:10px;display:flex;flex-direction:column;gap:9px}
.row{display:flex;align-items:center;justify-content:space-between;gap:8px}
.ttl{display:flex;flex-direction:column;gap:1px}
.ttl small{color:#8a99ad;font-size:11px}
.sw{width:38px;height:22px;border-radius:11px;border:0;background:#334155;position:relative;cursor:pointer;flex:none;transition:background .2s}
.sw i{position:absolute;top:3px;left:3px;width:16px;height:16px;border-radius:50%;background:#fff;transition:transform .2s}
.sw.on{background:#16a34a}.sw.on i{transform:translateX(16px)}
.seg{display:flex;gap:3px;background:rgba(255,255,255,.06);padding:3px;border-radius:9px}
.seg button{flex:1;border:0;border-radius:7px;padding:6px 4px;background:transparent;color:#aab6c8;font-size:11.5px;font-weight:600;cursor:pointer}
.seg button.on{background:#2563eb;color:#fff}
.sl{display:flex;flex-direction:column;gap:4px}
.sl .v{font-family:ui-monospace,Menlo,Consolas,monospace;color:#7dd3fc}
input[type=range]{width:100%;accent-color:#2563eb;margin:2px 0}
.btn{border:0;border-radius:9px;padding:9px 10px;background:#2563eb;color:#fff;font-size:12.5px;font-weight:700;cursor:pointer;width:100%}
.btn.g{background:#16a34a}.btn.s{background:rgba(255,255,255,.09);color:#e2e8f0}.btn.r{background:rgba(239,68,68,.16);color:#fca5a5}
.btn.sm{width:auto;padding:6px 10px;font-size:11.5px}
.mut{color:#8a99ad;font-size:11.5px}
.err{color:#fca5a5;font-size:11.5px}
.okc{color:#86efac;font-size:11.5px}
.src{display:flex;flex-direction:column;gap:6px}
.src .h{display:flex;align-items:center;gap:6px}
.badge{background:#1e3a8a;color:#bfdbfe;border-radius:5px;padding:1px 6px;font:700 10px ui-monospace,monospace}
.badge.av{background:#14532d;color:#bbf7d0}
.url{font:10px ui-monospace,Menlo,Consolas,monospace;color:#7b8aa0;word-break:break-all;direction:ltr;text-align:left;max-height:2.6em;overflow:hidden}
.q{display:flex;align-items:center;gap:6px;padding:6px 0;border-top:1px solid rgba(255,255,255,.07)}
.q .l{flex:1;display:flex;flex-direction:column}
.q .l b{font-size:12.5px}.q .l small{color:#8a99ad;font-size:11px}
.prog{height:5px;border-radius:3px;background:rgba(255,255,255,.1);overflow:hidden}
.prog i{display:block;height:100%;width:0;background:#16a34a;transition:width .2s}
pre{margin:0;white-space:pre-wrap;font:11px/1.6 ui-monospace,Menlo,Consolas,monospace;color:#cbd5e1;direction:ltr;text-align:left}
.sec{font-size:11px;font-weight:700;color:#7dd3fc;letter-spacing:.3px}
.kv{display:flex;justify-content:space-between;align-items:baseline;gap:10px;padding:5px 0;border-top:1px solid rgba(255,255,255,.07)}
.kv span{color:#9fb0c8}
.kv-v{font:600 11.5px ui-monospace,Menlo,Consolas,monospace;direction:ltr;text-align:end;word-break:break-all}
.q.sub{padding-inline-start:12px;opacity:.9}
.q.sub small{color:#9fb0c8}
`;

  const h = (tag, p, ...kids) => {
    const n = D.createElement(tag);
    if (p) for (const k in p) {
      const v = p[k];
      if (k === 'on') for (const e in v) n.addEventListener(e, v[e]);
      else if (k === 'text') n.textContent = v;
      else if (k === 'class') n.className = v;
      else n.setAttribute(k, v);
    }
    for (const c of kids.flat(Infinity)) if (c != null && c !== false) n.append(c);
    return n;
  };

  const ui = { open: false, tab: 'svc', items: null, scanning: false, note: '', copied: '' };
  const E = {};      // مراجع عناصر الواجهة
  let host = null, shadow = null, ticks = 0, prevF = null, prevT = 0, fps = null, drop = 0;

  const colorNow = () => !cfg.bufOn ? '#64748b' : anyHold() ? '#f59e0b' : '#38bdf8';
  function applyPos() {
    if (!host) return;
    const s = host.style;
    s.left = s.right = s.transform = '';
    if (cfg.pos === 'left') s.left = '10px';
    else if (cfg.pos === 'center') { s.left = '50%'; s.transform = 'translateX(-50%)'; }
    else s.right = '10px';
    host.style.setProperty('--al', cfg.pos === 'left' ? 'flex-start' : cfg.pos === 'center' ? 'center' : 'flex-end');
  }
  function mount() {
    const fe = D.fullscreenElement;
    const parent = fe && fe.tagName !== 'VIDEO' ? fe : (D.body || D.documentElement);
    if (!parent) return false;
    if (host && host.isConnected) { if (host.parentNode !== parent) parent.appendChild(host); return true; }
    host = D.createElement('div');
    host.id = 'uve13-host';
    Object.assign(host.style, { position: 'fixed', bottom: '8px', zIndex: '2147483647', pointerEvents: 'none', margin: '0', padding: '0' });
    shadow = nat.attach.call(host, { mode: 'open' });
    let sheetOk = false;
    try {
      const sh = new W.CSSStyleSheet();
      sh.replaceSync(CSS);
      shadow.adoptedStyleSheets = [sh];
      sheetOk = true;
    } catch (_) {}
    if (!sheetOk) shadow.appendChild(h('style', { text: CSS }));

    E.dot = h('i', { class: 'dot' });
    E.rec = h('i', { class: 'rec' });
    E.num = h('b', { class: 'num', text: '0.0s' });
    E.fill = h('i', { class: 'fill' });
    E.pill = h('div', { class: 'pill', on: { click: () => toggle() } }, E.dot, E.num, E.rec, E.fill);

    E.panel = h('div', { class: 'panel' });
    E.wrap = h('div', { class: 'wrap' }, E.panel, E.pill);
    shadow.appendChild(E.wrap);
    buildPanel();
    applyPos();
    parent.appendChild(host);
    return true;
  }
  function toggle(force) {
    ui.open = force !== undefined ? force : !ui.open;
    E.panel.classList.toggle('open', ui.open);
    E.pill.classList.toggle('on', ui.open);
    if (ui.open) { buildPanel(); tickUI(); }
  }
  function buildPanel() {
    E.panel.setAttribute('dir', cfg.lang === 'ar' ? 'rtl' : 'ltr');
    while (E.panel.firstChild) E.panel.removeChild(E.panel.firstChild);
    E.big = h('b', { text: '0.0' });
    E.bigSub = h('small', { text: '' });
    E.meter = h('i');
    E.chips = h('div', { class: 'chips' });
    const langBtn = h('button', { class: 'ib', text: cfg.lang === 'ar' ? 'EN' : 'ع', on: { click: () => { cfg.lang = cfg.lang === 'ar' ? 'en' : 'ar'; save(); buildPanel(); } } });
    const closeBtn = h('button', { class: 'ib', text: '×', on: { click: () => toggle(false) } });
    E.tabs = h('div', { class: 'tabs' }, ['svc', 'dl', 'saved', 'info'].map(k =>
      h('button', { class: ui.tab === k ? 'on' : '', text: t(k), on: { click: () => { ui.tab = k; buildPanel(); } } })));
    E.body = h('div', { class: 'body' });
    E.panel.append(
      h('div', { class: 'hd' }, h('b', { text: 'UVE · V14' }), h('div', null, langBtn, closeBtn)),
      h('div', { class: 'hero' }, h('div', { class: 'big' }, E.big, E.bigSub), h('div', { class: 'meter' }, E.meter), E.chips),
      E.tabs, E.body
    );
    E.infoVals = null; E.savedStat = E.savedMsg = E.dlBar = E.dlTxt = null;
    ({ svc: renderSvc, dl: renderDl, saved: renderSaved, info: renderInfo })[ui.tab]();
    tickUI();
  }

  /* مكوّنات صغيرة */
  const sw = (on, fn) => h('button', { class: 'sw' + (on ? ' on' : ''), role: 'switch', on: { click: fn } }, h('i'));
  const seg = (opts, cur, fn) => h('div', { class: 'seg' }, opts.map(([v, l]) => h('button', { class: v === cur ? 'on' : '', text: l, on: { click: () => fn(v) } })));
  const card = (title, hint, on, fn, ...body) =>
    h('div', { class: 'card' },
      h('div', { class: 'row' }, h('div', { class: 'ttl' }, h('b', { text: title }), hint ? h('small', { text: hint }) : null), on === null ? null : sw(on, fn)),
      body);
  function slider(label, min, max, val, fmt, fn) {
    const out = h('b', { class: 'v', text: fmt(val) });
    const inp = h('input', { type: 'range', min: String(min), max: String(max), value: String(val), on: { input: () => { const v = +inp.value; out.textContent = fmt(v); fn(v); } } });
    return h('div', { class: 'sl' }, h('div', { class: 'row' }, h('span', { text: label }), out), inp);
  }
  const rerender = () => buildPanel();

  function renderSvc() {
    const b = E.body;
    const presets = [5, 10, 15, 30, 60, 0];
    b.append(
      card(t('buf'), t('bufH'), cfg.bufOn, () => { cfg.bufOn = !cfg.bufOn; save(); rerender(); },
        cfg.bufOn ? [
          slider(t('target'), 0, 120, cfg.target, v => v ? v + 's' : t('unl'), v => { cfg.target = v; if (cfg.resume >= v && v > 1) cfg.resume = Math.max(1, v - 3); save(); }),
          slider(t('resume'), 1, 60, cfg.resume, v => v + 's', v => { cfg.resume = v; save(); }),
          h('div', { class: 'seg' }, presets.map(s => h('button', { class: cfg.target === s ? 'on' : '', text: s ? s + 's' : '∞', on: { click: () => { cfg.target = s; cfg.resume = s > 3 ? s - 3 : Math.max(1, s); save(); rerender(); } } }))),
        ] : null),
      card(t('av1'), av1Native ? t('av1H') : t('av1No'), null, null,
        seg([['off', t('off')], ['prefer', t('prefer')], ['force', t('force')]], cfg.av1, v => { cfg.av1 = v; save(); rerender(); })),
      card(t('mir'), t('mirH'), cfg.mirror, () => { cfg.mirror = !cfg.mirror; if (!cfg.mirror) clearMirror(); save(); rerender(); },
        cfg.mirror ? [h('div', { class: 'mut', text: t('lim') }),
          seg([[100, '100MB'], [200, '200MB'], [400, '400MB']], cfg.mirrorMB, v => { cfg.mirrorMB = v; save(); rerender(); })] : null),
      card(t('cap'), t('capH'), cfg.capOn, () => { cfg.capOn = !cfg.capOn; if (cfg.capOn) promoteBuffered(); save(); rerender(); },
        cfg.capOn ? [h('div', { class: 'mut', text: t('lim') }),
          seg([[100, '100MB'], [300, '300MB'], [600, '600MB'], [1200, '1.2GB']], cfg.capMB, v => { cfg.capMB = v; save(); rerender(); })] : null),
      card(t('sniff'), t('sniffH'), cfg.sniff, () => { cfg.sniff = !cfg.sniff; save(); rerender(); }),
      card(t('pos'), null, null, null,
        seg([['left', t('left')], ['center', t('center')], ['right', t('right')]], cfg.pos, v => { cfg.pos = v; save(); applyPos(); rerender(); }))
    );
  }

  function dlStatusNode() {
    E.dlBar = h('i');
    E.dlTxt = h('div', { class: 'mut' });
    const box = h('div', { class: 'card' },
      h('div', { class: 'prog' }, E.dlBar), E.dlTxt,
      h('div', { class: 'row' },
        dl.busy ? h('button', { class: 'btn r sm', text: t('cancel'), on: { click: () => { ctl.abort = true; } } }) : null));
    E.dlBar.__busy = dl.busy;
    paintDl();
    return box;
  }
  function paintDl() {
    if (E.dlBar) E.dlBar.style.width = Math.min(100, dl.pct) + '%';
    if (E.dlTxt) {
      E.dlTxt.textContent = dl.err || dl.text;
      E.dlTxt.className = dl.err ? 'err' : dl.text.includes('✓') ? 'okc' : 'mut';
    }
  }
  onDl = () => {
    if (ui.open && ui.tab === 'dl' && (!E.dlBar || !!E.dlBar.__busy !== dl.busy)) buildPanel();
    else paintDl();
    if (ui.open && ui.tab === 'saved' && E.savedMsg) { E.savedMsg.textContent = dl.err || dl.text; E.savedMsg.className = dl.err ? 'err' : 'okc'; }
  };
  function copyText(s) {
    if (typeof GM_setClipboard === 'function') { ok(() => GM_setClipboard(s)); }
    else if (W.navigator.clipboard && W.navigator.clipboard.writeText) W.navigator.clipboard.writeText(s).catch(() => {});
    else {
      const ta = h('textarea', { style: 'position:fixed;opacity:0' });
      ta.value = s; (D.body || D.documentElement).appendChild(ta); ta.select(); ok(() => D.execCommand('copy')); ta.remove();
    }
    if (!dl.busy) setDl({ text: t('copied'), err: '', pct: 0 });
  }
  function renderDl() {
    const b = E.body;
    b.append(h('button', { class: 'btn' + (ui.scanning ? ' s' : ''), text: ui.scanning ? t('busy') : (ui.items ? t('again') : t('analyze')),
      on: { click: async () => {
        if (ui.scanning) return;
        ui.scanning = true; ui.items = null; buildPanel();
        try { ui.items = await analyze(); } catch (_) { ui.items = []; }
        ui.scanning = false; buildPanel();
      } } }));
    if (dl.busy || dl.text || dl.err) b.append(dlStatusNode());
    if (!ui.items && !ui.scanning) { b.append(h('div', { class: 'mut', text: t('hint') })); return; }
    if (!ui.items) return;
    if (!ui.items.length) {
      b.append(h('div', { class: 'mut', text: t('none') }));
      if (linked || (active && /^blob:/.test(active.currentSrc || active.src || ''))) b.append(h('div', { class: 'mut', text: t('mseNote') }));
      return;
    }
    for (const it of ui.items) {
      b.append(h('div', { class: 'card src' },
        h('div', { class: 'h' }, h('span', { class: 'badge', text: it.type }), it.av1 ? h('span', { class: 'badge av', text: 'AV1' }) : null, it.drm ? h('span', { class: 'badge', text: t('drm') }) : null,
          h('button', { class: 'ib', text: t('copy'), on: { click: () => copyText(it.url) } })),
        h('div', { class: 'url', text: it.url }),
        it.rows.map(r => h('div', { class: 'q' },
          h('div', { class: 'l' }, h('b', { text: r.label }), r.size ? h('small', { text: '≈ ' + fmtBytes(r.size) }) : null),
          r.url ? h('button', { class: 'ib', text: t('copy'), on: { click: () => copyText(r.url) } }) : null,
          r.locked ? h('span', { class: 'badge', text: t('drm') })
            : h('button', { class: 'btn sm', text: t('get'), on: { click: () => { if (!dl.busy) r.run(); } } })))));
    }
  }

  const shorten = (x, n) => x && x.length > n ? x.slice(0, n - 1) + '…' : x;
  function playMode() {
    const v = active;
    if (!v) return '—';
    const src = v.currentSrc || v.src || '';
    if (linked) return 'MSE';
    if (/^blob:/.test(src)) return 'MSE?';
    if (/\.m3u8/i.test(src)) return 'HLS native';
    if (src) return cfg.lang === 'ar' ? 'ملف مباشر' : 'Direct file';
    return v.srcObject ? 'srcObject' : '—';
  }
  function activeSess() {
    const u = active && (active.currentSrc || active.src);
    if (!u) return null;
    for (const se of sessions.values()) if (se.alive && se.key && msUrl.get(se.key) === u) return se;
    return null;
  }
  const dsz = new WeakMap();
  // تقدير اللي نزل من ملف مباشر = الحجم × نسبة المخزّن من المدة
  function directNet(v) {
    const src = v.currentSrc || v.src;
    if (!src || /^blob:/.test(src)) return null;
    let c = dsz.get(v);
    if (!c || c.src !== src) { c = { src, size: null }; dsz.set(v, c); getSize(src).then(n => { c.size = n; }); }
    const r = ok(() => v.buffered);
    if (!c.size || !isFinite(v.duration) || !v.duration || !r || !r.length) return null;
    return c.size * r.end(r.length - 1) / v.duration;
  }
  const savedStat = () => t('mir') + ': ' + fmtBytes(tot.mir) + '  ·  ' + t('recd') + ': ' + fmtBytes(tot.kept) + ' / ' + cfg.capMB + ' MB';
  function groupRow(g, list) {
    const run = (part, sep) => { if (!dl.busy) exportGroup(g, part, sep); };
    const hasAV = g.parts.some(p => p.tr.video && p.tr.audio);
    const sub = g.parts.length + ' ' + t('vids') + ' · ' + fmtBytes(g.bytes) + (g.dur ? ' · ' + fmtT(g.dur) : '');
    const out = [h('div', { class: 'q' },
      h('div', { class: 'l' }, h('b', { text: g.label }), h('small', { text: sub })),
      hasAV && !g.webm ? h('button', { class: 'ib', text: t('sepb'), on: { click: () => run(null, true) } }) : null,
      h('button', { class: 'btn sm', text: g.parts.length > 1 ? (g.webm ? t('all') : t('merged')) : t('get'), on: { click: () => run(null, false) } }))];
    if (list && g.parts.length > 1) {
      for (const p of g.parts) {
        out.push(h('div', { class: 'q sub' },
          h('div', { class: 'l' }, h('small', { text: shorten(p.sess.title, 34) + ' · ' + fmtBytes(p.bytes) })),
          h('button', { class: 'ib', text: t('get'), on: { click: () => run(p, false) } })));
      }
    }
    return out;
  }
  function renderSaved() {
    const b = E.body;
    E.savedStat = h('div', { class: 'mut', text: savedStat() });
    E.savedMsg = h('div', { class: 'mut' });
    const bufG = planGroups('buf');
    const recG = planGroups('rec');
    const v = active, src = v && (v.currentSrc || v.src);
    const direct = v && src && !/^blob:/.test(src) && !linked;
    b.append(
      h('div', { class: 'card' },
        h('div', { class: 'row' }, h('div', { class: 'ttl' }, h('b', { text: t('inBuf') }), h('small', { text: t('inBufH') })),
          h('button', { class: 'ib', text: t('refresh'), on: { click: () => buildPanel() } })),
        bufG.length ? bufG.map(g => groupRow(g, false)) : h('div', { class: 'mut', text: cfg.mirror ? t('noBuf') : t('mirOff') }),
        direct ? h('div', { class: 'mut', text: t('directNote') }) : null),
      card(t('recTitle'), t('recH'), cfg.capOn, () => { cfg.capOn = !cfg.capOn; if (cfg.capOn) promoteBuffered(); save(); buildPanel(); },
        recG.length ? recG.map(g => groupRow(g, true)) : (cfg.capOn ? h('div', { class: 'mut', text: t('recNone') }) : null),
        tot.kept > 0 ? h('button', { class: 'btn r', text: t('clear'), on: { click: () => { clearVault(); buildPanel(); } } }) : null),
      E.savedStat, E.savedMsg);
  }
  function infoModel() {
    const v = active, ss = activeSess();
    const dn = v ? directNet(v) : null;
    const codecs = [...new Set([...sbs].map(sb => (S.get(sb) || {}).type).filter(Boolean))];
    const q = [...sbs].reduce((x, sb) => x + ((S.get(sb) || { q: [] }).q.length), 0);
    return [
      [t('secPlay'), [
        ['mode', t('mode'), playMode()],
        ['size', t('res'), v && v.videoWidth ? v.videoWidth + '×' + v.videoHeight : '—'],
        ['fps', t('fps'), (fps !== null ? fps.toFixed(1) : '—') + ' (' + t('dropped') + ' ' + drop + ')'],
        ['pos', t('pos2'), v ? fmtT(v.currentTime) + ' / ' + fmtT(v.duration) : '—'],
      ]],
      [t('secBuf'), [
        ['ahead', t('ahead'), aheadVideo(v).toFixed(1) + 's'],
        ['goal', t('target'), cfg.bufOn && cfg.target ? cfg.target + 's' : t('unl')],
        ['state', t('state'), !cfg.bufOn ? t('off') : anyHold() ? t('hold') : t('active')],
        ['queue', t('queued'), String(q)],
      ]],
      [t('secNet'), [
        ['sess', t('got'), ss ? fmtBytes(ss.bytes) : dn ? '≈ ' + fmtBytes(dn) : '—'],
        ['all', t('allGot'), fmtBytes(eng.bytes)],
        ['held', t('held'), String(eng.held)],
        ['errs', t('errs'), String(eng.errs)],
      ]],
      [t('secMem'), [
        ['mir', t('mir'), fmtBytes(tot.mir)],
        ['kept', t('recd'), fmtBytes(tot.kept) + ' / ' + cfg.capMB + ' MB'],
      ]],
      [t('secProt'), [
        ['codec', t('codec'), codecs.map(x => (/codecs="?([^"]+)/i.exec(x) || [])[1] || x).join(' | ') || '—'],
        ['av1', 'AV1', cfg.av1 + (av1Native ? '' : ' (n/a)')],
        ['drm', 'DRM', eng.drm ? t('yes') : eng.eme ? 'EME' : t('no')],
      ]],
    ];
  }
  function renderInfo() {
    E.infoVals = {};
    for (const [title, rows] of infoModel()) {
      E.body.append(h('div', { class: 'card' }, h('div', { class: 'sec', text: title }),
        rows.map(([k, l, val]) => {
          const vs = h('b', { class: 'kv-v', text: val });
          E.infoVals[k] = vs;
          return h('div', { class: 'kv' }, h('span', { text: l }), vs);
        })));
    }
  }

  function codecShort() {
    const c = [...sbs].map(sb => (S.get(sb) || {}).type || '');
    return c.some(x => /av01/i.test(x)) ? 'AV1' : c.some(x => /vp0?9/i.test(x)) ? 'VP9'
      : c.some(x => /hvc1|hev1/i.test(x)) ? 'HEVC' : c.some(x => /avc[13]/i.test(x)) ? 'H.264' : '';
  }
  function tickUI() {
    if (!host) return;
    const c = colorNow();
    host.style.setProperty('--c', c);
    const ahead = aheadVideo(active);
    const target = cfg.bufOn ? cfg.target : 0;
    E.num.textContent = ahead.toFixed(1) + 's';
    E.fill.style.width = (target > 0 ? Math.min(100, ahead / target * 100) : 100) + '%';
    E.rec.style.display = cfg.capOn ? 'block' : 'none';
    if (!ui.open) return;
    E.big.textContent = ahead.toFixed(1);
    E.bigSub.textContent = target > 0 ? '/ ' + target + 's' : '/ ∞';
    E.meter.style.width = (target > 0 ? Math.min(100, ahead / target * 100) : 100) + '%';
    const v = active;
    if (v) {
      const q = ok(() => v.getVideoPlaybackQuality(), null);
      if (q) {
        const now = performance.now();
        if (prevF !== null && now > prevT) fps = (q.totalVideoFrames - prevF) / ((now - prevT) / 1000);
        prevF = q.totalVideoFrames; prevT = now; drop = q.droppedVideoFrames;
      }
    }
    const ss = activeSess(), dn = v && !ss ? directNet(v) : null;
    const chips = [v && v.videoHeight ? v.videoHeight + 'p' : '', codecShort(), fps ? Math.round(fps) + 'fps' : '',
      ss && ss.bytes ? '↓ ' + fmtBytes(ss.bytes) : dn ? '↓ ≈' + fmtBytes(dn) : '', anyHold() ? 'HOLD' : ''].filter(Boolean);
    if (E.chips.__s !== chips.join('|')) {
      E.chips.__s = chips.join('|');
      while (E.chips.firstChild) E.chips.removeChild(E.chips.firstChild);
      for (const x of chips) E.chips.append(h('span', { class: 'chip', text: x }));
    }
    if (E.infoVals) for (const [, rows] of infoModel()) for (const [k, , val] of rows) if (E.infoVals[k]) E.infoVals[k].textContent = val;
    if (E.savedStat) E.savedStat.textContent = savedStat();
  }

  /* ======================================================================
     9. التشغيل
     ====================================================================== */
  function tick() {
    if (D.hidden) return;
    if (ticks++ % 2 === 0) scan();
    pick();
    drainAll();
    if (cfg.mirror && ticks % 4 === 0) pruneMirror();
    if (!active) { if (host) host.style.display = 'none'; return; }
    if (!mount()) return;
    host.style.display = 'block';
    tickUI();
  }
  D.addEventListener('fullscreenchange', () => { if (host) mount(); }, true);
  D.addEventListener('timeupdate', e => { if (e.target && e.target.tagName === 'VIDEO') drainAll(); }, true);
  setInterval(tick, 500);
})();