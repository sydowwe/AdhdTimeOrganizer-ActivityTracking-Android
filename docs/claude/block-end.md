# Block-end heads-up

Moved out of `CLAUDE.md`, whose index says which file holds a section named here in quotes or italics.

## Block-end heads-up (prompt 33, 2026-11-30)
- **What it is:** the start ramp's mirror image and the desktop's `BlockEndPolicy` for the phone. 5 min before a block the
  user is in ends, one quiet notification — *"Thesis ends in 5 min"* / *"Next: Email at 11:30."* (or *"Nothing planned
  after."*; nothing when the next block overlaps this one) — with **OK** and **Note where I stopped**. Its own channel
  (`block_end`: **default importance and silent**, so it sits in the shade and never peeks over the app; ordinary, not a
  reminder) and id 14. **On by default**; the status screen's "Block-end heads-up" card has the switch and its own **which
  blocks** (All but Optional by default), separate from the ramp's. Decisions 33-1 to 33-4 in the server repo.
- **All of it is `BlockEndPolicy`** (pure, `BlockEndPolicyTest`, the desktop's cases ported). Blocks of **20 min or more**.
  Said from 5 min before the end; held, with the minutes left said as they are; **let go once under a minute is left**.
  **Only a block the user is in:** started (`inProgress`: the ramp's Start now or the planner), or the desk's last active minute
  inside the block within 10 min with `onPlan` true (the only per-block "on plan" `/now` has), or an app whose rule maps it to
  the block's activity in front on this phone within 10 min (drift's cached rules and `DriftPolicy.sittings`, read only while
  a warning is due). A block not yet known to be under way is looked at each minute. **Not held by a timer**: the block's own
  countdown rings only at the end.
- **Who speaks (decision 33-2, the break's D10-1 rule, tightened):** the desk warns someone at it. **A desk in use when the
  warning came due** (`lastActiveAt` ≥ end − 5 min) had its turn: the block is settled here for good (`left-to-desk` in the
  log), so walking away afterwards brings no second warning. A desk in use since, but not then, **holds** the phone until
  `/now` calls it idle (2–4 min after the user stands up). No desktop tracker = never in use. Accepted: a desk whose own
  heads-up is off, or filters differently, leaves that block unwarned.
- **Held, never dropped:** the desk (above), the server's silence, a call, DND, car mode, the "Phone away" timer — each
  looked at again a minute later, by an in-process delay and an alarm. **Outside the 10-minute gap** (`NudgeGap`): it neither
  records nor asks, or it would hold the next block's ramp back (the desktop's reason).
- **Once per block end:** settled by planner task id with the end it was for, so a block extended in the planner is warned
  about again before its new end. **Withdrawn** at the block's end (and by the notification's own timeout), and earlier when
  its end moves or it is no longer listed before its end (completed, cancelled, moved).
- **The next block's ramp:** when `next` starts within 10 min of the end, the heads-up announces it to the ramp
  (`BlockEndPolicy.handsOverTo` → `StartRampMonitor.announce`; *Start ramp*). Evaluated **before the ramp** everywhere
  (`TimeOrganizerApp`, `UsageSyncWorker`).
- **Note where I stopped** (desktop prompt 27's button, decision 33-4): an **inline reply** (`RemoteInput`, a mutable explicit
  PendingIntent) on the notification — typed in the shade, nothing opens. Offered only for a real planner task. The reply
  also answers the heads-up, which goes (that stops the reply's spinner), with a "Kept for the next block" toast. The text is
  `StopNoteRules.prepare`d (one line, single spaces, cut to 200 characters without splitting a surrogate pair; blank keeps
  nothing) and queued in `capture.db`'s `pending_stop_note` (*Quick capture*), then sent to the shared `POST tracker/stop-note`
  `{ plannerTaskId, text }`. The next block of that activity carries it back as `lastStopNote` (the ramp's "Last time").
- **When it runs (`BlockEndMonitor`):** an **alarm at the next `end − 5 min`** (`setAndAllowWhileIdle`, inexact, no
  permission; re-planned after every evaluation that heard from the server; `BlockEndActionReceiver.ACTION_WAKE`), an in-process
  look at the same moment, after each sync, a button, the card, once per process start. No watcher.
- **State** (`block_end` prefs): the settled blocks as `id:end` pairs (forgotten a day after their end), the block on screen and
  its end — no names. An account switch resets it and cancels the alarm.
- **Not built:** "10 more minutes" (no tracker route extends a block), and see `docs/ideas.md` #19.
