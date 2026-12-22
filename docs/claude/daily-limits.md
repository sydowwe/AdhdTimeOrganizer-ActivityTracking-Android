# Daily limits

Moved out of `CLAUDE.md`, whose index says which file holds a section named here in quotes or italics.

## Daily limits (prompt 13, 2026-10-28)
- **What it is:** the daily limits the user set on the web (an activity's or a category's, P3-08), said on the phone while one
  of its apps is in front — *"Nearing your daily limit for YouTube · About 12 m left of the 1 h you set."* at 80 % (when the
  budget wants it), *"1 h of YouTube today · That's the daily limit you set."* at the limit. The server's own words: neutral,
  the user's number back, never "exceeded". No buttons, no tap target, no full-screen card (decision 13-2), nothing more on
  reopening the app past the limit (13-3). Its own channel (`daily_budget`: high importance, the chime's short vibration, no
  sound) and id 10, with the budget's id as the tag so an activity's and its category's limit can both show. **On by
  default** (making a budget is the opt-in, 13-4); the status screen's "Daily limits" card has the switch and each budget's
  "YouTube: 42 m of 1 h".
- **All of it is `BudgetTracker`** (pure, `BudgetTrackerTest`). **The estimate** is the server's `totalSeconds − thisPhoneSeconds`
  plus the phone's own time today in the budget's packages, from the usage log through `SessionBuilder` (the union of the
  sittings, split-screen once, sessions under the sync's 5 s floor left out). It is right whenever the last sync ran: a sync
  moves the same seconds into both server figures. **Packages are the server's** (`GET tracker/android/budgets`, exact,
  server-resolved: an activity budget's rules, a category budget's non-archived activities' rules); the phone matches nothing.
- **Who says it (decision 13-1): whoever sees the crossing first.** A due stage is claimed first
  (`POST tracker/android/budgets/{id}/claim`, `ClaimOutcome`): `claimed` → post, and the server never sends it; `false` → it
  was said (the server's push for desk time, another phone) → quiet; 404 → gone, quiet. **No answer → post anyway** and keep
  the claim in `pending_claims`; `UsageSyncWorker` sends them **before** `SyncEngine.run` (`BudgetMonitor.beforeSync`), so
  the sync carrying the crossing finds the mark set. A stage the figures report said (`warnedToday` / `reachedToday`) is never
  said here. **Only while an app of the budget is in front**: desk time reaching a limit is the server's, in the browser.
  Reaching the limit with the warning unsaid says only the limit, as the server does. After posting, a "Sync now" run is
  asked for (`TimeOrganizerApp.enqueueSyncNow`), so the web catches up.
- **Held, never dropped:** `/now`'s `silentReason` (asked only while a budgeted app is in front; unreachable is not silent), a
  call, DND, car mode, the "Phone away" timer, another nudge in the last 10 min (`NudgeFamily.BUDGET`). Looked at again when
  the hold ends (each minute for a call or silence), and said then if an app of the budget is still in front — otherwise the
  next sync's server push says it.
- **When it runs (`BudgetMonitor`):** a budgeted app coming to the front (the watcher), the next crossing while one is in front
  (an in-process delay to the moment the estimate reaches 80 % or the limit), after every sync (the figures read again), the
  card's switch, and once per process start. The figures are kept in prefs (`daily_budgets`) and read again when older than
  5 min or from another day; offline today's last figures still count. **The watcher** (reason `budget`, `INDEFINITELY`) runs
  while some budget with phone apps hasn't reached its limit today — the chime's and loop check's accepted cost — and is let
  go once all have, or the switch is off.
- **State:** the figures (with the user's activity names, like the break nudge's subject — never logged), the stages settled
  today, the unsent claims. An account switch clears all three and cancels what is showing (`SyncEngine.onSignedIn`); the
  switch stays.
