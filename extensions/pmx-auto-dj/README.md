# PMX Auto-DJ (v0.3.1)

Brave/Chrome extension that live-mixes YouTube tracks: it finds the beat of the playing track and the next one, beat-matches them, lines the downbeats up and does a 16-bar crossfade with a bass swap.

## Install (Brave or Chrome)
1. Download and unzip `pmx-auto-dj.zip` somewhere permanent (for example `Documents\pmx-auto-dj`).
2. Go to `brave://extensions` (or `chrome://extensions`).
3. Turn on **Developer mode** (top right).
4. Click **Load unpacked** and pick the unzipped `pmx-auto-dj` folder.
5. Pin the extension. Its toolbar button shows or hides the panel.

## Use
1. Open a YouTube playlist (or any video) and let it start.
2. Press **▶ START** in the PMX panel. The track moves onto deck A.
3. PMX listens for about 15 seconds, then loads and analyses the next track on deck B with the volume at zero (about 25 seconds).
4. **MIX NOW** mixes immediately. With **Auto** ticked, it mixes by itself before the track ends.

**UP NEXT** is the rest of the playlist after the current video, or YouTube's suggestions if there's no playlist. You can paste links to queue tracks and use **Skip next** to replace what's on deck B.

## Beat analysis
PMX uses **Essentia** (from the Music Technology Group in Barcelona) to find every beat, much like Traktor's track analysis. Its RhythmExtractor2013 beat tracker runs inside the extension, and PMX fits a straight beat grid through the beats it finds. A snare/kick detector then picks the "1" (snares on 2 and 4). A ◆ next to the BPM means the deck has an Essentia grid. If Essentia can't run, PMX falls back to its own simpler detector.

Essentia.js is AGPL-3.0 licensed; see `lib/ESSENTIA-LICENSE.txt`.

## Notes
- Keep the YouTube tab open. You can switch to other tabs.
- If the two tempos differ by more than 8%, PMX does a plain blend without beat-matching.
- If the beat lock slips while both tracks are audible, PMX finishes the fade within 2 beats so it doesn't trainwreck.
- After a mix, the new track eases back to its normal speed.
