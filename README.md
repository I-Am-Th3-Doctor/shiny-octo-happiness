# Ashen

An Android live wallpaper: a dark stone-and-smoke portrait that slowly comes alive. Personal use.

| Folded (eyes closed) | Eyes opening | Eyes open | Unfolded | Tap |
|---|---|---|---|---|
| ![](docs/previews/folded.jpg) | ![](docs/previews/eyes_opening.jpg) | ![](docs/previews/eyes_open.jpg) | ![](docs/previews/unfolded.jpg) | ![](docs/previews/tap_burst.jpg) |

## Install

Every push builds a debug APK and publishes it to the rolling **`ashen-latest`** pre-release
(separate from the other projects' releases). On the phone: open the release page, download the
`.apk`, install it, then open **Ashen → Set as wallpaper** (or long-press the home screen →
Wallpapers → Live wallpapers → Ashen). Each build installs over the previous one.

## What moves

All of it is slow, and the portrait stays recognizable.

- **Smoke**: thin blue-grey wisps rise from the hair and shoulders, curling and fading in and out.
  The face is kept clear.
- **Ash** drifts down across the frame; **embers** rise from the cracks and dim as they rise.
- **Cracks** hold a faint warm glow that pulses slowly, strongest in the deepest crevices.
- **Eyes**: at rest they're closed under stone lids. Every so often, at a random interval, the
  lids slowly lift (~2 s) to reveal the silver eyes, hold open for 3–5 s while a glint of light
  sweeps across them once, then slowly close (~2 s). The crack glow brightens very slightly while
  they're open. The timing only advances while the wallpaper is drawing.
- **Depth**: a depth map gives the background, the hair and rocks, the face and the smoke
  different parallax. Tilting the phone or swiping between home-screen pages shifts them slightly.

## Settings

- **Motion**: Calm / Normal / Vivid (speed of everything, amount of ash and embers, glow strength,
  smoke opacity).
- **Ember glow**: on/off (the crack glow and the embers rising from it).
- **Eye opening**: on/off (off: the eyes stay closed; if they're open, they close slowly first).
- **Frequency**: Rare (every 2½–5 min) / Occasional (every 1–2 min, the default) / Often
  (every 25–50 s), randomized each time. Motion applies too: Calm makes openings 1.6× rarer and
  1.4× slower, Vivid makes them 1.5× more frequent.
- **Parallax**: on/off, plus strength 1–10 (0.6%–6% of the screen).
- **Tap for ember burst**: on/off. A single tap on the wallpaper: a burst of embers rises, the
  smoke thickens, both settle within a few seconds. Swipes and long-presses don't count, and at
  most one burst fires per ~½ s. Double-tap does nothing in the wallpaper, so launcher gestures
  like Motorola's double-tap-to-lock work as usual.

## Battery

- Capped at ~30 fps on a fixed schedule; rendering stops completely while the wallpaper isn't
  visible (the tilt sensor is unregistered too).
- Battery Saver: 15 fps, motion at 60% speed, tilt sensor at a lower rate.
- One full-screen pass with a handful of texture lookups (no per-pixel procedural noise maths) plus
  at most a few hundred point sprites simulated on the CPU.

## Fold

Every surface change (fold/unfold, rotation) re-measures and recomputes the crop. The portrait
always covers the screen at a uniform scale (cropped, never stretched), centred on the face; it's
zoomed in by the parallax amplitude so a shifted layer never shows an edge.
`CoverTest` checks this for phone, cover-screen, inner-screen and tablet sizes.

## Layout

- `app/src/main/assets/portrait.jpg`: the base image.
- `app/src/main/assets/maps.png`: crack mask (R), depth (G), smoke density (B), made by
  `tools/make_maps.py` from the portrait. `noise.png`: tileable noise, same script.
  `lids.png`: both eyes closed under stone lids (tone filled in from the skin around each eye,
  a domed lid, a crease under the brow, stone grain), same script.
- `app/src/main/assets/shaders/`: GLSL ES 1.0 shaders.
- `AshenWallpaperService`: the engine (frame pacing, visibility, Battery Saver, tilt, tap burst).
- `AshenRenderer`: OpenGL ES 2.0 drawing. `Scene`, `Eyes`, `Particles`, `Cover`: plain Kotlin,
  unit-tested.
- `tools/preview/`: runs the same shaders in WebGL to tune the look on a desktop. Serve the repo
  root with `python3 -m http.server 8765`, then `node tools/preview/render.js out/previews`
  (needs Playwright).

Changing the portrait: replace `portrait.jpg`, update the face/eye positions in
`tools/make_maps.py` and `Scene.kt`, and re-run `python3 tools/make_maps.py
app/src/main/assets/portrait.jpg app/src/main/assets`.
