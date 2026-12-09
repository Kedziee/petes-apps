// Hosts the sandboxed Essentia engine and passes analysis jobs to it.
const frame = document.getElementById('engine');
let ready = false, failed = '';
let nextId = 1, initStarted = false;

// the sandbox can't fetch extension files itself, so hand it the WebAssembly bytes
function startInit() {
  if (initStarted) return;
  initStarted = true;
  fetch(chrome.runtime.getURL('lib/essentia-wasm.web.wasm'))
    .then((r) => r.arrayBuffer())
    .then((buf) => frame.contentWindow.postMessage({ type: 'init', wasm: buf }, '*', [buf]))
    .catch((e) => { failed = 'could not read engine file: ' + e; });
}
frame.addEventListener('load', startInit);
const waiting = new Map();

window.addEventListener('message', (ev) => {
  if (ev.source !== frame.contentWindow || !ev.data) return;
  const m = ev.data;
  if (m.type === 'loaded') {
    startInit();
  } else if (m.type === 'ready') {
    ready = true;
  } else if (m.type === 'init-failed') {
    failed = m.error;
  } else if (m.type === 'result' && waiting.has(m.id)) {
    waiting.get(m.id)(m);
    waiting.delete(m.id);
  }
});

chrome.runtime.onMessage.addListener((msg, sender, reply) => {
  if (!msg || msg.type !== 'pmx-engine') return;
  if (failed) { reply({ error: 'beat engine failed to start: ' + failed }); return; }
  if (!ready) { reply({ error: 'starting', retry: true }); return; }
  const id = nextId++;
  const timer = setTimeout(() => { if (waiting.delete(id)) reply({ error: 'beat engine timed out' }); }, 20000);
  waiting.set(id, (m) => { clearTimeout(timer); reply(m.error ? { error: m.error } : { bpm: m.bpm, confidence: m.confidence, ticks: m.ticks }); });
  frame.contentWindow.postMessage({ type: 'analyze', id, pcm: msg.pcm }, '*');
  return true;
});
