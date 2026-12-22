# Sessions, cursors and the outbox

Moved out of `CLAUDE.md`, whose index says which file holds a section named here in quotes or italics.

## Sessions and the cursor
- All the accounting lives in `SessionBuilder`, which has no clock and no Android types. Keep it that way.
- A session is an **app**, from its first resumed activity until the last one pauses — not an activity. A
  return to the same app within 2 s with nothing else in between is the same sitting.
- Screen off, keyguard and shutdown close every session; after a reboot an open session ends at the last event
  before it. Screen on and unlock (`EventKind.SCREEN_ON` / `UNLOCKED`, read since prompt 12 for `Pickups`) change no
  session: one starts with an app's resume, not with the screen (`PickupsTest.theSessionBuilder_ignoresScreenOnsAndUnlocks`). **Split-screen counts both visible apps; picture-in-picture counts nothing.** Both deliberate.
- **A stop with no pause before it counts as the pause.** Samsung's Recents sends the app it leaves straight to
  `ACTIVITY_STOPPED` and never `ACTIVITY_PAUSED`; counting only pauses left that app "open" until the screen went
  off (a 22 s sitting stored as 125 s). A stop that follows its own pause is ignored (`SessionBuilder.onStopped`).
  `getInstanceId` is hidden API, so the match is by activity class, with a per-session count of pauses awaiting
  their stop.
- **The cursor rests at the start of the earliest still-open session**, never at "the latest event": the usage
  log's begin is inclusive, so the next read sees the resume again and builds the session whole. Moving it to
  the latest event of any kind lost the app in use at every sync.
- **Pickups have a cursor of their own** (`sync_cursor.pickupCursorMs`, prompt 14), at the start of the earliest pickup still
  going: `Pickups` leaves out a pickup it sees no start of, and the sessions' cursor rests at an app's resume — after the
  screen came on. The collector reads the log once from the earlier cursor; `SessionBuilder` gets only the events from its
  own. A pickup that ended under 2 s before the read's end is not settled yet (Xiaomi's keyguard shown → hidden), so it is
  read again. Re-reading in pieces gives what one long read gives (`PickupCounterTest`). Every pickup is sent, glances
  included, with no 5 s floor: a 3 s glance at the clock is exactly what is counted. On a phone that never logged an unlock
  (no lock screen, `LoopPreferences.sawUnlock`, shared with the loop check and set by the sync's read too), a pickup that
  brought an app other than the home screen or this one to the front counts as unlocked. Sent pickups are pruned once the
  pickup cursor passes them, unsent ones after 30 days; an account switch drops them with the sessions.
- **Notifications have a cursor of their own** (`sync_cursor.derailmentCursorMs`, prompt 15), and the read reaches
  `DerailmentLinker.LOOKBACK_MS` (3 h) before it, so the app in front when a notification came is known. The event is
  `NOTIFICATION_INTERRUPTION` (12) — **`@SystemApi`, so the SDK hides the constant** (`UsageStatsCollector` names it
  itself), but it reaches an app with usage access with only its channel id blanked; **not yet seen on a device**. What
  counts (`DerailmentLinker`, pure, `DerailmentLinkerTest`):
  - **Every interruption is kept**, as soon as it is read, except this app's own nudges and the ignored apps'.
  - **A derailment** is the notifying app coming to the front within 60 s — not when it was in front already, not a pickup
    that didn't open it. It **ends** when the app in front at the notification is in front again (`Returned`), the screen
    goes off (`ScreenOff`), or 2 h after it opened (`Capped`). The home screen and this app are nothing to go back to.
  - **One at a time:** a notification whose app opens inside a derailment already going (a burst, Slack while still in
    WhatsApp's) starts none; the first one owns the stretch. Its length is phone time from the opening.
  - **The cursor** rests at the earliest notification still undecided (its minute not up, or its derailment still going) —
    and never inside a settled derailment a later notification depends on, or that one would be read again without it and
    start a derailment of its own. Re-reading in pieces gives what one long read gives.
  Sent rows are pruned once the cursor passes their notification, unsent ones after 30 days; an ignore deletes an app's
  unsent ones (`OutboxDao.deleteUnsentOf`); an account switch drops them with the sessions.
- Sessions under 5 s are not queued (client policy, `SyncLimits.MIN_SESSION_MS`).
- **The home screen and Recents are not sent.** They are the launcher's activities, so the log counts them as an
  app in front (a 6 s `com.sec.android.app.launcher` row between every two apps). `UsageStatsCollector.collect`
  drops every installed home app's sessions after the build (`BuildResult.forOutbox`, which drops the ignored apps
  too); the builder still sees their events, so the merge rule treats the launcher as "another app in between".
  Earlier rows already on the server stay.

## Durability and threads
- **Nothing is sent that is not in the outbox first**, and the outbox rows and the cursor commit in one Room
  transaction (`OutboxDao.record`). Recording needs only usage access — it runs offline and signed out.
- A row leaves the outbox only when the server answered for it (`markSent`), or when the server refused it
  alone (bisected to one). Sent rows stay until the cursor passes their start, so a re-read cannot queue them
  again. Unsent rows are bounded: 30 days, 50 000 rows, oldest first.
- One `SyncEngine.run` at a time (process-wide `Mutex`); "Sync Now" is unique work with `KEEP`.
- **Leaving the app syncs (prompt 24):** when its last screen goes to the background (`ProcessLifecycleOwner`'s stop,
  signed in only), `enqueueSyncOnLeave` queues a run under "Sync Now"'s name and `KEEP`, **expedited on Android 12+ only**
  (ordinary work once the quota is spent). Below 12 expedited work is a foreground service needing `getForegroundInfo`,
  which the worker doesn't have, so there it is an ordinary one-off.
- The periodic request has **no network or battery constraint** (recording needs neither) and is enqueued with
  `UPDATE` on every app start, so a force-stop is undone by opening the app.
- A different account signing in drops the outbox (`SyncEngine.onSignedIn`): those were someone else's sessions.
