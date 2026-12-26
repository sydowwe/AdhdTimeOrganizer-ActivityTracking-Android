# Nudges: the shared rules

Moved out of `CLAUDE.md`, whose index says which file holds a section named here in quotes or italics.

## `/now` — what every nudge asks first
- **`GET tracker/android/now`** is the server's view of right now: `silentReason` (an away day, quiet hours, absent — any
  value, an unknown one included, means silent), the open blocks covering now and the next (each with its `activityId`,
  read since prompt 08, `isOptional` / `isCritical` since prompt 10, and `isFixed` since 2026-12-26: a booked appointment, which
  neither the start ramp nor the drift nudge speaks about; missing on an older server = false), whether a timer runs (`timerRunning`, prompt 10;
  missing on an older server = unknown), the desk's last active minute
  (`lastActiveAt`), `isIdle` and what its last five minutes resolved to (`recent`, busiest first, each with `onPlan`), the
  distraction packages, and the user's next morning (`nextWakeUpAt`, prompt 17: the planner day's wake-up, else their
  default). Since desktop prompt 10 it also has the break the user started on the desktop (`desktop.plannedBreak`:
  `startedAt`, `plannedEndAt`, `isOver`; missing on an older server = none, read as `NowFacts.deskBreak`). Since desktop prompt
  27 each block carries `lastStopNote` ("where I stopped" last time on its activity, already chosen by the server; blank or
  missing = none; read since prompt 33, user-authored, never logged). The phone decides nothing the server decides there: no
  matcher, no planner, no idle rule.
- **Read through `NowClient` and `NowFacts`, nowhere else.** One answer is reused for 30 s (the server's `max-age`), then
  asked for again with its `ETag`: an unchanged day is a `304`. In memory only, cleared on an account switch. An unreadable
  field is absent, never guessed (an unparsable block is no plan). Pinned by the `now` and `nowFree` entries of the wire sample
  (`NowFactsTest`).
- **"Do this next" (`nextActions`, prompt 43, 2026-12-16)** is not a nudge: up to three to-dos that fit the time free now, for the
  widget's line and the status screen's card, and nothing is ever posted from it. **Null is the one "say nothing"** (a block on, the
  night, an away day, nothing that fits, an older server); the wire doesn't say which. `silentReason` doesn't hide it (the server's
  owner decision: quiet hours and "absent" still show it). **Read `NowFacts.suggested`, not `nextActions`**: it is empty while a
  timer runs, and an unknown timer counts as none. An item without an id, a list or a title costs only itself; an unreadable
  `freeUntil` costs the whole answer, or it would read as open-ended and stay up until midnight. An unknown reason or effort is
  skipped, never shown raw. The server's `matchesEnergy` and `quickWin` come once Health tells it the energy, with no change here.
- **The distraction packages are also kept in prefs** (`KeptDistractions`, since prompt 08; the chime kept its own copy
  before, taken over on the first read), so a restart offline still knows them. Refreshed after each sync while the chime
  is on, and by every drift evaluation that got an answer; cleared on an account switch.

## Nudges together (since prompt 08)
- **Kinds keep 10 minutes apart** (`NudgeGap`, decision 08-6, the desktop's `HyperfocusPolicy.MinGapBetweenKinds`): each of
  the chime, the loop check, the drift nudge, the start ramp and the daily limits records when it posted, and asks before
  posting whether another did within 10 min. **Held means each kind's own rule:** the drift nudge, the start ramp and the
  daily limits wait and are said after; the chime and the loop check **skip**, as they do for a call (a late "15 m" or "6 pick-ups" is wrong by then; the
  loop is still stored, `SILENCED`). **The break nudge and the block-end heads-up are exempt**: they neither record nor ask
  (the heads-up would otherwise hold back the next block's ramp, prompt 33).
- **The morning energy question (*Health*) is not one of the nudges**: silent, once a day, and it says nothing about what the user is
  doing. It neither records nor asks the gap, and writes no `NudgeLog` row: whether it was answered is Health's, kept out of the nudge
  numbers.
- **The start ramp goes first** where several are evaluated together (a block's start doesn't come again, decision 10-8).
- Apart from that, the "Phone away" timer the drift nudge, the ramp and the heads-up read, the ramp's **Not this one**
  quieting the drift nudge for its block, and the heads-up announcing the next block to the ramp, every nudge decides alone.

## Nudge outcomes (prompt 29, 2026-11-30)
- **Every nudge writes a row** (`NudgeLog`, `nudges.db`, its own Room database like `loops.db`): `posted` beside each
  `…Notifier.post`, `answered` in each monitor's button handler, `takenDown` beside each cancel. Best-effort: `NudgeLog` never
  throws, so a row that couldn't be written is a gap in the numbers, never a failed nudge. Seven kinds: drift, break, the
  ramp, the chime, a daily limit, the loop check and the block-end heads-up.
- **The answer** is the first one heard (a swipe after "5 more minutes" changes nothing). The chime has no buttons and
  clears itself: `Expired` at the post. A limit has no buttons and no delete intent: `None`. A ramp or heads-up taken down at
  or after its block's end is `Expired`, before it `Withdrawn`. The loop check's answer is recorded **before** its step clears
  the check-in, or the button would read as withdrawn; its away timer's end is no answer.
- **What followed** (decision 29-1), settled by the sync before it sends (`NudgeLog.settle`) from the usage log:
  - drift: left its counted apps (the distraction packages at the post) within 2 min, "left" = out longer than drift's 1-min gap;
  - the chime: the stretch broke within 2 min (a gap longer than the chime's 3), over its chosen apps;
  - a limit: the minutes in that budget's apps from the nudge to local midnight;
  - the loop check: the unlocks in the 30 min after;
  - the ramp: started (Start now, or the block `inProgress` in `/now` during a sync before its end), skipped (Not this one),
    or neither by the block's end;
  - **the break: nothing on the phone.** `/now` gives only the desk's last active minute, so the server reads "desk used again
    within 10 min" from `DesktopActivityEntry` at query time. The heads-up has only its answer.
- **Repeats are rows of their own** (`repeat = true`): a post within 60 min of a `FiveMore` / `InTwoMin` of the same kind
  (and block). A row nothing was heard about for **36 h** is let go: answer `None` if none came, no outcome. Sent rows are
  kept 7 days, all rows 30. Usage access off leaves drift, chime, limit and loop rows waiting until they lapse.
- **Names on a row** (decision 29-2): the package in front at the post for drift and the chime, the planner task for the
  ramp, the heads-up and drift, the budget id for a limit. The web's "Nudges" card shows plain counts, never a rate (29-5).
- An account switch clears the rows (`NudgeLog.reset`, in `SyncEngine`'s reset list).
