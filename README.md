# Broadsheet (working title)

A personal Android launcher where the home screen is a printed poster, not a dashboard.
Bone-white paper, black ink, one red accent. No account, no ads, no tracking.

| Day | Top-six panel (triple tap) | Night | Unfolded |
|---|---|---|---|
| ![Day](docs/phone_day.png) | ![Top six](docs/phone_topsix.png) | ![Night](docs/phone_night.png) | ![Unfolded](docs/unfolded_day.png) |

*(Rendered by the Robolectric screenshot test. Battery, storage and signal read "—" / 0 there because the test machine has no hardware.)*

## Install

- Build with `./gradlew assembleRelease` and install `app/build/outputs/apk/release/app-release.apk`
  (it's signed with the debug key so it installs without a keystore).
- Open it and allow location (weather, sunrise/sunset) and calendar (Next Up) when asked.
- **Settings › Home screen › Make Broadsheet your home screen.**

Needs Android 10 (API 29) or newer.

## What's on the page

Every tile can be placed, moved, resized, merged across cells or removed. Long-press any tile for its menu.

| Tile | Notes |
|---|---|
| Clock | Large condensed time, serif date underneath, weekday running down the side in the accent. Tap opens alarms. |
| Month calendar | Week starts Monday, Saturday or Sunday. Today is underlined in the accent. Tap opens Google Calendar. |
| Next Up (on the calendar tile) | When an event is under way or starts within 60 minutes, it takes over the calendar tile: title, start time, "IN 25 MIN" / "NOW". Tap opens Google Calendar at that event. × hides the takeover for that occurrence only. Primary Google calendar, read-only; all-day and declined events are skipped. |
| Weather | Open-Meteo, best-match model, no key. Temperature, condition in words, place, "UPDATED 9:41 PM", and a refresh button. Refreshes on its own when older than 30 min and the home screen is shown. |
| Music | Play/pause, previous, next and track title for whatever is playing. |
| Battery | Percentage, fill bar, CHARGING / NOT CHARGING. The bar turns accent at 15% or less when not charging. |
| Signal | Wi‑Fi and mobile bars, carrier, airplane mode. |
| Storage & RAM | Free storage and RAM. |
| Quote | 50 short, plain built-in lines. Changes each day on its own; tap for the next one. |
| Picture | A bundled engraved landscape (generated for this app), or your own photo turned into a line engraving (long-press › *Use my photo*). |
| Google search bar | Optional; add it from *Edit layout › Add tile*. |
| App | Any app. Rename it, change its icon (icon pack, your own picture, or the app's own), hide it from the drawer. Icon above the label, in a bordered paper tile. |
| Everyday apps | On first run, Phone, Messages, Browser / Settings, Photos, Camera sit at the foot of page one, 3 across and 2 down. Broadsheet uses the phone's own default apps for these (default dialer, default SMS app, default browser, and so on) and draws its own line icons for them, with the Browser globe and the Camera in the accent. A chosen icon or icon pack replaces the drawn icon. Tiles can be moved, resized, renamed or removed like any other. |

Nothing counts what you haven't done: no badges, no unread counts, no dots. App icons are drawn in ink (the app's own monochrome glyph where it has one, otherwise de-coloured), so the accent stays the only colour.

### Layout

- **Edit layout** (long-press a tile): drag a tile to move it, drag its black corner to resize. Growing a tile over empty cells merges them into one bigger tile. A dashed outline shows where it will land (red if it doesn't fit). The edit bar adds tiles and pages, removes empty pages, and **Lock** stops anything moving by accident. Unlock again from any tile's long-press menu or Settings.
- **Pages**: page numbers sit at the foot of the page; tap one to turn to it. Swiping left/right also turns pages, unless you've given those swipes an action.
- **Grid size** (default 6 × 11) is in Settings; tiles that no longer fit move to the next free spot or a new page. Six columns look the same as four (half-width tiles are 3 columns, full-width 6) and let app tiles sit three across.
- **Adding an app** from the drawer (long-press › *Add to home screen*) uses the current page if there's room, otherwise the next page with room, otherwise a new page, and says which page it went to.

### App drawer

Swipe up. Alphabetical, one line per app, no icons. Type to filter; Enter opens the first match (marked with the accent rule). Long-press a name to add it to the home screen, rename, change its icon, hide, see app info or uninstall. Pull down at the top of the list, press Back or press Home to close.

### Gestures (Settings › Gestures)

Swipe up / down / left / right, double tap, triple tap and long press, all on empty paper. Each can open the top-six panel, open search (drawer with the keyboard up), lock the screen, open the drawer, open the calendar, open a chosen app, or do nothing. Defaults: swipe up = app drawer, double tap = lock screen, triple tap = top-six panel, the rest = none. The same action on two gestures works on both.

- **Top-six panel** (triple tap by default): six slots, Phone, Messages, Browser, Settings, Photos, Camera to start with, always in the same order. *Settings › Top six* lists the six slots; tap one to choose an app, move it up or down (swapping with its neighbour), or empty it; or reset all six to the defaults. If a slot's app is uninstalled, the slot shows as empty (the home tile reads *+ Choose app*; tap it to pick one) and the panel skips it. The six app tiles at the foot of page one are bound to the same slots (long-press a tile › *Change app* does the same), so tiles and panel always match. It centres on the spot you touched and is clamped clear of the screen edges, status bar and navigation bar. Tap one to open it; tap outside or press Back to close. (If none of the six could be found on a phone, it falls back to the apps opened most from Broadsheet, counted locally.)
- With double *and* triple tap both assigned, a triple tap never triggers the double-tap action: a double tap waits a moment (Android's double-tap timeout, about 0.3 s) to make sure no third tap is coming before it locks.
- "Empty space" means paper with no tile on it: the page margins, the gaps between tiles, and the engraved picture (it has no tap action of its own, so taps on it count as taps on the paper; long-press still opens its tile menu). Other tiles keep their own taps.
- **Gesture log**: every step is written to logcat (`adb logcat -s Broadsheet/Gestures`): the assignments read when the home screen is shown, each gesture detected (or why a touch didn't count, e.g. "Tap on the Weather tile"), the action run, the panel requested and shown. *Settings › Gestures › Show gesture log* also prints the last lines at the top of the home screen.
- Changing a gesture in Settings takes effect as soon as you're back on the home screen: the assignment is read at the moment the gesture happens.
- **Lock screen** uses an Accessibility Service and is off until you turn it on in Settings *and* in Android's Accessibility settings. The service subscribes to no events and cannot read window content (`res/xml/lock_service.xml`); its only call is `performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)`.

### Night page

Between sunset and sunrise at the weather location (from Open-Meteo's daily sunrise/sunset), the page fades over 1.6 s to ink on black: black page, paper-white type, accent unchanged. The picture tile switches to an inverted, Floyd–Steinberg-dithered print, the way an e-reader prints in dark mode. Settings › Night page can also set it to always day or always night.

### Folding phones (Razr Fold)

The home activity handles size/density changes itself and listens to Jetpack WindowManager's fold posture. The grid, gesture thresholds (swipe distance scales with the short side of the current display, never below 56 dp) and the system-gesture zones (swipes starting in Android's own gesture areas are ignored) are all re-measured whenever the display or posture changes. The drawer and gestures are the same code on both screens; a test checks that swipe-up opens the drawer at folded and unfolded sizes.

### Wallpaper (Settings › Wallpaper)

| Engraved mountains, day | Night print |
|---|---|
| ![Wallpaper day](docs/phone_wallpaper_day.png) | ![Wallpaper night](docs/phone_wallpaper_night.png) |

Sets Android's own wallpaper, home and lock screen, to match the page: **Plain paper**, **Engraved mountains** (the picture tile's landscape, rendered at 3600×2400 so it stays sharp) or **My photo as newsprint** (your photo through the picture tile's engraving, at wallpaper resolution).

- **Preview first**: full screen, with Day / Night prints and the real home page on top (or the wallpaper alone, as the lock screen shows it), then *Set as wallpaper*.
- **Day and night prints**: day is ink on paper; night is the e-reader print, paper-white on black. It switches with the night page (sunset → sunrise at the weather location): on a sunset/sunrise alarm, whenever the page turns, and when home is shown. If you change the wallpaper outside Broadsheet, it stops switching.
- **Folded and unfolded**: on a foldable the bitmap is a square as big as the largest screen side, so Android's centre-crop fits the tall outer screen and the near-square inner one.
- **On the home screen**: the window stays opaque (recents shows a solid sheet); Broadsheet draws the applied wallpaper itself under the tiles, and tiles get a solid paper fill so they stay readable. With plain paper the page is unchanged.
- **Restore previous wallpaper**: before the first change Broadsheet saves the wallpaper that's there. A live wallpaper is remembered by name and put back through Android's own confirm screen. A static image can only be read on Android 14+ with *All files access*; Broadsheet asks for it (optional; used for nothing else), or you can set without saving, in which case Restore opens Android's wallpaper picker.
- Setting a paper or black wallpaper also changes the colours Android derives from the wallpaper (Material You) to neutral greys.

### Settings

Accent colour (red by default, a few presets or any hex), 12/24-hour clock, °F/°C, grid size, icon size, corner rounding, status bar on/off, week start, weather location (phone or a searched city), icon pack, hidden apps, gestures, and **Backup**: *Back up settings to a file* writes one JSON file (layout, settings, gestures, renamed/hidden apps, launch counts, and your engraved picture). *Restore from a file* on the new phone brings it all back; app tiles reconnect once those apps are installed.

## Privacy

- Network: only `api.open-meteo.com` (weather) and `geocoding-api.open-meteo.com` (city search). Nothing else is sent anywhere.
- Calendar: read-only, through Android's calendar provider (the Google account already synced on the phone). Nothing is created or changed.
- Music: Android only lets an app see media sessions if it has notification-listener access. Broadsheet's listener ignores every notification.
- Location: coarse only.
- All files access (optional): only to read the current wallpaper once, so *Restore previous wallpaper* can put it back.

## Building and testing

```
./gradlew assembleDebug            # or assembleRelease
./gradlew testDebugUnitTest        # logic + gesture tests (Robolectric)
./gradlew testDebugUnitTest --tests '*ScreenshotTest*' -Precord   # renders app/build/outputs/roborazzi/*.png
```

Kotlin, Jetpack Compose (foundation only, no Material, so no stray colours), kotlinx.serialization, Jetpack WindowManager. All state lives in one JSON file in app-private storage (`data/Store.kt`), which is also the backup format.

Fonts: Oswald (condensed numbers) and Source Serif 4 (dates, quotes), both SIL Open Font License; see `licenses/`.

## Not done yet / worth knowing

- Tested with unit tests and Robolectric renders only; it has not yet been run on a physical phone or a Razr Fold.
- "Merge" means spanning one tile across several cells. Two different tiles can't be combined into one.
- The picture tile is static art, as asked. Weather is the plain best-match forecast.
- Icon-pack support reads the common `appfilter.xml` format (Nova/ADW/GO packs). Calendar-style dynamic icons aren't supported.
