# PMX Auto-DJ (v0.5.1)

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
4. **MIX NOW** mixes immediately. **⏸ PAUSE** stops both decks, even in the middle of a mix, and **▶ RESUME** carries on from the same spot. With **Auto** ticked, it mixes by itself before the track ends.

**UP NEXT** is the rest of the playlist after the current video, or YouTube's suggestions if there's no playlist. You can paste links to queue tracks and use **Skip next** to replace what's on deck B.

## Smart mix points (auto mix)
With **Smart mix** ticked (default), PMX plays the end of the current track silently at double speed on the idle deck, ahead of time. It looks for the outro: the last 8-bar phrase where the music thins out but the drums keep rolling. Then it plans the auto mix:
- With **Start at drums** on, the next track stays silent until its first drum bar. With it off, the intro rolls in under the current track's last phrase, with its bass cut.
- The next track's drop (its first drum bar) lands exactly on the first downbeat of the outro, with the bass swap.
- The current track rides its outro out over 16 bars.

If no clear outro is found, PMX uses the last 16-bar phrase that still leaves room to mix out. The status line shows the plan, e.g. "drops at 4:24 (this track's outro)". **MIX NOW** still mixes straight away.

## Start at drums
With **Start at drums** ticked (default), PMX listens to the next track silently, finds the first bar with any drum beat (even a light one, at 30% of the main drums), and brings it in right there at full volume (bass cut until the swap). Those drums land on a downbeat of the current track. The next track starts up to 8 bars early with the volume at zero so it's locked before then. The mix then goes DJ-style: the new track comes up with its bass cut, the basses swap at the halfway bar, and the old track fades out.

## Beat analysis
PMX uses **Essentia** (from the Music Technology Group in Barcelona) to find every beat, much like Traktor's track analysis. Its RhythmExtractor2013 beat tracker runs inside the extension, and PMX fits a straight beat grid through the beats it finds. A snare/kick detector then picks the "1" (snares on 2 and 4). A ◆ next to the BPM means the deck has an Essentia grid. If Essentia can't run, PMX falls back to its own simpler detector.

Essentia.js is AGPL-3.0 licensed; see `lib/ESSENTIA-LICENSE.txt`.

## Notes
- Keep the YouTube tab open. You can switch to other tabs.
- If the two tempos differ by more than 8%, PMX does a plain blend without beat-matching.
- If the beat lock slips while both tracks are audible, PMX finishes the fade within 2 beats so it doesn't trainwreck.
- After a mix, the new track eases back to its normal speed.
