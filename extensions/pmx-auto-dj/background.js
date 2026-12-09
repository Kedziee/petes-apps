// PMX Auto-DJ background worker.
// 1) Toolbar button: show/hide the PMX panel on the current YouTube tab.
// 2) Beat engine: runs Essentia's RhythmExtractor2013 (the multifeature beat tracker)
//    on audio sent by the panel and returns the beat times.
import { EssentiaWASM } from './lib/essentia-wasm.es.js';
import Essentia from './lib/essentia.js-core.es.js';

let essentia = null;
let loadError = '';
function engine() {
  if (essentia || loadError) return essentia;
  try { essentia = new Essentia(EssentiaWASM); }
  catch (e) { loadError = String(e && e.message || e); }
  return essentia;
}

function decodePcm(b64) {
  const bin = atob(b64);
  const bytes = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
  const pcm = new Int16Array(bytes.buffer);
  const out = new Float32Array(pcm.length);
  for (let i = 0; i < pcm.length; i++) out[i] = pcm[i] / 32768;
  return out;
}

chrome.runtime.onMessage.addListener((msg, sender, reply) => {
  if (!msg || msg.type !== 'pmx-beats') return;
  const ess = engine();
  if (!ess) { reply({ error: 'beat engine failed to load: ' + loadError }); return; }
  let vec = null, r = null;
  try {
    vec = ess.arrayToVector(decodePcm(msg.pcm));
    // wide tempo range on purpose; the panel folds half/double time into its own range
    r = ess.RhythmExtractor2013(vec, 208, 'multifeature', 60);
    reply({
      bpm: r.bpm,
      confidence: r.confidence,
      ticks: Array.from(ess.vectorToArray(r.ticks)),
    });
  } catch (e) {
    reply({ error: String(e && e.message || e) });
  } finally {
    try { vec && vec.delete(); } catch (e) {}
    try { r && r.ticks && r.ticks.delete(); } catch (e) {}
    try { r && r.estimates && r.estimates.delete(); } catch (e) {}
    try { r && r.bpmIntervals && r.bpmIntervals.delete(); } catch (e) {}
  }
});

chrome.action.onClicked.addListener(async (tab) => {
  if (!tab || !tab.id) return;
  if (!tab.url || !tab.url.startsWith('https://www.youtube.com/')) {
    chrome.tabs.create({ url: 'https://www.youtube.com/' });
    return;
  }
  try {
    await chrome.tabs.sendMessage(tab.id, { type: 'pmx-toggle' });
  } catch (e) {
    // content script not there yet (tab opened before install) -> reload the tab
    chrome.tabs.reload(tab.id);
  }
});
