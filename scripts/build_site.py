#!/usr/bin/env python3
"""Builds site/index.html (Downloader-friendly app list) and site/apps.json from apps/*/app.json."""
import datetime
import html
import json
import os
import pathlib

root = pathlib.Path(__file__).resolve().parent.parent
site = root / "site"
site.mkdir(exist_ok=True)

run = os.environ.get("GITHUB_RUN_NUMBER", "1")
built = datetime.datetime.now(datetime.timezone(datetime.timedelta(hours=-6))).strftime("%b %d, %Y %I:%M %p CT")

apps = []
for meta in sorted(root.glob("apps/*/app.json")):
    app_id = meta.parent.name
    info = json.loads(meta.read_text())
    apk = site / f"{app_id}.apk"
    if not apk.exists():
        continue
    apps.append({
        "id": app_id,
        "name": info.get("name", app_id),
        "description": info.get("description", ""),
        "platforms": info.get("platforms", ["phone"]),
        "apk": f"{app_id}.apk",
        "size_kb": round(apk.stat().st_size / 1024),
    })

(site / "apps.json").write_text(json.dumps({"build": run, "built": built, "apps": apps}, indent=2))

cards = []
for a in apps:
    tags = " · ".join(p.upper() for p in a["platforms"])
    cards.append(f"""
    <a class="card" href="{html.escape(a['apk'])}">
      <div class="name">{html.escape(a['name'])}</div>
      <div class="desc">{html.escape(a['description'])}</div>
      <div class="meta">{tags} · {a['size_kb']} KB · build {run}</div>
      <div class="btn">DOWNLOAD &amp; INSTALL</div>
    </a>""")

page = f"""<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Pete's Apps</title>
<style>
  body {{ margin:0; font-family: system-ui, Roboto, Arial, sans-serif; background:#111; color:#eee; }}
  header {{ padding:24px; background:#e8642c; color:#fff; }}
  h1 {{ margin:0; font-size:32px; }}
  header p {{ margin:6px 0 0; font-size:16px; opacity:.9; }}
  main {{ padding:16px; display:grid; gap:16px; grid-template-columns:repeat(auto-fill,minmax(320px,1fr)); }}
  .card {{ display:block; text-decoration:none; color:inherit; background:#1e1e1e; border:3px solid #333;
          border-radius:14px; padding:20px; }}
  .card:focus, .card:hover {{ border-color:#e8642c; outline:none; transform:scale(1.02); }}
  .name {{ font-size:26px; font-weight:700; }}
  .desc {{ font-size:17px; margin:8px 0; color:#bbb; }}
  .meta {{ font-size:14px; color:#888; }}
  .btn {{ margin-top:14px; background:#e8642c; color:#fff; text-align:center; padding:14px;
          border-radius:10px; font-size:20px; font-weight:700; }}
</style>
</head>
<body>
<header><h1>Pete's Apps</h1><p>Updated {built} · build {run}</p></header>
<main>{''.join(cards) or '<p>No apps yet.</p>'}</main>
</body>
</html>
"""
(site / "index.html").write_text(page)
print(f"Site built with {len(apps)} app(s)")
