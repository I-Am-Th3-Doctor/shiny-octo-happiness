# Labyrinth

An Android live wallpaper: a first-person drift through an endless, shifting 3D maze. Personal use only.

![Neon, folded](docs/previews/neon_folded.png)

## Install

1. On the phone, open the **labyrinth-latest** pre-release in this repo's Releases and download the `.apk`.
2. Open it to install (allow installs from your browser if asked).
3. Open **Labyrinth** → **Set as wallpaper** (or long-press the home screen → Wallpapers → Live wallpapers → Labyrinth),
   and choose *Home and lock screens*.

Every CI build is signed with the same committed debug key and a rising version code, so a new APK installs over the old one and the wallpaper stays set.

## What you see

- **Endless corridors.** The maze is generated a cell at a time ~20 squares ahead and discarded behind; it never ends and has no loop point.
- **Fog and flat shading.** Walls, floor and ceiling are flat-shaded with clean edge lines and fade into the fog.
- **Walls re-form as you approach.** Panels far ahead drift along their own plane and up/down, and lock into place by the time you reach them.
- **Junctions rearrange.** Every few seconds the corridor ahead is torn down and regrown: walls sink, slide, split or drop away while new ones form, and openings move to the other side.
- **Penrose loops.** Open sections with knee-high walls where the corridor climbs (or falls) round a square and comes back to its own start. Ramps ahead look flatter the further away they are, so every flight visibly climbs, yet the far side of the loop seems level with you.
- **Phantom side passages** that kink back on themselves or climb steeply into the fog.

![Penrose loop](docs/previews/penrose_ink.png)
![Reshuffle](docs/previews/reshuffle_deep.png)

## Settings

- **Speed:** slow / normal / fast.
- **Theme:** neon on black, monochrome ink, deep blue, warm amber, verdigris.
- **Maze density:** sparse (long corridors) / normal / dense (constant turns and junctions).
- **Double-tap** empty home-screen space: reshuffles the maze from that point.
- **Swipe between home pages:** the viewpoint yaws and shifts slightly (via `onOffsetsChanged`; your launcher must report page offsets).

## Battery

- Frames are scheduled at ~30 fps with a fixed-rate timer; nothing busy-loops.
- When the wallpaper isn't visible (app open, screen off) nothing is scheduled at all.
- **Battery Saver:** movement halves and the frame rate drops to ~15 fps.
- The GL context is kept across pauses, so locking and unlocking never shows a black frame.
- Fold/unfold re-measures the viewport; the field of view adapts to the aspect ratio, so the corridor reads correctly both folded and unfolded.

## Project layout

- `app/src/main/java/.../maze/`: pure Kotlin (no Android types): maze generator, camera, geometry, themes.
- `MazeRenderer.kt`: OpenGL ES 2.0 renderer (fog in the fragment shader).
- `LabyrinthWallpaperService.kt`: the `WallpaperService` engine: frame pacing, visibility, Battery Saver, taps, parallax.
- `SettingsActivity.kt`: the settings screen (also opened from the wallpaper picker).

## Build and test

```
./gradlew :app:testDebugUnitTest          # generator tests: continuity, no self-overlap, no repeats, smooth camera
./gradlew :app:testDebugUnitTest -PpreviewDir=/tmp/previews   # also software-render preview sheets of every theme
./gradlew :app:assembleDebug
```

CI (`.github/workflows/labyrinth.yml`) runs the tests, uploads the APK and preview sheets as an artifact, and replaces the **labyrinth-latest** pre-release.
