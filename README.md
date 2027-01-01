# Glint

A glint at the edge.

Glint is a lightweight Android app that turns notifications into a thin sliver of light along the
edge of the screen. Instead of banners and sounds, apps you care about get their own glow that you
can open, read, reply to, and clear when you are ready.

Glint is built with Kotlin and the Android framework. It has no internet permission, no accounts,
no ads, and no analytics. Notification data stays on the device.

## Screenshots

| Glows | Edit a glow |
| :---: | :---: |
| <img src="docs/screenshots/glows.png" alt="Glows tab" width="300"> | <img src="docs/screenshots/glow-edit.png" alt="Editing a glow" width="300"> |
| **Corners** | **Settings** |
| <img src="docs/screenshots/corners.png" alt="Corners tab" width="300"> | <img src="docs/screenshots/settings.png" alt="Settings tab" width="300"> |
| **Settings, light theme** | **Opening & reading** |
| <img src="docs/screenshots/settings-light.png" alt="Settings tab in the light theme" width="300"> | <img src="docs/screenshots/opening-light.png" alt="Opening and reading preferences in the light theme" width="300"> |
| **Reply templates** | **Walkthrough** |
| <img src="docs/screenshots/reply-templates.png" alt="Editing reply templates with a live preview" width="300"> | <img src="docs/screenshots/walkthrough.png" alt="Glint walkthrough, first page" width="300"> |

## Features

- **Edge glows per app or group** — choose the edge, position, length, thickness, bloom, colour, and
  animation for each app, or give several apps one shared glow. New glows start in the colour of
  the app's own launcher icon.
- **Glows that tell you more** — give chosen people or group chats their own colour and animation
  inside an app, see how many messages wait (one piece of light each, up to five), and spot a missed
  call at once: red with a heartbeat until you have seen it. A glow moves while it is new, then
  settles to a soft, still line. Set these under **Settings → What glows show**.
- **Calls, progress and charging** — the whole edge lights in the caller's colour while the phone
  rings, a glow fills up for downloads, deliveries and timers (when the app shares its progress in
  its notification), and the bottom edge shows the battery level when you plug in.
- **Any look** — any colour, or the app icon's own; speed and intensity for each animation; glows
  that bend around the screen's rounded corners (Android 10+) and follow the light in the room.
- **Less to set up** — tick several apps at once and each gets its icon's colour and a spot of its
  own, with the apps that sent you something today listed first. Copy one glow's animation, size,
  edge or colour to any others, with undo.
- **Why didn't it glow?** — Settings → History → What didn't glow lists messages that stayed dark
  since Glint started, the reason (a muted word, its hours, a snooze…) and a button to change it.
  It is kept in memory only, with the sender's name and never the message. The history log groups
  by day, filters by app and opens the app when you tap a message.
- **Act on who wrote** — hold a name in the panel, or tap More, to give that person a colour or mute
  the chat for 8 hours or a week. Muted chats are listed under the glow's Filters tab.
- **Later, or only at certain times** — hold a glow to snooze it for 15 minutes, an hour or until
  morning; give a glow its own days and hours; and have an unread glow pulse once more after 10 or
  30 minutes. Messages that arrive meanwhile are kept and light up when the glow is back.
- **Modes** — name a set of glows (Work, Home, Sleep…) and one tap on the Glows tab, or the “Glint
  mode” Quick Settings tile, lights only those. The others wait and light up when the mode ends.
- **Quiet hours that fit the week** — one set of times or different ones each day, and your own
  “morning” for weekdays and weekends wherever Glint says “Until morning”.
- **Within reach** — hold Glint's icon to pause for an hour, until morning, or open History; search
  Settings by name or by what a setting does; hold a glow to move it to the top, change the order,
  snooze it or copy its look.
- **Battery notes** — a red line when the battery falls to 15% and a green one when charging
  finishes. They never wake the screen.
- **Peek without leaving what you are doing** — tap or swipe a glow to open its panel, or choose to
  open panels automatically when a message arrives. Read the
  latest message or conversation thread, expand older unread messages, reply using the app's own
  reply action (or reply all when it offers one), mark it read, snooze it, use the app's archive,
  delete, mute or call-back actions, open the app, or open a web link from the message. Accidental
  clears can be undone for a few seconds before the notification leaves the shade.
- **Reply templates** — save up to five quick replies in a dedicated editor with a live preview,
  reorder or remove them, and reset to the defaults. They sit in a scrollable row above the reply
  box so one tap fills in the reply before you edit or send it.
- **Smart stacking** — a burst of separate notifications from one app collapses into a single
  "N more from X" card; tap it to show every row, and show fewer again when you are done.
- **Per-glow filters** — wake only for starred contacts, skip verification and code messages, or
  mute words that should never light a glow.
