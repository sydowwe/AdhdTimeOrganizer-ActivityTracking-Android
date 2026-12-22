# Foreground watcher

Moved out of `CLAUDE.md`, whose index says which file holds a section named here in quotes or italics.

## Foreground watcher
- **It never records time.** Sessions come only from the sync's read of the usage log. What the watcher reports
  (`ForegroundChange`) is a cue for a nudge; nothing it sees goes into the outbox or to the server.
- **It runs only while some feature has asked**: `ForegroundWatcher.watch(context, reason, untilMs)` starts it or
  moves that reason's end, `stop(reason)` lets go, and the service stops itself when the last reason ends. Reasons
  are kept in prefs, so a sticky restart resumes them. Listeners get every change on a background thread; register
  them in `TimeOrganizerApp.onCreate` so a restarted process has them too. `untilMs = ForegroundWatcher.INDEFINITELY`
  watches until `stop` (the time chime, the loop check); the ongoing notification then shows no end time.
- **Starting it from the background needs the battery-optimization exemption** (Android 12+). Without it, and
  outside the app, `watch` returns `false` — a feature must cope with that, not assume the watch began.
- **Mechanism (decided 2026-10-19):** a `specialUse` foreground service that polls `queryEvents` every 5 s while
  the screen is on. The SDK has no public "app came to the front" callback (`registerAppUsageObserver` is system
  only), an `AccessibilityService` is a permission Play restricts for non-accessibility use, and WorkManager can't
  run more often than every 15 min. `dataSync` doesn't fit and is capped at 6 h a day on Android 15. Play needs a
  `specialUse` declaration matching the manifest's `PROPERTY_SPECIAL_USE_FGS_SUBTYPE`.
- **Same rules as the sessions, reused, not copied**: `ForegroundTracker` drives a `SessionBuilder` and reports
  changes to its `openSessions()`. A leave is held back for the 2 s merge gap (or until another app comes to the
  front), so switching screens inside one app is not a change. Feed each event exactly once: reads are contiguous
  (`[last end, now − 1 s)`) because a repeated resume leaves an app open for good.
- **Screen off stops the polling**; one read 3 s after screen-off settles everything as left, and the first read
  after unlock carries the dark stretch from the log. The first read looks back 6 h for the app already in front.
- **Battery, estimated, not measured:** a poll is one `queryEvents` call over ~5 s of log plus a few objects,
  ~1–5 ms of CPU. 720 polls a screen-on hour ≈ 1–4 s of CPU ≈ 0.1–0.3 mWh, under 0.01 % of a ~17 Wh battery
  per hour. The screen itself draws hundreds of times more. Nothing runs while the screen is off. Measure on the
  phone (`dumpsys batterystats`) only with the user's go-ahead.
- The notification ("Focus watch on until 14:30 · Notices which app is in front so nudges arrive on
  time. Records nothing.") is on the silent "Focus watch" channel. Without `POST_NOTIFICATIONS`, or with the channel
  off, it is hidden but the service still runs. **It is not ongoing** (since 1.2.1, the owner: "a bit annoying"): on
  Android 13+ a swipe hides it and the service runs on; it is posted again only when its line changes (a new end time, the next block),
  so a reason with no end (the chime, the loop check) never brings it back. **The channel stays low importance**: on a
  minimum one Android raises a foreground service's notification back to low and adds its own "running in the
  background" notice. Only the user can minimise or turn off the channel; the Time chime and Loop check cards have
  **Hide "Focus watch on"**, which opens its system page.
- **The block countdown (prompt 32, 2026-12-01, decisions 32).** While a planned block covers now, the same notification says
  "Thesis · until 11:30" with a countdown to the block's end in its header (`setUsesChronometer` + `setChronometerCountDown`,
  `setWhen(end)`): the system ticks it, nothing redraws it. No block: the old line. `WatchNotificationText` (pure, tested)
  decides the line and when to post:
  - **Only while the watcher runs anyway** (32-1): no notification of its own. In practice the break nudge's reason keeps it
    up through every block (09-5), unless the break nudge is off, *I'm done for now* was pressed, the server is silent, or
    Android refused the start (no battery exemption).
  - **Every block covering now, started or not** (32-2). Overlapping: a started one first, then the one ending first.
  - **The blocks** are kept by `CountdownBlocks` (prefs + a flow the service follows), refreshed after every sync from
    `NowClient`'s answer: the blocks covering now and the next, none while `/now` is silent. Offline the last ones stand;
    cleared on sign-out and an account switch. The widget's copy can't be reused: it is kept only while a widget is placed.
  - **Looks again** when the reasons or the kept blocks change, at a block's start or end, and on screen-on (a `delay` runs
    late in deep sleep; without the screen-on look a countdown could sit past zero on the lock screen).
  - **A swipe** (32-4): a changed line updates a notification still in the shade, silently. One swiped away stays gone for
    the rest of that block, even when it is extended or renamed in the planner; the next block brings it back. "Still in the
    shade" is `NotificationManager.activeNotifications`. Only a line that could be posted counts as shown.
  - **The lock screen** (32-3, as 33-3): `VISIBILITY_PRIVATE`, so Android's "sensitive content" setting decides whether the name
    shows; where it hides it, a public version "Planned block · until 11:30" keeps the countdown.
  - **The status-bar chip (32-5, opt-in, Android 16+):** the status screen's "Block countdown in the status bar" card (hidden
    before Android 16; off by default; this phone's setting, kept on an account switch) makes a block's line **ongoing** and
    asks to be promoted (`setRequestPromotedOngoing`): Android 16's Live Update, a chip in the status bar. Only a block's line;
    the plain watch line stays swipeable, so the 1.2.1 rule holds for everyone else. `CountdownChip` holds the switch and reads
    `canPostPromotedNotifications` (the card says when "Live Updates" are off for the app and opens that page). Turning it on
    mid-block brings back a swiped countdown. Two seconds after a promoted post the service records in the decision log
    (source `watch`) whether Android promoted it: `chip:promoted`, `chip:not-promoted`, `chip:not-promotable`,
    `chip:off-in-settings`, `chip:not-showing`. This is why `compileSdk` is 36 and androidx.core 1.17 (the promoted calls;
    `targetSdk` stays 35), and the manifest declares `POST_PROMOTED_NOTIFICATIONS` (named in API 36.1, a normal permission).
  - **Not seen on a device**: the chronometer, the swipe check, whether a low-importance silent notification shows on the
    lock screen at all (some phones hide silent ones there; changing that would mean a new channel id), and the chip: whether
    a low-importance channel can be promoted, what the chip shows without `setShortCriticalText`, and whether a promoted
    notification can still be swiped.
