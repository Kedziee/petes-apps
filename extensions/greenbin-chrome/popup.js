// Green Bin: Add – Chrome popup.
// "Find it" puts the page in media/inbox.json for Claude; "Add page" adds a Web card to media/library.json.
const REPO = "Kedziee/petes-apps";
const INBOX = "media/inbox.json";
const LIBRARY = "media/library.json";

const $ = (id) => document.getElementById(id);
let token = "";
let page = { url: "", title: "", image: "", description: "", text: "" };

function status(msg, cls) {
  const s = $("status");
  s.textContent = msg;
  s.className = cls || "";
}

// ---- GitHub contents API ----
const b64encode = (s) => btoa(unescape(encodeURIComponent(s)));
const b64decode = (s) => decodeURIComponent(escape(atob(s.replace(/\n/g, ""))));

async function gh(path, opts = {}) {
  const r = await fetch(`https://api.github.com/repos/${REPO}/contents/${path}`, {
    ...opts,
    headers: {
      Authorization: `Bearer ${token}`,
      Accept: "application/vnd.github+json",
      "X-GitHub-Api-Version": "2022-11-28",
      ...(opts.body ? { "Content-Type": "application/json" } : {}),
    },
  });
  if (r.status === 401) throw new Error("GitHub rejected the token (401).");
  if (r.status === 403) throw new Error("GitHub refused access (403). Token needs Contents: Read and write on petes-apps.");
  return r;
}

async function readFile(path) {
  const r = await gh(`${path}?ref=main`);
  if (!r.ok) throw new Error(`GitHub read failed (HTTP ${r.status})`);
  const j = await r.json();
  return { sha: j.sha, doc: JSON.parse(b64decode(j.content)) };
}

// Read-modify-write with retries if someone else changed the file first.
async function update(path, edit) {
  for (let attempt = 0; attempt < 4; attempt++) {
    const { sha, doc } = await readFile(path);
    const message = edit(doc);
    if (!message) return false;
    const r = await gh(path, {
      method: "PUT",
      body: JSON.stringify({ message, content: b64encode(JSON.stringify(doc, null, 2) + "\n"), sha, branch: "main" }),
    });
    if (r.ok) return true;
    if (r.status !== 409 && r.status !== 422) throw new Error(`GitHub write failed (HTTP ${r.status})`);
    await new Promise((res) => setTimeout(res, 700 * (attempt + 1)));
  }
  throw new Error("The file kept changing; try again in a minute.");
}

const short = (u) => (u || "").replace(/^https?:\/\/(www\.)?/, "").slice(0, 60);

async function findIt() {
  return update(INBOX, (doc) => {
    doc.pending = doc.pending || [];
    doc.log = doc.log || [];
    if (doc.pending.some((p) => p.url === page.url)) return null;
    doc.pending.push({
      id: String(Date.now()),
      url: page.url,
      text: [page.title, page.description, page.text].filter(Boolean).join("\n"),
      from: "chrome",
      added: new Date().toISOString().replace(/\.\d+Z$/, "Z"),
    });
    return `Inbox: ${short(page.url)}`;
  });
}

async function addPage() {
  return update(LIBRARY, (doc) => {
    doc.categories = doc.categories || [];
    let cat = doc.categories.find((c) => (c.name || "").toLowerCase() === "web");
    if (!cat) { cat = { name: "Web", items: [] }; doc.categories.push(cat); }
    cat.items = cat.items || [];
    if (cat.items.some((i) => i.url === page.url)) return null;
    const item = { title: page.title || short(page.url), url: page.url };
    if (page.image) item.image = page.image;
    if (page.description) item.description = page.description.slice(0, 240);
    cat.items.push(item);
    return `Library: add ${item.title} to Web`;
  });
}

async function showInbox() {
  $("inbox").textContent = "Loading…";
  try {
    const { doc } = await readFile(INBOX);
    const pending = doc.pending || [], log = doc.log || [];
    let out = pending.length ? `${pending.length} waiting for Claude:\n` + pending.map((p) => "• " + short(p.url)).join("\n")
                             : "Nothing waiting.";
    if (log.length) {
      out += "\n\nRecent results:\n" + log.slice(-8).reverse().map((l) =>
        (l.result === "added" ? "✓ Added " : "✗ Skipped ") + (l.title || short(l.url)) + (l.note ? " – " + l.note : "")).join("\n");
    }
    $("inbox").textContent = out;
  } catch (e) {
    $("inbox").textContent = e.message;
  }
}

// Reads Open Graph info (and TikTok/YouTube captions) from the current tab.
function scrapePage() {
  const meta = (n) =>
    (document.querySelector(`meta[property="${n}"]`) || document.querySelector(`meta[name="${n}"]`) || {}).content || "";
  const caption =
    (document.querySelector('[data-e2e="browse-video-desc"], [data-e2e="video-desc"]') || {}).innerText ||
    (document.querySelector("#description-inline-expander, ytd-text-inline-expander") || {}).innerText || "";
  return {
    title: meta("og:title") || document.title || "",
    image: meta("og:image") || meta("twitter:image") || "",
    description: meta("og:description") || meta("description") || "",
    text: caption.slice(0, 1500),
  };
}

async function loadTab() {
  const [tab] = await chrome.tabs.query({ active: true, currentWindow: true });
  page.url = tab.url || "";
  page.title = tab.title || "";
  try {
    const [res] = await chrome.scripting.executeScript({ target: { tabId: tab.id }, func: scrapePage });
    if (res && res.result) {
      const r = res.result;
      page.title = r.title || page.title;
      page.description = r.description;
      page.text = r.text;
      if (r.image) page.image = new URL(r.image, page.url).href;
    }
  } catch (e) { /* chrome:// pages etc. */ }
  $("title").textContent = page.title || "(no title)";
  $("url").textContent = page.url;
  if (page.image) $("img").src = page.image; else $("img").style.visibility = "hidden";
  const ok = /^https?:/.test(page.url);
  $("findIt").disabled = $("addPage").disabled = !ok;
  if (!ok) status("Open a normal web page first.", "err");
}

function show(which) {
  $("setup").hidden = which !== "setup";
  $("main").hidden = which !== "main";
}

async function run(btn, fn, okMsg, dupMsg) {
  $("findIt").disabled = $("addPage").disabled = true;
  status("Working…");
  try {
    const changed = await fn();
    status(changed ? okMsg : dupMsg, "ok");
  } catch (e) {
    status(e.message, "err");
  }
  $("findIt").disabled = $("addPage").disabled = false;
}

document.addEventListener("DOMContentLoaded", async () => {
  token = (await chrome.storage.local.get("token")).token || "";
  if (!token) show("setup"); else { show("main"); loadTab(); }

  $("saveToken").onclick = async () => {
    token = $("token").value.trim();
    if (!token) return;
    status("Testing…");
    try {
      await readFile(INBOX);
      await chrome.storage.local.set({ token });
      $("token").value = "";
      status("✓ Connected to petes-apps.", "ok");
      show("main");
      loadTab();
    } catch (e) {
      status(e.message, "err");
    }
  };
  $("changeToken").onclick = () => { show("setup"); status(""); };
  $("showInbox").onclick = showInbox;
  $("findIt").onclick = () => run($("findIt"), findIt,
    "✓ In the inbox. Claude will look for the full movie or show.", "Already waiting in the inbox.");
  $("addPage").onclick = () => run($("addPage"), addPage, "✓ Added to your Web row.", "Already in your Web row.");
});