- **History and weekly stats** — an optional, private, on-device log of what arrived (off by
  default), with a weekly count and the apps it came from.
- **Double-tap to dismiss** — optionally clear a glow with a double tap instead of opening it.
- **Glows that stay out of the way** — drag a glow along the edge, pull a panel in to park it as a
  bubble, or drop the bubble back on an edge to dock it again.
- **Notification-shade control** — optionally clear messages from the notification shade after
  reading or replying.
- **Lock screen support** — show glows over the real lock screen with the optional accessibility
  service, or use Glint's own dark clock-and-glow screen. A new notification can wake the screen
  dimly, but message content requires unlocking first.
- **Quiet while using** — optionally hold glows while chosen apps are in the foreground. Usage
  access is only used to detect the foreground app.
- **Quiet hours and priority glows** — set a daily quiet window where glows still light up but the
  screen stays dark and panels do not open. Glows can dim to about half strength while the quiet
  window holds the screen. Optionally wake only for glows you mark as priority.
- **Respects Do Not Disturb and silent channels** — notifications held back by DND, or posted to
  a silent or muted channel, only glow; they do not wake the screen or open a panel.
- **Battery and rotation aware** — steady glows in battery saver, rotation-aware edges, and a
  battery/background restriction status card with direct fix actions.
- **Resilient notification reader** — a periodic JobScheduler check plus a short backoff retry keeps
  the notification listener connected when Android or an OEM drops it.
- **Local backup and restore** — export your apps, groups, and settings to a JSON file and restore
  them through the system file picker. The restore confirmation shows when the backup was saved and
  which Glint version made it. Notification contents are not included.
- **Local diagnostic log** — recent app events are kept in memory, never uploaded, and can be saved
  to a text file through the system file picker for troubleshooting. Notification text is not
  included.
- **Weekly backup** — optional: once a week to a folder you choose, keeping the newest four files
  Glint made there.
- **Private by design** — no INTERNET permission, no telemetry, no cloud sync, and Android cloud
  backup is disabled. Use the built-in file backup to move your setup.
- **Corners** — a second tab turns four short strips on the left and right edges (near the top and
  the bottom) into controls. An interactive phone preview lets you drag a strip to move it, drag its
  handles to resize it, and tap it to edit that corner. Swipe in and a tape ruler wraps around the
  corner for brightness (with extra dim below 0), media, ring, alarm, notification and call volume,
  screen timeout, a clock-app timer, or quieting the glows for a while; or a picker slides apps,
  quick tools, speed-dial contacts or glowing apps through a ring in the corner. Each corner can
  also run actions on a tap, hold, double-tap, or swipe up/down (toggle back to the last level,
  flashlight, copy the newest verification code, another ruler or picker, a tool, and more).
  Quick profile opens recent apps or saved app pairs, and the tools include media mute and volume
  presets, panel shortcuts for Wi-Fi, Bluetooth and mobile data, camera and Glint shortcuts, and
  accessibility-based screen off, power menu, screenshot and notification shade. Overlap warnings
  flag corners or glows that get in each other's way, quick presets configure all four corners at
  once, and guided calibration suggests a safe inset when the phone's Back gesture takes the swipe.
  Copy a corner's setup to others, move it to the top or bottom, mirror the layout left/right or
  reset all corners; choose which timer, timeout and volume stops appear on the rulers, and give
  chosen apps their own per-corner swipe actions with app profiles. Reorder apps and tools in their
  pickers, see the order and any missing permission on the corner tile, and use TalkBack actions on
  the strips, rulers and pickers. Corners can pause for 15 minutes, an hour, until morning, until
  the next unlock, or until you resume; they come back automatically while charging, after a call,
  or in chosen apps. Corners never show or work while the phone is locked. Step aside can also keep
  them away from calls, typing, fullscreen video and games, landscape, and chosen apps.
- **Light and dark appearance** — follow the phone's theme or pick light or dark in Settings.
- **English and Kiswahili** — follows the phone language or can be set manually.
- **Screen-reader friendly** — glows, bubbles, peek-panel rows and stack cards, toggles, sliders,
  corner strips, and history rows carry labels, states, and actions for TalkBack.

## Requirements

- Android 8.0 Oreo (API 26) or newer.
- **Notification access** — required to receive notification events.
- **Draw over other apps** — used for the edge glow, peek panel, and bubbles. The accessibility
  service can stand in while it is enabled.
- **Accessibility service** — optional, recommended for lock-screen glows and used for Corners'
  keyboard/fullscreen Step aside checks and one-tap global actions (screen off, power menu,
  screenshot, notification shade). It draws above the lock screen and reads only window types and
  bounds; Glint never reads screen content, text, nodes, accessibility event payloads, or what you
  type.
