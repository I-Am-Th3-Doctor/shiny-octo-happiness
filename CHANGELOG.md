# Changelog

Each push builds a new APK and replaces the `lookout-latest` release. The newest entry is at the top and is copied into the release notes.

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
