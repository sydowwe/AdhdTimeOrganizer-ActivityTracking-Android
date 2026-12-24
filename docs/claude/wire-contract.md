# The wire contract

Moved out of `CLAUDE.md`, whose index says which file holds a section named here in quotes or italics.

## The wire contract
- **A refused batch is lost data.** The phone cannot repair a batch the server calls malformed, so every
  server rule for a session is mirrored in `SyncLimits` and applied *before* a session enters the outbox:
  package 1–255 characters, label 1–255 (blank → package name, over-wide → cut, never through a surrogate pair),
  duration ≥ 1 s and ≤ 24 h (longer sessions are split into consecutive pieces), at most 200 sessions per
  request (server: 1000), device id ≤ 100. When the server's `AndroidSyncValidator`, `AndroidSyncEndpoint` or
  `TrackingIngestLimits` change, change `SyncLimits` with them.
- **The client must work against both servers.** Since 2026-10-18 the server drops or repairs a bad session on
  its own and reports it in `dropped`; before that, the same session was a 400 for the whole sync. A user's
  phone may meet either, so `SyncLimits` stays as strict as the old validator.
- **Instants are UTC ISO-8601 with milliseconds; `durationSeconds` is the floored span** — exactly what the
  server recomputes from the two instants (±2 s tolerance). Don't round.
- **Dedup is the server's `(user, device, package, start)`.** Re-sending is always safe: a repeat counts as
  `duplicatesSkipped`. That is what lets the sender retry a batch whose answer was lost.
- **Response handling (`ResponseClassifier`)**: 2xx sent; 401 means the refresh could not help — stop;
  400/413/422 is a payload complaint — bisect the batch down to the bad session and drop only it; **every other
  status waits** (403, 404, 408, 409, 425, 429, 5xx). Never drop on a 404: a proxy or a moved route says
  nothing about the sessions.
- **The breaker (`BatchSender`, 2026-11-10):** a server or proxy answering 400 to everything looks like a payload
  complaint, so one run drops at most `MAX_REJECTED_PER_RUN` (5) refused singles per sender (the sessions, each extras
  group). One more and the pass stops as a wait, dropping **none** of its own refusals (they are dropped only when a pass
  ends). A server refusing everything costs nothing; more than 5 genuinely bad rows in one page wait instead of going.
- **Activity mapping happens only on the server** (`AndroidMappingRuleSet`, the one matcher; the grid's
  `coveredBy` chip and the sync's attribution both use it). The app sends package + label and never decides
  what activity a session is. If a feature here needs to know (a nudge, a widget), the server has to tell it.
- **Each session also carries the app's declared category** (`appCategory`, the server's member name from
  `mapping/AppCategory`, read by `InstalledApps.appCategory` when the batch is **sent**, not stored in the outbox), and
  so does the ignore call (`IgnorePackageRequest.appCategory`): an ignored app is never synced again. Only the phone can
  read `ApplicationInfo.category`. The server keeps the last one per package (`AndroidReportedApp`) for the web's
  apps-by-category view, and applies no link with it; the picker filter stays the phone's. `null` is left out by Gson and
  read there as "declares none". So is an app uninstalled between its use and the send. A name the server doesn't know
  costs only that report, never the batch. A new Android `CATEGORY_*` goes into the server's enum first.
- **Package names are identity.** Users' mapping rules match on them; never rewrite one.
- **Every request names the build** (prompt 25): `X-Client-Version: android/<versionName> (<versionCode>)`, added by
  `RetrofitClient`'s first interceptor on `baseClient`, so login, refresh and sync all carry it. The server keeps the last
  one per source on `TrackerSourceStatus.ClientVersion` (stamped with `LastSeenAt`, so at most hourly) and calls a silent
  phone "out of date" below `TrackerMinimumClientVersion:Android`. The status screen shows the same build and the server's
  host in a quiet line under its title (not in the Backend card, whose check says nothing about the build):
  `Version 1.4.0 (7) · test.backend.adhdtimeorganizer.com`.
