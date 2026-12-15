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
| mediahub | Media Hub |

## Media Hub library
`media/library.json` is the online library the **Media Hub** TV app reads at launch (and on Refresh).
Editing it does not rebuild the apps. Item `type`: `youtube`, `video` (direct .m3u8/.mp4 stream),
`web` (built-in browser with remote pointer), or `app` (needs `package`, optional `url`). Optional `image`, `description`.
