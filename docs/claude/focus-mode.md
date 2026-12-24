# Focus mode

Moved out of `CLAUDE.md`, whose index says which file holds a section named here in quotes or italics.

## Focus mode (prompt 30, 2026-12-01)
- **What it is:** Android's own Do Not Disturb, as a mode the app owns (`AutomaticZenRule`, "Focus: planned blocks" in Settings →
  Modes on Android 15, among the Do Not Disturb schedules below it), on for the length of each planned block. **Off by default**;
  the status screen's "Focus mode" card has the switch, **which blocks** (the ramp's three choices, its own setting, All but
  Optional by default), the **grey screen** (Android 15+ only, hidden below; off by default) and one line: "On until 11:30" with
  **End for this block**, "Off until the next block", or why it can't run. Decisions 30-1 to 30-6 in the server repo.
- **It follows the plan (`FocusModePolicy`, pure, `FocusModePolicyTest`):** on at a block's start whether or not it was started,
  or as soon as a late look finds one running; off at its end, and as soon as the block leaves `/now` (completed, cancelled,
  moved); a block extended in the planner keeps it on to its new end. Overlapping blocks: the one ending last. Without an answer
  from the server the blocks last heard (current and next, ids and instants only, `focus_mode` prefs) stand in, so an offline
  phone still goes quiet.
- **Ending it for one block (decision 30-5):** there is no system notification for a mode to put a button on. Turning the mode off
  from Android's tile or Modes page while a block runs ends it for that block (`ended-by-user` in the log); the card's **End for
  this block** does the same, and so does the start ramp's **Not this one** (`FocusModeMonitor.endBlock`, the third place one
  nudge writes another's state). The next block turns it on again. Android 15 reports the mode's own state
  (`getAutomaticZenRuleState`); below it only the filter for every mode at once, so "all" means the user turned it off.
- **What gets through (`FocusModeController.policy`, decision 30-6):** alarms, media, calls from starred contacts and repeat
  callers; no messages, conversations, reminders, events or system sounds. Silenced notifications don't peek, light, badge, wake
  the ambient display or show their status-bar icon, but stay in the shade. On Android 15+ the user may change any of it in
  Settings → Modes, and Android keeps their changes over the app's.
- **The app's own nudges get through (decision 30-3)** — all seven, the "Phone away" end, the server's timer push and, since
  2026-12-24, Health's (for the dose reminders; a channel goes through whole, so a refill or an appointment too)
  (`Notifications.FOCUS_BYPASS_CHANNELS`): `applyFocusBypass` marks those channels "override Do Not Disturb" while the feature runs
  (switch on, signed in, access) and clears the mark otherwise, and the mode allows priority channels. **Android takes the mark
  only from an app with Do Not Disturb access, and only on a channel the user hasn't changed by hand**; the card counts the ones
  that won't get through. `createChannels` at start-up clears the mark again for an app with access, so `FocusModeMonitor.install`
  runs right after it and puts it back.
- **`PhoneSilence` tells the app's mode from the user's (`DndRules`, pure, `DndRulesTest`):** priority-only while the app's mode is
  on reads as the app's own and holds nothing; the user's own Do Not Disturb, or anything stricter than the app's mode (alarms only,
  total silence), still holds every nudge. **Accepted:** the user's own priority-only Do Not Disturb turned on during a block reads
  as the app's mode until the block ends. The server's timer and Health pushes don't ask `PhoneSilence`, so with the feature on they
  also ring through the user's own priority-only Do Not Disturb.
