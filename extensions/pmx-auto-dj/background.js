// PMX Auto-DJ background worker.
// 1) Toolbar button: show/hide the PMX panel on the current YouTube tab.
// 2) Beat engine relay: Essentia needs eval(), which Chrome only allows in a sandboxed
//    extension page. So: panel -> this worker -> offscreen page -> sandboxed engine.html.

let creating = null;
async function ensureOffscreen() {
  if (chrome.runtime.getContexts) {
    const ctxs = await chrome.runtime.getContexts({ contextTypes: ['OFFSCREEN_DOCUMENT'] });
    if (ctxs.length) return;
  }
  if (!creating) {
    creating = chrome.offscreen.createDocument({
      url: 'offscreen.html',
      reasons: ['IFRAME_SCRIPTING'],
      justification: 'Runs the Essentia beat tracker in a sandboxed frame to analyse track tempo.',
    }).catch((e) => { if (!String(e).includes('single offscreen')) throw e; })
      .finally(() => { creating = null; });
  }
  await creating;
}

chrome.runtime.onMessage.addListener((msg, sender, reply) => {
  if (!msg || msg.type !== 'pmx-beats') return;
  (async () => {
    try {
      await ensureOffscreen();
      let r = null;
      // the offscreen page may still be starting the engine; give it a few tries
      for (let i = 0; i < 40; i++) {
        r = await chrome.runtime.sendMessage({ type: 'pmx-engine', pcm: msg.pcm }).catch((e) => ({ error: String(e && e.message || e), retry: true }));
        if (r && !r.retry) break;
        await new Promise((res) => setTimeout(res, 250));
      }
      reply(r || { error: 'beat engine did not answer' });
    } catch (e) {
      reply({ error: String(e && e.message || e) });
    }
  })();
  return true; // answer asynchronously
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
    chrome.tabs.reload(tab.id);
  }
});