- **Usage access** — optional, for “Quiet while using”, Step aside in chosen apps, app profiles and
  recent apps in Quick profile. Only which app is in front is read.
- **Battery optimisation exemption** — optional, for phones that pause background apps.
- **Full-screen notifications** — optional, used as the fallback route for the lock-screen view;
  on Android 14 and newer this permission may need to be enabled separately.

No root access is required.

## Privacy

- Glint does not request the `INTERNET` permission and contains no networking code.
- There are no accounts, advertisements, analytics, or crash-reporting SDKs.
- Android delivers notification events to Glint's listener, but Glint only renders notifications
  from apps you configure.
- Notification text, titles, senders, and images are processed on-device and held in memory for
  display. Glint writes them to disk only if you turn on **Keep a history** (off by default): the
  last 400 arrivals are then kept in a private file on the phone, never including messages that look
  like one-time codes, and turning history off deletes the file.
- Apps, groups, and settings are stored in private app preferences. Backup files are only created
  when you export one or turn on the weekly backup, and they contain your configuration, not
  notification content.
- Replies are sent back to the originating app through its own notification action. Glint does not
  send them anywhere else.
- The accessibility service draws over the lock screen and lets Corners' Step aside rules notice
  whether a keyboard or fullscreen window is open. Glint's `onAccessibilityEvent` handler never
  reads event text or screen nodes; it only wakes a check of window types and bounds.

## Permissions

| Permission | Purpose | Required |
| --- | --- | --- |
| Notification access | Receive notification posts, updates, removals, and reply actions | Yes |
| Draw over other apps | Draw the glow, peek panel, and bubbles | Yes, unless the accessibility service is enabled |
| Accessibility service | Draw glows above the lock screen and detect keyboard/fullscreen window types for Step aside | Optional |
| Usage access | Detect the foreground app for “Quiet while using” | Optional |
| Ignore battery optimisations | Ask Android not to pause Glint in the background | Optional |
| Post notifications / full-screen intents | Show the fallback lock-screen view and dim wake screen | Optional |
| Wake lock | Briefly light the screen for a new notification | Optional |
| Receive boot completed | Reconnect the notification reader after a restart or update | Automatic |
| Contacts | Read starred contacts' names and numbers for a glow's “Starred contacts only” filter | Optional |
| Modify system settings | Corners: change brightness, screen timeout and auto-rotate | Optional |
| Do Not Disturb access | Corners: Do Not Disturb, Sound mode, and ring/notification volume while DND is on | Optional |
| Set alarm | Corners: hand a timer to the clock app | Automatic |

## Build and install

Build requirements:

- JDK 17
- Android SDK platform 37
- The Gradle wrapper included in this repository

```bash
git clone git@github.com:kiai-joe/glint.git
cd glint
./gradlew assembleDebug
```

The debug APK is written to:

```text
app/build/outputs/apk/debug/app-debug.apk
```

Install it on a connected device:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Run the unit tests and lint:

```bash
./gradlew testDebugUnitTest lintDebug
```

Test everything on a real phone (about 15 to 20 minutes):

```bash
bash tools/full-test.sh
```

It installs a separate app, `com.edgelite.app.phonetest`, beside your Glint and removes it afterwards;
your own Glint and its data are not touched. It posts real notifications, touches the glows, panels
and corners, opens every screen in both languages and appearances, and ends with the lock screen.
Results and screenshots go to `test-output/<time>-full/`.

GitHub Actions runs the same checks plus `assembleDebug` on every push and pull request
(`.github/workflows/ci.yml`). Each run uploads the debug APK, test reports, and lint reports as
workflow artifacts, and writes the commit changes into the run summary.

On pushes to `main` and on tags matching `v*`, the workflow also builds a signed release APK and
publishes a GitHub Release containing the APK and a generated changelog. A push to `main` creates a
pre-release tag `v<versionName>-<shortsha>`; pushing a version tag such as `v1.2.0` creates the
stable release. Signing uses the repository secrets `KEYSTORE_BASE64` (base64-encoded keystore),
`KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD`.

Build a minified release APK:

```bash
./gradlew assembleRelease
```

`gradle.properties` currently pins Gradle to
`/usr/lib/jvm/java-17-openjdk-amd64` through `org.gradle.java.home`. Remove or update that line if
your JDK 17 is installed elsewhere. Release builds are minified and resource-shrunk. To sign them,
copy `keystore.properties.example` to `keystore.properties` (ignored by git) and point `storeFile`
at your keystore; without a valid keystore the release APK is unsigned.

> The Kotlin namespace is `app.glint`, while the install ID remains `com.edgelite.app` for upgrade
> continuity with earlier builds.

## First run

1. Open Glint and complete the guided walkthrough. It has three parts, Glows, Corners and Privacy,
   and tapping a part's name jumps to it. Replay it from Settings → Walkthrough.
