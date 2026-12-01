# Drift

A personal Android live wallpaper. A fluffy lavender bear floats on its back in sunset water, then
dives under and swims away in a trail of bubbles. The video loops seamlessly.

**Install:** open the [`drift-latest`](../../releases/tag/drift-latest) pre-release on your phone,
download the `.apk` and open it. Then open **Drift → Set as wallpaper** (or long-press the home
screen → Wallpapers → Live wallpapers → Drift). Every push to this branch rebuilds the APK
(`.github/workflows/drift.yml`), and the new build installs over the old one.

## What it does

| | |
|---|---|
| **Loop** | Two pre-baked clips (see `tools/make_assets.sh`): *Seamless crossfade*, where the last 0.75 s dissolves into the first frames, and *Ping-pong*, which plays forward then reverses back to the start. Both loop points were checked frame by frame: the jump at the seam is no bigger than between any two normal frames. ExoPlayer repeats the clip gaplessly, and the renderer always keeps the last frame, so a black frame never shows. |
| **Tap** | One **single tap** on empty home-screen space does both: a ripple ring spreads from the touch point, and the bear dives again (the video jumps to the dive moment, about 2 s into the source, with a 0.35 s dissolve). With *Tap to dive* off, a tap only makes the ripple. |
| **Double-tap** | Not used. The wallpaper gets taps only through the launcher's `COMMAND_TAP` and has raw touch events turned off, so launcher gestures such as Motorola's double-tap to lock are never intercepted. When a double-tap comes through as two taps, the second one within 0.6 s only ripples. |
| **Parallax** | Swiping between home-screen pages pans the frame by up to 3.5 % of the video. Tilting the phone adds up to 1.5 %, measured against a slowly adapting resting angle so the frame drifts back to centre. |
| **Fit** | Always a uniform *cover* crop: full-bleed, cropped, never stretched, with 8 % overscan so there is always room to pan. It is recomputed whenever the surface size changes, for example on fold and unfold. |
| **Settings** | Playback speed (slow 0.6× / normal / fast 1.6×), loop mode, tap ripples, tap to dive. Changes apply to the running wallpaper immediately. |

## Battery

- Hardware H.264 decode (ExoPlayer) straight into a GL texture, with no CPU copies. The clips are
  re-encoded at about 8 Mb/s instead of the source's 25 Mb/s.
- Frames are drawn only when something changes: a new video frame at 24 fps, a scroll step, or a
  ripple or dissolve animating.
- When hidden (another app is open, or the screen is off), playback pauses at once and the
  decoder is released after 15 s. The tilt sensor runs only while the wallpaper is visible.
- With **Battery Saver** on, the player is released and the first frame is shown as a still
  image. Taps still make ripples, but the bear does not dive.

## Layout

```
app/src/main/java/io/github/iamth3doctor/drift/
  DriftWallpaperService.kt  engine: lifecycle, ExoPlayer, taps, parallax input, Battery Saver
  GlRenderer.kt             GL thread: video texture → crop + parallax + ripples + dissolves
  Crop.kt                   cover-fit math (unit-tested for every screen shape)
  Prefs.kt                  settings + the two loop clips and their dive times
  SettingsActivity.kt       settings screen / "Set as wallpaper"
source/bear.mp4             the original video
tools/make_assets.sh        bakes app/src/main/assets/* from it (ffmpeg)
```
