# Changelog

Each push builds a new APK and replaces the `lookout-latest` release. The newest entry is at the top and is copied into the release notes.

## 0.1.x — Owl visibility: no silent absence

- **Red banner on every Lookout screen when the service is off:** "Lookout service is OFF — owl won't show. Tap to re-enable". It opens the service page and shows when it was switched off and what could have done it.
- **Service on/off log:** every change is timestamped and kept across restarts (*Setup & diagnostics › Lookout service*), recorded both by the service itself and by watching Android's accessibility setting.
- Settings and Setup now say plainly that Android's floating accessibility button switches the service on and off and isn't a search button; the owl is.
- **Hide rules can't stick any more.** Full-screen and keyboard reports from the island and bubble windows are combined, not overwritten by whichever came last, and are tied to the app in front. They're dropped when a different app comes forward and re-read 0.15, 0.6 and 1.5 s later. While a live rule (full-screen, keyboard, lock) is hiding the owl, it's re-checked every 2 s, lock state included. Closing search re-checks too, so search's own keyboard can't leave the owl hidden. With no fresh report, the owl shows.
- **Hide-rule audit** in *Bubble window (live)*: every rule, whether it's hiding the owl now, its live signal, the raw window reports, opacity/peek/on-screen checks, and the last 12 show/hide changes. Also in *Copy full report*.
- **One stored position per screen.** Which screen's position applies is now decided from the display the owl's window is actually on, the same measurement used to place it, so normal display, force-show and dragging all use the same spot.
- **Bubble window failures:** the real exception is shown (not "couldn't be added"), and the window is retried at 1, 3, 10 and 30 s.

## 0.1.x — One character: the owl is the bubble

- **Fixed: a second, uncapturable "Juice" on the opposite edge.** That was Android's floating accessibility button, which Android draws with Lookout's app icon and keeps out of screenshots. Lookout no longer requests the system accessibility button; it's now an opt-in under *Bubble & summon › Other ways to summon*. If Android still shows it after updating, switch off **Lookout shortcut** on Lookout's accessibility page — Setup row 6 and the settings toggle tell you when it's still assigned.
- The app icon is now the owl.
- The bubble is one window drawing the character you pick; switching to Juice replaces the owl in that same window.
- Search and the top six open just **below or above the owl** (never on top of it), so the owl stays visible while its card is open.
- Every bubble tap is logged with what it actually did: *search opened at the bubble*, *top six opened*, or *failed: …* with the error. A failure now opens the fallback search screen and says so.
- *Setup & diagnostics › Bubble window*: the character (the only one drawn), window attached, last tap → action → result, and the last search/top six — where it was anchored, whether its window drew, and how it closed. Juice-only wording removed.
- Lookout windows are explicitly never `FLAG_SECURE`: the bubble, search card and top six all appear in screenshots.

## 0.1.x — Search opens where you tap

- Search is now a **compact Now Bar-style card** (field + ~5 results, ≤85% of the screen wide, fully rounded, soft shadow, light scrim) that **opens out of the bubble at its current spot** instead of dropping from the top of the screen.
- Left/right edge: grows inward from that edge. Middle: centred on the bubble. Near the bottom: grows upward. Clamped inside the screen at corners.
- Grows smoothly only as results come in, up to ~60% of the screen, then scrolls inside. On-screen search results live in the same card.
- Keyboard: the card moves up only as far as needed to stay above it.
- Close by tapping outside, swiping the card back toward the bubble, or Back: it collapses into the bubble.
- The **top-six panel** follows the same rules as a compact grid card.
- Tap zones open it at the zone; the island at the island; QS tile, accessibility button, assistant and two-finger tap at the bubble (else the island). Cover screen gets a proportionally smaller card; fold/unfold or rotation re-anchors to the bubble on the new screen.

## 0.1.x — On-screen search (opt-in)

