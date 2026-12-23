# Pete's Apps

Android apps built by Claude. Every push to `main` builds every app in `apps/` and publishes:

- **App list page (use this for the Downloader code):** https://kedziee.github.io/petes-apps/
- Direct APK per app: `https://kedziee.github.io/petes-apps/<app-id>.apk`
- Mirror (apk branch): `https://raw.githubusercontent.com/Kedziee/petes-apps/apk/<app-id>.apk`

## Layout
```
apps/<app-id>/            standalone Gradle project (settings.gradle, build.gradle, app/)
apps/<app-id>/app.json    {"name", "description", "platforms": ["phone","tv"]}
scripts/build_site.py     generates the app list page
```

## Apps
| id | name |
|----|------|
| forcelandscape | Force Landscape |
| earthcamdream | EarthCam Live |
| retroarcade | Retro Arcade |
| skydeckwest | Skydeck West |
| mediahub | The Green Bin (Media Hub) |
| greenbinadd | Green Bin: Add (phone share button) |

## Web pages
Everything in `web/` is copied as is to the site.
- `web/swg/`: Imperial quest line for SWG Legends, https://kedziee.github.io/petes-apps/swg/

## The Green Bin (Media Hub) library
`media/library.json` is the online library the **The Green Bin** TV app (app id `mediahub`) reads at launch (and on Refresh).
Editing it does not rebuild the apps. Item `type`: `youtube`, `video` (direct .m3u8/.mp4 stream),
`web` (built-in browser with remote pointer), `app` (needs `package`, optional `url`), or `series`.
Optional `image`, `description`.
A category may also have `"style": "wide"|"poster"` and `"size": "small"|"medium"|"large"` (set from the TV's Layout editor).

A `series` item has `seasons`: `[{"name": "Season 1", "playlist": "<optional YouTube playlist URL>",
"episodes": [{"title": "...", "url": "...", "description": "..."}]}]`. Episode type is inferred from its URL.
Direct-stream episodes get resume + auto-next; YouTube/web/app episodes are marked watched when opened.

### Green Bin inbox
`media/inbox.json` = `{"pending": [{id, url, text, from, added}], "log": [{time, url, result: added|skipped, title, note}]}`.
The phone app **Green Bin: Add** (`apps/greenbinadd`, share targets "Green Bin: find it" / "Green Bin: add page") and the
Chrome extension (`extensions/greenbin-chrome`, download `https://kedziee.github.io/petes-apps/greenbin-chrome.zip`) write here
with Pete's own fine-grained GitHub token (stored only on the device). A scheduled Claude task works through `pending`
every 3 hours, adds full movies/shows to the library, and appends results to `log`.