2. On the Permissions screen, grant **Notification access**.
3. Grant **Draw over other apps**.
4. Optionally enable the **Glint lock screen glows** accessibility service (also used for Corner
   Step aside keyboard/fullscreen detection), usage access, and a battery-optimisation exemption.
5. Add an app or create a group, adjust its glow, and use **Try it on this phone** to preview it.

## How it works

| Component | Responsibility |
| --- | --- |
| `EdgeListener` | `NotificationListenerService`; receives notification events and builds in-memory rows |
| `NotifBuffer` | In-memory unread messages per glow, thread previews, and the pure stacking logic |
| `Look` (`Bend`, `Curve`, `Ambient`, `Tune`) | Rounded-corner geometry, light sensor, and per-animation speed and intensity |
| `EdgeLight` | Whole-edge light for a ringing phone and the charging level |
| `Later` (`Schedule`, `Snoozes`, `NextMoment`) | Per-glow hours, snoozes, and the alarm for reminders |
| `Misses` / `ChatMutes` | Why something stayed dark, apps without a glow, and chats on mute |
| `LookPart` | Copying parts of one glow's look to others, and undoing it |
| `Marks` / `Calm` | Which pieces of light a glow shows (people, count, missed calls), and when it settles |
| `Rules` | Quiet hours, per-glow filters, missed-call detection, and wake gating |
| `GlowController` | Owns overlay windows, glow animation, peek panels, bubbles, drag/dock, and lock-screen gating |
| `GlowLayout` | Pure, unit-tested glow segment layout, overlap sharing, and peek-panel placement |
| `GlintAccess` | Accessibility service for lock-screen drawing and window-type checks (keyboard/fullscreen); never reads screen content |
| `LockActivity` / `LockView` | Full-screen clock-and-glow view, dim screen wake, and unlock-before-reading flow |
| `Keeper` / `KeeperJob` / `KeeperBoot` | Reconnects the listener after disconnects, reboots, and app updates |
| `Store` / `Glow` | App/group configuration, validation, and persistence |
| `History` | On-device arrival log behind the history screen and weekly stats |
| `Backup` / `AutoBackup` | Bounded JSON export/import with strict validation, and the optional weekly copy |
| `Modes` / `QuietWeek` | Named sets of glows and their tile, and quiet hours for each day |
| `Corners` / `CornerPrefs` | Corner configuration, validation, and persistence |
| `CornerController` | Corner touch strips, the ruler and picker overlays, extra dim, and lock/landscape/app hiding |
| `CornerActions` | Brightness, volumes, timeout, timer, quick tools, speed dial, and copying the latest code |
| `I18n` | English and Kiswahili string lookup |
| `Device` | Battery/background reliability, lock state, wake behaviour, and full-screen notification fallback |

Glint does not run a foreground service. It relies on Android's notification listener, overlay
windows, an optional accessibility service for the lock screen, and JobScheduler for recovery.

## Project layout

```text
app/src/main/java/app/glint/   Kotlin sources
app/src/main/res/              Resources, fonts, icons, themes
app/src/main/res/values-sw/    Kiswahili resources
app/src/main/res/values-v29/   Android 10+ theme overrides
app/src/test/java/app/glint/   Unit tests
app/src/androidTest/           The on-phone test run by tools/full-test.sh
THIRD_PARTY_NOTICES.md         Font and icon licences
```

## Limitations

- Aggressive OEM battery managers can still stop background apps. Glint surfaces the restriction
  and offers shortcuts, but cannot override the phone manufacturer's policy.
- Some phones block full-screen notifications or restrict accessibility for sideloaded apps. On
  Android 13+, “Allow restricted settings” may be required in App info.
- Message text, reply actions (including Reply all), and “Mark as read” depend on what each app
  exposes in its notification. Apps that hide content or provide no actions cannot be fully
  controlled by Glint.
- The lock-screen view is not a replacement for the system lock screen. Secure content is shown
  only after the device is unlocked.
- Corners sit on the side edges, where many phones put their own Back gesture. Calibrate corners
  moves a corner away from the edge when Back takes the swipe; Android limits how much of an edge
  an app can claim.
- Extra dim is a dark overlay, so it also darkens screenshots. Android caps such an overlay at 80%.
- This repository contains source only; prebuilt binaries are not included.

## Contributing

Contributions are welcome. Please keep Glint framework-only and privacy-preserving:

- Do not add the `INTERNET` permission, analytics, ads, or network dependencies.
- Avoid AndroidX or other runtime dependencies unless there is a strong reason.
- Keep notification data on-device and out of logs.
- Run `./gradlew testDebugUnitTest lintDebug` before opening a pull request.

## Licence

Glint is released under the [MIT Licence](LICENSE).

Third-party font and icon notices are listed in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
