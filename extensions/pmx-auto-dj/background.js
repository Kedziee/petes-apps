// Toolbar button: show/hide the PMX panel on the current YouTube tab.
chrome.action.onClicked.addListener(async (tab) => {
  if (!tab || !tab.id) return;
  if (!tab.url || !tab.url.startsWith('https://www.youtube.com/')) {
    chrome.tabs.create({ url: 'https://www.youtube.com/' });
    return;
  }
  try {
    await chrome.tabs.sendMessage(tab.id, { type: 'pmx-toggle' });
  } catch (e) {
    // Content script not loaded yet (tab opened before install) -> reload the tab.
    chrome.tabs.reload(tab.id);
  }
});