- **Pickups and loops ride the sync (prompt 14)** as two optional arrays (`pickups: [{startUtc, endUtc, unlocked}]`, `loops:
  [{startUtc, endUtc, rule, pickups, apps, answer}]`, rule / answer by the server's member names, `LoopRule.wire` /
  `LoopAnswer.wire`), in requests of their own with `sessions: []`, sent after every session is (`SyncEngine.sendExtras`,
  up to `SyncLimits.MAX_EXTRAS_PER_REQUEST`). A row leaves the "unsent" queue only on an **acknowledgement**: the answer's
  `pickupsStored` / `loopsStored` (`SyncWire.acknowledged`). A server from before 14 ignores the arrays and answers 200
  without them, so nothing is marked and the rest of the pass isn't sent to it; the rows wait for an updated server, 30
  days at most. Repeats are the server's `(user, device, start)`, skipped: re-sending is safe. A batch refused down to one
  row drops that row, as for sessions. Deploy order doesn't matter. The status screen's "sent" still means sessions.
- **Interruptions and derailments ride the sync too (prompt 15)**: `interruptions: [{atUtc, packageName}]` and `derailments:
  [{packageName, notifiedUtc, startUtc, endUtc, endedBy}]` (`DerailmentEnd.wire`: `Returned` / `ScreenOff` / `Capped`), **in
  requests of their own after the pickups-and-loops group** (`SyncEngine.sendExtraGroup`, up to
  `SyncLimits.MAX_NOTIFICATION_ROWS_PER_REQUEST`), acknowledged by `interruptionsStored` / `derailmentsStored`. Separate
  because the acknowledgement is per kind: a server from 14 acknowledges pickups and not these, and must keep taking pickups.
  A server that ignored pickups isn't sent these at all. Repeats: `(user, device, at, package)` / `(user, device, start)`.
  **Only the package and the instant, never the notification's text, title or channel** (decision 15-5; the log has no
  text, and the channel id is blanked for this app anyway). The server drops an ignored package's rows too and purges them
  on an ignore.
- **Nudges ride the sync too (prompt 29)**: `nudges: [{kind, postedUtc, repeat, answer, answeredUtc, outcome, outcomeValue,
  packageName, plannerTaskId, budgetId}]` (`NudgeKind.wire` / `NudgeAnswer.wire` / `NudgeResult.wire`), **in requests of their
  own after the notifications group** (up to `SyncLimits.MAX_NUDGES_PER_REQUEST`; the server takes 500), acknowledged by
  `nudgesStored`. A server that didn't acknowledge the notifications isn't sent these. A row goes once, when its answer and
  outcome are both known (`NudgeRows.ready`); repeats are the server's `(user, source, device, kind, posted)`, skipped and
  counted as stored. The apps an outcome was read over (`countedPackages`) never leave the phone.
- **Charges ride the sync too (prompt 37)**: `charges: [{startUtc}]`, **in requests of their own after the nudges group** (up
  to `SyncLimits.MAX_CHARGES_PER_REQUEST`; the server takes 500), acknowledged by `chargesStored`. A server that didn't
  acknowledge the nudges isn't sent these. A charge goes once it lasted 30 min; repeats are the server's
  `(user, device, start)`, skipped and counted as stored. See *Parked at night*.
- **Health's three routes** (`tracker/android/health/today` with an `ETag`, `…/dose`, `…/check-in`; server health 4) have their own
  queue and answer rules (*Health*). In a dose, a missing `slotId` ("you pick") and a written `null` ("another dose") differ. Instants
  there may have milliseconds or not. Pinned by `healthToday`, `healthDoseRequest`, `healthDoseLogged`, `healthDoseAlready`,
  `healthCheckInRequest` and `healthCheckedIn` in the sample below (`HealthWireTest`).
- **The sync, rules, ignore, mapping, `/now`, capture, budget, "Phone away" card and receipt answers** (`activities`, `activityCreated`, `problem`, `distraction`,
  `appCategoryLink`, `now`, `captured`, `budgets`, `budgetClaimed`, `instead`, `receiptKnown`, `receiptScanned`), **and the requests the phone writes** (`syncRequest`, `ignoreRequest`,
  `startBlockRequest`, `skipBlockRequest`, `captureRequest`, `budgetClaimRequest`, `insteadRequest`, `receiptKnownRequest`, `receiptScanRequest`, which `WireSampleTest` must write exactly), **are pinned by `app/src/test/resources/AndroidTrackerWire.samples.json`**, a
  byte-for-byte copy of the server's `AdhdTimeOrganizer.Tracking/application/dto/response/android/` file.
  `WireSampleTest` reads it through the DTOs; the server's `AndroidTrackerWireSampleTests` checks its live routes
  against it and that this copy is identical (it finds the copy by name anywhere in this checkout — keep exactly one).
  A renamed field reads as a default and nothing complains: change the file there, copy it here, follow it in the DTOs.
