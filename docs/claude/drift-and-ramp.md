# Drift nudge and start ramp

Moved out of `CLAUDE.md`, whose index says which file holds a section named here in quotes or italics.

## Drift nudge (prompt 08, 2026-10-28)
- **What it is:** during a planned block, once a distraction app has been in front for 30 s — *"Planned: Thesis until
  11:30 · Instagram is open."* — with **Back to it** (the home screen), **Switch plan** (the web app's `day-planner`) and
  **5 more minutes**. Its own channel (`drift`: high importance, the chime's short vibration, no sound) and id. **Off by
  default**; the status screen's "Drift nudge" card has the switch.
- **All of it is `DriftPolicy`** (pure, `DriftPolicyTest`). **What counts** is `/now`'s distraction packages, less any
  whose rule maps it to the block's **own** activity (a YouTube-lectures block; the rules are the cached `GET rules`, exact
  packages). Unmapped apps and apps mapped to another activity never count: the phone has no per-minute "on plan" verdict
  like the desktop's, and unmapped time is neither on nor off the plan. **The grace:** time in front of any of them adds
  up; out of them for up to a minute pauses the count, longer starts it over; only time inside the block counts.
  Split-screen overlap once.
- **Never in a booked appointment** (`/now`'s `isFixed`; owner, 2026-12-26): Health's and Life admin's blocks are at an hour of
  their own, and a phone in the waiting room is no drift. It isn't watched for either. The user's own block beside one still counts.
- **One nudge per block.** Back to it, Switch plan and a swipe end it for the block; 5 more minutes asks once more 5 min
  later if a distraction app is in front then (or once one has been for the grace again), and may be asked again. A new
  block starts everything again and withdraws the old block's nudge; the block ending withdraws it too.
- **Held, never dropped:** the server's `silentReason`, a call, DND, **car mode** (`PhoneSilence.driving`, Android Auto
  or a car dock — no permission), the loop check's "Phone away" timer (12-5's "nothing said on a pickup during it"), and
  another kind of nudge in the last 10 minutes (`NudgeGap`, below). A held nudge is said once the hold is over, if a
  distraction app is still in front. Without an answer from the server nothing starts.
- **The two buttons that leave the app in front** go through `DriftActionActivity` (`Theme.NoDisplay`, its own empty task,
  finishes in `onCreate`): since Android 12 a notification's broadcast receiver may not start an activity. "5 more minutes"
  and the swipe go to `DriftActionReceiver`.
- **When it runs (`DriftMonitor`):** a distraction app coming to the front (the watcher), the look-again the policy asks for
  (the grace running out, a hold or snooze ending, the block ending, the next block starting — an in-process delay), after
  each sync, a button, the switch, and once per process start. **The watcher** (reason `drift`) runs through every block
  covering now that isn't settled yet, and through the next block if it starts within 20 min — nothing wakes the phone at
  a block's start, so the sync before arms it. Its "Focus watch on until 11:30" notification shows meanwhile.
- **State** (`drift_nudge` prefs): the block's id and end, settled, snoozed until, showing — no names. An account switch
  resets it. Package and activity names are never logged.

## Start ramp (prompt 10, 2026-10-28)
- **What it is:** at a planned block's start, one notification — *"Thesis starts now · 1 h 30 min, until 11:30. Start the
  timer?"* (or *"Thesis started 20 min ago"*) — with **Start now**, **In 2 min** and **Not this one**. Its own channel
  (`start_ramp`: high importance, the chime's short vibration, no sound) and id 9. **On by default**; the status screen's
  "Start ramp" card has the switch and **which blocks**: *Every block* / *All but Optional* (default) / *Critical only*, from
  the planner's own importance (`/now`'s `isOptional` / `isCritical`, server-computed). **Never a booked appointment**
  (`isFixed`; owner, 2026-12-26), whatever the choice: its own reminder is the only one, and there is no timer to start. The
  block-end heads-up still counts it as a block.
- **All of it is `StartRampPolicy`** (pure, `StartRampPolicyTest`), the desktop tracker's `StartRampPolicy` for the phone.
  **Late** it says how late, only while 10 min of the block are left (up to 3 min late always). **Settled without a word**
  when the block is already started, when the desk's last minutes inside it were on plan (`/now`'s `recent`; the desktop's own
  "under way" test, so someone who worked on it at the desk and walked away isn't asked to start it), or too late.
  **Held, never dropped:** the desk in use (`/now`'s `isIdle` false: the desktop's own ramp asks there, but it won't speak to
  an empty chair, so the phone asks once the desk goes idle, decision 10-13; the only hold without the watcher, since someone
  can sit at their desk for hours), a running countdown, pomodoro or stopwatch (`/now`'s `timerRunning`; missing on an older
  server = unknown, not held), the server's silence, a call, DND, car mode, the "Phone away" timer, another nudge in the last
  10 min.
- **The buttons.** **Start now** (`StartRampActionActivity`, unseen) posts `tracker/android/start-block` (the block goes in
  progress in the planner) and opens `WEB_APP_ROOT?track=<plannerTaskId>`, where the web app starts the countdown for the
  rest of the block (`useTrackLink`; the desktop opens the same). **In 2 min** asks exactly once more, without that button.
  **Not this one** posts `tracker/android/skip-block` (the block is cancelled, so the planner doesn't announce it as missed and
  the desk doesn't ask about it again; one try, and offline the phone's own half stands) and also keeps the drift nudge quiet
  in that block (`DriftMonitor.quietBlock` → `DriftState.quietBlockId`, decision 10-6 — the one place one nudge writes
  another's state). The block is settled the moment the ramp is posted, so a
  swipe or no answer settles it too. Withdrawn when the block is started elsewhere, ends, or leaves the plan.
- **When it runs (`StartRampMonitor`):** an **alarm at the next block's start** (`setAndAllowWhileIdle`, inexact, no
  permission; re-planned after every evaluation from `/now`'s `next`; `StartRampActionReceiver.ACTION_WAKE`), an in-process
  look at the same moment (on time for a phone in use when the alarm is late), after each sync (catches a start missed while
  asleep, in the late form), on a pickup while a due ramp is held (the watcher, reason `ramp`, only then), a button, the
  card, and once per process start. Always **before the drift nudge** (`TimeOrganizerApp`, `UsageSyncWorker`).
- **After a block-end heads-up (prompt 33, the desktop's `Announce`):** a block the heads-up named as next (starting within
  10 min of the end) isn't asked about at its start. The ramp waits `ANNOUNCED_WAIT_MS` (3 min) into it, then follows its
  usual rules: settled without a word if the user moved on (started, or the desk on plan in it), else the late form
  ("started 3 min ago"). The alarm and the in-process look move to the wait's end. `BlockEndMonitor` writes it through
  `StartRampMonitor.announce`, the second place one nudge writes another's state (after 10-6). Only this phone's heads-up
  announces: the desk's doesn't reach the phone.
- **"Last time: …" leads the body** when the block carries a `lastStopNote` (prompt 33, as the desktop's ramp):
  *"Last time: section 3.2 · 1 h 30 min, until 11:30. Start the timer?"*, the note cut at a word to 60 characters
  (`StopNoteRules.shorten`), the text in a `BigTextStyle` so it wraps.
- **State** (`start_ramp` prefs): the settled blocks as `id:end` pairs (forgotten a day after their end), the "In 2 min"
  block and time, the block on screen, the announced blocks as `id:at` pairs — no names. An account switch resets it and
  cancels the alarm.