- **New, off by default:** *Sources › On-screen search*. A plain-language disclosure shows on first enable and can be reread anytime.
- When search opens, Lookout reads the visible text, descriptions and button labels of the app underneath, on-device, in memory, for that search only, and discards it when search closes. Matches appear as **On this screen** with surrounding context, ranked alongside apps, contacts, calendar and settings.
- Tapping a match closes search, scrolls the item into view and outlines it; buttons and links are pressed via their own accessibility action.
- **Never read:** password fields (and everything inside them), apps on *Never read these apps* (seeded with detected banking, finance and password-manager apps), detectable incognito/private tabs, Lookout and the system UI. Those screens show *On-screen search unavailable here* with the reason.
- No on-screen text in history, suggestions or learned corrections. Still no internet permission.
- Traversal is capped (nodes, depth, 350 ms) on a background thread; apps that don't expose content degrade to "unavailable".
- Privacy receipt and *Setup & diagnostics* show the toggle, read counts, skipped-while-off counts, items held now (0 after close), and per-app proof rows — never text.
- The accessibility service now declares `canRetrieveWindowContent`; Android may ask you to re-enable it after updating.

## 0.1.x — Owl redrawn to the reference design; colourways and framing

- **Redrawn to match the reference sheet**, still entirely in code:
  - a keeper's peaked cap with a band and a lighthouse badge whose light follows the lantern;
  - large cream face discs with brown, glossy eyes;
  - a fringed knit scarf with a knot and a drooping tail;
  - a scalloped cream belly, little amber feet, and a lantern held up in the raised wing.
- Knit ribs, belly scallops and badge rays appear only when the owl is drawn large enough to see them. At bubble size it stays flat and crisp.
- **Colourways:** navy & amber (default), forest & cream (copper lantern), charcoal & ember (iron lantern), plum & gold. Search peels open in the owl's own colour.
- **Framing:** full owl with lantern (default), or head in a circle. In the circle there's no lantern; the rim glows amber instead for the first tap and while search or the top six is open.
- **Weather:** in rain a sou'wester replaces the keeper's cap; in the cold, a knit beanie.
- States, animations and every gesture are unchanged.

## 0.1.x — The lighthouse-keeper owl

- **New mascot.** A lighthouse-keeper owl sentinel, drawn in code with flat vector shapes: compact deep-navy body, cream belly, warm amber scarf, big eyes, and a small brass lantern held in the wing facing the screen centre. Juice stays selectable (*Bubble & summon › Character*); switching keeps position and settings, and taps/drag/snap behave identically.
- **States.**
  - Idle: calm, lantern dim.
  - Alert: lantern bright amber with a soft halo while search *or the top six* is open.
  - Sleepy: eyes half-closed and lantern very dim, at night and now also during Do Not Disturb.
  - The first tap still brightens the lantern at once.
- **Attire, adapted.**
  - A sou'wester only while rain is actually falling: a reading from the last 90 minutes. Forecast wording ("rain later", "chance of showers", "storm tonight") no longer counts as rain.
  - A knit cap when it's cold; sunglasses on clear days; headphones with music.
- **Animation.**
  - Blink, and a subtle bob/breathing in short bursts (not every frame).
  - The lantern swings while you drag and sways back when you stop.
  - A slight squash when the bubble lands on an edge.
  - Search now peels open from the bubble itself rather than the island.
- Renders checked at 56 dp (2.2× and 3×) and 40 dp on dark, light and photo backgrounds with an opt-in render test (`LOOKOUT_SNAPSHOTS=1 ./gradlew testDebugUnitTest --tests '*OwlRenderTest*'`, PNGs in `app/build/snapshots`).

## 0.1.x — Summon from anywhere: owl bubble, tap zones, two-finger tap

