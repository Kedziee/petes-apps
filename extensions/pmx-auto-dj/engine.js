// Essentia beat tracker, running in a sandboxed page. Talks to its parent by postMessage.
let essentia = null;

function decodePcm(b64) {
  const bin = atob(b64);
  const bytes = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
  const pcm = new Int16Array(bytes.buffer);
  const out = new Float32Array(pcm.length);
  for (let i = 0; i < pcm.length; i++) out[i] = pcm[i] / 32768;
  return out;
}

window.addEventListener('message', async (ev) => {
  const m = ev.data;
  if (!m || ev.source !== window.parent) return;
  if (m.type === 'init') {
    try {
      const mod = await EssentiaWASM({ wasmBinary: new Uint8Array(m.wasm) });
      essentia = new Essentia(mod);
      parent.postMessage({ type: 'ready' }, '*');
    } catch (e) {
      parent.postMessage({ type: 'init-failed', error: String(e && e.message || e) }, '*');
    }
  } else if (m.type === 'analyze') {
    let vec = null, r = null;
    try {
      vec = essentia.arrayToVector(decodePcm(m.pcm));
      // wide tempo range on purpose; the panel folds half/double time into its own range
      r = essentia.RhythmExtractor2013(vec, 208, 'multifeature', 60);
      parent.postMessage({ type: 'result', id: m.id, bpm: r.bpm, confidence: r.confidence, ticks: Array.from(essentia.vectorToArray(r.ticks)) }, '*');
    } catch (e) {
      parent.postMessage({ type: 'result', id: m.id, error: String(e && e.message || e) }, '*');
    } finally {
      for (const v of [vec, r && r.ticks, r && r.estimates, r && r.bpmIntervals]) { try { v && v.delete(); } catch (e) {} }
    }
  }
});

parent.postMessage({ type: 'loaded' }, '*');
