# Layout: the full file map

Moved out of `CLAUDE.md`, whose index says which file holds a section named here in quotes or italics.

## Layout

Under `app/src/main/java/com/timeorganizer/usagetracker/`:

| Path | What lives there |
|---|---|
| `usagestats/SessionBuilder.kt` | **Pure.** Events → sessions; where the next read starts (`resumeFromMs`) |
| `usagestats/UsageStatsCollector.kt` | Reads the usage log for a window, maps event types, resolves app labels |
| `usagestats/Pickups.kt` | **Pure.** Events → pickups (screen on or unlock → screen off / keyguard), each unlocked or not. The loop check reads it, and so does `PickupCounter` |
| `usagestats/PickupCounter.kt` | **Pure.** The sync's pickups (prompt 14): the settled ones, where the next read starts (the earliest pickup still going), the no-lock-screen rule |
| `usagestats/DerailmentLinker.kt` | **Pure.** The notifications that interrupted and the derailments they started (prompt 15): `NOTIFIED` events joined to the sittings, where the next read starts |
| `sync/SyncLimits.kt` | **Pure.** The server's per-session rules, applied before a session is queued |
| `sync/SyncWire.kt` | **Pure.** The wire instant, the extras request (pickups and loops, prompt 14; interruptions and derailments, 15), whether an answer acknowledged each kind |
| `sync/BatchSender.kt` | **Pure.** Batching, `ResponseClassifier` (status → sent / wait / auth / rejected), bisecting a refused batch |
| `sync/SyncEngine.kt` | One run: usage log → outbox → server. Process-wide mutex. Writes the `SyncReport` the screen shows |
| `data/local/outbox/Outbox.kt` | Room: `pending_session` (the outbox), `pending_pickup` (prompt 14), `pending_interruption` / `pending_derailment` (15) and `sync_cursor` (all three cursors), committed together; `pause_range` (17) |
| `data/local/AuthPreferences.kt` | Token pair, Keystore-encrypted, `commit()`; why the last session ended |
| `data/local/SyncPreferences.kt` | Device id, the account the outbox belongs to, the last `SyncReport` |
| `auth/RefreshPolicy.kt` | **Pure.** When a refresh saves, retries, keeps the tokens, or signs out |
| `auth/TokenRefresher.kt` | The refresh call (raw OkHttp, so it knows whether a failed request was written) |
| `auth/KeystoreCipher.kt`, `auth/JwtSubject.kt` | AES-GCM with a Keystore key; reading `sub` to notice an account switch |
| `data/api/` | Retrofit services, `RetrofitClient` (version + auth interceptors, authenticator), wire DTOs; **pure** `ClientVersion` (the `X-Client-Version` header, the status screen's host) |
| `notify/Notifications.kt` | Channels, the permission check every poster makes, notification ids |
| `notify/SyncBlockedDecider.kt` | **Pure.** A run's facts + what was shown → post / clear / nothing |
| `notify/SyncBlockedNotifier.kt` | Runs the decider after every `SyncEngine.run`, builds the notification, keeps its state |
| `notify/PhoneSilence.kt` | The phone's own reasons for a nudge to keep quiet: a call (or ringing), the user's own Do Not Disturb — not the app's focus mode (every nudge); car mode (`driving`, the drift nudge only) |
| `notify/DndRules.kt` | **Pure.** Whether Do Not Disturb holds the nudges: the user's does, the app's own focus mode doesn't, anything stricter than it is the user's (prompt 30) |
| `notify/NudgeGap.kt` | Nudges of different kinds keep 10 min apart: when each family last posted (prefs) and **pure** `heldUntil` |
| `watch/ForegroundTracker.kt`, `watch/WatchReasons.kt` | **Pure.** Events → "came to the front / left" on top of `SessionBuilder`; who asked to watch until when |
| `watch/ForegroundWatcher.kt` | The API features use: `watch(reason, until)` / `stop(reason)`, listeners, `inFront` |
| `watch/ForegroundWatchService.kt` | The `specialUse` foreground service that polls the usage log while a reason is active |
| `watch/WatchNotificationText.kt`, `watch/CountdownBlocks.kt`, `watch/CountdownChip.kt` | **Pure** / kept / setting. What the watcher's notification says: the block covering now and its countdown, when to post after a swipe (prompt 32); the blocks it counts down, kept after each sync; the opt-in status-bar chip (Android 16) |
| `review/EveningReviewDecider.kt`, `review/ReviewText.kt`, `review/RuleOutcome.kt` | **Pure.** When the evening review is due and when the moment is heard again; durations, the app line, the server's instants; a rule-create status → what the screen does |
| `review/EveningReviewRunner.kt`, `review/EveningReviewNotifier.kt`, `review/ReviewPreferences.kt` | The review after each sync run: hear the moment, ask `unmapped`, post the question; its switch and state |
| `review/ReviewActivity.kt`, `review/SnoozeState.kt` | The review screen: one card per unmapped app — map to the suggestion, choose an activity, ignore, snooze, skip; **pure** snooze expiry |
| `mapping/MappingRules.kt`, `mapping/MappingOutcome.kt`, `mapping/MappedAppsList.kt` | **Pure.** App categories, the "+ New activity" rules (name check, defaults, the three-way flag), the picker's filter; a mapping call's answer → what the screen does; the "Mapped apps" rows and "Add app"'s list |
| `mapping/MappingCalls.kt`, `mapping/MappingDialogs.kt` | The calls and the problem body; the one `ActivityPicker`, `NewActivityDialog`, `AppCategoryLinksDialog`, `BackfillConfirm` |
| `mapping/MappedAppsActivity.kt` | "Mapped apps": change / unlink / distraction per mapping, "Add app", "App categories" |
| `now/NowFacts.kt` | **Pure.** `GET tracker/android/now` as the nudges read it: silence, the blocks covering now (with their activity) and the next, the desk's last minute, idle, its busiest named work; `suggested`, the to-dos to show |
| `now/NextActions.kt` | **Pure.** "Do this next" (prompt 43): `/now`'s up to three to-dos, what each needs to be read at all, the effort and reason tokens the phone knows, where a tap goes |
| `now/NowClient.kt` | The one `/now` reader: in-memory answer reused 30 s, then `If-None-Match` → `304` |
| `now/KeptDistractions.kt` | `/now`'s distraction packages kept in prefs for a restart offline; shared by the chime and the drift nudge |
| `drift/DriftPolicy.kt` | **Pure.** The drift nudge: the distraction apps' time in front inside a block (30 s grace, a minute's gap pauses it) → nudge / hold / withdraw; the buttons; how long to watch; sittings from the log |
| `drift/DriftMonitor.kt`, `drift/DriftNotifier.kt`, `drift/DriftActionReceiver.kt`, `drift/DriftActionActivity.kt`, `drift/DriftPreferences.kt` | Runs the policy (a distraction app to the front, a look-again, after each sync, a button), arms the watcher through blocks, posts the nudge; "5 more minutes" and the swipe (receiver), "Back to it" and "Switch plan" (an unseen activity, so it may open the home screen or the browser); its switch and state |
| `breaks/BreakPolicy.kt` | **Pure.** Breaks that don't end: `/now` + phone use from the log + silence + state → start / nudge / end (and a break started on the desktop, desktop prompt 10); the buttons; how long to watch; `PhoneUse` from usage events |
| `breaks/BreakMonitor.kt`, `breaks/BreakNotifier.kt`, `breaks/BreakActionReceiver.kt`, `breaks/BreakPreferences.kt` | Runs the policy (after each sync, on a pickup, on a button, when it asks to look again), arms the watcher, posts the nudge; its switch, length and state |
| `chime/ChimeSchedule.kt`, `chime/ChimeApps.kt` | **Pure.** The time chime: the chosen apps' sittings from the log → the stretch (gaps ≤ 3 min paused, longer ones start over) → chime now / when the next falls due; which apps are chosen (distraction flags + ticks − unticks) and the screen's rows |
| `chime/ChimeMonitor.kt`, `chime/ChimeNotifier.kt`, `chime/ChimePreferences.kt`, `chime/ChimeAppsActivity.kt` | Runs the schedule (a chosen app to the front, the next chime due, after each sync), keeps the watcher on while the chime is, posts the chime; its switch, interval, choices, the kept distraction list and state; the "Time chime" screen |
| `loops/LoopDetector.kt`, `loops/LoopPolicy.kt`, `loops/LoopApps.kt` | **Pure.** The loop check: pickups + sittings → a rule holding now (6 unlocks in 10 min, or 6 apps hopped in 5 min); the loop's state from look to look, the buttons, the away timer, "Not today"; the "Apps that don't count" rows |
| `loops/LoopMonitor.kt`, `loops/LoopNotifier.kt`, `loops/LoopActionReceiver.kt`, `loops/LoopPreferences.kt`, `loops/LoopStore.kt`, `loops/LoopAppsActivity.kt` | Runs the check (any app to the front, after each sync, a button, the timer's alarm), keeps the watcher on while it is, posts the check-in and "Phone away … is up"; its switch, timer length, apps that don't count and state; the loops kept on the phone (`loops.db`); the "Apps that don't count" screen |
| `budget/BudgetTracker.kt` | **Pure.** Daily limits: the server's figures (`BudgetFacts`) + the budgeted apps' sittings from the log → the estimate, the stage due (80 % / the limit), holds, when the next crossing comes, whether to watch; `ClaimOutcome` (a claim's answer → post or stay quiet) |
| `budget/BudgetMonitor.kt`, `budget/BudgetNotifier.kt`, `budget/BudgetPreferences.kt` | Runs the tracker (a budgeted app to the front, the next crossing, after each sync), claims each stage before posting it, sends claims made offline before the next sync, keeps the watcher on while a limit is unreached; the switch, the figures, the settled stages, the unsent claims |
| `nudge/NudgeOutcome.kt`, `nudge/NudgeRows.kt` | **Pure.** Nudge outcomes (prompt 29): the kinds, answers and results with their wire names; drift / chime "left" over each kind's own gap, a limit's minutes to midnight, a loop's unlocks after, the ramp's started / skipped / neither; when a row is a repeat, ready, or let go |
| `nudge/NudgeLog.kt`, `nudge/NudgeStore.kt` | Where every nudge records its post, answer and take-down (never throws), and the sync settles what followed before it sends; the rows in `nudges.db` |
| `charge/ChargeLog.kt` | **Pure.** The phone on the charger (prompt 37): a charge's start, its 30-min minimum, the 1-h gap, the pause, what is sent and kept |
| `charge/ChargeMonitor.kt` | Its Android side: the battery's sticky `EXTRA_PLUGGED` at each sync, the charging-constrained `ChargeWorker` armed off the charger, the state in `charges` prefs |
| `capture/CaptureRules.kt` | **Pure.** Quick capture: a typed line or a share → the thought (title + link for a browser share, cut to the server's limit); a dictation joined after the field's text; an answer's status → sent / refused / wait / auth |
| `capture/VoiceRules.kt` | **Pure.** Voice capture (prompt 44): the language it listens for (chosen / the phone's / Slovak); the speech window's result → heard / nothing / cancelled |
| `capture/CaptureStore.kt`, `capture/CaptureSender.kt` | The queue (`capture.db`, captures and stop notes) and its sender: stored first, sent by a network-bound job and after every sync; a row leaves only when the server has it |
| `capture/StopNoteRules.kt` | **Pure.** "Where I stopped" (prompt 33): a typed line → one line of ≤ 200; shown cut at a word to 60; an answer (204 / 400 / 404 `noBlock` / bare 404) → sent / refused for good / wait |
| `blockend/BlockEndPolicy.kt` | **Pure.** The block-end heads-up (prompt 33): `/now` + the phone's mapped apps + silence → warn 5 min before the end of a block the user is in / hold / leave it to the desk / withdraw; which block the ramp is told about |
| `blockend/BlockEndMonitor.kt`, `blockend/BlockEndNotifier.kt`, `blockend/BlockEndActionReceiver.kt`, `blockend/BlockEndPreferences.kt` | Runs the policy (its alarm at `end − 5`, a look-again, after each sync, a button), posts the heads-up with OK and the inline "Note where I stopped", announces the next block to the ramp; its switch, block filter and state |
| `focus/FocusModePolicy.kt` | **Pure.** The focus mode (prompt 30): the blocks (kept for offline) + the filter + the access + what Android says the mode is → on / off / leave it, the user's turn-off ending it for a block, the next wake |
| `focus/FocusModeController.kt`, `focus/FocusModeMonitor.kt`, `focus/FocusModeReceiver.kt`, `focus/FocusPreferences.kt` | Owns the app's `AutomaticZenRule` (made, set, removed; its policy and grey screen); runs the policy (its alarm, Android's mode / access broadcasts, after each sync, the card, the ramp's Not this one); its switch, filter, grey screen, the mode's id and state |
| `capture/CaptureActivity.kt`, `capture/CaptureTileService.kt`, `capture/VoiceCaptureTileService.kt`, `capture/CapturePreferences.kt` | The one-field dialog (tiles, launcher shortcuts) with its mic, which opens Android's speech window, and the share target "Save to Inbox"; the "Capture" and "Speak a thought" Quick Settings tiles; the kept speech language |
| `receipt/ReceiptCode.kt`, `receipt/ScanFlow.kt`, `receipt/ScanText.kt` | **Pure.** The receipt scanner (finance RI05): a QR's text → online / offline code or nothing, eKasa's lookup body (`dd.MM.yyyy HH:mm:ss`, the total a JSON number); one scan's order (`known` → eKasa once → `scan`) and its outcomes; eKasa's "not yet" windows; the result's line |
| `receipt/EkasaClient.kt`, `receipt/ReceiptCalls.kt` | eKasa's lookup on **its own OkHttp client** (never `RetrofitClient`'s: no bearer token to the tax office); the two server calls and **pure** `ReceiptWire` |
| `receipt/ScanReceiptActivity.kt`, `receipt/ScanReceiptTileService.kt` | Google's code scanner (Play services draws it, no camera permission), then one dialog: shop · total with **Open** (the web's receipt page) or why nothing was saved; the "Scan receipt" Quick Settings tile (and a launcher shortcut) |
| `health/HealthDay.kt`, `health/HealthPlan.kt`, `health/KeptHealth.kt`, `health/HealthSendRules.kt`, `health/MorningQuestion.kt`, `health/MedsPicker.kt` | **Pure.** Health on the phone (*Health*): the day that turns at 04:00; what the tile and the widget say and what a tap means; what is kept (no names); an answer's status → sent / refused / wait; when the energy question comes; the picker's rows |
| `health/HealthClient.kt`, `health/HealthStore.kt`, `health/HealthSender.kt`, `health/HealthPreferences.kt`, `health/HealthMonitor.kt` | Reads Today; the queue (`health.db`) and its sender (also **pure** `HealthWire`); what is kept; the after-sync step, redraws and resets |
| `health/MedsTileService.kt`, `health/EnergyTileService.kt`, `health/MedsActivity.kt`, `health/CheckInActivity.kt`, `health/EnergyQuestion.kt`, `health/HealthActionReceiver.kt` | The two Quick Settings tiles; the picker and "Log another?"; the 1–5 check-in; the morning question and the five buttons it shares with the widget |
| `pause/PauseClipper.kt`, `pause/PausePolicy.kt` | **Pure.** Pause tracking (prompt 17): what a pause takes out of a read (sessions clipped, the rest dropped, no cursor moved), the daily limits' sittings without it; where each length ends, the morning, when the notification shows, when a paused phone sends an empty sync |
| `pause/Pauses.kt`, `pause/PauseNotifier.kt`, `pause/PauseActionReceiver.kt`, `pause/PausePreferences.kt` | The pauses in `outbox.db` (start, Resume, the morning from `/now`); "Tracking paused until …" with **Resume**; the kept morning, the notification's state, the last heartbeat |
| `pause/PauseTileService.kt`, `pause/PauseChoiceActivity.kt`, `pause/PauseDialog.kt` | The "Pause tracking" Quick Settings tile; the translucent screen its tap opens; the four lengths, shared with the status card |
| `today/TodaySummary.kt`, `today/WidgetPlan.kt` | **Pure.** This phone's time today from the usage log (day bounds in the device's zone, the total, the top apps); what the widget keeps from `/now`, what its line says, when it goes stale |
| `today/TodayWidget.kt`, `today/TodayWidgetProvider.kt`, `today/TodayPreferences.kt` | Draws the "Phone today" widget (after a sync, on a pause, on its alarm); the system's and the alarm's entry point; the kept planner blocks and the kept to-do |
| `today/NextActionsCard.kt` | The status screen's "Do this next" card (prompt 43): its rows, their words, the tap |
| `today/TotalsComparison.kt` | **Pure.** Ours against Android's own figures (prompt 20): which daily bucket is Android's day (`AndroidDay`), the rows, why a row may differ (`RowNote`), which gaps are flagged |
| `today/TotalsReader.kt`, `today/TotalsCompareActivity.kt` | Reads both sides over the same stretch; the "Counted vs Android" screen, the status screen's "Today" line, the Digital Wellbeing shortcut (`WellbeingShortcut`) |
| `ignore/IgnoredPackages.kt`, `ignore/IgnoredAppsList.kt` | **Pure.** `IgnoreState`: the server's rules + pending ignores → what the phone drops, every transition, the 7-day expiry; `IgnoreCallOutcome`; `OutboxPurge`; the screen's rows |
| `ignore/IgnoreStore.kt`, `ignore/IgnoreSync.kt` | The rules cache (body + ETag) and pending ops in prefs; `GET rules`, `PUT` / `DELETE ignored`, the outbox purge on an ignore |
| `ignore/IgnoredAppsActivity.kt`, `ignore/IgnoreDialogs.kt` | The "Ignored apps" screen (the week's apps + every ignored one, Ignore / Stop ignoring); the one-line confirmations it shares with the review |
| `push/PushMessage.kt`, `push/PushRegistrationPolicy.kt` | **Pure.** Push from the server (prompt 22): FCM's data fields → the message (id, kind, words, buttons), its channel by kind (`ServerChannel`), where a tap goes; when to register with the server |
| `push/PushSetup.kt`, `push/PushRegistrar.kt`, `push/PushMessagingService.kt`, `push/PushNotifier.kt`, `push/PushActionReceiver.kt` | Firebase started by hand from `BuildConfig.FIREBASE_*`; `PUT` / `DELETE tracker/android/push-device` (a network-bound job; unregister on sign-out); FCM's entry point (dropped while signed out); the notification; its buttons → `tracker/android/notifications/{id}/action/{action}` |
| `diag/DiagRing.kt`, `diag/Decisions.kt`, `diag/DiagnosticsReport.kt` | **Pure.** The decision log (prompt 24): a ring of codes that keeps out anything but a lowercase code, the last 20 sync reports, their line format; the codes every recorder uses; the export's text |
| `diag/UsageLogReach.kt` | How far back the usage log reaches (prompt 24 item 5): day windows probed oldest first, **pure** `windows` / `oldest` |
| `diag/DiagLog.kt`, `diag/DiagnosticsReader.kt`, `diag/DiagnosticsActivity.kt` | Where the log and the reports are kept (`diagnostics` prefs); gathering the export's facts; the "Diagnostics" screen and **Copy diagnostics** |
| `util/InstalledApps.kt` | Labels, icons, launcher entries and the home apps from `PackageManager`, within what `<queries>` makes visible |
| `util/Tiles.kt` | `openAndCollapse`: what the tiles do with a tap, with API 34's `PendingIntent` branch |
| `util/WebAppLink.kt` | **Pure.** A path the server sent → a page of the web app, or nothing: never another site. The one rule for it (a push's tap, a suggestion's `link`) |
| `worker/UsageSyncWorker.kt`, `TimeOrganizerApp.kt` | WorkManager entry point; periodic + "Sync Now" scheduling, the sync on leaving the app |
| `LoginActivity.kt`, `MainActivity.kt` | Password or Google sign-in, then 2FA; status screen (red banner while usage access is off, amber while setup is unfinished) |
| `auth/GoogleSignIn.kt` | Credential Manager's "Sign in with Google" → the ID token the server verifies |
| `SettingsActivity.kt` | The set-once things: usage access, battery-optimization exemption, app hibernation, notification permission — a check and "Manage" (the system page; an app can't revoke these itself) once granted. Opens by itself on first run |
| `util/HibernationState.kt`, `util/AppHibernation.kt` | **Pure** `HibernationState` (prompt 24): `getUnusedAppRestrictionsStatus` → restricted / exempt / no such feature / unreadable; reading it off the main thread and opening "Pause app activity if unused" |
| `util/OemBackground.kt`, `util/OemBackgroundSettings.kt` | **Pure** `OemVendor` (prompt 24): `Build.MANUFACTURER` → Xiaomi / Samsung / Huawei / OnePlus / OPPO (and their sub-brands) and each one's known background-limit screens; the settings card's words and opening the first screen that resolves, else App info |

`app/schemas/` holds Room's exported schemas, one folder per database (`outbox.db`, `loops.db` since prompt 12, `capture.db` since 18, `nudges.db` since 29, `health.db` since server health 4P). Commit
them with any entity change and write a real migration (its SQL copied from the exported `createSql`, as prompt 14's
`MIGRATION_1_2` in `outbox.db` and `loops.db`, 15's `MIGRATION_2_3` and 17's `MIGRATION_3_4` in `outbox.db` are). No test runs a migration: the JVM tests can't open Room, and there are
no instrumented tests. **The first build of a new `@Database`** — or of a new schema version — can fail
`kspReleaseKotlin` with `JsonDecodingException: Expected start of the object '{', but had 'EOF'`: the debug and release KSP
tasks race to write its new schema file. The file is fine once one of them has; run the build again.
