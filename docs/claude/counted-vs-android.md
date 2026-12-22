# Counted vs Android

Moved out of `CLAUDE.md`, whose index says which file holds a section named here in quotes or italics.

## Counted vs Android (prompt 20, 2026-11-24)
- **What it is:** a card at the top of the status screen, always shown while it can be read — *"Today: 2 h 18 m counted ·
  Android 2 h 31 m"*, and under it "Why they differ ›" or "2 apps differ more than our rules explain ›". A tap opens "Counted vs
  Android": one row per app (both figures, and why they may differ), the "why they differ" list, and "Open Digital Wellbeing"
  when it can be started. Read on every resume of either screen; nothing is kept, logged or sent.
- **Android's figure is its current daily bucket** (`queryUsageStats(INTERVAL_DAILY)`, `totalTimeInForeground`, `AndroidDay.current`:
  the latest bucket already begun). Android rolls that bucket over on its own clock, so its day may begin at 01:00 or the evening
  before. **Both sides are compared over Android's stretch**, and the line then says "Since 01:00: …" rather than "Today". Not
  `queryAndAggregateUsageStats`: it adds up every bucket the range touches, yesterday's included. `totalTimeInForeground`, not
  `totalTimeVisible`: resumed time, the same thing `SessionBuilder` counts, so what's left of a gap is our rules or a bug.
  **Which figure is least wrong around midnight is not yet seen on a device.**
- **Ours is the sync's sittings** (`TodaySummary.sittings`, decision 19-1: the usage log, not the outbox), clipped to Android's
  stretch. Our total is their union (split-screen once); Android's adds every app up, **less the home screen**, which neither
  total counts; its row still shows.
- **Rows** are the apps with ≥ 1 min on either side, busiest first. **A row is flagged** when the gap is ≥ 5 min **and** ≥ 15 %
  of the larger figure (`TotalsComparison.differs`), unless a rule explains it (`RowNote`: home screen, ignored, in front now —
  we count it to now, Android may add it only when it's left). **A pause in the stretch flags nothing.**
- **The "why they differ" text (`compare_why_text`) is these rules**, said for the user: the 5 s floor, the 2 s merge, screen off
  and lock end a sitting, the home screen and Recents, ignored apps and paused time, split-screen once in our total,
  picture-in-picture, the app in front, Android's day. **Change it with them**, and with the web's copy: the android
  dashboard's info tooltip (frontend `AndroidCountingHint.vue`, locale `activityTracking.dashboard.androidCounting`).
- **The shortcut** opens Samsung's Digital Wellbeing (`com.samsung.android.forest`) or else Google's
  (`com.google.android.apps.wellbeing`) by their launch entry, both named in the manifest's `<queries>`; hidden when neither
  has one. Its app timers *block*; our daily limits only remind. **Not seen on a device**; a phone that hides Digital
  Wellbeing's icon may have no launch entry.
- **The diagnostics export carries the flagged gaps** (prompt 24): how many rows are flagged and each one's two figures,
  biggest gap first, never which app (decision 20-5). Nothing is kept over days.
