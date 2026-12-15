# Changelog

Each push builds a new APK and replaces the `lookout-latest` release. The newest entry is at the top and is copied into the release notes.

## 0.1.x — accessibility button opens search

- **The system accessibility button now opens search.** Lookout claims the button (`flagRequestAccessibilityButton`, declared in the service XML and also set at runtime). Tapping the floating button or nav-bar icon opens search, and tapping it again closes it. If the overlay isn't running, it opens the in-app search screen instead. Lookout tracks when the button appears and disappears.
- **Turning the service on or off** now lives only in *Settings › Accessibility › Installed apps › Lookout overlay*.
- **Juice stays a separate tap target.** By default he now sits on the **left** edge, a little higher up (30% down instead of 42%), so he doesn't spawn under Android's floating button on the right. If you already dragged him somewhere, that position is kept. *Juice › Reset positions* applies the new default.
- ***Setup & diagnostics***:
  - new row 6, *Accessibility button*, shows whether the button is claimed and showing, with a shortcut to Lookout's service page
  - new section that explains the difference: the system button opens search, and the switch in Installed apps turns the service on and off
  - new start-up step: *Accessibility button claimed*

## 0.1.x — accessibility service stays on

- **Fix: the accessibility toggle flipped itself back off.** Nothing in the service's start-up was guarded, so any exception, either while connecting or while creating the overlay windows, killed the app, and Android switched the service off. Each start-up step is now guarded, logged, and reported in the app instead of crashing it.
- **Crash capture.** Uncaught crashes are written to Lookout's private storage. If the app crashes within 30 seconds of drawing its overlay, the next start runs in **safe mode**: the service stays on but draws nothing, and the error is shown in the app. Retry from there.
- **New *Setup & diagnostics* screen**, with live status for restricted settings, the accessibility service (enabled vs. actually running), "Display over other apps", notification access and battery restriction. It also shows each overlay start-up step, the last crash's stack trace and a diagnostic log, with a *Copy full report* button.
- **The overlay now waits for "Display over other apps"** before drawing. If Android refuses the accessibility overlay window type, Lookout falls back to a regular overlay window.
- **Hardening:**
  - screen-size fallback when the service's window metrics come back empty
  - the pill never gets a negative size
  - Juice skips drawing at zero size
  - the notification listener's callbacks are guarded
  - search falls back to the in-app search screen whenever the overlay isn't running

## 0.1 — first build

- **Pill**: Dynamic-Island-style pill around the camera cutout, aligned separately for the cover and inner screens. It shows live activities for charging, music (album art and waveform), calls, timers and stopwatches, and it expands briefly for notifications, plugging in a charger, a new track, silent/vibrate/Do Not Disturb changes and headphones. Long-press during music for media controls.
- **Juice**: draggable edge character, drawn in code. Long-press to drag; he snaps to the nearest edge and remembers his position on each screen. His lamp glows while search is open. Outfits: sunglasses, scarf, umbrella and headphones, plus sleepy eyes at night.
- **Search**: the pill peels open with spring physics. Search covers:
  - typo-tolerant app search with "Did you mean", learned corrections and category words
  - contacts with call and text buttons
  - calendar days with one-tap Join on meeting links
  - more than 35 Settings pages
  - torch, Wi-Fi, Bluetooth and Do Not Disturb switches
  - a calculator and unit conversions
  - `/c` category tabs and `/r` recent installs
  - handoff to the web, YouTube, Spotify, Amazon, Maps and the Play Store
- **Summon**: tap the pill or Juice, use the Quick Settings tile, or set Lookout as the default assistant (power-button hold).
- **Pause**: one-hour pause from the app or a Quick Settings tile.
- **Themes**: True Black, Material You and Light, with an accent colour for each pill state.
- **Privacy receipt** screen. Lookout requests no internet permission, and CI fails the build if one appears.
- **Backup and restore** of all settings and learned corrections to a local JSON file.
