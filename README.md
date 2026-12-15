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
| Open search | Tap the pill or Juice, tap the system accessibility button, use the QS tile, or hold power (if Lookout is the assistant) |
| Accessibility button | Lookout claims the system accessibility button (`flagRequestAccessibilityButton` plus a button callback): tapping the **navigation-area** button opens or closes search. Android's **floating** accessibility shortcut may still just switch the service on and off, depending on how the shortcut is set up. Apps can't override that, so **Juice is the main tap target**. *Setup & diagnostics* row 6 shows whether the button is claimed. |
| Close search | Tap outside, swipe the card up, or press back |
| Move Juice | Long-press him, drag, and let go. He snaps to the nearest edge, with a separate position on each screen. He starts on the **left** edge, about a third of the way down, so he isn't under Android's floating accessibility button, which docks on the right. |
| Media card | While something is playing, **long-press the pill and drag down**. It opens into a card with artwork, title, a seek bar and play/pause/next/previous. A long-press without dragging opens it too. |
| Close the card | **Drag the card back up** into the pill, or **swipe up**. Playback continues the whole time: the card uses the media session Lookout already holds and never stops or re-binds it. |
| Video → PiP | If you close the card while a **video app that supports picture-in-picture** is in front, Lookout goes Home, and the app moves its video into its own PiP window. The pill keeps the controls and metadata. Lookout never draws another app's video. |
| Audio / no PiP | The pill keeps the audio (artwork and waveform). **Tap the pill** to return to the source app; tapping the pill opens search again once that media stops. |
| **Dynamic Island** | The pill is a fixed capsule at the camera (it can't be moved). Idle it's a thin bar; with something live it widens to *compact*; tap to open the *expanded card*. A second ongoing activity sits beside it as a small bubble. |
| Priority | call › alarm › timer/stopwatch › screen recording › media › navigation › charging › Bluetooth device › notification › weather. The highest fills the island. |
| Island gestures | **Tap** expand (tap an expanded card to open its app) · **long-press** quick actions (calculator/units, clipboard, notes, torch, Wi-Fi, Bluetooth, DND, internet) · **swipe up** collapse · **swipe sideways** next/previous activity, or dismiss a notification · **drag down** media card |
| Notifications | A new notification drops down with its buttons and an inline **Reply** field, then collapses to a dot in the app's colour. Filter apps and set per-app colours in *Pill › Notifications on the island*. |
| Tap the idle island | Opens search (as before). Turn off in *Pill › Tap the idle island to search*. |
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
- **Accessibility service.** It has two uses: hosting the overlay windows, and reading the *package name* of the foreground app from window-state events. The package name is used for hide rules (full-screen, games, apps you pick) and to show "Already open" when the app you search for is already in front. `canRetrieveWindowContent` is false, so it cannot read anything on screen. It performs no gestures or taps.
- **Display over other apps.** Lookout waits for this before drawing. It is also the fallback window type if Android refuses the accessibility overlay type.
- **Diagnostics.** The log and crash report stay in Lookout's private storage. They leave the phone only if you copy them out yourself.
- **Notification listener.** It feeds island activities, notification peeks (including their action buttons and inline reply, which are sent through the notification's own PendingIntent), and the weather app's notification used for Juice's outfit. Nothing is saved.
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
| Hiding over full-screen video and games | Lookout can't see the screen | Hides when the foreground app **hides the status bar**, when Android tags the app as a **game**, or when it's on your hidden-apps list. Detection depends on what apps report, so add stubborn apps to *Hide over these apps*. |
| Timer/stopwatch pill | There's no public API for other apps' timers | Read from the clock app's **ongoing notification**. It ticks live if the notification exposes a chronometer; otherwise it shows the notification's text (e.g. "Paused"). |
| Call timer | Reading call state directly needs phone-state permission | Read from the dialer's **ongoing call notification** |
| Calling from a contact row | Placing a call needs `CALL_PHONE` | Requested the first time you tap call. If you decline, the **dialer opens with the number filled in**. |
| Currency conversion | Needs live rates from the network | Not offered. Units, temperature, data, time, area and speed all work offline. |
| Power-button hold | Only the default assistant app receives it | Lookout registers as a minimal **assistant** (no voice, ignores screen context). Choose it in Default apps (setup step 9). |
| PiP when the media card closes | Android has no API for one app to put another app's video into PiP | Lookout launches the **Home** screen (a normal "user leaving" navigation; no taps or gestures). Apps that support PiP (YouTube, Netflix, VLC, Chrome…) then enter PiP themselves. PiP support is read from the app's manifest, with a short built-in list of video and audio apps. If the app doesn't offer PiP (YouTube without Premium in some regions, or PiP turned off in *Settings › Apps › the app*), the video just goes to the background and the pill keeps the controls. Turn this off in *Pill › Media hand-off*. |
| Island alarm snooze / call answer | No API to control other apps' alarms or calls | Uses the **buttons the clock or dialer put on their own notification** (Snooze, Dismiss, Answer, Decline), sent through their PendingIntents. No taps. |
| Screen-recording indicator, navigation | No public API | Read from the recorder's / maps app's **ongoing notification** |
| Bluetooth device battery % | Public API doesn't expose it | Uses Android's battery broadcast for connected devices (needs *Nearby devices*). Devices that don't report battery show the name only. |
| Island clipboard | Android 10+ only lets the focused app read the clipboard | The quick panel's Clipboard tab focuses the island for a moment, then reads it |
| Island weather | No internet | Same weather-app notification Juice uses; the card is themed by condition |
| Island on the cover screen | If the cover screen is a separate display, overlays live on the display the service draws on | Lookout measures the cutout of each screen and redraws on fold/unfold. The proof checklist records which display it actually drew on. |
| Pill on the lock screen | Overlays over the keyguard are a security risk | The pill and Juice hide while the phone is locked |

## Proving the island draws over other apps

This can only be checked on the phone. Open *Setup & diagnostics › Island over other apps — proof*, then open **YouTube** and your **music app**, once on the **inner** screen and once on the **cover** screen. About 1.5 s after each app comes to the front, Lookout forces a redraw and records whether the island's window is attached, is the accessibility-overlay type (the one that sits **above** the status bar), is on screen, and drew a frame. Each of the four checklist rows turns green when proven. *Copy proof* copies the record; *Copy full report* includes it.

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