- **The grey screen (decision 30-4)** is the mode's `ZenDeviceEffects` grayscale, one of the four effects an app may set on Android
  15 (grayscale, dim wallpaper, dark theme, no ambient display; the rest are the system's). The switch updates the mode in place,
  only when it differs: no effects read back as `null`, which is "not grey" (`FocusRules.needsGreyUpdate`). Android answers each
  change the app makes to its mode with a status broadcast; one within 10 s of the app's own write is ignored
  (`FocusRules.isEcho`) and a burst of them is one look, so the app never answers itself.
- **Do Not Disturb access** (`ACCESS_NOTIFICATION_POLICY`, granted by the user on the system's list): turning the switch on without
  it opens that page; the card says "Needs Do Not Disturb access" with **Allow**, and the settings screen has a card for it while
  the feature is on (not in the amber banner: nothing else needs it). **Withdrawn access turns the feature off visibly**: Android
  removes the app's modes with it, the card says so, the log says `no-access`. Turned off in Android's own settings, the card says
  that instead (`rule-disabled`); the app doesn't override it.
- **When it runs (`FocusModeMonitor`):** an alarm at the running block's end or the next admitted block's start
  (`setAndAllowWhileIdle`, inexact: a few minutes late in Doze, never early; `alarm:late-…` in the log), Android's
  `ACTION_AUTOMATIC_ZEN_RULE_STATUS_CHANGED` (Android 11+) and the access broadcast (`FocusModeReceiver`, not exported), after each
  sync (**before** the nudges, so they find the mode as it should be), the card (each resume while on), the ramp's Not this one, once
  per process start. No watcher.
- **The mode's life:** made on first use (found again by its condition id if the kept id is lost, never made twice), **removed** from
  Android's settings when the switch goes off or the user signs out, turned off by an account switch (`SyncEngine.onSignedIn`; the
  switch stays, it is this phone's). The configuration activity is the status screen, which Android 15's Modes page links to.
  `TYPE_SCHEDULE_CALENDAR`; turning it on by hand is not allowed (only the plan turns it on).
- **The decision log** (source `focus`): `on`, `off`, `no-access`, `rule-disabled`, `ended-by-user`, `off:switch` / `off:signed-out`
  (when a mode was removed), the wake's `alarm:…`. Codes only.
- **The Modes API is probed, not read off the version.** `AutomaticZenRule.Builder`, `ZenDeviceEffects`,
  `getAutomaticZenRuleState`, `allowPriorityChannels` and the four-argument `Condition` are in SDK 35, but Android 15 shipped
  them behind the `modes_api` flag and **the S23's One UI 7 (Android 15, API 35) has none of them**: 1.9.0 and 1.10.0 died there
  with `NoSuchMethodError` the moment access was granted, and on every start after (the monitor runs at start-up).
  `FocusModeController.supportsGrey` now looks each one up by reflection; without them the API 29 rule is used (no grey
  screen, no own-state read, the switch hidden). **A missing method is an `Error`**: the controller's `guard` and the
  monitor's `evaluateSafely` also catch `LinkageError` (`missing-api` in the log), so the focus mode can't make the app
  unopenable again. **Any new platform call here: catch `LinkageError` too, and probe a flagged API before using it.**
- **The grey screen without the Modes API (decision 30-7, the S23):** Android's own color correction set to grayscale
  (`accessibility_display_daltonizer_enabled` = 1, `accessibility_display_daltonizer` = 0) while the mode runs for a block, through
  `WRITE_SECURE_SETTINGS`, which no app can ask for: **granted once from a computer**,
  `adb shell pm grant com.timeorganizer.usagetracker android.permission.WRITE_SECURE_SETTINGS` (it survives updates, not an
  uninstall). Without it the switch is hidden and the card shows that command. `GreyRules` (pure, `GreyRulesTest`) keeps the
  user's own values and puts them back exactly; never touches a color correction the user already has on (a color-blindness
  filter); and grey turned off by hand during a block stays off for that block. State in `focus_mode` prefs, written with
  `commit()`. Checked on the S23: those two keys turn SurfaceFlinger's color matrix grey. **An uninstall (or cleared data) while
  grey leaves the screen grey** until color correction is turned off in Accessibility; a kill is put right by the next look.
  Without the Modes API the user's turn-off from the tile is heard through `ACTION_INTERRUPTION_FILTER_CHANGED` (a run-time
  receiver, `FocusModeMonitor.install`), so the grey goes at once.
- **Seen on the S23 (One UI 7) only as that crash.** Unknown: whether One UI and MIUI (the Xiaomi, Android 13) show and honour an
  app's mode, whether they keep the channel's "override Do Not Disturb", and how late the wake comes.
