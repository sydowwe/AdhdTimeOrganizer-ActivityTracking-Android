# Evening review, mapped apps and ignored apps

Moved out of `CLAUDE.md`, whose index says which file holds a section named here in quotes or italics.

## Evening review of unmapped time
- **The server decides what is unmapped and worth asking** (`GET /tracker/android/unmapped`: today on
  the user's clock, resolved by `AndroidMappingRuleSet`; a package needs ≥ 5 min, at most 5, and under 15 min in all
  `apps` is empty). The phone repeats none of it — empty means say nothing. Mapping stays server-only: the phone
  sends a **package name and an activity** (`POST …/rules`, `{packageName, activityId, backfillDays}`) and the
  server builds the exact-package rule, so a phone token can never author a matcher.
- **The one activity picker** (`ActivityPicker`, the card's "Choose activity" and every picker on "Mapped apps"):
  `GET tracker/android/activities` (activities, roles, categories, the "Phone app" role id, the app-category links) is
  read once per screen. An app whose own category (`ApplicationInfo.category`; Digital Wellbeing's can't be read) is
  linked opens filtered to that role / category, with "Show all". "+ New activity" (`POST tracker/android/activities`,
  optionally mapping the package in the same call) takes an **existing** role ("Phone app" by default — the server
  makes it on the first create if it's missing) and an optional existing category: the phone never makes roles or
  categories. A name an active activity has → "use it?"; an archived one's → "restore it on the web" (the phone never
  un-archives).
- **Snooze** ("ask again in a week") is the phone's alone (`SnoozeState` in `ReviewPreferences`): the active ones go as
  `unmapped?exclude=` from the screen *and* the runner, so a snoozed app is out of the list and of the 15-minute
  threshold. Mapping or ignoring an app clears its snooze.
- **Ignore is the one ignore** (*Ignored apps* below): the card asks first, in the same line the "Ignored apps" screen
  uses, then goes through `IgnoreSync.ignore` — the phone stops recording the app at once and the server is asked by
  `PUT ignored`. The route's `isIgnored` is not used any more. Offline, the card says it is ignored on the phone and
  the server hears with the next sync.
- **Mapping pays off tonight.** The rule create also attributes the package's sessions already stored today to the
  activity (the sync only attributes sessions it newly stores), and `attributedSeconds` is what the card reports.
  "Also add this week's time" (off by default; a box on the card, in "+ New activity", and in "Add app"'s confirm)
  sends `backfillDays = 6`, the server's `AndroidRuleBackfill.MaxDays`: today and the six days before, only sessions
  no earlier rule resolved.

## Mapped apps
- **`MappedAppsActivity`**, from the status screen beside "Review now": one row per **activity** rule of `GET rules`
  (ignored apps are the "Ignored apps" screen's), by label; icon and label from `PackageManager`, else the server's
  last label. Each row: the activity (· category, · archived) and its effective distraction flag, the server's.
- **Change** re-points the rule (`PATCH rules/{id}`), **Unlink** switches it off (`DELETE rules/{id}`; the app comes
  back in the evening review). Both apply from now on and say so: **time already in History stays where it is** —
  History rows carry no source, so there is nothing to move.
- **Distraction** sets the *activity's* own flag (`PATCH activities/{id}/distraction`: follow / yes / no). When
  other apps map to the same activity, it says so first ("also applies to Reddit, Instagram and 2 more"). Category
  flags stay a web job.
- **Add app**: the week's apps (as the "Ignored apps" screen lists them) minus the mapped, the ignored, the home apps
  and this app → the picker → "Map X to Y?" with the backfill box → `POST rules`.
- **App categories** edits the links (`PUT app-category-links/{appCategory}`; both "any" deletes one). A link only
  filters the picker and fills a new activity's defaults; it never attributes anything.
- A `404` body's `reason` tells `ruleGone` (another device unlinked or ignored it: reload) from `activityGone`; a
  `409`'s tells `nameTaken` / `nameArchived` / `alreadyMapped` (`MappingOutcome`). Every answer reloads the rules.
- **When it runs:** from `UsageSyncWorker`, right after `SyncEngine.run`, so the sessions it asks about were just
  sent. It is due on the first run at or after the **server's evening-shutdown moment** (`GET tracker/evening-shutdown-moment`:
  bed time less the user's offset), for 3 h after; later than that the evening is skipped, not asked about at 2 a.m.
  The moment is heard again once it has been used or is 6 h old; reviews are at least 12 h apart
  (`EveningReviewDecider`). There is no alarm, so it lands up to ~15 min late.
- **A review is stamped only once the server has answered** — "nothing worth asking" included — so a failed call
  does not use the evening up; the next run tries again inside the window. A 404 (a server from before the routes)
  counts as answered. The run never throws into the sync.
- **Its own channel** (`evening_review`) and id; off with the switch on the status screen or by muting the channel.
  It needs `POST_NOTIFICATIONS` like every poster, and does nothing (state untouched) without it.
- The cards never log or keep package or activity names beyond the screen; the pick list is fetched on first use and
  dropped when the server says an activity is gone (404).

## Ignored apps
- **One kind of ignore** (decided 2026-10-22): the server's ordinary exact-package ignore rule. There is no phone-only
  ignore. Since 26a the server neither stores an ignored package's sessions (the sync's `ignored` count) nor keeps the
  ones it had (`PUT` purges them) — that is the failsafe, and what makes an ignore survive a reinstall. The phone's
  part is not to upload them at all.
- **The phone holds exact package names from the server, never a matcher.** `GET tracker/android/rules` is every
  active rule (`{packageName, appLabel, target: ignored | activity, targetName, ruleId, activityId, …}`); the ignored
  set is the `ignored` ones. Since prompt 27 an android rule has no role / category target. A cache written before it
  has no `ruleId` and reads as `0`; such a row isn't offered on "Mapped apps" until the next fetch replaces it. Cached with its `ETag` in prefs (`IgnoreStore`, not Room: two small blobs), refreshed at the
  start of every `SyncEngine.run` while signed in, before the usage log is read; a `304` keeps it.
- **What the phone drops** (`IgnoreState.ignored`): `server ignored ∪ pending ignores − pending stops`. A pending op
  is `(package, IGNORE | UNIGNORE, sinceMs)`. It clears when its call succeeds (the cached rules are patched at once,
  and the `ETag` dropped, so the package doesn't fall out of the set until the next fetch) or when a fetched list
  agrees. **A pending ignore older than 7 days stops counting** — the phone uploads the app again — and so does any op
  the server refused (400 / 422); both stay listed as "couldn't save" until retried or a fetch agrees. A failed call
  must not leave the phone dropping, forever, an app the server never heard about. A stop never expires: it already
  records the app.
- **The drop point** is `UsageStatsCollector.collect` → `BuildResult.forOutbox(home, ignored)`, after the build, like
  the home apps. **Rows queued before the phone knew** are deleted from the outbox: on every run before sending
  (`OutboxPurge` over `unsentPackages`, then `deleteUnsentOf`) and at once when the user ignores. Sent rows and the
  cursor need nothing.
- **Pending ops are sent by the sync run**, after the rules refresh. `IgnoreCallOutcome`: 2xx confirmed, 400 / 422
  rejected, 401 stops the loop (the normal auth path), **everything else keeps the op** — offline, 5xx, 429, the 409
  race on the server's unique index, and a 404 (a proxy, or a server from before 26a: deploy the server first). An
  ignore from the screen or the review also tries the call at once.
- **The "Ignored apps" screen** (`IgnoredAppsActivity`, from the status screen's card): the apps with ≥ 1 min in
  front in the last 7 days (`queryAndAggregateUsageStats`) and a launcher entry, minus home apps and this app,
  busiest first, top 30 then "Show all"; below them every ignored or pending app not in that list (unused lately or
  uninstalled, with the server's label), so every ignore can be undone. Each row: icon, label, time this week, what
  the rules make of it ("Mapped to Thesis", "Ignored", pending, couldn't save) and **Ignore** / **Stop ignoring**. No
  installed-app list is uploaded. Both ask first in one line (`IgnoreDialogs`); an ignore of a mapped app says the
  mapping stops.
- **An account switch clears the rules and the pending ops** with the outbox (`SyncEngine.onSignedIn`).
- **No `QUERY_ALL_PACKAGES`** (since 26c). Play restricts it to apps whose core purpose needs every package, and
  nothing here does: the manifest's `<queries>` for `MAIN`/`LAUNCHER` and `MAIN`/`HOME` make every app with a launcher
  entry and every home app visible, which is all the labels, icons, the screen and the home drop need. **The cost:**
  an app with no launcher entry (a separate in-call screen, a system dialog) is invisible, so its sessions go out with
  the package name as their label, and the screen never offers it (the evening review still can).