- **Owl bubble.** Juice's window is now the bubble you summon Lookout from, Wispr Flow-style. It shows a little owl with a lantern by default; Juice is still available under *Character*.
  - Tap = search. Double-tap (default) or triple-tap = top six.
  - The lantern brightens the instant your finger lands, so the tap window (now 300 ms by default) never feels like a dead tap.
  - Its touch target is exactly the visible bubble. Everything around it goes to the app.
  - Drag it anywhere; it snaps to the nearest edge and remembers its spot per screen (cover and inner separately).
  - New settings: opacity at rest, edge peek (how much tucks off-screen when untouched), and auto-hide over full-screen video, games and the keyboard — each its own switch, separate from the island's.
- **Invisible tap zones (optional, off).** Bottom-left, bottom-right and the status-bar strip.
  - Each zone gets its own double or triple tap → search or top six.
  - Settings says plainly that touches inside a zone are consumed. A touch that isn't the pattern makes the zone step aside for 2.5 s.
  - Zones switch off over full-screen apps and with the keyboard up.
- **Two-finger double/triple tap anywhere (optional, off).** Uses Android's multi-finger accessibility gestures.
  - These need touch exploration, which changes how one finger works across the whole phone. Turning it on asks for confirmation, and *Test for 30 s* tries it first.
  - Setup reports "Working" only once the system has actually delivered a gesture. Otherwise it says why not.
- **Setup & diagnostics** gains a per-trigger status list:
  - Each trigger shows active, paused or unavailable, with the reason, and the last tap or gesture it detected over which app.
  - Bubble window details: type, display, edge, touch target size, peek.
  - A proof checklist for YouTube, a browser, a messaging app and a game.
- Kept: QS tile, assistant, accessibility button (claimed; tapping it toggles search).
- Privacy receipt and README updated. The service still can't read the screen and never taps or performs gestures. No internet permission.

## 0.1.x — Searchlight's island, ported; top six on Juice

This replaces the previous island release's behaviour where they differ.

- **Reactive only.** The long-press quick-action panel is gone: no calculator, clipboard, notes, toggles or Wi-Fi/Bluetooth buttons. A long-press now opens the card.
- **Expanded card wraps its content**, up to about 40% of the screen, and scrolls past that. It's never full screen.
- **Carousel.** The next activity peeks in as you swipe sideways. Dots (or "3/12") show your position.
- **Notifications are the shade.**
  - Every notification already there when Lookout starts is queued (`getActiveNotifications()`), each as its own stop.
  - A new one shows "who: what" beside the camera for a few seconds, then shrinks to its app icon and an accent dot.
  - The whole card is the tap target.
  - The queue persists while the island is idle.
- **Real dismiss.**
  - ✕ on the card, swipe down on a compact notification, or a long sideways swipe clears the notification from the shade (`cancelNotification`) after a 1-second Undo.
  - Notifications that can't be cleared, and calls, media and timers, shrink to the minimal pill instead.
  - Collapsing, timing out, the carousel, opening a notification and its action buttons never cancel anything.
- **Idle tap opens a status card:** battery and charging, time and date, weather, Bluetooth devices with battery, network. It's read-only. The island no longer opens search: Juice, the tile, the accessibility button and the assistant do.
- **Live updates and scores** (Android 16 promoted notifications, plus score apps) join the queue.
- **Per-app background and text colours** replace the single accent.
- **The island only takes its own touches.** Its window hugs the capsule: no slack below it, and only a sliver for the shadow. A tap outside an open card closes the card and still reaches the app.
- Short events (ringer, headphones, plug-in, new track) stay at pill height. The charger gets a green sweep.
- **Top six apps.**
  - Double-tap Juice (default) or triple-tap (setting) for six apps in a panel that peels out of him. It works over other apps like search.
  - Pick the apps, or let Lookout use the ones you open most.
  - With triple-tap, a double tap does nothing, which avoids Motorola's double-tap-to-lock.
  - A single tap still opens search, after the short tap window. Juice hops on each tap. With the gesture off, there's no wait.
- **Proof checklist** adds your browser (YouTube, music app and browser, on the inner and cover screens), each check's touch-area size, and the notification queue's state.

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
