// PMX Auto-DJ v0.6.1 — live beat-matched mixing of YouTube tracks.
// Two hidden-ish "decks" are same-origin YouTube watch pages in iframes.
// Their <video> elements are routed through one Web Audio graph in this tab,
// so we can analyse the kicks, beat-match, phase-lock and crossfade.
(() => {
  if (window.top !== window) return;
  if (window.__pmxLoaded) return;
  window.__pmxLoaded = true;

  const HAS_CHROME = typeof chrome !== 'undefined' && chrome.runtime && chrome.runtime.id;

  // ---------- settings ----------
  const S = {
    mixBars: 16,
    startBefore: 60,        // seconds before end of current track to start auto mix
    range: 'dnb',
    auto: true,
    atDrums: true,          // bring the next track in where its drums start (skip the intro)
    smart: true,            // auto-mix on phrase: next track's drop lands where this one's outro starts
    keylock: false,         // off = speed changes the pitch like a turntable (cleaner, tighter beats)
  };
  const RANGES = {
    dnb: [150, 185, 'DnB / Jungle (150–185)'],
    house: [115, 135, 'House / Techno (115–135)'],
    hiphop: [80, 110, 'Hip-hop / Breaks (80–110)'],
    any: [80, 185, 'Any (80–185)'],
  };
  const ANALYZE_SEC = 14;     // seconds of audio used to find the beat grid
  const MAX_RATE_CHANGE = 0.08;
  const LOW_SHELF_CUT = -26;  // dB, bass kill on the incoming deck

  // ---------- state ----------
  let ctx = null, master = null;
  let running = false;
  let decks = [];
  let active = 0;            // index of the deck you're hearing
  let mixing = false;
  let paused = false, pausedAt = 0, pausedTotal = 0, pausedVideos = [];
  // wall clock that stands still while PMX is paused (so timeouts don't fire during a pause)
  const pclock = () => Date.now() - pausedTotal - (paused ? Date.now() - pausedAt : 0);
  let mixLock = false;       // prevents double-triggering
  let queue = [];            // [{id, title}]
  let tickTimer = null, syncTimer = null;
  let lastStatus = '';

  // ---------- helpers ----------
  const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
  const frac = (x) => x - Math.floor(x);
  const clamp = (x, a, b) => Math.max(a, Math.min(b, x));
  const fmtT = (s) => {
    if (!isFinite(s) || s < 0) return '--:--';
    s = Math.floor(s);
    return Math.floor(s / 60) + ':' + String(s % 60).padStart(2, '0');
  };
  function el(tag, attrs = {}, ...kids) {
    const e = document.createElement(tag);
    for (const [k, v] of Object.entries(attrs)) {
      if (k === 'style') e.style.cssText = v;
      else if (k.startsWith('on')) e.addEventListener(k.slice(2), v);
      else if (k === 'text') e.textContent = v;
      else e.setAttribute(k, v);
    }
    for (const k of kids) if (k) e.appendChild(typeof k === 'string' ? document.createTextNode(k) : k);
    return e;
  }
  function videoIdFromUrl(u) {
    try {
      const url = new URL(u, location.href);
      if (url.hostname === 'youtu.be') return url.pathname.slice(1, 12);
      const v = url.searchParams.get('v');
      if (v) return v;
      const m = url.pathname.match(/\/(shorts|embed|live)\/([\w-]{11})/);
      if (m) return m[2];
    } catch (e) {}
    if (/^[\w-]{11}$/.test(u.trim())) return u.trim();
    return null;
  }

  // ---------- settings persistence ----------
  function loadSettings() {
    if (!HAS_CHROME) return Promise.resolve();
    return new Promise((res) => {
      try {
        chrome.storage.local.get('pmxSettings', (d) => {
          if (d && d.pmxSettings) Object.assign(S, d.pmxSettings);
          res();
        });
      } catch (e) { res(); }
    });
  }
  function saveSettings() {
    if (!HAS_CHROME) return;
    try { chrome.storage.local.set({ pmxSettings: S }); } catch (e) {}
  }

  // =====================================================================
  //  DECK
  // =====================================================================
  class Deck {
    constructor(idx, frame) {
      this.idx = idx;
      this.frame = frame;
      this.video = null;
      this.source = null;
      this.reset();
      // audio graph: input -> lowshelf -> fader -> master
      //              input -> lowpass x2 -> analyser script (kick detector)
      this.input = ctx.createGain();
      this.shelf = ctx.createBiquadFilter();
      this.shelf.type = 'lowshelf';
      this.shelf.frequency.value = 220;
      this.shelf.gain.value = 0;
      this.fader = ctx.createGain();
      this.fader.gain.value = 0;
      this.input.connect(this.shelf).connect(this.fader).connect(master);

      // three detector bands: kick (<140Hz), snare body (150–400Hz), snare crack (2–6kHz)
      const filt = (type, f, q) => { const b = ctx.createBiquadFilter(); b.type = type; b.frequency.value = f; if (q) b.Q.value = q; return b; };
      const merge = ctx.createChannelMerger(4);
      const mono = ctx.createGain(); mono.channelCount = 1; mono.channelCountMode = 'explicit';
      this.input.connect(mono);
      mono.connect(filt('lowpass', 140)).connect(filt('lowpass', 140)).connect(merge, 0, 0);
      mono.connect(filt('highpass', 150)).connect(filt('lowpass', 400)).connect(merge, 0, 1);
      mono.connect(filt('highpass', 2000)).connect(filt('lowpass', 6000)).connect(merge, 0, 2);
      mono.connect(merge, 0, 3);   // raw audio for the Essentia beat tracker
      this.proc = ctx.createScriptProcessor(1024, 4, 1);
      const sink = ctx.createGain(); sink.gain.value = 0;
      merge.connect(this.proc).connect(sink).connect(ctx.destination);
      this.prevLog = [0, 0, 0];
      this.proc.onaudioprocess = (e) => this.onAudio(e);
    }
    reset() {
      this.videoId = null;
      this.title = '';
      this.state = 'empty';    // empty | loading | analyzing | ready | playing
      this.frames = [];        // {mt, ct, o, s}: media time, audio-clock time, kick onset, snare onset
      this.raw = [];           // [{mt, d: Float32Array}] recent raw audio blocks (for Essentia)
      this.engine = '';
      this.drumAt = null;      // media time where this track's drums first come in
      this.outro = null;       // {outAt, drumEnd, how} where this track's outro starts / drums stop
      this.plan = null;        // planned auto-mix into the next track
      this.bpm = 0;
      this.barPhase = 0;       // media time of a downbeat
      this.conf = 0;
      this.anchor = null;      // {ct, mt, rate}
      this.baseRate = 1;
      this.error = '';
    }
    // ---- media-time <-> audio-clock mapping ----
    updateAnchor() {
      const v = this.video;
      if (!v) return;
      const now = ctx.currentTime;
      const vt = v.currentTime;
      const r = v.paused || v.seeking ? 0 : v.playbackRate;
      const a = this.anchor;
      if (!a || a.rate !== r) { this.anchor = { ct: now, mt: vt, rate: r }; return; }
      const pred = a.mt + (now - a.ct) * a.rate;
      const err = vt - pred;
      if (Math.abs(err) > 0.1) this.anchor = { ct: now, mt: vt, rate: r };
      else a.mt += err * 0.05;
    }
    mediaAt(ct) {
      const a = this.anchor;
      if (!a) return this.video ? this.video.currentTime : 0;
      return a.mt + (ct - a.ct) * a.rate;
    }
    onAudio(e) {
      const v = this.video;
      if (!v) return;
      this.updateAnchor();
      if (!this.anchor || this.anchor.rate === 0 || this.adShowing()) return;
      const ch = [0, 1, 2].map((c) => e.inputBuffer.getChannelData(c));
      const hop = 512, sr = ctx.sampleRate, n = ch[0].length;
      // keep ~45s of raw audio, tagged with media time; start over after any jump (seek)
      const blkMt = this.mediaAt(e.playbackTime);
      const prev = this.raw[this.raw.length - 1];
      if (prev && Math.abs(blkMt - (prev.mt + n / sr * this.anchor.rate)) > 0.25) this.raw = [];
      this.raw.push({ mt: blkMt, d: new Float32Array(e.inputBuffer.getChannelData(3)) });
      const maxBlocks = Math.ceil(45 * sr / n);
      if (this.raw.length > maxBlocks) this.raw.splice(0, this.raw.length - maxBlocks);
      for (let h = 0; h < n; h += hop) {
        const on = [0, 0, 0];
        for (let c = 0; c < 3; c++) {
          const d = ch[c];
          let s = 0;
          for (let i = h; i < h + hop; i++) s += d[i] * d[i];
          const l = Math.log(1 + 2000 * s / hop);
          on[c] = Math.max(0, l - this.prevLog[c]);
          this.prevLog[c] = l;
        }
        // a snare = body AND crack jump together (kicks have no crack, hats have no body)
        const sn = Math.sqrt(on[1] * on[2]);
        const rw = e.inputBuffer.getChannelData(3);
        let pw = 0;
        for (let i = h; i < h + hop; i++) pw += rw[i] * rw[i];
        const ct = e.playbackTime + h / sr;
        this.frames.push({ mt: this.mediaAt(ct), ct, o: on[0], s: sn, e: 10 * Math.log10(pw / hop + 1e-10) });
      }
      if (this.frames.length > 12000) this.frames.splice(0, this.frames.length - 10000);
    }
    adShowing() {
      try {
        const p = this.frame.contentDocument.getElementById('movie_player');
        return !!(p && p.classList.contains('ad-showing'));
      } catch (e) { return false; }
    }
    // ---- loading ----
    async load(id, title, startAt = 0) {
      this.reset();
      this.videoId = id;
      this.title = title || id;
      this.state = 'loading';
      this.fader.gain.cancelScheduledValues(ctx.currentTime);
      this.fader.gain.value = 0;
      this.shelf.gain.cancelScheduledValues(ctx.currentTime);
      this.shelf.gain.value = 0;
      if (this.source) { try { this.source.disconnect(); } catch (e) {} this.source = null; }
      this.video = null;
      this.frame.src = '/watch?v=' + encodeURIComponent(id) + (startAt > 1 ? '&t=' + Math.floor(startAt) + 's' : '') + '&pmxdeck=1';
      // grab the <video> as soon as it exists, before YouTube starts it audibly
      const t0 = Date.now();
      let v = null;
      while (Date.now() - t0 < 25000) {
        await sleep(40);
        try {
          const d = this.frame.contentDocument;
          if (d && d.location.href.includes(id)) {
            v = d.querySelector('#movie_player video, video');
            if (v) break;
          }
        } catch (e) {}
      }
      if (!v) { this.state = 'empty'; this.error = 'Could not load video ' + id; throw new Error(this.error); }
      v.muted = true;
      try { v.pause(); } catch (e) {}
      this.video = v;
      this.styleFrame();
      // one MediaElementSource per element, ever
      if (!v.__pmxSource) v.__pmxSource = ctx.createMediaElementSource(v);
      this.source = v.__pmxSource;
      try { this.source.disconnect(); } catch (e) {}
      this.source.connect(this.input);
      v.addEventListener('ended', () => onDeckEnded(this));
      // wait until it has a duration and isn't showing an ad
      const t1 = Date.now();
      while (Date.now() - t1 < 60000) {
        if (v.readyState >= 1 && isFinite(v.duration) && v.duration > 0 && !this.adShowing()) break;
        if (this.adShowing()) { v.muted = true; try { await v.play(); } catch (e) {} setStatus('Ad on deck ' + 'AB'[this.idx] + ' — waiting for it to finish…'); }
        await sleep(200);
      }
      this.updateTitle();
      try { v.pause(); } catch (e) {}
      v.muted = false;
      v.volume = 1;
      if (startAt > 1 && Math.abs(v.currentTime - startAt) > 1) v.currentTime = startAt;
      this.state = 'loaded';
    }
    updateTitle() {
      try {
        const t = this.frame.contentDocument.title.replace(/^\(\d+\)\s*/, '').replace(/ - YouTube$/, '');
        if (t && t !== 'YouTube') this.title = t;
      } catch (e) {}
    }
    styleFrame() {
      try {
        const d = this.frame.contentDocument;
        if (d.getElementById('pmx-deck-style')) return;
        const st = d.createElement('style');
        st.id = 'pmx-deck-style';
        st.textContent = `
          html, body { overflow: hidden !important; background: #000 !important; }
          #masthead-container, #secondary, #below, #chat, ytd-comments, tp-yt-app-drawer { display: none !important; }
          #movie_player { position: fixed !important; inset: 0 !important; width: 100vw !important; height: 100vh !important; z-index: 99999 !important; }
          #movie_player video { width: 100vw !important; height: 100vh !important; left: 0 !important; top: 0 !important; object-fit: cover; }
          .ytp-chrome-bottom, .ytp-chrome-top, .ytp-gradient-bottom, .ytp-gradient-top, .ytp-pause-overlay, .ytp-ce-element, .ytp-autonav-endscreen-countdown-overlay { display: none !important; }`;
        (d.head || d.documentElement).appendChild(st);
      } catch (e) {}
    }
    async play() {
      const v = this.video;
      if (!v) return;
      v.muted = false;
      v.preservesPitch = !!S.keylock;
      try { await v.play(); } catch (e) { console.warn('[PMX] play failed', e); }
    }
    // ---- beat grid ----
    // Essentia beat tracker first (like Traktor's analysis); built-in detector as a fallback.
    async analyze(fromMt, toMt) {
      const [minB, maxB] = RANGES[S.range] || RANGES.dnb;
      let res = null;
      if (engineOk()) {
        try { res = await essentiaGrid(this, fromMt, toMt, minB, maxB); } catch (e) { engineFailed(e); }
      }
      if (!res) {
        const r = findBeatGrid(this.frames, fromMt, toMt, minB, maxB);
        if (r) res = { ...r, good: r.conf > 0.04 && r.bpm > minB - 0.5 && r.bpm < maxB + 0.5, engine: 'built-in' + (this.engineMiss ? ' [' + this.engineMiss + ']' : '') };
      }
      const tag = 'AB'[this.idx];
      diag[tag] = res ? (res.engine + ' ' + res.bpm.toFixed(1) + ' conf ' + (+res.conf).toFixed(2) + (res.good ? '' : ' (weak)'))
        : ('no grid (audio ' + Math.round(this.raw.length * 1024 / ctx.sampleRate) + 's)');
      renderDiag();
      if (this.lockGrid) return res;   // never move a grid mid-mix
      if (res && res.good) { this.bpm = res.bpm; this.barPhase = res.barPhase; this.conf = res.conf; this.snare = res.snareClarity; this.engine = res.engine; }
      else if (res && !this.bpm) { this.bpm = res.bpm; this.barPhase = res.barPhase; this.conf = res.conf; this.engine = res.engine; }
      return res;
    }
    get barLen() { return this.bpm ? 240 / this.bpm : 0; } // media seconds
    unload() {
      if (this.video) { try { this.video.pause(); } catch (e) {} }
      if (this.source) { try { this.source.disconnect(); } catch (e) {} }
      this.source = null;
      this.video = null;
      this.frame.src = 'about:blank';
      this.reset();
    }
  }

  // =====================================================================
  //  BEAT GRID (tempo + downbeat) from low-band onset frames
  // =====================================================================
  function findBeatGrid(frames, fromMt, toMt, minB, maxB) {
    const dt = 0.01;
    const n = Math.floor((toMt - fromMt) / dt);
    if (n < 600) return null;
    const win = frames.filter((f) => f.mt >= fromMt && f.mt < toMt);
    if (win.length < n * 0.5) return null;
    // normalise kick and snare so neither swamps the other
    let mo = 0, ms = 0;
    for (const f of win) { mo += f.o; ms += f.s || 0; }
    mo = mo / win.length || 1; ms = ms / win.length || 1;
    const K = new Float32Array(n), SN = new Float32Array(n), arr = new Float32Array(n);
    for (const f of win) {
      const i = Math.floor((f.mt - fromMt) / dt);
      const k = f.o / mo, sn = (f.s || 0) / ms;
      if (k > K[i]) K[i] = k;
      if (sn > SN[i]) SN[i] = sn;
      if (k + sn > arr[i]) arr[i] = k + sn;
    }
    const smooth = (x) => { const y = new Float32Array(n); for (let i = 0; i < n; i++) y[i] = 0.25 * (x[i - 1] || 0) + 0.5 * x[i] + 0.25 * (x[i + 1] || 0); return y; };
    const sm = smooth(arr), sK = smooth(K), sS = smooth(SN);
    let mean = 0; for (const x of sm) mean += x; mean /= n;
    const z = new Float32Array(n); for (let i = 0; i < n; i++) z[i] = sm[i] - mean;
    const maxLag = Math.ceil(4 * 60 / minB / dt) + 2;
    const ac = new Float32Array(maxLag + 1);
    for (let L = 0; L <= maxLag; L++) {
      let s = 0;
      for (let i = 0; i + L < n; i++) s += z[i] * z[i + L];
      ac[L] = s / (n - L);
    }
    if (ac[0] <= 0) return null;
    const acAt = (lag) => { const i = Math.floor(lag), f = lag - i; return i + 1 > maxLag ? 0 : ac[i] * (1 - f) + ac[i + 1] * f; };
    const W = [1, 0.7, 0.5, 0.9];
    const score = (bpm) => { const p = 60 / bpm / dt; let s = 0; for (let k = 1; k <= 4; k++) s += W[k - 1] * acAt(k * p); return s; };
    let best = minB, bestS = -Infinity;
    const scores = [];
    for (let b = minB; b <= maxB; b += 0.1) { const s = score(b); scores.push(s); if (s > bestS) { bestS = s; best = b; } }
    scores.sort((a, b) => a - b);
    const med = scores[Math.floor(scores.length / 2)];
    const conf = (bestS - med) / (ac[0] * 3.1);
    // Fine tempo: phase coherence of kick+snare onsets at the bar, half-bar, beat and 8th rates
    // together (a DnB groove cancels out at any one rate but peaks sharply when they're combined).
    const pts = win.map((f) => ({ t: f.mt, w: f.o / mo + (f.s || 0) / ms })).filter((q) => q.w > 0);
    const coh = (b) => {
      let tot = 0;
      for (const h of [0.25, 0.5, 1, 2]) {
        const w = 2 * Math.PI * b * h / 60;
        let re = 0, im = 0;
        for (const q of pts) { const x = w * q.t; re += q.w * Math.cos(x); im += q.w * Math.sin(x); }
        tot += Math.hypot(re, im);
      }
      return tot;
    };
    let fine = best, fineS = -1;
    for (let b = Math.max(minB - 1, best - 1.5); b <= Math.min(maxB + 1, best + 1.5); b += 0.01) {
      const s = coh(b);
      if (s > fineS) { fineS = s; fine = b; }
    }
    best = fine;
    const P = 60 / best;
    // Beat phase AND downbeat in one go: slide a one-bar DnB template across the window —
    // snares on 2 and 4, kick on 1 and the "and" of 2 — and keep the best fit. Fitting the
    // whole bar stops the grid flipping onto the off-beat (the syncopated kick fools a plain
    // beat comb), and the snares on 2 & 4 tell us where the "1" is.
    const at = (x, t) => { const i = Math.round(t / dt); return Math.max(x[i - 1] || 0, x[i] || 0, x[i + 1] || 0); };
    const Bl = 4 * P, end = (n - 1) * dt;
    let bestPh = 0, bestPS = -Infinity;
    for (let ph = 0; ph < Bl; ph += 0.005) {
      let sc = 0;
      for (let t = ph; t + Bl < end; t += Bl) {
        sc += 2 * at(sS, t + P) + 2 * at(sS, t + 3 * P) - at(sS, t) - at(sS, t + 2 * P)
            + at(sK, t) + 0.5 * at(sK, t + 2.5 * P) + 0.5 * (at(sm, t) + at(sm, t + P) + at(sm, t + 2 * P) + at(sm, t + 3 * P));
      }
      if (sc > bestPS) { bestPS = sc; bestPh = ph; }
    }
    const beatSum = (x, off) => { let s = 0, c = 0; for (let t = bestPh + off * P; t < end; t += Bl) { s += at(x, t); c++; } return c ? s / c : 0; };
    const snB = [0, 1, 2, 3].map((k) => beatSum(sS, k));
    const bestB = 0;
    // how clearly the snares sit on 2 & 4 (0 = no idea, 1 = textbook)
    const s24 = snB[1] + snB[3], s13 = snB[0] + snB[2];
    const snareClarity = s24 > 0 ? Math.max(0, (s24 - s13) / (s24 + s13)) : 0;
    return { bpm: Math.round(best * 100) / 100, barPhase: fromMt + bestPh + bestB * P, conf, snareClarity: Math.round(snareClarity * 100) / 100 };
  }

  // =====================================================================
  //  ESSENTIA BEAT TRACKER (runs in the extension's background worker)
  // =====================================================================
  let engineFails = 0, engineNote = '', engineState = 'not tested';
  const diag = { A: '', B: '' };   // last analysis summary per deck (shown in the panel)
  const engineOk = () => HAS_CHROME && engineFails < 3;
  function engineFailed(e) {
    engineFails++;
    engineNote = String(e && e.message || e);
    engineState = 'error: ' + engineNote;
    console.warn('[PMX] beat engine problem:', engineNote);
    renderDiag();
  }
  function sendToEngine(msg) {
    return new Promise((res, rej) => {
      try {
        chrome.runtime.sendMessage(msg, (r) => {
          if (chrome.runtime.lastError) rej(new Error(chrome.runtime.lastError.message));
          else if (!r || r.error) rej(new Error((r && r.error) || 'no answer'));
          else res(r);
        });
      } catch (e) { rej(e); }
    });
  }
  // Quick self-test at START: 10s of synthetic 174 BPM drums through the engine.
  async function testEngine() {
    if (!HAS_CHROME) { engineState = 'unavailable'; renderDiag(); return; }
    engineState = 'testing…'; renderDiag();
    const sr = 44100, n = sr * 10, pcm = new Int16Array(n), P = 60 / 174;
    for (let b0 = 0.2; b0 < 10; b0 += 4 * P) {
      for (const [t, f, a] of [[b0, 60, 1], [b0 + P, 0, 0.7], [b0 + 2.5 * P, 60, 0.9], [b0 + 3 * P, 0, 0.7]]) {
        const i0 = Math.floor(t * sr);
        for (let i = 0; i < 0.15 * sr && i0 + i < n; i++) {
          const env = Math.exp(-i / sr * 20) * a * 20000;
          pcm[i0 + i] += Math.round(env * (f ? Math.sin(2 * Math.PI * f * i / sr) : (Math.random() * 2 - 1)));
        }
      }
    }
    const u8 = new Uint8Array(pcm.buffer);
    let bin = '';
    for (let i = 0; i < u8.length; i += 0x8000) bin += String.fromCharCode.apply(null, u8.subarray(i, i + 0x8000));
    const t0 = Date.now();
    try {
      const r = await sendToEngine({ type: 'pmx-beats', pcm: btoa(bin) });
      const bpm = r.bpm < 120 ? r.bpm * 2 : r.bpm;
      engineState = (Math.abs(bpm - 174) < 3 ? 'Essentia OK' : 'Essentia odd result ' + r.bpm.toFixed(1)) + ' (' + (Date.now() - t0) + 'ms)';
    } catch (e) { engineFailed(e); }
    renderDiag();
  }

  // raw blocks in [fromMt, toMt] -> 44.1kHz Int16 (base64) + a map back to media time
  function takeAudio(deck, fromMt, toMt) {
    const sr = ctx.sampleRate;
    const blocks = deck.raw.filter((b) => b.mt >= fromMt && b.mt < toMt);
    if (!blocks.length) return null;
    const bl = blocks[0].d.length;
    const total = blocks.length * bl;
    if (total / sr < 12) return null;
    const ratio = sr / 44100;
    const outN = Math.floor(total / ratio);
    const pcm = new Int16Array(outN);
    const get = (j) => { const k = Math.floor(j / bl); return k < blocks.length ? blocks[k].d[j - k * bl] : 0; };
    for (let i = 0; i < outN; i++) {
      const x = i * ratio, j = Math.floor(x), f = x - j;
      const v = get(j) * (1 - f) + get(j + 1) * f;
      pcm[i] = Math.max(-32767, Math.min(32767, Math.round(v * 32767)));
    }
    // media time of an output sample index
    const mtAt = (i) => {
      const j = i * ratio, k = Math.min(blocks.length - 1, Math.floor(j / bl)), f = (j - k * bl) / bl;
      const m0 = blocks[k].mt;
      const m1 = k + 1 < blocks.length ? blocks[k + 1].mt : m0 + (bl / sr) * (deck.anchor ? deck.anchor.rate || 1 : 1);
      return m0 + (m1 - m0) * f;
    };
    const u8 = new Uint8Array(pcm.buffer);
    let bin = '';
    for (let i = 0; i < u8.length; i += 0x8000) bin += String.fromCharCode.apply(null, u8.subarray(i, i + 0x8000));
    return { b64: btoa(bin), mtAt };
  }
  async function essentiaGrid(deck, fromMt, toMt, minB, maxB) {
    const chunk = takeAudio(deck, fromMt, toMt);
    if (!chunk) { engineState = engineState.startsWith('Essentia OK') ? engineState : engineState; deck.engineMiss = 'not enough clean audio'; return null; }
    const r = await sendToEngine({ type: 'pmx-beats', pcm: chunk.b64 });
    if (!r.ticks || r.ticks.length < 16) { deck.engineMiss = 'too few beats (' + (r.ticks ? r.ticks.length : 0) + ')'; return null; }
    // beat times (seconds into the chunk) -> media time
    const ticks = r.ticks.map((t) => chunk.mtAt(t * 44100));
    // robust straight-line fit: beat number vs time (electronic music holds its tempo)
    const d = [];
    for (let i = 1; i < ticks.length; i++) d.push(ticks[i] - ticks[i - 1]);
    d.sort((x, y) => x - y);
    const P0 = d[d.length >> 1];
    let pts = ticks.map((t) => ({ k: Math.round((t - ticks[0]) / P0), t }));
    let P = P0, t0 = ticks[0];
    for (let pass = 0; pass < 3; pass++) {
      const n = pts.length;
      let sx = 0, sy = 0, sxx = 0, sxy = 0;
      for (const q of pts) { sx += q.k; sy += q.t; sxx += q.k * q.k; sxy += q.k * q.t; }
      P = (n * sxy - sx * sy) / (n * sxx - sx * sx);
      t0 = (sy - P * sx) / n;
      const kept = pts.filter((q) => Math.abs(q.t - (t0 + P * q.k)) < 0.03);
      if (kept.length < 12 || kept.length === pts.length) break;
      pts = kept;
    }
    let bpm = 60 / P;
    // fold into the chosen tempo range (a DnB track can be tracked at half speed)
    let sub = 1;
    if (bpm * 2 >= minB - 3 && bpm * 2 <= maxB + 3 && !(bpm >= minB - 3 && bpm <= maxB + 3)) { bpm *= 2; P /= 2; }
    else if (bpm / 2 >= minB - 3 && bpm / 2 <= maxB + 3 && !(bpm >= minB - 3 && bpm <= maxB + 3)) { bpm /= 2; P *= 2; sub = 2; }
    // downbeat: which beat is "1"? snares on 2 & 4, kick on 1 and the "and" of 2
    const bar = 4 * P;
    const win = deck.frames.filter((f) => f.mt >= fromMt && f.mt < toMt);
    let mo = 0, ms = 0;
    for (const f of win) { mo += f.o; ms += f.s || 0; }
    mo = mo / (win.length || 1) || 1; ms = ms / (win.length || 1) || 1;
    const near = (t, key, m) => { let v = 0; for (const f of win) if (Math.abs(f.mt - t) < 0.015) v = Math.max(v, (f[key] || 0) / m); return v; };
    const cands = 4 * sub;
    let bestK = 0, bestSc = -Infinity;
    const scoreOf = [];
    for (let k = 0; k < cands; k++) {
      const ph = t0 + k * (P / sub);
      let sc = 0;
      const first = ph - Math.floor((ph - fromMt) / bar) * bar;
      for (let t = first; t + bar < toMt; t += bar) {
        sc += 2 * near(t + P, 's', ms) + 2 * near(t + 3 * P, 's', ms) - near(t, 's', ms) - near(t + 2 * P, 's', ms)
            + near(t, 'o', mo) + 0.5 * near(t + 2.5 * P, 'o', mo);
      }
      scoreOf.push(sc);
      if (sc > bestSc) { bestSc = sc; bestK = k; }
    }
    const sorted = scoreOf.slice().sort((x, y) => y - x);
    const snareClarity = sorted[0] > 0 ? Math.max(0, Math.min(1, (sorted[0] - (sorted[1] || 0)) / sorted[0])) : 0;
    const barPhase = t0 + bestK * (P / sub);
    return {
      bpm: Math.round(bpm * 100) / 100, barPhase, conf: r.confidence, snareClarity: Math.round(snareClarity * 100) / 100,
      good: r.confidence >= 1.5 && pts.length >= 16, engine: 'Essentia',
    };
  }

  // =====================================================================
  //  QUEUE
  // =====================================================================
  function scanQueue() {
    const curId = videoIdFromUrl(location.href);
    const seen = new Set([curId, ...decks.map((d) => d.videoId)]);
    const items = [];
    // 1) playlist panel (items after the selected one)
    const rows = [...document.querySelectorAll('ytd-playlist-panel-video-renderer')];
    if (rows.length) {
      let after = false;
      for (const r of rows) {
        if (r.hasAttribute('selected')) { after = true; continue; }
        if (!after) continue;
        const a = r.querySelector('a#wc-endpoint, a[href*="/watch?v="]');
        const id = a && videoIdFromUrl(a.href);
        if (!id || seen.has(id)) continue;
        seen.add(id);
        const t = (r.querySelector('#video-title') || {}).textContent || id;
        items.push({ id, title: t.trim() });
      }
    }
    // 2) otherwise "Up next" recommendations (one card has several links: keep the real title)
    if (!items.length) {
      const titles = new Map();
      for (const a of document.querySelectorAll('#secondary a[href*="/watch?v="]')) {
        const id = videoIdFromUrl(a.href);
        if (!id || seen.has(id)) continue;
        const t = (a.getAttribute('title') || a.getAttribute('aria-label') || a.textContent || '').trim().split('\n')[0].trim();
        if (!titles.has(id)) titles.set(id, '');
        if (t && !/^[\d:]+/.test(t) && t.length > titles.get(id).length) titles.set(id, t);
      }
      for (const [id, t] of titles) {
        if (!t) continue;
        items.push({ id, title: t.slice(0, 120) });
        if (items.length >= 15) break;
      }
    }
    return items;
  }
  function refreshQueue(keepManual = true) {
    const manual = keepManual ? queue.filter((q) => q.manual) : [];
    const scanned = scanQueue().filter((q) => !manual.some((m) => m.id === q.id));
    queue = [...manual, ...scanned];
    renderQueue();
  }

  // =====================================================================
  //  ENGINE
  // =====================================================================
  const A = () => decks[active];
  const B = () => decks[1 - active];

  async function start() {
    if (running) return;
    const curId = videoIdFromUrl(location.href);
    const mainV = document.querySelector('#movie_player video');
    if (!curId || !mainV) { setStatus('Open a YouTube video (or playlist) first, then press START.'); return; }
    ctx = new AudioContext({ latencyHint: 'playback' });
    await ctx.resume();
    master = ctx.createGain();
    // gentle bus compressor: both tracks are at full volume for part of each mix
    const comp = ctx.createDynamicsCompressor();
    comp.threshold.value = -10; comp.knee.value = 6; comp.ratio.value = 4;
    comp.attack.value = 0.003; comp.release.value = 0.25;
    master.connect(comp).connect(ctx.destination);
    decks = [new Deck(0, ui.frames[0]), new Deck(1, ui.frames[1])];
    active = 0;
    running = true;
    renderButtons();
    refreshQueue(false);
    const startAt = mainV.currentTime;
    const title = document.title.replace(/^\(\d+\)\s*/, '').replace(/ - YouTube$/, '');
    try { mainV.pause(); } catch (e) {}
    setStatus('Loading current track onto deck A…');
    try {
      await A().load(curId, title, startAt);
    } catch (e) { setStatus('Error: ' + e.message); stop(); return; }
    A().fader.gain.value = 1;
    A().state = 'playing';
    await A().play();
    setStatus('Playing. Listening for the beat…');
    testEngine();
    tickTimer = setInterval(tick, 250);
    syncTimer = setInterval(syncTick, 50);
    // analyse current track once enough audio has played
    schedulePrep();
  }

  // Pause / resume everything: the decks and the mix automation (the audio clock is frozen).
  async function togglePause() {
    if (!running || !ctx) return;
    if (!paused) {
      paused = true;
      pausedAt = Date.now();
      pausedVideos = decks.filter((d) => d.video && !d.video.paused).map((d) => d.video);
      for (const v of pausedVideos) { try { v.pause(); } catch (e) {} }
      try { await ctx.suspend(); } catch (e) {}
      setStatus('Paused.');
    } else {
      try { await ctx.resume(); } catch (e) {}
      for (const v of pausedVideos) { try { await v.play(); } catch (e) {} }
      pausedVideos = [];
      pausedTotal += Date.now() - pausedAt;
      paused = false;
      setStatus(mixing ? 'Mixing…' : 'Playing.');
    }
    renderButtons();
  }

  function stop() {
    running = false;
    mixing = false; mixLock = false;
    paused = false; pausedVideos = [];
    clearInterval(tickTimer); clearInterval(syncTimer);
    for (const d of decks) d.unload();
    decks = [];
    if (ctx) { try { ctx.close(); } catch (e) {} }
    ctx = null;
    renderButtons();
    renderDecks();
    setStatus('Stopped.');
  }

  // Analyse the playing track, then preload + analyse the next one on the idle deck.
  let prepBusy = false;
  async function schedulePrep() {
    if (prepBusy) return;
    prepBusy = true;
    try {
      await analyzeActive();
      if (running && !mixing && S.smart && !A().outro) await scoutOutro();
      if (running && !mixing && B().state !== 'ready') await prepareNext();
      if (running && !mixing) makePlan();
    } catch (e) {
      console.warn('[PMX]', e);
      setStatus('Error: ' + e.message);
    }
    prepBusy = false;
  }

  async function analyzeActive() {
    const d = A();
    const t0 = pclock();
    while (running && d === A()) {
      const now = d.mediaAt(ctx.currentTime);
      const span = d.frames.length ? now - Math.max(d.frames[0].mt, now - 30) : 0;
      if (span >= ANALYZE_SEC) {
        const r = await d.analyze(now - Math.min(span, 30), now);
        if (r && r.good) return true;
      }
      if (pclock() - t0 > 60000) return false;
      await sleep(500);
    }
    return false;
  }

  // ---------------------------------------------------------------------------------------
  //  SMART MIX POINTS
  // ---------------------------------------------------------------------------------------
  // Bar-by-bar drum score (strongest kick/snare hits on the 8th-note grid) and loudness.
  function barProfile(frames, grid, from, to) {
    const fr = frames.filter((f) => f.mt >= from - 0.1 && f.mt < to + 0.1);
    if (fr.length < 300) return null;
    const pct = (key, q) => { const v = fr.map((f) => f[key] || 0).sort((x, y) => x - y); return v[Math.floor(v.length * q)] || 1; };
    const ko = pct('o', 0.995), ks = pct('s', 0.995);
    const t0 = fr[0].mt, hop = (fr[fr.length - 1].mt - t0) / (fr.length - 1);
    const idx = (t) => Math.max(0, Math.min(fr.length - 1, Math.round((t - t0) / hop)));
    const peakAt = (t) => {
      let v = 0;
      for (let i = idx(t - 0.03); i <= idx(t + 0.03); i++) v = Math.max(v, fr[i].o / ko + 1.5 * (fr[i].s || 0) / ks);
      return v;
    };
    const bar = 240 / grid.bpm, P = bar / 4;
    let t = grid.barPhase + Math.ceil((from - grid.barPhase) / bar) * bar;
    const bars = [];
    for (; t + bar <= to; t += bar) {
      let d = 0;
      for (let k = 0; k < 8; k++) d += Math.min(3, peakAt(t + k * P / 2));
      let e = 0, c = 0;
      for (let i = idx(t); i <= idx(t + bar); i++) { e += fr[i].e || -100; c++; }
      bars.push({ t, d, e: e / (c || 1) });
    }
    return bars;
  }

  // Listen ahead to the end of the playing track on the idle deck (silently, at double speed)
  // and find its outro: the last place the music thins out while the drums keep going
  // (a DJ-friendly outro), plus where the drums finally stop.
  async function scoutOutro() {
    const a = A(), b = B();
    if (!a.video || !a.bpm || b.state === 'ready') return;
    const dur = a.video.duration;
    const mt = a.mediaAt(ctx.currentTime);
    if (!isFinite(dur) || dur - mt < 150) { a.outro = { how: 'too late to scout' }; return; }
    const from = Math.max(mt + 30, dur - 130);
    setStatus('Listening ahead to the end of this track…');
    try {
      await b.load(a.videoId, a.title, from);
    } catch (e) { a.outro = { how: 'scout failed' }; b.unload(); return; }
    if (b !== B() || !b.video || A() !== a) return;
    b.state = 'scouting';
    b.title = 'Listening ahead: ' + a.title;
    b.fader.gain.value = 0;
    b.video.currentTime = from;
    b.video.playbackRate = 2;
    await b.play();
    const t0 = pclock();
    while (running && b === B() && A() === a && b.video && !wantMix) {
      if (b.video.ended || b.video.currentTime >= dur - 0.5) break;
      setStatus('Listening ahead to the end of this track… ' + fmtT(b.video.currentTime));
      if (pclock() - t0 > 90000) break;
      await sleep(400);
    }
    const frames = b.frames.slice();
    b.unload();
    if (A() !== a) return;
    const bars = barProfile(frames, a, from, dur);
    a.outro = findOutro(bars, a, dur) || { how: 'no outro found' };
    console.log('[PMX] outro', a.outro);
  }

  function findOutro(bars, a, dur) {
    if (!bars || bars.length < 24) return null;
    const ref = bars.map((x) => x.d).sort((x, y) => x - y)[Math.floor(bars.length * 0.75)] || 1;
    // where the drums finally stop
    let last = -1;
    for (let i = 0; i < bars.length; i++) if (bars[i].d >= ref * 0.5) last = i;
    const drumEnd = last >= 0 ? bars[last].t + a.barLen : dur;
    // phrase anchor: count phrases from the drop if we know it, otherwise any 4-bar line
    const anchor = a.drumAt != null ? a.drumAt : a.barPhase;
    const phraseOK = (t) => { const k = Math.round((t - anchor) / a.barLen); return a.drumAt != null ? k % 8 === 0 : k % 4 === 0; };
    let best = null, bestDrop = 1.5;    // need at least ~1.5 dB quieter after the boundary
    for (let i = 8; i + 8 <= bars.length; i++) {
      if (!phraseOK(bars[i].t)) continue;
      if (bars[i].t + 8 * a.barLen > drumEnd + 0.1) continue;          // 8 bars of drums must remain
      const before = bars.slice(i - 8, i), after = bars.slice(i, i + 8);
      const eB = before.reduce((s, x) => s + x.e, 0) / 8, eA = after.reduce((s, x) => s + x.e, 0) / 8;
      const dA = after.reduce((s, x) => s + x.d, 0) / 8;
      if (dA < ref * 0.4) continue;                                       // drums still rolling
      const drop = eB - eA;
      if (drop > bestDrop) { bestDrop = drop; best = bars[i].t; }
    }
    return { outAt: best, drumEnd, how: best != null ? 'outro detected' : 'phrase' };
  }

  // Plan the auto-mix: B's first drum bar ("drop") lands exactly where A's outro starts, with
  // B's intro rolling in underneath A's last phrase. Falls back to the last 16-bar phrase that
  // still leaves room to mix out.
  function makePlan() {
    const a = A(), b = B();
    a.plan = null;
    if (!S.smart || !a.video || !a.bpm || !b.bpm || b.state !== 'ready') return;
    if (Math.abs(a.bpm * a.video.playbackRate / b.bpm - 1) > MAX_RATE_CHANGE) return;
    const dur = a.video.duration;
    const end = Math.min(dur, (a.outro && a.outro.drumEnd) || dur);
    const barA = a.barLen;
    const outBars = 16;
    let outAt = a.outro && a.outro.outAt;
    if (outAt == null || outAt + 8 * barA > end) {
      const anchor = a.drumAt != null ? a.drumAt : a.barPhase;
      const k = Math.floor((end - outBars * barA - anchor) / (16 * barA));
      outAt = anchor + k * 16 * barA;
    }
    let drop = (S.atDrums && b.drumAt != null) ? b.drumAt : b.barPhase - Math.floor(b.barPhase / b.barLen) * b.barLen;
    const lockBars = 6;
    // drums right from the top: come in 8 bars into B so there's room to lock up silently first
    if (Math.floor((drop + 0.05) / b.barLen) < lockBars) drop += 8 * b.barLen;
    const avail = Math.floor((drop + 0.05) / b.barLen);               // bars of B before its drop
    // with "start at drums" the next track stays silent until its first drum bar;
    // otherwise its intro rolls in under this track's last phrase
    let intro = (!S.atDrums && avail >= lockBars + 4) ? Math.min(16, Math.floor((avail - lockBars) / 4) * 4) : 0;
    const pre = intro > 0 ? intro + lockBars : Math.min(avail, lockBars);
    const startAt = outAt - (pre + 1) * barA;                          // when to kick off (A media time)
    const now = a.mediaAt(ctx.currentTime);
    if (startAt < now + 2) return;                                     // too late for this one
    a.plan = { outAt, drop, intro, pre, startAt, outBars: Math.max(8, Math.min(outBars, Math.floor((end - outAt) / barA))), how: a.outro && a.outro.outAt != null && a.outro.outAt === outAt ? 'outro' : 'phrase' };
    setStatus('Mix plan: ' + b.title + ' drops at ' + fmtT(outAt) + ' (' + (a.plan.how === 'outro' ? "this track's outro" : '16-bar phrase') + ')' + (intro ? ', its intro rolls in ' + intro + ' bars before' : ''));
    renderDecks();
  }

  // Where do the drums first come in? Walk the track bar by bar along its beat grid and score
  // each bar by the strongest kick/snare hits that land on its 8th-note positions (pads,
  // basslines and noise rarely hit right on the grid). The drums start at the first bar that
  // reaches 30% of the level of the drum section we just analysed and holds it for 2 bars.
  function findDrumStart(d, upTo) {
    if (!d.bpm) return null;
    const fr = d.frames.filter((f) => f.mt >= 0 && f.mt < upTo);
    if (fr.length < 500 || fr[0].mt > 2) return null;     // need the track from its start
    const bar = d.barLen, P = bar / 4;
    const pk = (key) => { const v = fr.map((f) => f[key] || 0).sort((x, y) => x - y); return v[Math.floor(v.length * 0.995)] || 1; };
    const ko = pk('o'), ks = pk('s');
    // index frames by time for quick window lookups
    const t0 = fr[0].mt, hop = (fr[fr.length - 1].mt - t0) / (fr.length - 1);
    const peakAt = (t) => {
      const i0 = Math.max(0, Math.floor((t - 0.03 - t0) / hop)), i1 = Math.min(fr.length - 1, Math.ceil((t + 0.03 - t0) / hop));
      let v = 0;
      for (let i = i0; i <= i1; i++) v = Math.max(v, fr[i].o / ko + 1.5 * (fr[i].s || 0) / ks);
      return v;
    };
    let first = d.barPhase - Math.floor(d.barPhase / bar) * bar;   // first downbeat >= 0
    const bars = [];
    for (let t = first; t + bar <= upTo; t += bar) {
      let sc = 0;
      for (let k = 0; k < 8; k++) sc += Math.min(3, peakAt(t + k * P / 2));
      bars.push({ t, sc });
    }
    if (bars.length < 12) return null;
    const recent = bars.slice(-8).map((x) => x.sc).sort((x, y) => x - y);
    const ref = recent[4];
    if (!(ref > 0)) return null;
    // first sign of a beat: a bar with at least 30% of the main drum level, held for 2 bars
    for (let i = 0; i + 1 < bars.length; i++) {
      if (bars[i].sc >= ref * 0.3 && bars[i + 1].sc >= ref * 0.3) {
        return bars[i].t > upTo - 6 ? null : bars[i].t;
      }
    }
    return null;
  }

  async function prepareNext() {
    const b = B();
    if (!queue.length) refreshQueue();
    const next = queue.shift();
    renderQueue();
    if (!next) { setStatus('Queue is empty — add a URL below or open a playlist.'); return false; }
    setStatus('Loading next: ' + next.title);
    try {
      await b.load(next.id, next.title, 0);
    } catch (e) {
      setStatus('Skipped (would not load): ' + next.title);
      b.unload();
      return prepareNext();
    }
    if (b !== B() || !b.video) return false;
    // play muted (fader at 0) from the top to find its beat grid
    b.state = 'analyzing';
    b.fader.gain.value = 0;
    b.video.currentTime = 0;
    b.video.playbackRate = 1;
    await b.play();
    let res = null, lastTry = 0;
    const t0 = pclock();
    // With "start at drums" on, keep listening (silently) until the drums have come in and
    // we have a solid beat grid from the drum section — up to 100s into the track.
    const maxScan = S.atDrums ? (wantMix ? 60 : 100) : 34;
    while (running && b === B() && b.video) {
      const mt = b.video.currentTime;
      setStatus((S.atDrums ? 'Listening for the drums in the next track… ' : 'Analysing next track… ') + Math.floor(mt) + 's');
      // 24s gives a tight tempo; if MIX NOW is waiting, 14s is enough
      const need = wantMix ? ANALYZE_SEC : 24;
      if (mt >= need && Date.now() - lastTry > 1500) {
        lastTry = Date.now();
        const r = await b.analyze(Math.max(0.5, mt - 24), mt);
        if (r && (r.good || !res)) res = r;
        if (r && r.good) {
          if (!S.atDrums) break;
          const d = findDrumStart(b, mt);
          if (d !== null) { b.drumAt = d; break; }
        }
        if (mt > maxScan) break;
      }
      if (pclock() - t0 > (maxScan + 20) * 1000) break;
      await sleep(400);
    }
    if (b !== B() || !running || !b.video) return false;
    try { b.video.pause(); } catch (e) {}
    if (!res) { b.bpm = 0; setStatus('Next track loaded (no clear beat — will blend instead of beatmatch).'); }
    else setStatus('Next ready: ' + b.title + ' — ' + b.bpm.toFixed(1) + ' BPM (' + (b.engine || 'built-in') + ' beat grid)'
      + (S.atDrums ? (b.drumAt != null ? ', drums at ' + fmtT(b.drumAt) : ', drums from the start') : '') + (engineFails >= 3 ? ' — Essentia off: ' + engineNote : ''));
    b.state = 'ready';
    renderDecks();
    return true;
  }

  async function mixNow(plan) {
    if (!running) { setStatus('Press START first.'); return; }
    if (paused) { setStatus('Paused — press RESUME first.'); return; }
    if (mixing || mixLock) { setStatus('Already mixing…'); return; }
    mixLock = true;
    try {
      const a = A(), b = B();
      if (b.state !== 'ready') {
        wantMix = true;
        setStatus('Getting the next track ready…');
        if (prepBusy) { while (prepBusy && running) await sleep(200); }
        if (B().state !== 'ready') { const ok = await prepareNext(); if (!ok) { mixLock = false; return; } }
      }
      if (!a.bpm) await a.analyze(Math.max(0, a.mediaAt(ctx.currentTime) - 20), a.mediaAt(ctx.currentTime));
      wantMix = false;
      await (plan && plan === a.plan ? doPlannedMix(plan) : doMix());
    } catch (e) {
      console.warn('[PMX] mix failed', e);
      setStatus('Mix error: ' + e.message);
      mixing = false;
      renderButtons();
    }
    wantMix = false;
    mixLock = false;
  }

  let wantMix = false;
  let sync = null; // {target rate, lock count} while B is being phase-locked to A

  async function doMix() {
    const a = A(), b = B();
    let entry = null;
    mixing = true;
    a.lockGrid = b.lockGrid = true;
    renderButtons();
    const canMatch = a.bpm > 0 && b.bpm > 0 && Math.abs(a.bpm * a.video.playbackRate / b.bpm - 1) <= MAX_RATE_CHANGE;
    const rateA = a.video.playbackRate;
    const realBarA = canMatch ? a.barLen / rateA : 240 / 172;
    const mixDur = S.mixBars * realBarA;

    if (canMatch) {
      b.baseRate = (a.bpm * rateA) / b.bpm;
      b.video.playbackRate = b.baseRate;
      // cue B so its bar position matches A's bar position a moment from now
      const lead = 0.5;
      const T = ctx.currentTime + lead;
      const fa = frac((a.mediaAt(T) - a.barPhase) / a.barLen);
      const firstBar = b.barPhase - Math.floor(b.barPhase / b.barLen) * b.barLen; // first downbeat >= 0
      // where B should come in: its first drum downbeat (or simply its first bar)
      entry = (S.atDrums && b.drumAt != null) ? b.drumAt : firstBar;
      // start B up to 8 bars early (silent) so it's locked before the entry point
      const pre = Math.min(8, Math.floor((entry - 0.05) / b.barLen));
      let mB = entry - Math.max(0, pre) * b.barLen + fa * b.barLen;
      if (pre <= 0) mB = entry + fa * b.barLen;
      b.video.currentTime = mB;
      await waitSeek(b.video);
      setStatus('Beatmatching ' + b.bpm.toFixed(1) + ' → ' + (a.bpm * rateA).toFixed(1) + ' BPM…');
      b.fader.gain.value = 0;
      await b.play();
      // phase-lock (B still silent)
      sync = { lockCount: 0 };
      const t0 = pclock();
      // wait until the grids are locked and the kicks are confirmed lined up by ear (max ~8s)
      while (running && pclock() - t0 < 8000 && !(sync.lockCount >= 6 && (sync.earGood >= 1 || pclock() - t0 > 4500))) await sleep(50);
      if (!running) return;
    } else {
      b.baseRate = 1;
      b.video.playbackRate = 1;
      b.video.currentTime = (S.atDrums && b.drumAt != null) ? b.drumAt : 0;
      await waitSeek(b.video);
      await b.play();
      setStatus(b.bpm ? 'Tempos too far apart (' + a.bpm.toFixed(0) + ' vs ' + b.bpm.toFixed(0) + ') — blending.' : 'Blending (no clear beat).');
    }

    // start the fade on A's next downbeat
    const now = ctx.currentTime;
    let fadeStart = now + 0.1;
    if (canMatch) {
      const ahead = entry != null ? (entry - b.mediaAt(now)) / (b.video.playbackRate || 1) : -1;
      if (ahead > 0.15) {
        fadeStart = now + ahead;        // B's drums land exactly on one of A's downbeats
      } else {
        const fa = frac((a.mediaAt(now) - a.barPhase) / a.barLen);
        fadeStart = now + (1 - fa) * realBarA;
        if (fadeStart - now < 0.15) fadeStart += realBarA;
      }
    }
    const N = 128;
    const up = new Float32Array(N), down = new Float32Array(N);
    // DJ-style: B comes up over the first quarter (bass cut), bass swap at the halfway bar,
    // then A fades out over the second half.
    // with "start at drums" B hits right away (within one beat) so its first drums are heard
    const upFrac = (S.atDrums && entry != null) ? 0.25 / S.mixBars : 0.25;
    for (let i = 0; i < N; i++) {
      const x = i / (N - 1);
      up[i] = Math.sin(Math.min(1, x / upFrac) * Math.PI / 2);
      down[i] = x < 0.5 ? 1 : Math.cos(((x - 0.5) / 0.5) * Math.PI / 2);
    }
    a.fader.gain.cancelScheduledValues(now); a.fader.gain.setValueAtTime(a.fader.gain.value, now);
    b.fader.gain.cancelScheduledValues(now); b.fader.gain.setValueAtTime(0, now);
    b.shelf.gain.cancelScheduledValues(now); b.shelf.gain.setValueAtTime(LOW_SHELF_CUT, now);
    a.fader.gain.setValueCurveAtTime(down, fadeStart, mixDur);
    b.fader.gain.setValueCurveAtTime(up, fadeStart, mixDur);
    // bass swap at the halfway bar
    const swap = fadeStart + Math.round(S.mixBars / 2) * realBarA;
    const beat = realBarA / 4;
    a.shelf.gain.setValueAtTime(0, swap - beat);
    a.shelf.gain.linearRampToValueAtTime(LOW_SHELF_CUT, swap);
    b.shelf.gain.setValueAtTime(LOW_SHELF_CUT, swap - beat);
    b.shelf.gain.linearRampToValueAtTime(0, swap);

    setStatus('Mixing in ' + b.title + ' over ' + S.mixBars + ' bars…');
    b.state = 'playing';
    renderDecks();

    // wait for the fade to finish
    while (running && ctx.currentTime < fadeStart + mixDur + 0.1 && !(sync && sync.fadeEnd && ctx.currentTime > sync.fadeEnd + 0.1)) await sleep(100);
    if (!running) return;
    sync = null;
    // hand over: B becomes the playing deck
    a.unload();
    a.lockGrid = b.lockGrid = false;
    active = 1 - active;
    mixing = false;
    renderButtons();
    setStatus('Now playing: ' + A().title);
    glideRateHome(A());
    schedulePrep();
  }

  // Auto-mix on the plan: B's intro rolls in under A's last phrase (bass cut), B's drop lands
  // on A's outro downbeat with the bass swap, then A fades out over its outro.
  async function doPlannedMix(plan) {
    const a = A(), b = B();
    if (!a.bpm || !b.bpm || Math.abs(a.bpm * a.video.playbackRate / b.bpm - 1) > MAX_RATE_CHANGE) return doMix();
    mixing = true;
    a.lockGrid = b.lockGrid = true;
    renderButtons();
    const rateA = a.video.playbackRate || 1;
    b.baseRate = (a.bpm * rateA) / b.bpm;
    b.video.playbackRate = b.baseRate;
    const ratio = b.barLen / a.barLen;               // B media seconds per A media second
    // cue B so that it reaches its drop exactly when A reaches its outro
    let target;
    for (;;) {
      const T = ctx.currentTime + 0.4;
      target = plan.drop - (plan.outAt - a.mediaAt(T)) * ratio;
      if (target >= 0.02 || !running) break;
      await sleep(Math.min(2000, (-target / ratio / rateA) * 1000 + 20));
    }
    if (!running) return;
    b.video.currentTime = target;
    await waitSeek(b.video);
    b.fader.gain.value = 0;
    await b.play();
    sync = { lockCount: 0 };
    setStatus('Lining up ' + b.title + ' — drop at ' + fmtT(plan.outAt));

    const now = ctx.currentTime;
    const realBarA = a.barLen / rateA, beat = realBarA / 4;
    const tDrop = now + (plan.outAt - a.mediaAt(now)) / rateA;
    const tIn = Math.max(now + 0.1, tDrop - plan.intro * realBarA);
    const outDur = plan.outBars * realBarA;
    const N = 128;
    const curve = (fn) => { const c = new Float32Array(N); for (let i = 0; i < N; i++) c[i] = fn(i / (N - 1)); return c; };
    for (const p of [a.fader.gain, b.fader.gain, a.shelf.gain, b.shelf.gain]) holdAt(p, now);
    b.fader.gain.setValueAtTime(0, now);
    b.shelf.gain.setValueAtTime(LOW_SHELF_CUT, now);
    if (plan.intro > 0 && tDrop - tIn > 2 * beat) {
      // intro comes up under A (bass cut), then full on the drop
      b.fader.gain.setValueCurveAtTime(curve((x) => 0.85 * Math.sin(x * Math.PI / 2)), tIn, tDrop - beat - tIn);
      b.fader.gain.linearRampToValueAtTime(1, tDrop);
    } else {
      b.fader.gain.setValueAtTime(0, tDrop - beat / 4);
      b.fader.gain.linearRampToValueAtTime(1, tDrop);
    }
    // bass swap on the drop
    b.shelf.gain.setValueAtTime(LOW_SHELF_CUT, tDrop - beat / 2);
    b.shelf.gain.linearRampToValueAtTime(0, tDrop);
    a.shelf.gain.setValueAtTime(0, tDrop - beat / 2);
    a.shelf.gain.linearRampToValueAtTime(LOW_SHELF_CUT, tDrop);
    // A rides its outro out
    a.fader.gain.setValueAtTime(1, tDrop);
    a.fader.gain.setValueCurveAtTime(curve((x) => Math.cos(x * Math.PI / 2)), tDrop + 0.01, outDur);
    b.state = 'playing';
    renderDecks();
    let announced = false;
    while (running && ctx.currentTime < tDrop + outDur + 0.1 && !(sync && sync.fadeEnd && ctx.currentTime > sync.fadeEnd + 0.1)) {
      if (!announced && ctx.currentTime >= tIn) { announced = true; setStatus('Mixing in ' + b.title + (plan.intro ? ' — intro under the last phrase' : '') + ', drop at ' + fmtT(plan.outAt)); }
      await sleep(100);
    }
    if (!running) return;
    sync = null;
    a.unload();
    a.lockGrid = b.lockGrid = false;
    active = 1 - active;
    mixing = false;
    renderButtons();
    setStatus('Now playing: ' + A().title);
    glideRateHome(A());
    schedulePrep();
  }

  function waitSeek(v) {
    return new Promise((res) => {
      if (!v.seeking) return setTimeout(res, 30);
      const done = () => { v.removeEventListener('seeked', done); res(); };
      v.addEventListener('seeked', done);
      setTimeout(done, 3000);
    });
  }

  // After a mix, ease the tempo back to the track's own speed over ~16 bars.
  async function glideRateHome(d) {
    const v = d.video;
    if (!v || Math.abs(v.playbackRate - 1) < 0.002) return;
    const from = v.playbackRate, steps = 40, ms = (S.mixBars * (d.barLen || 1.4) * 1000) / steps;
    for (let i = 1; i <= steps; i++) {
      await sleep(ms);
      if (d.video !== v || mixing) return;
      v.playbackRate = from + (1 - from) * (i / steps);
    }
    d.baseRate = 1;
  }

  // Compare what you actually hear: cross-correlate the two decks' kick envelopes over the
  // last few seconds (on the shared audio clock). Returns how many seconds B's kicks land
  // after A's (+ = B late), or null if there isn't a clear answer (e.g. a breakdown).
  function measureLag(a, b, maxLag, span = 4) {
    const fa = a.frames, fb = b.frames;
    if (fa.length < 100 || fb.length < 100) return null;
    const t1 = Math.min(fa[fa.length - 1].ct, fb[fb.length - 1].ct);
    const t0 = t1 - span;
    const dt = 0.005, n = Math.floor((t1 - t0) / dt);
    // envelope = snare hits (main) + a little kick. Snares sit on 2 & 4 in nearly every DnB
    // track, so snare-to-snare is a far cleaner match than kick-to-kick.
    const env = (fr) => {
      const e = new Float32Array(n);
      let mo = 0, ms = 0, c = 0;
      for (let i = fr.length - 1; i >= 0 && fr[i].ct >= t0; i--) { mo += fr[i].o; ms += fr[i].s || 0; c++; }
      mo = mo / c || 1; ms = ms / c || 1;
      for (let i = fr.length - 1; i >= 0 && fr[i].ct >= t0; i--) {
        const k = Math.floor((fr[i].ct - t0) / dt);
        const w = (fr[i].s || 0) / ms + 0.3 * fr[i].o / mo;
        if (k >= 0 && k < n) { e[k] += w; if (k + 1 < n) e[k + 1] += w * 0.5; if (k > 0) e[k - 1] += w * 0.5; }
      }
      return e;
    };
    const ea = env(fa), eb = env(fb);
    let sa = 0, sb = 0;
    for (let i = 0; i < n; i++) { sa += ea[i]; sb += eb[i]; }
    if (sa < 20 || sb < 20) return null;
    const M = Math.floor(maxLag / dt);
    const corr = [];
    let best = 0, bestV = -Infinity;
    for (let L = -M; L <= M; L++) {
      let v = 0;
      for (let i = Math.max(0, -L); i < n && i + L < n; i++) v += ea[i] * eb[i + L];
      corr.push(v);
      if (v > bestV) { bestV = v; best = L; }
    }
    const sorted = corr.slice().sort((x, y) => x - y);
    const med = sorted[Math.floor(sorted.length / 2)];
    if (!(bestV > med * 2.2 && bestV > 0) || Math.abs(best) > M * 0.7) return null;
    // sub-sample peak
    const i = best + M;
    let off = 0;
    if (i > 0 && i < corr.length - 1) {
      const y0 = corr[i - 1], y1 = corr[i], y2 = corr[i + 1];
      const den = y0 - 2 * y1 + y2;
      if (den < 0) off = 0.5 * (y0 - y2) / den;
    }
    return (best + off) * dt;
  }

  // Phase-lock loop: keeps B's downbeats on A's downbeats during a mix.
  // Grid loop every 50ms (small tempo nudges); while B is still silent, an "ear check"
  // also compares the real kicks and fine-tunes B's grid.
  function syncTick() {
    if (!running || !sync || !mixing || paused) return;
    const a = A(), b = B();
    if (!a.video || !b.video || b.video.paused) return;
    a.updateAnchor(); b.updateAnchor();
    const now = ctx.currentTime;
    const rateA = a.video.playbackRate || 1;
    const audible = b.fader.gain.value > 0.02;
    const fa = frac((a.mediaAt(now) - a.barPhase) / a.barLen);
    const fb = frac((b.mediaAt(now) - b.barPhase) / b.barLen);
    let d = fb - fa;
    if (d >= 0.5) d -= 1;
    if (d < -0.5) d += 1;
    const errReal = d * a.barLen / rateA;   // + means B is ahead on the grid
    if (Math.abs(errReal) > 0.3 && !audible) {
      if (!sync.seekUntil || now > sync.seekUntil) {
        b.video.currentTime = Math.max(0, b.video.currentTime - d * b.barLen);
        sync.seekUntil = now + 0.6;
        sync.lockCount = 0;
        sync.nextEar = now + 2;
      }
      return;
    }
    if (audible && Math.abs(errReal) > 0.12) {
      sync.badSince = sync.badSince || now;
      if (now - sync.badSince > 1.2 && !sync.bailed) bailOut(a, b, now);
    } else sync.badSince = 0;
    // Smooth the error (currentTime readings jitter by a few ms) and steer gently, like a DJ
    // nudging the platter: hold the base speed while within 6ms, and let small persistent
    // errors slowly correct the base speed itself so it stops needing nudges.
    sync.ef = sync.ef == null ? errReal : sync.ef + 0.15 * (errReal - sync.ef);
    const ef = sync.ef;
    sync.err = ef;
    if (!sync.nextRate || now >= sync.nextRate) {
      sync.nextRate = now + 0.25;
      let want;
      if (!audible) want = b.baseRate * (1 + clamp(-ef * 1.2, -0.06, 0.06));
      else if (Math.abs(ef) < 0.006) want = b.baseRate;
      else want = b.baseRate * (1 + clamp(-ef * 0.5, -0.012, 0.012));
      if (Math.abs(ef) < 0.05) b.baseRate *= 1 - 0.02 * ef;
      if (Math.abs(b.video.playbackRate - want) > 0.0003) b.video.playbackRate = want;
    }
    sync.lockCount = Math.abs(ef) < 0.015 ? sync.lockCount + 1 : 0;

    // ear check — only while B is still silent (lock phase). Real-music kick envelopes are
    // messy, so a reading must repeat (within 15ms) before it moves the grid, and each move
    // is capped at 15ms. Once B is audible the grid lock alone carries the mix.
    if (audible) return;
    if (!sync.nextEar) sync.nextEar = now + 1.5;
    if (now < sync.nextEar) return;
    sync.nextEar = now + 1.5;
    const beatReal = a.barLen / 4 / rateA;
    const lag = measureLag(a, b, beatReal * 0.45);
    if (lag === null) { sync.prevLag = null; return; }
    sync.earChecks = (sync.earChecks || 0) + 1;
    const settled = lag + errReal;   // where B's kicks land once the grid loop settles
    const agrees = sync.prevLag != null && Math.abs(lag - sync.prevLag) < 0.015;
    sync.prevLag = lag;
    if (Math.abs(settled) < 0.012) { if (agrees) sync.earGood = (sync.earGood || 0) + 1; return; }
    sync.earGood = 0;
    if (agrees) {
      b.barPhase += clamp(settled * 0.6, -0.015, 0.015) * b.video.playbackRate;
      sync.prevLag = null;
    }
  }

  function holdAt(param, t) {
    if (param.cancelAndHoldAtTime) param.cancelAndHoldAtTime(t);
    else { const v = param.value; param.cancelScheduledValues(0); param.setValueAtTime(v, t); }
  }

  // Beat-sync lost while both are audible: finish the crossfade over ~2 beats so it
  // never turns into a long trainwreck.
  function bailOut(a, b, now) {
    sync.bailed = true;
    const t = 2 * (a.barLen / 4) / (a.video.playbackRate || 1);
    for (const [d, to] of [[a, 0], [b, 1]]) {
      holdAt(d.fader.gain, now);
      d.fader.gain.linearRampToValueAtTime(to, now + t);
      holdAt(d.shelf.gain, now);
      d.shelf.gain.linearRampToValueAtTime(to ? 0 : LOW_SHELF_CUT, now + t);
    }
    sync.fadeEnd = now + t;
    console.log('[PMX] beat-sync lost, finishing the blend early');
  }

  function onDeckEnded(d) {
    if (!running) return;
    if (d === A() && !mixing) {
      // track ended before a mix happened — bring the next one in right away
      mixNow();
    }
  }

  // Housekeeping + auto mix trigger.
  let reAnalyzeAt = 0;
  function tick() {
    if (!running) return;
    const a = A(), b = B();
    // keep YouTube from un-routing or auto-playing other videos inside decks
    for (const d of decks) {
      if (!d.video) continue;
      if (d.video.muted && d.state !== 'loading') d.video.muted = false;
      try {
        const href = d.frame.contentWindow.location.href;
        if (d.videoId && !href.includes(d.videoId) && !d.video.paused) d.video.pause();
      } catch (e) {}
      if (d === b && !mixing && d.state === 'ready' && !d.video.paused) d.video.pause();
    }
    // keep the main YouTube player quiet
    const mainV = document.querySelector('#movie_player video');
    if (mainV && !mainV.paused && !decks.some((d) => d.video === mainV)) mainV.pause();

    if (a && a.video && !mixing) {
      const mt = a.mediaAt(ctx.currentTime);
      // refine the playing track's grid every ~10s
      if (Date.now() > reAnalyzeAt && a.frames.length && !a.reBusy) {
        reAnalyzeAt = Date.now() + 15000;
        const span = mt - Math.max(a.frames[0].mt, mt - 30);
        if (span >= ANALYZE_SEC) {
          a.reBusy = true;
          a.analyze(mt - span, mt).finally(() => { a.reBusy = false; });   // only keeps a good result
        }
      }
      // auto mix
      const remaining = (a.video.duration - mt) / (a.video.playbackRate || 1);
      if (S.auto && !paused && b.state === 'ready' && !mixLock) {
        if (a.plan) { if (mt >= a.plan.startAt) mixNow(a.plan); }
        else if (isFinite(remaining) && remaining > 0 && remaining <= S.startBefore) mixNow();
      }
    }
    renderDecks();
  }

  // =====================================================================
  //  UI (shadow DOM panel)
  // =====================================================================
  const ui = {};
  function buildUI() {
    const host = el('div', { id: 'pmx-host', style: 'position:fixed;z-index:2147483646;right:16px;bottom:16px;' });
    const root = host.attachShadow({ mode: 'open' });
    const css = el('style');
    css.textContent = `
      :host { all: initial; }
      .p { font: 13px/1.35 system-ui, Segoe UI, Roboto, sans-serif; color: #eee; background: #121214f2; border: 1px solid #333; border-radius: 12px; width: 360px; box-shadow: 0 8px 30px #000a; overflow: hidden; }
      .hd { display: flex; align-items: center; gap: 8px; padding: 8px 10px; background: #1d1d22; cursor: move; user-select: none; }
      .logo { font-weight: 800; letter-spacing: 1px; color: #ff3d6e; }
      .hd .sp { flex: 1; }
      .x { background: none; border: 0; color: #aaa; font-size: 16px; cursor: pointer; }
      .bd { padding: 10px; display: flex; flex-direction: column; gap: 8px; }
      .row { display: flex; gap: 6px; align-items: center; flex-wrap: wrap; }
      button.b { flex: 1; padding: 8px 4px; white-space: nowrap; font-size: 12px; border-radius: 8px; border: 0; font-weight: 700; cursor: pointer; background: #2a2a31; color: #eee; }
      button.b:hover { background: #34343c; }
      button.b:disabled { opacity: .4; cursor: default; }
      button.go { background: #ff3d6e; color: #fff; }
      button.go:hover { background: #ff5a84; }
      .decks { display: flex; gap: 6px; }
      .deck { flex: 1; background: #1b1b20; border-radius: 8px; padding: 6px; border: 2px solid transparent; min-width: 0; }
      .deck.on { border-color: #ff3d6e; }
      .deck iframe { width: 100%; aspect-ratio: 16/9; border: 0; border-radius: 4px; background: #000; pointer-events: none; display: block; }
      .dl { font-weight: 800; color: #888; font-size: 11px; }
      .tt { white-space: nowrap; overflow: hidden; text-overflow: ellipsis; font-size: 12px; margin-top: 4px; }
      .meta { font-size: 11px; color: #9a9aa5; display: flex; justify-content: space-between; }
      .bar { height: 3px; background: #333; border-radius: 2px; margin-top: 3px; }
      .bar > div { height: 100%; background: #ff3d6e; width: 0; border-radius: 2px; }
      .dg { font-size: 10.5px; color: #8a8a96; white-space: pre-wrap; line-height: 1.3; }
      .st { font-size: 12px; color: #c9c9d2; background: #1b1b20; padding: 6px 8px; border-radius: 6px; min-height: 16px; }
      select, input[type=text] { background: #1b1b20; color: #eee; border: 1px solid #333; border-radius: 6px; padding: 4px; font-size: 12px; min-width: 0; }
      label { font-size: 11px; color: #9a9aa5; display: flex; flex-direction: column; gap: 2px; flex: 1; }
      label.ck { flex-direction: row; align-items: center; gap: 4px; flex: 0 0 auto; }
      .q { max-height: 120px; overflow: auto; font-size: 12px; }
      .q div { display: flex; gap: 6px; padding: 2px 0; border-bottom: 1px solid #222; }
      .q span { flex: 1; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
      .q a { color: #888; cursor: pointer; }
      .min .bd { display: none; }`;
    root.appendChild(css);

    ui.frames = [el('iframe', { allow: 'autoplay' }), el('iframe', { allow: 'autoplay' })];
    const mkDeck = (i) => {
      const d = { box: el('div', { class: 'deck' }) };
      d.label = el('div', { class: 'dl', text: 'DECK ' + 'AB'[i] });
      d.title = el('div', { class: 'tt', text: '—' });
      d.bpm = el('span', { text: '' });
      d.time = el('span', { text: '' });
      d.prog = el('div');
      d.box.append(d.label, ui.frames[i], d.title, el('div', { class: 'meta' }, d.bpm, d.time), el('div', { class: 'bar' }, d.prog));
      return d;
    };
    ui.deck = [mkDeck(0), mkDeck(1)];

    ui.startBtn = el('button', { class: 'b go', text: '▶ START', onclick: () => (running ? stop() : start()) });
    ui.mixBtn = el('button', { class: 'b go', text: 'MIX NOW', onclick: () => mixNow() });
    ui.skipBtn = el('button', { class: 'b', text: 'Skip next', onclick: skipNext });
    ui.pauseBtn = el('button', { class: 'b', text: '⏸ PAUSE', onclick: togglePause });
    ui.status = el('div', { class: 'st', text: 'Open a YouTube track or playlist, then press START.' });
    ui.diag = el('div', { class: 'dg' });

    const sel = (opts, val, onch) => {
      const s = el('select', { onchange: (e) => onch(e.target.value) });
      for (const [v, t] of opts) { const o = el('option', { value: v, text: t }); if (String(v) === String(val)) o.selected = true; s.appendChild(o); }
      return s;
    };
    ui.selBars = sel([[8, '8 bars'], [16, '16 bars'], [32, '32 bars']], S.mixBars, (v) => { S.mixBars = +v; saveSettings(); });
    ui.selBefore = sel([[30, '30s'], [45, '45s'], [60, '60s'], [90, '90s'], [120, '2 min']], S.startBefore, (v) => { S.startBefore = +v; saveSettings(); });
    ui.selRange = sel(Object.entries(RANGES).map(([k, v]) => [k, v[2]]), S.range, (v) => { S.range = v; saveSettings(); });
    ui.auto = el('input', { type: 'checkbox', onchange: (e) => { S.auto = e.target.checked; saveSettings(); } });
    ui.auto.checked = S.auto;
    ui.drums = el('input', { type: 'checkbox', onchange: (e) => { S.atDrums = e.target.checked; saveSettings(); } });
    ui.drums.checked = S.atDrums;
    ui.smart = el('input', { type: 'checkbox', onchange: (e) => { S.smart = e.target.checked; saveSettings(); if (running && !mixing) makePlan(); } });
    ui.smart.checked = S.smart;
    ui.keylock = el('input', { type: 'checkbox', onchange: (e) => { S.keylock = e.target.checked; saveSettings(); for (const d of decks) if (d.video) d.video.preservesPitch = S.keylock; } });
    ui.keylock.checked = S.keylock;

    ui.queue = el('div', { class: 'q' });
    ui.addIn = el('input', { type: 'text', placeholder: 'Paste a YouTube link to queue next', style: 'flex:1' });
    const addBtn = el('button', { class: 'b', style: 'flex:0 0 auto', text: 'Add', onclick: addFromInput });
    ui.addIn.addEventListener('keydown', (e) => { e.stopPropagation(); if (e.key === 'Enter') addFromInput(); });
    ui.addIn.addEventListener('keyup', (e) => e.stopPropagation());
    ui.addIn.addEventListener('keypress', (e) => e.stopPropagation());

    const panel = el('div', { class: 'p' },
      el('div', { class: 'hd' },
        el('span', { class: 'logo', text: 'PMX' }), el('span', { text: 'Auto-DJ' }), el('span', { style: 'color:#777;font-size:11px', text: HAS_CHROME ? 'v' + chrome.runtime.getManifest().version : '' }), el('span', { class: 'sp' }),
        el('button', { class: 'x', title: 'Minimise', text: '–', onclick: () => panel.classList.toggle('min') }),
        el('button', { class: 'x', title: 'Hide (toolbar button brings it back)', text: '×', onclick: () => (host.style.display = 'none') })),
      el('div', { class: 'bd' },
        el('div', { class: 'decks' }, ui.deck[0].box, ui.deck[1].box),
        el('div', { class: 'row' }, ui.startBtn, ui.pauseBtn, ui.mixBtn, ui.skipBtn),
        ui.status,
        ui.diag,
        el('div', { class: 'row' },
          el('label', {}, 'Mix length', ui.selBars),
          el('label', {}, 'Auto mix at', ui.selBefore),
          el('label', { class: 'ck' }, ui.auto, 'Auto')),
        el('div', { class: 'row' }, el('label', {}, 'Tempo range', ui.selRange),
          el('label', { class: 'ck', title: 'Next track comes in where its drums start' }, ui.drums, 'Start at drums'),
          el('label', { class: 'ck', title: "Auto mix lands the next track's drop on this track's outro" }, ui.smart, 'Smart mix'),
          el('label', { class: 'ck', title: 'Keep the key when the speed changes (off = cleaner beats, like a turntable)' }, ui.keylock, 'Keylock')),
        el('div', { class: 'row' }, el('span', { style: 'font-size:11px;color:#9a9aa5;flex:1', text: 'UP NEXT' }),
          el('a', { style: 'font-size:11px;color:#9a9aa5;cursor:pointer', text: '↻ refresh', onclick: () => refreshQueue() })),
        ui.queue,
        el('div', { class: 'row' }, ui.addIn, addBtn)));
    root.appendChild(panel);

    // drag by header
    const hd = panel.querySelector('.hd');
    hd.addEventListener('mousedown', (e) => {
      if (e.target.tagName === 'BUTTON') return;
      const r = host.getBoundingClientRect(), ox = e.clientX - r.left, oy = e.clientY - r.top;
      const mv = (ev) => { host.style.left = ev.clientX - ox + 'px'; host.style.top = ev.clientY - oy + 'px'; host.style.right = 'auto'; host.style.bottom = 'auto'; };
      const up = () => { removeEventListener('mousemove', mv); removeEventListener('mouseup', up); };
      addEventListener('mousemove', mv); addEventListener('mouseup', up);
    });

    document.documentElement.appendChild(host);
    ui.host = host;
    renderButtons();
    renderQueue();
  }

  function renderDiag() {
    if (!ui.diag) return;
    ui.diag.textContent = 'Beat engine: ' + engineState + (diag.A ? '\nA: ' + diag.A : '') + (diag.B ? '\nB: ' + diag.B : '');
  }
  function setStatus(s) {
    if (s === lastStatus) return;
    lastStatus = s;
    if (ui.status) ui.status.textContent = s;
    console.log('[PMX]', s);
  }
  function renderButtons() {
    if (!ui.startBtn) return;
    ui.startBtn.textContent = running ? '■ STOP' : '▶ START';
    ui.startBtn.classList.toggle('go', !running);
    ui.mixBtn.disabled = !running || mixing || paused;
    ui.mixBtn.textContent = mixing ? 'MIXING…' : 'MIX NOW';
    ui.pauseBtn.disabled = !running;
    ui.pauseBtn.textContent = paused ? '▶ RESUME' : '⏸ PAUSE';
    ui.skipBtn.disabled = !running || mixing || paused;
  }
  function renderDecks() {
    if (!ui.deck) return;
    for (let i = 0; i < 2; i++) {
      const u = ui.deck[i], d = decks[i];
      u.box.classList.toggle('on', running && i === active);
      if (!d || !d.videoId) { u.title.textContent = '—'; u.bpm.textContent = ''; u.time.textContent = ''; u.prog.style.width = '0'; continue; }
      if (d.state !== 'loading' && d.state !== 'scouting') d.updateTitle();
      u.title.textContent = d.title;
      u.title.title = d.title;
      const rate = d.video ? d.video.playbackRate : 1;
      u.bpm.textContent = d.bpm ? (d.engine === 'Essentia' ? '◆ ' : '') + (d.bpm * rate).toFixed(1) + ' BPM' + (Math.abs(rate - 1) > 0.001 ? ' (' + (rate > 1 ? '+' : '') + ((rate - 1) * 100).toFixed(1) + '%)' : '') : (d.state === 'analyzing' ? 'analysing…' : d.state);
      if (mixing && sync && sync.err != null && d === B()) u.bpm.textContent += '  sync ' + (sync.err >= 0 ? '+' : '') + Math.round(sync.err * 1000) + 'ms';
      if (d.video && isFinite(d.video.duration)) {
        u.time.textContent = fmtT(d.video.currentTime) + ' / ' + fmtT(d.video.duration);
        u.prog.style.width = (100 * d.video.currentTime / d.video.duration).toFixed(1) + '%';
      }
    }
  }
  function renderQueue() {
    if (!ui.queue) return;
    ui.queue.textContent = '';
    if (!queue.length) { ui.queue.appendChild(el('div', {}, el('span', { style: 'color:#777', text: 'Nothing queued — open a playlist or paste links.' }))); return; }
    queue.slice(0, 30).forEach((q, i) => {
      ui.queue.appendChild(el('div', {}, el('span', { text: (i + 1) + '. ' + q.title, title: q.title }),
        el('a', { text: '✕', title: 'Remove', onclick: () => { queue.splice(i, 1); renderQueue(); } })));
    });
  }
  function addFromInput() {
    const id = videoIdFromUrl(ui.addIn.value || '');
    if (!id) { setStatus('That doesn’t look like a YouTube link.'); return; }
    queue.unshift({ id, title: id, manual: true });
    ui.addIn.value = '';
    renderQueue();
    setStatus('Queued next. (Applies after the track that’s already loaded, unless you press Skip next.)');
  }
  async function skipNext() {
    if (!running || mixing || paused) return;
    const b = B();
    b.unload();
    renderDecks();
    if (!prepBusy) { prepBusy = true; try { await prepareNext(); makePlan(); } finally { prepBusy = false; } }
  }

  // ---------- boot ----------
  loadSettings().then(() => {
    buildUI();
    if (HAS_CHROME) {
      chrome.runtime.onMessage.addListener((m) => {
        if (m && m.type === 'pmx-toggle') ui.host.style.display = ui.host.style.display === 'none' ? '' : 'none';
      });
    }
  });
  window.__pmx = { start, stop, mixNow, get decks() { return decks; }, get queue() { return queue; }, findBeatGrid, S };
})();
