# Break nudge

Moved out of `CLAUDE.md`, whose index says which file holds a section named here in quotes or italics.

## Break nudge (prompt 09, 2026-10-27)
- **What it is:** the desk goes quiet, the phone comes out, and once the break has run its length — *"Break's been 25 m.
  Thesis is still open on your desktop."* (or *"Email is planned until 11:30."*) — with **Back to it**, **5 more minutes**,
  **I'm done for now**. Its own channel (`breaks`, high importance so it peeks over the app in front) and id. On by default;
  the status screen's "Breaks" card has the switch and the length: 5 / 10 / 15 / 20 / **30**, default 10.
- **All of it is `BreakPolicy`** (pure, `BreakPolicyTest`). A break **starts** when `/now` says the desk is idle, the phone
  was in use no later than one break length after the desk's last minute (from 2 min before it, so a phone picked up at the
  desk counts), and there is something to come back to: the desk's busiest named work (unmapped and ignored time has no
  name), or a block covering now that had **begun before the desk stopped** (a lunch block that starts as the desk stops is
  not a break from anything). It is **counted from the desk's last minute**. The name is the desk's work when it was on the
  plan or nothing is planned, else the block's. A desk quiet for 2 h is not a break.
- **One nudge**, at the length, only while the phone is in use — a phone put down hears it at its next pickup, with the
  real length. Silenced it **waits**, never drops: the server's `silentReason`, a call (`AudioManager.mode`: in call,
  in communication, ringing, call screening) or any DND filter (`currentInterruptionFilter`); none needs a permission.
  Without an answer from the server nothing starts, ends or is posted.
- **The end** clears the nudge: the desk used again (a newer `lastActiveAt` — the end the owner asked for), the block a
  *planned* break names ends, or 2 h. **Back to it** and a swipe end the nudging for this break; **5 more minutes** is one
  more nudge 5 min on; **I'm done for now** is silent until another block is current — or, with no block, until the desk is
  used again — and a release never reopens on a pickup from before it. It lapses after 12 h whatever happens.
- **Phone use comes from the usage log**, through `SessionBuilder` like the sessions (`PhoneUse.from`), read from an hour
  before the desk's last minute: exact, survives a restart, works without the watcher. The watcher's own `inFront` counts
  as in use too (its first read reaches 6 h back).
- **When it runs (`BreakMonitor`):** after every sync run (the worker), on a pickup the watcher sees (an app to the front,
  at most every 20 s), on a button, and when the policy asks to look again (each minute while the phone is in use or a
  nudge is up) — that last one is an in-process delay, so it lives while the watcher's service keeps the process; the next
  sync catches up otherwise. **The watcher is armed** with reason `break` through any block covering now, for 30 min after
  desk use in the last 15 min, and while a break is open; an evaluation with no answer from the server leaves it as it was.
  Off, signed out, or nothing to post with (permission, app notifications or the channel off): no break, no watch.
- **Precision is the server's minute.** `isIdle` turns true 2–4 min after the user stands up (`DesktopIdleRule`); a phone
  out before then is looked at again a minute later. Idle, a shut laptop and a stopped desktop tracker read the same — so a
  phone used beside a dead desktop tracker can be nudged; without one, the desk is never recently active and nothing runs.
- **A break started on the desktop (desktop prompt 10, 2026-11-10)** needs no guessing. "Taking a break" on the desk's
  hyperfocus toast reaches the phone as `/now`'s `desktop.plannedBreak`. Once the desk is idle, `BreakPolicy` opens it
  (`BreakState.Open.deskBreakStartMs`).
  - **No pickup is needed to open it.** The nudge falls at the desk's **planned end**, counted from the press. A phone in
    use then hears it at once; one face down hears it at its next pickup.
  - **The desk speaks instead whenever someone is at it.** It holds its own toast while they are away and ends the break
    silently on their return. So a desk not idle opens nothing here, and the desk saying it is over (`isOver`) ends it here,
    taking the nudge down. So does the break vanishing from `/now`, or a newer one replacing it.
  - **"5 more minutes" on the desk** moves the nudge later, never earlier.
  - **The text** names the break as above when it can. Otherwise, or when the block it would name ends before the nudge,
    it says "The break you started on your desktop is over." (`BreakSubject.Kind.CHOSEN`).
  - **It lapses** 2 h past its planned end, when the server stops showing it.
  - Without the field (an older server or desktop tracker) it is prompt 09's guessed break, as described above.
  - Decisions D10-1 to D10-3 are in the server repo's `review/androidTrackerPrompts/decisions.md`.
- **Never logged:** the subject is the user's activity name. It is kept in `break_nudge` prefs while a break is open, and
  an account switch resets it (`SyncEngine.onSignedIn`).
