# Pause tracking, widget and pause tile

Moved out of `CLAUDE.md`, whose index says which file holds a section named here in quotes or italics.

## Pause tracking (prompt 17, 2026-10-29)
- **What it is:** "Pause…" on the status screen's first card — **15 minutes**, **1 hour**, **Until morning (07:00)**, **Until I
  resume** — and nothing the phone is used for meanwhile is recorded or sent, in any app. While paused the card says "Paused
  until 15:00" and offers **Resume**, and a silent "Tracking paused until 15:00 · Resume" sits on its own low channel (`pause`,
  id 11): swipeable, cleared by itself at a timed pause's end (`setTimeoutAfter`), shown again once a day while "until I
  resume" runs (`PausePolicy.notice`). The "Pause tracking" tile starts and ends one too (*Widget and pause tile*).
- **What it takes out (`PauseClipper`, pure, `PauseClipperTest`; decision 17-3)**, applied in `UsageStatsCollector.collect`
  after the ignored apps' drop: **sessions are clipped at the pause's edges** (one spanning it becomes two; a re-read clips the
  same way, so a piece's start — the dedup key — is stable), **pickups, interruptions and derailments touching it are dropped
  whole**, and **no cursor moves for it**: the log is read past the pause as usual and pausing never builds a backlog. The
  loop check still asks during a pause, but a loop touching one is not stored or sent (`LoopMonitor.apply`). The daily limits'
  estimate leaves paused time out too (`BudgetMonitor.sittings`), so it agrees with what the server is sent.
- **Nudges run on (decision 17-1).** None records anything; Do Not Disturb quiets them all, and a pause that also silenced the
  drift nudge and the limits would be a one-tap way round them.
- **The server keeps no pause (decision 17-2)**: a paused stretch is a gap on the dashboards, like an unused phone; a "paused"
  marker would itself say something private happened then. Its one part: `/now`'s **`nextWakeUpAt`**, the next morning from the
  planner (the calendar day's wake-up, else the user's default). "Until morning" ends there (decision 17-4). The card asks `/now`
  each time it is shown and keeps the answer (`PausePreferences.keptWakeUpMs`); the dialog uses the kept one, so what the button
  said is what happens. Offline it is the kept morning moved on by whole days (wall clock, so DST keeps 06:30 at 06:30), never
  heard: 07:00 (`PausePolicy.morning`).
- **A paused phone still says it's alive (decision 17-5).** The server calls a phone silent after 48 h without a sync (P2-04)
  and a pause sends nothing, so a paused run that sent nothing posts an empty sync (`sessions: []`) at most every 6 h
  (`PausePolicy.heartbeatDue`, `SyncEngine.heartbeatIfPaused`); the server stamps the phone as seen on any sync.
- **Stored in `outbox.db`** (`pause_range`, version 4): `[startMs, endMs)`, "until I resume" ending at `Long.MAX_VALUE` until
  Resume writes the real end. Read by the sync after it takes its `nowMs`, so a pause started before the read is seen. Kept until
  every cursor has passed it and two days more (the limits read the whole day). **An account switch keeps it**: it is this
  phone's, and the new account's time in it is as private.

## Widget and pause tile (prompt 19, 2026-11-04)
- **The "Phone today" widget** (RemoteViews, no Compose — decision 19-2): today's total labelled "this phone today", the line
  under it, and the top 3 apps. A tap opens the status screen. **This phone only**: an all-devices total needs a new
  tracker route, because `activity-tracking/unified/*` refuses a tracker token (decision 19-3; `docs/ideas.md` #3).
- **The line** says one thing, first match wins: "Usage access is off" (the total shows "–"), "Paused until 15:00", "now: Thesis
  until 11:30", "Fits now: Call the insurer" (prompt 43), or nothing. A tap on it opens the status screen, like the rest.
- **Health's two rows** (*Health*, 2026-12-24) come under the line, before the apps, each only while it has something to say, and
  take their own taps: "Meds · 08:00" logs a dose, "Energy now 1–5" notes the energy. They are drawn from what `health/` keeps (its
  `HealthMonitor.standing`), never a name. Both together need about 70 dp, so the smallest widget cuts the apps, then the buttons.
- **"Fits now" is the first suggestion only, and ends when it stops fitting** (decision 43-1): its estimate before the free time
  ends, as the server itself drops it then; without an estimate when the free time ends; in open-ended time at the next local
  midnight. A to-do done, or a timer started, since the last sync shows until the next one.
- **The status screen's "Do this next" card** (prompt 43), under "Today: … counted": up to three rows, each with estimate, effort
  ("(guess)" when the server guessed it) and up to two reasons, asked through `NowClient` on every resume; no card with nothing to
  offer, offline included. **A tap opens the web app**: the item's own `link`, else
  `todo-list/<list>?item=<id>&start=1`, the one link that starts a to-do. The web starts the timer; the phone calls no write route.
  "Past its date" is said without red or how long ago; the priority's colour isn't shown; no counts.
- **The figures come from the usage log, not the outbox (decision 19-1):** the outbox holds only about the last run, because
  sent rows are pruned behind the cursor. `TodaySummary` applies what the sync applies — `SessionBuilder`, `forOutbox`,
  `PauseClipper`, the 5 s floor — so it matches the dashboards and may differ from Digital Wellbeing. The app in front counts up to
  now. Split-screen counts once in the total, and fully for each app. **The read starts 6 h before midnight** and clips to the
  day: a read from midnight never sees the resume of a sitting crossing it (a sitting over 6 h long and still going is missed).
- **When it draws (decision 19-5):** after every sync run, the only draw that asks `/now`; on a pause starting or ending; on a
  sign-out from the status screen; when a dose or a check-in is logged on the phone; and on one inexact
  `setAndAllowWhileIdle(RTC)` alarm at the next moment its text is wrong (a block's start or end, the to-do no longer fitting, a
  pause's end, local midnight, a dose's time, an hour after one, 04:00). `RTC`, not a wake-up: it comes when the phone is
  next awake. A boot redraws it through `onUpdate`. **The total can be up to a sync old**; a block, a to-do or a day never outlives its
  end. With no widget
  placed nothing runs at all. The first one placed asks for a sync, since no block was kept before it.
- **The blocks and the to-do are the widget's own** (`TodayPreferences`): `NowClient` holds its answer in memory for 30 s, so the blocks
  covering now and the next, and the first suggestion with its end, are kept in prefs, which is what lets a block's start show
  offline. They hold activity names and a to-do's title: never logged,
  **cleared on an account switch** (`TodayWidget.reset`) and on a sign-out, and when the last widget goes. The total stays: it is
  this phone's.
- **The "Pause tracking" tile (decision 19-4):** while recording, a tap opens the four lengths over the app in front
  (`PauseChoiceActivity`, the card's `PauseDialog`); never a fixed length, so a stray tap can't silently stop the recording. While
  paused it is lit, says "Tracking paused / until 15:00", and a tap is Resume at once. A locked phone asks for the unlock first.
  An ordinary tile gets `onStartListening` each time the shade shows it, so nothing tells it about a pause; a Resume from the
  notification with the shade still open shows at the next opening. `requestListeningState` would not help: it reaches
  only active tiles.
- **A long press on any of the app's tiles opens the status screen** (`QS_TILE_PREFERENCES` on `MainActivity`). The filter is per package,
  so the Capture tile got it too; before, it opened the system's app info.
- The pause card has **"Add the tile"** on Android 13+, like Quick capture's two.
- **Not seen on a device**: the widget, its "Fits now" line, the "Do this next" card, the tile and the long press have only been built,
  and the owner's phone has its own shade (MIUI).
