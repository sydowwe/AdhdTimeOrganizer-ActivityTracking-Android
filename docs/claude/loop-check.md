# Loop check

Moved out of `CLAUDE.md`, whose index says which file holds a section named here in quotes or italics.

## Loop check (prompt 12, 2026-10-27)
- **What it is:** one gentle check-in when the phone is being picked up in a loop — *"6 pick-ups in 10 minutes · Want to
  put the phone away for 20?"* (or *"6 apps in 5 minutes"*) — with **Put it away**, **I'm fine**, **Not today**. It knows
  nothing about what any app is (activity mapping stays the server's): only how the phone is used. Its own channel
  (`loop_check`: high importance so it peeks over the app, the chime's short vibration, no sound) and id. **Off by
  default**; the status screen's "Loop check" card has the switch, the away timer's length (10 / **20** / 30 min), "N loops
  today" (or "Phone away until 14:30") and "Apps that don't count".
- **The rules are `LoopDetector`** (pure, `LoopDetectorTest`, realistic event sequences), over a window ending now:
  **6 unlocks in 10 min** (`KEYGUARD_HIDDEN`; no length rule — six in ten minutes are short already), or **6 different
  apps in 5 min** in a run of sittings each ≤ 60 s going back from now (a longer one ends the run: that app was used for
  something). **Only unlocks are pickups**, so an alarm snoozed over the lock screen, a call (the proximity sensor turns the
  screen off and on), navigation showing over the lock screen and a glance at the clock never count. A phone with **no lock
  screen** never logs an unlock: until one has been seen (`LoopPreferences.sawUnlock`), a screen-on that brought an app to
  the front counts instead. The home screen, this app and apps with no launcher entry are never a loop's app; unlocking
  only to look at the home screen still counts as a pickup.
- **A chat looks exactly like a loop in the log** (six quick replies in ten minutes). **"Apps that don't count"** (ticked
  by hand, nothing ticked by default, this phone's — an account switch keeps them) fixes it: a pickup that opens only
  ticked apps is no pickup, and a hop to one is no hop (it still stays in the run). A pickup that also reaches a counted app
  counts.
- **One check-in per loop (`LoopPolicy`, `LoopPolicyTest`).** A loop begins when a rule holds and none is going on, goes on
  while one keeps holding, and **ends 15 min after the last time one did**; the next loop gets its own check-in, and nothing
  from before the last one's end counts. **A call or DND** when a loop begins skips its check-in (`PhoneSilence`) — not
  postponed, like the chime — and so does another kind of nudge in the 10 minutes before (*Nudges together*). The server's quiet hours and away days don't mute it (as 11-8): bedtime scrolling is the case.
- **The buttons.** **I'm fine** (and a swipe): silent until the loop ends. **Not today**: the loop ends, silent until the
  next local midnight; unlocks from before midnight don't count after it. **Put it away**: the loop ends and the **away
  timer** runs — no check-in meanwhile, nothing said if the phone is picked up during it, and when it is up *"20 min away is
  up"* on the `phone_away` channel **with the default sound** (the phone is away). It is an inexact
  `AlarmManager.setAndAllowWhileIdle` alarm: no permission (an exact one needs "Alarms & reminders" on Android 14), may come
  a little late in Doze, never early. A reboot clears the alarm; the timer is then let go silently 30 min after its end.
  Named "Phone away", never "chime": the time chime is another feature.
- **Something instead (prompt 34, 2026-12-01).** While the away timer runs, a **silent** notification on `phone_away`
  says *"Phone away until 14:30"* and, under it, *"Instead: Walk round the block (15 min)"*: one thing from the user's own
  leisure list, drawn by the server (`POST tracker/android/instead` `{ minutes }`, the leisure draw at low energy, one
  person, fitting the timer) and **recorded there as shown**, so the laptop's picker doesn't offer it straight after
  (decision 34-4). **Put it away** waits at most `InsteadText.TIMEOUT_MS` (3 s) for it, outside the monitor's lock, then posts
  either way: no answer, an error, nothing that fits or a server from before the route (404) is the line without
  "Instead". The "is up" notification replaces it under the same id; it times out with the timer's grace if the alarm never
  comes; an account switch clears it. **A tap does nothing** (decision 34-3: the phone was just put away). On a locked screen
  that hides sensitive content the public version shows only the time. Only on **Put it away**, never the chime (34-2).
  `InsteadText` (pure, `InsteadTextTest`) turns the answer into the card and the line: the name on one line, a blank name is
  no card, minutes only when the list states them. **The name is never logged**: the decision log says `instead:card` /
  `instead:none` / `instead:no-answer`.
- **Phone use comes from the usage log**, through `SessionBuilder` (`LoopDetector.sittings`) and `Pickups`, 1 h back. The
  watcher is only the cue: **it runs the whole time the check is on** (reason `loop`, `INDEFINITELY`, as 11-4), and any app
  coming to the front — after an unlock that is at least the home screen — wakes `LoopMonitor`; changes arriving while a look
  is pending are one look. No look-again of its own: nothing changes without an app to the front, and a loop that is over is
  closed at the next look or sync. Re-armed on every process start and after every sync; let go when off, signed out, or the
  channel / notifications are off.
- **Loops are stored on the phone** (`loops.db`, its own Room database; `PickupLoopEntity`): start, end, rule, the most
  pickups and apps counted, and the answer (`ASKED` / `AWAY` / `FINE` / `NOT_TODAY` / `SILENCED`) — **no package names**.
  30 days. **Sent with the sync since prompt 14** (`sentAtMs` once acknowledged; *The wire contract*), for the web's android
  dashboard. An account switch clears them and the state.
- **With the other nudges:** each posts on its own channel. Since prompt 08 the check, the chime and the drift nudge keep
  10 minutes apart (*Nudges together*), and the drift nudge stays quiet while the "Phone away" timer runs; otherwise none
  reads another's state. A loop during a break from the desk can still bring a break nudge (it is exempt from the gap).
- **Battery, estimated, not measured:** the watcher's ~0.1–0.3 mWh per screen-on hour (as the chime's, none extra when both
  are on), plus one read of an hour of the log per app coming to the front (milliseconds).
