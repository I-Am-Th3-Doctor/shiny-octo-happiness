# Changelog

Each push builds a new APK and replaces the `lookout-latest` release. The newest entry is at the top and is copied into the release notes.

## 0.1.x — Dynamic Island

- **The pill is now a full island.** A fully rounded capsule with a soft shadow, anchored at the camera and not movable. Four states: idle (thin bar), compact, expanded card, and a minimal side bubble for the second ongoing activity.
- **Priority queue:** call › alarm › timer › screen recording › media › navigation › charging › Bluetooth › notification › weather. Swipe sideways to move through what's live.
- **Activities:**
  - media: blurred album-art backdrop, waveform, seek bar, controls, and the app's own custom actions
  - timer/stopwatch and alarm snooze
  - screen-recording indicator
  - call UI with answer/decline
  - charging animation with time-to-full
  - Bluetooth device and battery %
  - navigation
  - weather themed by condition
  - notifications with action buttons and inline reply, which collapse to a coloured dot after the heads-up
- **Per-app colours and filtering.** *Pill › Notifications on the island*.
- **Gestures:** tap expand · long-press quick actions (calculator/units, clipboard, notes, torch, Wi-Fi, Bluetooth, DND, internet) · swipe up collapse · swipe sideways carousel/dismiss · drag down media card (unchanged hand-off and PiP).
- **Auto-hide** over full-screen apps, in landscape, and while another app's keyboard is up.
- **Per-display cutout calibration:** the cutout is measured from the display the island is actually on, saved per screen, and shown in *Pill › Alignment*.
- **Proof recorder:** *Setup & diagnostics › Island over other apps — proof* records, on the phone, whether the island drew above the status bar over YouTube and your music app on each screen.
- New permission: `BLUETOOTH_CONNECT`, asked only when the Bluetooth activity is turned on. Still no internet permission.
- Juice and search are unchanged.

## 0.1.x — drag-to-island media card

- **Media card.** While something is playing, long-press the pill and drag down. The pill follows your finger and opens into a card with artwork, title, artist, a seek bar with elapsed and total time, and previous / play-pause / next. A long-press without dragging also opens it.
- **Closing the card.** Drag it back up into the pill, or swipe up. Playback never stops: the card uses the media session the notification listener already holds, reads the position from the session's current playback state, and never re-binds.
- **Picture-in-picture.**
  - If you close the card while the source app is in front and supports PiP (read from its manifest, plus a short list of known video apps; music and podcast apps are excluded), Lookout goes Home so the app moves its video into its own PiP window.
  - Otherwise the pill keeps the audio (artwork and waveform), and tapping it returns to the source app through the session's own activity, or its launcher if there is none.
  - Lookout never draws another app's video.
  - Toggle: *Pill › Media hand-off › Picture-in-picture on collapse*.
- The old long-press media-controls pop-up has been replaced by the card.
- Juice and search are unchanged. Tapping the pill opens search as before, except while media you collapsed into it is shown; then a tap goes back to the source app.
- Each media card open and collapse, and the hand-off decision, are logged in *Setup & diagnostics*.

## 0.1.x — Juice diagnostics; accessibility button wording corrected

- **Juice not drawing or responding over other apps (while the pill works):**
  - **Likely cause found:** Juice was placed from the service's cached screen size, and his window allowed off-screen positions (`FLAG_LAYOUT_NO_LIMITS`). After a fold or unfold, or a cover/inner screen switch, that size can be stale, which could put him past the screen edge. The pill is anchored to the camera cutout, so it didn't have this problem.
  - **Fix:** Juice now measures the display his window is actually on, keeps his position within it, and lets the window manager keep him on screen.
  - The service also listens for display changes, because a fold doesn't always deliver `onConfigurationChanged` to a service.
  - When the overlay is retried, the old Juice window's update jobs are now stopped.
- **New *Juice (live)* section in Setup & diagnostics:**
  - window attached and its type
  - position compared with the real screen, and whether he's on screen
  - when he last drew
  - which hide rule is hiding him (a hidden Juice can't be tapped)
  - when he last got a touch and a tap
  - buttons: **Force show 2 min** and **Reset position**
  - Juice's status is included in *Copy full report*
- **Start-up check:** 1.5 s after start-up, the *Juice window* step now records whether he really drew on screen. Every change in his hide reasons is logged.
- **Accessibility button, corrected:**
  - Lookout claims the button with `flagRequestAccessibilityButton` and an `AccessibilityButtonCallback` registered in `onServiceConnected()`; `onClicked()` calls `toggleSearch()`.
  - This claims the **navigation-area** button. Android's floating shortcut may still toggle the service, so Juice is the main tap target.
  - Juice now defaults to the **left** edge, about 30% down the screen, clear of the floating button.
  - The service switch lives in *Settings › Accessibility › Installed apps › Lookout overlay*.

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
