# Lookout

Lookout is a pill shaped like the iPhone's Dynamic Island. It sits around the camera cutout and doubles as a universal search you can open over any app. Juice, the Searchlight mascot, rides along on the screen edge.

Built for a Motorola Razr Fold (cover and inner screens) running Android 14+. It is a personal sideload and is not meant for the Play Store.

- **Language/UI:** Kotlin and Jetpack Compose, minSdk 34, targetSdk 35
- **Network:** none. The manifest has no `INTERNET` permission, and CI fails the build if one ever appears.
- **APK:** each push builds a fresh APK and publishes it to the rolling **[`lookout-latest`](../../releases/tag/lookout-latest)** release.

---

## Install and setup

1. **Download `lookout.apk`** from the `lookout-latest` release on the phone and open it. Allow your browser or file manager to install unknown apps when Android asks.
2. **Allow restricted settings.** Android 13+ greys out accessibility and notification access for sideloaded apps. To allow them, open
   *Settings › Apps › Lookout › ⋮ (top right) › Allow restricted settings*.
   If ⋮ doesn't show yet, try step 3 once, then come back here. Lookout's home screen also has an **Open App info** button that goes straight there.
3. **Turn on the overlay (accessibility):**
   *Settings › Accessibility › Installed apps › Lookout overlay › On*. This switch is the only place the service turns on or off.
   This draws the pill, Juice and the search card over other apps. See [Privacy](#privacy) for exactly what it does and doesn't do.
4. **Allow "Display over other apps":**
   *Settings › Apps › Lookout › Display over other apps › Allow*, or use the **Grant** button in *Lookout › Setup & diagnostics*.
   Lookout waits for this before drawing anything.
5. **Turn on notification access:**
   *Settings › Notifications › Device & app notifications › Lookout › Allow*.
   This powers music, call and timer live activities and notification peeks.
   Lookout's home screen links straight to both screens and shows a tick once each one is on.
6. **Stop Motorola from killing it (recommended):**
   *Settings › Apps › Lookout › App battery usage › Unrestricted*.
7. **Line up the pill:** in *Lookout › Pill*, the pill is outlined while you're on that screen. Use the sliders to fit it around the camera. **Do this once on the cover screen and once on the inner screen**; each screen remembers its own alignment. *Snap to camera* resets the pill to the cutout Android reports.
8. **Optional, Quick Settings tiles:** pull down Quick Settings, tap ✏️ and add **Lookout search** and **Pause Lookout**.
9. **Optional, power-button hold to search:**
   - *Settings › Apps › Default apps › Digital assistant app › Default digital assistant app › Lookout*
   - Motorola: also check *Settings › System › Gestures › Power button long press › Digital assistant*.

### If the owl isn't there

The owl is drawn by Lookout's accessibility service. **Android's floating accessibility button (and the volume-key shortcut) switch that service on and off — it is not a search button.** Pressing it switches the service off and the owl disappears. Lookout then shows a red banner on every screen ("Lookout service is OFF — owl won't show. Tap to re-enable") that links straight to the service page. *Setup & diagnostics › Lookout service* shows ON or OFF and a timestamped log of every change. Android doesn't tell an app who switched it off, so the log says what could have.

If the service is ON but the owl is still missing, *Setup & diagnostics › Bubble window (live)* lists every hide rule (locked, paused, landscape, full-screen app, game, keyboard, hide list), whether it's hiding the owl right now, and the signal behind it. It also shows the opacity, edge peek and on-screen checks, the stored position, and the recent show/hide history. *Force show* uses the same stored position as normal display.

### If a step won't stick

Open **Lookout › Setup & diagnostics**. It shows the live status of every step, in order. The first one that isn't **OK** is the one failing.

The screen also shows:
- each overlay start-up step, such as pill window or Juice window, with the exact error if one failed
- the **last crash** with its stack trace
- a diagnostic log, with a *Copy full report* button so you can paste it into an issue or chat

If Juice doesn't show or respond over other apps while the pill works, open the **Juice (live)** section of *Setup & diagnostics*. It shows:
- whether his window is attached and which window type it uses
- where it sits compared with the real screen size, and whether that's on screen
- when it last drew
- which hide rule, if any, is hiding him (a hidden Juice can't be tapped)
- when he last got a touch and a tap

**Force show 2 min** ignores the hide rules so you can test him over another app. Then come back and check *Touches*. **Reset position** puts him back on the default left edge.

If the accessibility toggle flips back off by itself, Lookout crashed. After a crash, the next start runs in **safe mode**, so the service stays on and the error is visible on that screen. Tap **Retry overlay** after reading it.

Contacts, calendar and phone-call permissions are **not** requested up front. Each is asked for the first time you use that source, from a row in the results, and each source can be switched off in *Search sources*.

## Using it

| To | Do |
|---|---|
| Open search | **Tap the owl bubble**, use the QS tile, hold power (if Lookout is the assistant), or (optional) a tap zone, a two-finger tap or the system accessibility button. The island doesn't open search: an idle tap opens its status card. |
| Owl bubble | The always-on summon surface, Wispr Flow-style: the **lighthouse-keeper owl**, drawn in code: keeper's cap with a lighthouse badge, big cream face discs with brown eyes, a fringed knit scarf, a scalloped belly, little feet, and a lantern held up in one wing. Four colourways (**navy & amber**, **forest & cream**, **charcoal & ember**, **plum & gold**) and two framings (**full owl with lantern**, or **head in a circle**, whose rim glows in place of the lantern). Juice is still there under *Bubble & summon › Character*; switching keeps position and every setting. The owl's lantern is **dim at rest**, **bright amber with a soft halo while search or the top six is open**, and **very dim when it's sleepy** (night or Do Not Disturb, eyes half-closed). It blinks and breathes in short bursts, its lantern swings while you drag it, it squashes slightly when it lands on an edge, and search peels open out of it. In rain, a sou'wester replaces the keeper's cap (only while rain is actually falling); when it's cold, a knit beanie. It's on top of every app. **Tap = search. Double-tap (default) or triple-tap = top six.** The lantern brightens the instant your finger lands, so the ~300 ms wait to tell a single tap from a double is visible. Only the bubble's visible pixels take touches. Settings: size, **opacity at rest**, **edge peek** (how much tucks past the edge when untouched for ~2 s), and auto-hide over full-screen video, games and the keyboard (each its own switch). |
| Top six apps | **Double-tap the bubble** (default) for a panel of six apps that peels out of it; tap one to open it. Tap outside, swipe or Back to close. *Bubble & summon › Top six apps*: choose **double-tap**, **triple-tap** (if a double tap clashes with Motorola's double-tap-to-lock; a double tap then does nothing in Lookout) or **off**; pick the six apps (default: the ones you open most from Lookout). |
| Tap zones (optional) | Off by default. Invisible patches in the **bottom-left corner, bottom-right corner, or the status-bar strip** left of the island. Each has its own double/triple tap and action (search or top six). **Every touch inside a zone is consumed** — Android won't let an overlay hand a touch on — so if a touch isn't the pattern the zone steps aside for 2.5 s and doing it again reaches the app. Zones switch off over full-screen apps and while the keyboard is up. *Show zone outlines* draws them for 10 s. |
| Two-finger tap (optional) | A **two-finger double or triple tap anywhere**. Android only delivers this to an accessibility service that turns on **touch exploration** (TalkBack's mode: one finger explores, double-tap activates, two fingers scroll), so it's off by default. *Test for 30 s* turns it on briefly; *Setup & diagnostics* then says whether the phone actually delivered the gesture. |
| Accessibility button (optional) | **Off by default.** Android draws the system accessibility button itself, with Lookout's app icon, and leaves it out of screenshots, so it looked like a second, uncapturable character beside the bubble. Turn it on in *Bubble & summon › Other ways to summon* if you want it as an extra trigger. If Android still shows a floating button with Lookout's icon after updating, Lookout is still assigned to Android's accessibility shortcut: open Lookout's accessibility page and switch off **Lookout shortcut** (only you can change that; *Setup & diagnostics* row 6 tells you if it's still assigned). |
| On-screen search (optional) | **Off by default.** Turn on in *Sources › On-screen search* (a plain-language disclosure is shown first, and stays readable there). When search opens, Lookout reads the visible text, descriptions and button labels of the app underneath — once, on-device, in memory — and shows matches as **On this screen**, ranked with apps, contacts, calendar and settings. Tap a match: search closes, the item is scrolled into view and briefly outlined; if it's a button or link, it's pressed. The index is thrown away the moment search closes. **Never read:** password fields (skipped with their contents), apps on your *Never read these apps* list (seeded with banking, finance and password-manager apps Lookout recognises), private/incognito tabs it can detect, Lookout itself and the system UI. Over those, the section says *On-screen search unavailable here* and why, with nothing read. On-screen text never goes into history, suggestions or learned corrections. |
| Where search opens | **Right where you summoned it.** Search is a compact, fully rounded card (the field plus about five results, at most ~85% of the screen wide) that opens out of the owl bubble: on the left edge it grows rightward from there, on the right edge leftward, in the middle it's centred on the bubble. In the upper part of the screen it opens just below the owl; near the bottom, just above it — the owl stays visible next to its card. It only grows as results come in, smoothly, up to ~60% of the screen, and then scrolls inside. The app underneath stays visible around it. The keyboard pushes it up only as far as needed. Tap zones open it at the zone, the island at the island, and the QS tile, accessibility button, assistant and two-finger tap at the bubble (or the island if the bubble is hidden). On the cover screen the card is proportionally smaller. Folding, unfolding or rotating while it's open moves it to the bubble's spot on the new screen. The top-six panel follows the same rules as a small grid card. |
| Close search | Tap outside, swipe the card back toward the bubble (toward its edge, or up/down toward it), or press back. It collapses back into the bubble. |
| One character | The bubble is **one window** drawing whichever character you pick (*Bubble & summon › Character*): the owl by default, or Juice. Switching redraws the same window, so there's never a second character on screen. Lookout's app icon is the owl too. |
| Screenshots | Every Lookout window (bubble, island, search card, top six) appears in screenshots and screen recordings; none uses `FLAG_SECURE`. Android's own floating accessibility button is the only thing that never does, which is why it's off now. |
| Move the bubble | Long-press, drag anywhere, let go. It snaps to the nearest edge and remembers its spot **separately on the cover and inner screens**. It starts on the **left** edge, about a third of the way down, clear of Android's floating accessibility button on the right. |
| Media card | While something is playing, **long-press the pill and drag down**. It opens into a card with artwork, title, a seek bar and play/pause/next/previous. A long-press without dragging opens it too. |
| Close the card | **Drag the card back up** into the pill, or **swipe up**. Playback continues the whole time: the card uses the media session Lookout already holds and never stops or re-binds it. |
| Video → PiP | If you close the card while a **video app that supports picture-in-picture** is in front, Lookout goes Home, and the app moves its video into its own PiP window. The pill keeps the controls and metadata. Lookout never draws another app's video. |
| Audio / no PiP | The pill keeps the audio (artwork and waveform). **Tap the pill** to return to the source app; tapping the pill opens search again once that media stops. |
| **Dynamic Island** | A fixed Now Bar-style capsule at the camera (it can't be moved). It only reacts to what's going on; it has no button grid. **Idle**: a thin bar. **Compact**: the front activity. **Expanded card**: tap; it fits its content, up to about 40% of the screen, and scrolls if there's more. **Side bubble**: the next activity. |
| Priority | call › alarm › timer/stopwatch › screen recording › media › navigation › live updates and scores › charging › Bluetooth device › notifications › weather. The highest is in front. |
| Carousel | **Swipe sideways** for the next or previous activity. The neighbour peeks in as you drag, and dots (or "3/12") show your position. |
| Tap | Idle → **status card** (battery and charging, time and date, weather, Bluetooth devices with battery, network; read-only). Compact → expanded card. Card → opens its app. The whole card is the tap target; its buttons and the reply field keep their own actions. |
| Long-press | Opens the card (idle: the status card). |
| Swipe up | Collapses: a card to compact, compact to the minimal pill, a heads-up to its app icon and dot. |
| Dismiss | **✕** on the expanded card, **swipe down** on a compact notification, or a **long sideways swipe**. A notification is **cleared from the shade too** (`cancelNotification`) after a 1-second *Undo*. One that can't be cleared only leaves the island. Calls, media and timers are never cancelled; they shrink to the minimal pill. Collapsing, timing out and turning the carousel **never** clear anything. |
| Notifications | Every notification in the shade is queued, including ones already there when Lookout starts. A new one shows for a few seconds as "who: what" beside the camera, then shrinks to its **app icon and an accent dot**. Tap for its buttons and **inline reply**. Filter apps and set each app's **background and text colour** in *Pill › Notifications on the island*. |
| Media card | **Drag the pill down** while something plays; drag it back up (or swipe up, or ✕) to close. Playback is never paused or re-bound. Video apps that support PiP go to PiP when the card closes over them. |
| Taps outside | Only the island itself takes touches. Everywhere else reaches the app below, and a tap outside an open card closes the card. |
| Pause for an hour | *Pause 1 hour* on Lookout's home screen, or the *Pause Lookout* tile. Tap again to resume. |

**Search examples**

- `instgram` finds Instagram and offers "Did you mean". Tap it once and Lookout learns the correction.
- `music`, `pay`, `maps`, `games`, `food`… list the apps in that category.
- `/c` shows every app in swipeable category tabs. `/r` shows recently installed apps, newest first.
- `sam` lists matching contacts with **call** and **text** buttons. It only calls when you tap the call button.
- `today`, `tomorrow`, `fri`, `next monday`, `dec 25`, `25/12` show that day's events, with a **Join** button for Meet, Zoom, Teams, Webex and similar links.
- `battery`, `hotspot`, `developer options`, `vpn`, `about phone`… open that Settings page.
- `torch`, `wifi`, `bluetooth` or `dnd` turn the button at the end of the search bar into that toggle. `torch on` followed by enter flips it.
- `12*7+3`, `20% of 85`, `sqrt 2`, `5 km`, `72 f to c`, `3 cups in ml`, `10 kg in lb` calculate as you type. Tap the result to copy it.
- The last row searches the web or hands the query to YouTube, Spotify, Amazon, Maps or the Play Store. The receiving app does the networking, never Lookout.

## Privacy

- **No internet permission.** It is removed explicitly in the manifest, so a library can't add it, and CI checks the built APK.
- No accounts, ads, analytics, crash reporting or tracking.
- **Accessibility service.** It hosts the overlay windows (island, bubble, tap zones, search) and reads the *package name* of the foreground app from window-state events. The package name is used for hide rules (full-screen, games, apps you pick) and to show "Already open" when the app you search for is already in front. It claims the system accessibility button only if you turn that on (off by default). **Only if you turn on the two-finger gesture** does it request touch exploration, so the system can tell it "two-finger double tap" — it gets the gesture's name, not the touches or the screen. `canPerformGestures` is false: it never injects taps or gestures.
- **On-screen search (opt-in, off by default).** Because of this feature the service *declares* `canRetrieveWindowContent`, so Android's accessibility page describes it as able to view the screen. Lookout's code reads screen content **only when you've turned on on-screen search, and only at the moment search opens** (reads are counted in *Setup & diagnostics › On-screen search*; with the setting off, each search open is counted as skipped with zero reads). It reads text, content descriptions and labels with their positions from the app underneath, skips password fields entirely, skips excluded apps, detectable private tabs, Lookout and the system UI, keeps the result in memory for that one search, and discards it when search closes. Nothing is written to disk, logged, added to history, or sent anywhere (there is still no internet permission). Tapping a match uses the node's own accessibility actions (*show on screen*, *click*), never injected touches. The *Privacy receipt* shows the toggle and live counts.
- **Display over other apps.** Lookout waits for this before drawing. It is also the fallback window type if Android refuses the accessibility overlay type.
- **Diagnostics.** The log and crash report stay in Lookout's private storage. They leave the phone only if you copy them out yourself.
- **Notification listener.** It feeds island activities, the island's notification queue (action buttons and inline reply are sent through the notification's own PendingIntent), and the weather app's notification used for Juice's outfit. It **cancels a notification only when you dismiss it on the island** (✕, swipe down, long swipe). Nothing is saved.
- **Nearby devices (`BLUETOOTH_CONNECT`).** Only for the island's Bluetooth activity (connected device name and battery %). Asked when you turn that activity on.
- **Backups.** They go only to a file you pick. Android's cloud backup is disabled for the app (`allowBackup=false`).
- **Privacy receipt.** *Lookout › Privacy receipt* lists every permission with why it exists and its live state. It also shows the permissions read back from the installed manifest.

## Fallbacks

Some requested features hit limits Android puts on apps. Here is what Lookout does in each case:

| Feature | Limit | What Lookout does |
|---|---|---|
| Wi-Fi switch | Apps can't toggle Wi-Fi on Android 10+ | Shows the live on/off state and opens the system **Wi-Fi panel** (a bottom sheet over the current app) |
| Bluetooth switch | Apps can't silently toggle Bluetooth on Android 13+ | Shows the live state and opens **Bluetooth settings** |
| Juice's weather outfits | Lookout has no internet, so it can't fetch a forecast | Reads the condition and temperature from a **weather app's notification** (auto-detected, or pick the app in *Juice › Weather*), or you set it by hand (Clear/Cold/Rain). Outfits stay off when there's no recent reading. |
| Music waveform | A real audio waveform needs microphone-class permission (`RECORD_AUDIO`), which is too invasive | The waveform is **animated while playing** rather than driven by the audio |
| Hiding over full-screen video and games | Lookout can't see the screen | Hides when the foreground app **hides the status bar**, when Android tags the app as a **game**, or when it's on your hidden-apps list. Detection depends on what apps report, so add stubborn apps to *Hide over these apps*. Status-bar and keyboard reports are tied to the app that was in front when they arrived. They're dropped the moment a different app comes forward and re-read 0.15, 0.6 and 1.5 s later, and every 2 s while they're hiding the owl, so the owl can't stay hidden after you leave a full-screen video or close the keyboard. With no fresh report, the owl shows. |
| Timer/stopwatch pill | There's no public API for other apps' timers | Read from the clock app's **ongoing notification**. It ticks live if the notification exposes a chronometer; otherwise it shows the notification's text (e.g. "Paused"). |
| Call timer | Reading call state directly needs phone-state permission | Read from the dialer's **ongoing call notification** |
| Calling from a contact row | Placing a call needs `CALL_PHONE` | Requested the first time you tap call. If you decline, the **dialer opens with the number filled in**. |
| Currency conversion | Needs live rates from the network | Not offered. Units, temperature, data, time, area and speed all work offline. |
| Power-button hold | Only the default assistant app receives it | Lookout registers as a minimal **assistant** (no voice, ignores screen context). Choose it in Default apps (setup step 9). |
| PiP when the media card closes | Android has no API for one app to put another app's video into PiP | Lookout launches the **Home** screen (a normal "user leaving" navigation; no taps or gestures). Apps that support PiP (YouTube, Netflix, VLC, Chrome…) then enter PiP themselves. PiP support is read from the app's manifest, with a short built-in list of video and audio apps. If the app doesn't offer PiP (YouTube without Premium in some regions, or PiP turned off in *Settings › Apps › the app*), the video just goes to the background and the pill keeps the controls. Turn this off in *Pill › Media hand-off*. |
| Island alarm snooze / call answer | No API to control other apps' alarms or calls | Uses the **buttons the clock or dialer put on their own notification** (Snooze, Dismiss, Answer, Decline), sent through their PendingIntents. No taps. |
| Screen-recording indicator, navigation | No public API | Read from the recorder's / maps app's **ongoing notification** |
| Bluetooth device battery % | Public API doesn't expose it | Uses Android's battery broadcast for connected devices (needs *Nearby devices*). Devices that don't report battery show the name only. |
| Island status card: network | Lookout has no network permission (CI fails the build if one appears) | Reads Wi-Fi association (`ACCESS_WIFI_STATE`), airplane mode and the SIM's carrier name, and shows "Wi-Fi", "Mobile · carrier", "Airplane mode" or "No connection". It can't tell 4G from 5G. |
| Live scores | No API for other apps' scores | Android 16 **live updates** (promoted ongoing notifications), plus ongoing notifications from known score apps (ESPN, theScore, FotMob, Yahoo Sports, OneFootball, BBC Sport, SofaScore…) |
| Top six "most used" | Real usage stats need the *Usage access* permission | Uses Lookout's own count of apps opened from search or the top six, topped up with your phone, messages, camera, browser, maps and settings apps |
| Tap anywhere to summon | A single-finger double/triple tap over other apps can only be seen by a window that sits under the finger — and that window takes the touch from the app. A full-screen transparent catcher would block every app, so Lookout doesn't use one | The **owl bubble** (only its visible bounds take touches), optional **tap zones** (small, off by default, and they say plainly that they consume touches), and the optional **two-finger tap** (truly anywhere, but needs touch exploration). Plus the QS tile, the assistant and the accessibility button. |
| Single tap vs double tap on the bubble | A tap can't be known to be single until the double-tap window has passed | With the top-six gesture on, a single tap opens search after the tap window (default 300 ms, 180–450 ms). The lantern brightens on the first touch and the bubble hops on each tap, so you see it registered at once. With the gesture **off**, a single tap opens search immediately. |
| Tap zones passing touches through | An overlay window can't return a touch to the app below; doing so would mean injecting input, which Lookout never does | A touch that isn't the zone's pattern makes the zone **step aside for 2.5 s**, so repeating it reaches the app. Settings says this plainly. |
| Two-finger tap anywhere | Android delivers multi-finger gestures only with touch exploration on, which changes single-finger touch for the whole phone; some builds may not deliver them to third-party services at all | Opt-in with a confirmation and a 30-second test. Setup shows "Working" only after the system has actually delivered a gesture, and says so plainly if touch exploration didn't turn on or no gesture arrived. |
| Island weather | No internet | Same weather-app notification Juice uses; the card is themed by condition |
| Island on the cover screen | If the cover screen is a separate display, overlays live on the display the service draws on | Lookout measures the cutout of each screen and redraws on fold/unfold. The proof checklist records which display it actually drew on. |
| On-screen search coverage | Some apps don't expose their content (secure windows, games, video, canvas-drawn apps) | Shows *On-screen search unavailable here — this app doesn't share its screen content*; nothing else changes. Reading is capped (2,500 nodes, depth 60, 350 ms) on a background thread, so a huge page gives partial results ("first part of this screen") instead of a stall. |
| Incognito / private tabs | No API says a tab is private | Detected heuristically (view IDs and visible "Incognito"/"Private" markers in Chrome, Firefox, Samsung Internet, Edge, Brave, Opera, DuckDuckGo…). If one is seen, the whole read is dropped. Add a browser to *Never read these apps* to be certain. |
| Finance / password-manager exclusion | No API gives an app's category reliably | A built-in list of known banking, payment and password-manager packages plus name keywords seeds the exclusion list; you can add or remove any app. |
| Tapping an on-screen match | Lookout never injects touches | Uses the node's own *show on screen* and *click* actions where the app supports them; otherwise just outlines the item for ~1.5 s. |
| Pill on the lock screen | Overlays over the keyguard are a security risk | The pill and Juice hide while the phone is locked |

## Proving the bubble works over other apps

*Setup & diagnostics › Summon triggers on this phone* lists every trigger (bubble, each tap zone, two-finger tap, accessibility button, QS tile, assistant): whether it's active, paused or unavailable and why, and the last tap or gesture it detected — what it saw, what it did, over which app, and when. *Bubble window (live)* shows that the window is attached, its type, display and screen, its edge and position, and its touch target in pixels (the visible bubble only; any edge peek is not touchable). *Bubble over other apps — proof* has a row each for **YouTube, a browser, a messaging app and a game**. Tap the bubble over each one (once, then with your top-six pattern) and come back: each row lists the tap patterns detected while that app was in front. Full-screen video and games hide the bubble by default, so leave full screen, or turn that auto-hide off, to test there.

## Proving on-screen search

*Setup & diagnostics › On-screen search* shows the setting, how many reads have happened (and how many search opens were skipped with zero reads while it was off), how many items are held in memory right now (0 once search is closed, with when it was last discarded), and the last read's app, outcome, node and item counts, password fields skipped, and time. Proof rows for **a browser article, a messaging app, the Settings app and an excluded app** fill in as you search over them and tap a match — counts and outcomes only, never the text. Do it on the inner and the cover screen. After the change to the accessibility capability, Android may ask you to turn Lookout's accessibility service on again.

## Proving the island draws over other apps

This can only be checked on the phone. Open *Setup & diagnostics › Island over other apps — proof*, then open **YouTube**, your **music app** and your **browser**, once on the **inner** screen and once on the **cover** screen. About 1.5 s after each app comes to the front, Lookout forces a redraw and records whether the island's window is attached, is the accessibility-overlay type (the one that sits **above** the status bar), is on screen, and drew a frame. Each of the six checklist rows turns green when proven. Each row also records the island's touch area in pixels, which shows the window covers only the island. The section also shows whether the notification listener is connected, how many notifications are queued, and the last dismiss (which app, when, and how). *Copy proof* copies the record; *Copy full report* includes it.

If a row says the window fell back to the app-overlay type, Android refused the accessibility overlay and the island is drawn **under** the status bar — that is the gap seen in build 303.

## Building locally

```bash
./gradlew assembleRelease          # app/build/outputs/apk/release/app-release.apk
./gradlew testDebugUnitTest        # fuzzy matching, calculator, units, dates, switches
LOOKOUT_SNAPSHOTS=1 ./gradlew testDebugUnitTest --tests '*SnapshotTest*'   # renders Juice and pill previews to app/build/snapshots
```

Needs JDK 17+ and the Android SDK (platform 35).

**Signing key.** Release builds are signed with `app/lookout.keystore`, which is committed to the repo. This keeps every CI build installable over the previous one. It is fine for a personal sideload, but anyone with repo access can sign an APK as "Lookout", so don't reuse the key for anything else. If the repo is public, consider moving it to a GitHub secret.

## Project layout

```
app/src/main/java/dev/searchlight/lookout/
  overlay/   OverlayService (accessibility), PillWindow, JuiceWindow, SearchWindow
  live/      Notification listener, battery/ringer/DND/headphone monitors, LiveStore
  search/    Fuzzy matcher, app index, categories, settings catalog, calc, units, dates, engine
  system/    Torch, switches, haptics, QS tiles
  assist/    Minimal VoiceInteractionService for the assistant gesture
  ui/        Theme, Juice (Canvas), pill, search card, settings screens
```

See [CHANGELOG.md](CHANGELOG.md) for per-build changes.
