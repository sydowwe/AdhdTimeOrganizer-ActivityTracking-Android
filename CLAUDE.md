# AdhdTimeOrganizer — Android usage tracker

Reads the phone's usage-event log (`UsageStatsManager`), builds per-app sessions, and sends them to the
AdhdTimeOrganizer server (`POST /api/tracker/android/sync`) every 15 minutes from WorkManager.
Kotlin, Views (no Compose), Retrofit + OkHttp + Gson, Room, no DI container. minSdk 29, target 35.

The server is `../../RiderProjects/AdhdTimeOrganizer` (Tracking slice: `AdhdTimeOrganizer.Tracking/`, start
with its `docs/summary.md`). The desktop tracker is the sibling `../../RiderProjects/AdhdTimeOrganizer.ActivityTracking.Desktop`
— same server, same rules, read its `CLAUDE.md` for the shared ones. Ideas for what to build next are in
[docs/ideas.md](docs/ideas.md); the follow-up work is planned as clean-context prompts in
`../../RiderProjects/AdhdTimeOrganizer/review/androidTrackerPrompts/` (start with its `00-README.md`).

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
| `capture/CaptureRules.kt` | **Pure.** Quick capture: a typed line or a share → the thought (title + link for a browser share, cut to the server's limit); an answer's status → sent / refused / wait / auth |
| `capture/CaptureStore.kt`, `capture/CaptureSender.kt` | The queue (`capture.db`, captures and stop notes) and its sender: stored first, sent by a network-bound job and after every sync; a row leaves only when the server has it |
| `capture/StopNoteRules.kt` | **Pure.** "Where I stopped" (prompt 33): a typed line → one line of ≤ 200; shown cut at a word to 60; an answer (204 / 400 / 404 `noBlock` / bare 404) → sent / refused for good / wait |
| `blockend/BlockEndPolicy.kt` | **Pure.** The block-end heads-up (prompt 33): `/now` + the phone's mapped apps + silence → warn 5 min before the end of a block the user is in / hold / leave it to the desk / withdraw; which block the ramp is told about |
| `blockend/BlockEndMonitor.kt`, `blockend/BlockEndNotifier.kt`, `blockend/BlockEndActionReceiver.kt`, `blockend/BlockEndPreferences.kt` | Runs the policy (its alarm at `end − 5`, a look-again, after each sync, a button), posts the heads-up with OK and the inline "Note where I stopped", announces the next block to the ramp; its switch, block filter and state |
| `focus/FocusModePolicy.kt` | **Pure.** The focus mode (prompt 30): the blocks (kept for offline) + the filter + the access + what Android says the mode is → on / off / leave it, the user's turn-off ending it for a block, the next wake |
| `focus/FocusModeController.kt`, `focus/FocusModeMonitor.kt`, `focus/FocusModeReceiver.kt`, `focus/FocusPreferences.kt` | Owns the app's `AutomaticZenRule` (made, set, removed; its policy and grey screen); runs the policy (its alarm, Android's mode / access broadcasts, after each sync, the card, the ramp's Not this one); its switch, filter, grey screen, the mode's id and state |
| `capture/CaptureActivity.kt`, `capture/CaptureTileService.kt` | The one-field dialog (tile, launcher shortcut) and the share target "Save to Inbox"; the "Capture" Quick Settings tile |
| `receipt/ReceiptCode.kt`, `receipt/ScanFlow.kt`, `receipt/ScanText.kt` | **Pure.** The receipt scanner (finance RI05): a QR's text → online / offline code or nothing, eKasa's lookup body (`dd.MM.yyyy HH:mm:ss`, the total a JSON number); one scan's order (`known` → eKasa once → `scan`) and its outcomes; eKasa's "not yet" windows; the result's line |
| `receipt/EkasaClient.kt`, `receipt/ReceiptCalls.kt` | eKasa's lookup on **its own OkHttp client** (never `RetrofitClient`'s: no bearer token to the tax office); the two server calls and **pure** `ReceiptWire` |
| `receipt/ScanReceiptActivity.kt`, `receipt/ScanReceiptTileService.kt` | Google's code scanner (Play services draws it, no camera permission), then one dialog: shop · total with **Open** (the web's receipt page) or why nothing was saved; the "Scan receipt" Quick Settings tile (and a launcher shortcut) |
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
| `util/Tiles.kt` | `openAndCollapse`: what both tiles do with a tap, with API 34's `PendingIntent` branch |
| `util/WebAppLink.kt` | **Pure.** A path the server sent → a page of the web app, or nothing: never another site. The one rule for it (a push's tap, a suggestion's `link`) |
| `worker/UsageSyncWorker.kt`, `TimeOrganizerApp.kt` | WorkManager entry point; periodic + "Sync Now" scheduling, the sync on leaving the app |
| `LoginActivity.kt`, `MainActivity.kt` | Password or Google sign-in, then 2FA; status screen (red banner while usage access is off, amber while setup is unfinished) |
| `auth/GoogleSignIn.kt` | Credential Manager's "Sign in with Google" → the ID token the server verifies |
| `SettingsActivity.kt` | The set-once things: usage access, battery-optimization exemption, app hibernation, notification permission — a check and "Manage" (the system page; an app can't revoke these itself) once granted. Opens by itself on first run |
| `util/HibernationState.kt`, `util/AppHibernation.kt` | **Pure** `HibernationState` (prompt 24): `getUnusedAppRestrictionsStatus` → restricted / exempt / no such feature / unreadable; reading it off the main thread and opening "Pause app activity if unused" |
| `util/OemBackground.kt`, `util/OemBackgroundSettings.kt` | **Pure** `OemVendor` (prompt 24): `Build.MANUFACTURER` → Xiaomi / Samsung / Huawei / OnePlus / OPPO (and their sub-brands) and each one's known background-limit screens; the settings card's words and opening the first screen that resolves, else App info |

`app/schemas/` holds Room's exported schemas, one folder per database (`outbox.db`, `loops.db` since prompt 12, `capture.db` since 18, `nudges.db` since 29). Commit
them with any entity change and write a real migration (its SQL copied from the exported `createSql`, as prompt 14's
`MIGRATION_1_2` in `outbox.db` and `loops.db`, 15's `MIGRATION_2_3` and 17's `MIGRATION_3_4` in `outbox.db` are). No test runs a migration: the JVM tests can't open Room, and there are
no instrumented tests. **The first build of a new `@Database`** — or of a new schema version — can fail
`kspReleaseKotlin` with `JsonDecodingException: Expected start of the object '{', but had 'EOF'`: the debug and release KSP
tasks race to write its new schema file. The file is fine once one of them has; run the build again.

## Building and testing

```powershell
.\gradlew.bat testDebugUnitTest            # JVM tests of the pure classes
.\gradlew.bat assembleDebug                # debug APK
.\gradlew.bat assembleRelease              # R8-minified; catches missing keep rules
.\gradlew.bat testDebugUnitTest assembleDebug assembleRelease   # all three
```

- Results: `app/build/test-results/testDebugUnitTest/*.xml`. Gradle prints nothing per test.
- **Don't install on the user's phone or start an emulator without asking** — unless they just asked for it
  (`/test-release` or `scripts/test-release.ps1` is that ask). The phone runs their real tracker; a debug build
  signs with a different key, so installing it over a release build fails, and uninstalling to make room loses
  the outbox.
- AGP 9 runs Kotlin built in (no `kotlin-android` plugin). KSP must be one that registers its output through
  the Android source sets — 2.3.12 is; 2.3.1 failed with "Using kotlin.sourceSets DSL … is not allowed".
- **Which servers a build talks to is its build type** (decision 25-1): **debug = the test environment, release =
  production**, set by one `environment(serverRoot, webAppRoot, googleServerClientId)` call per build type in
  `app/build.gradle.kts`. It writes `BuildConfig.SERVER_ROOT` / `WEB_APP_ROOT` / `GOOGLE_SERVER_CLIENT_ID` (read through
  `Constants`; `API_BASE_URL` and `HEALTH_URL` are derived) and generates the manifest's `asset_statements` string from
  the web app's root, so the four can't drift apart. Nothing is switched by hand for a release.
  - Test: `https://test.backend.adhdtimeorganizer.com/`, `https://test.adhdtimeorganizer.com/`, the test server's
    Google web client id. Production: `https://backend.adhdtimeorganizer.com/`, `https://adhdtimeorganizer.com/`, and
    **a blank Google client id** (the button hidden) until the production server's `OAUTH2_GOOGLE_CLIENT_ID` is filled
    into the release block.
  - **A local server**: the commented `environment(…10.0.2.2:8081…)` line in the debug block, used instead of the line
    above it. The debug build allows cleartext to it (`src/debug/res/xml/network_security_config.xml`), release does not.
  - `WEB_APP_ROOT` is the web app's own origin — the API is not the web app. The drift nudge's "Switch plan" opens its
    `day-planner`, the start ramp its `?track=` link.
  - `scripts/test-release.ps1` prints the server the debug build was generated with (its `BuildConfig.java`) and warns
    if it is production; `scripts/prod-release.ps1` refuses a release whose generated values aren't production's.

## Versioning

- **One place.** `versionCode` (an integer) and `versionName` (`"X.Y.Z"`) are literals in `app/build.gradle.kts`;
  nothing else carries a version. Never edit them by hand — `scripts/test-release.ps1` is what changes them (the
  `/test-release` command wraps it, so a session can call it too).
- **`versionName` is X.Y.Z; `versionCode` is +1 on every bump** — never reused, never lowered (Android refuses a
  downgrade with `INSTALL_FAILED_VERSION_DOWNGRADE`, and the next install over it would need an uninstall, which
  deletes the outbox).
  - **patch** (1.1.1 → 1.1.2): a fix, or a UI change with no new behaviour a user must learn.
  - **minor** (1.1.2 → 1.2.0): a new feature, a new permission or switch, a new server route the app calls.
  - **major** (1.2.0 → 2.0.0): the wire contract or the stored data changes incompatibly (a Room migration that
    drops data, a server that must be deployed first for the app to work at all).
- **A bump is one commit and one tag.** The commit is `chore: version X.Y.Z (code N)` and touches only
  `app/build.gradle.kts`; the annotated tag `vX.Y.Z` is on it. The tree is clean before it, so the tag is exactly
  what was built and installed. The script refuses a dirty tree (`-AllowDirty` overrides, and says the tag will not
  contain the dirt).
- **Test release** (`scripts/test-release.ps1`, for the phone on the desk: a debug build, so the test server):
  bump → `testDebugUnitTest` + `assembleDebug` → commit → tag → `adb install -r` → read the installed version back.
  A failed build restores the version file and commits nothing. `-NoBump` rebuilds and reinstalls without a commit
  or tag (dev iteration — most installs are this); bump when a build is worth naming, e.g. a fix you will verify on
  the phone, or before handing a build to someone. `-Bump minor|major`, `-Version X.Y.Z`, `-NoInstall`, `-SkipTests`
  and `-Serial` are there when needed. It **never uninstalls**; a signature mismatch stops with a message.
- **Publishing a test release** (decision 28-k): `test-release -Publish` also uploads the debug build to the **test
  server's** own release routes (the same `POST /api/android-release` production has), after the build and **before**
  the commit and tag, so a failed upload restores the version file and commits nothing. It refuses `-NoBump`, a dirty
  tree and a build generated for production, and checks the test server's `latest` is below the new code. The key is
  the user environment variable **`ANDROID_TEST_RELEASE_UPLOAD_KEY`** (the test server's `ANDROID_RELEASE_UPLOAD_KEY`;
  its own name so a leaked test key can't publish to production), sent from a temp header file. It prints the APK's
  SHA-256 and the download page. **A published build is public at once** (the routes are anonymous): publish only
  with the owner's OK. Nothing goes to GitHub, and no tag is pushed.
  - **Installing from the phone:** open `https://test.adhdtimeorganizer.com/android` in the phone's browser and tap
    Download. Android asks once to let that browser (or Files) "Install unknown apps" (Samsung: Settings → Apps →
    the browser → Install unknown apps; on Xiaomi, accept the same prompt when it appears), and Play Protect may
    warn about an unknown developer ("Install anyway"). The page shows the SHA-256 to compare. A debug build installs
    over a debug build from this PC (same debug key); over a release build, or one from another PC, it is refused.
  - **One-time setup:** generate a long random key on this PC without printing it, store it as the user variable
    `ANDROID_TEST_RELEASE_UPLOAD_KEY`, and set the same value as `ANDROID_RELEASE_UPLOAD_KEY` in the test server's
    Easypanel env (redeploy). Until then the test server answers the upload 404.
- **Tags** are annotated, `v`-prefixed, and local. A tag that was never pushed may be moved (`git tag -f -a`); a
  pushed one never is. Push only when the owner asks, by name (`git push origin vX.Y.Z`, never `--tags`).
  `v1.0` is the first build, `v1.1` the durable-outbox rewrite.
- **Release signing.** The release build is signed with the owner's key, kept outside the repo. `app/build.gradle.kts`
  reads its path, alias and passwords from the gitignored `keystore.properties` at the repo root (`storeFile`,
  `storePassword`, `keyAlias`, `keyPassword`; forward slashes in the path, a backslash is an escape there), or from
  `RELEASE_STORE_FILE` / `RELEASE_STORE_PASSWORD` / `RELEASE_KEY_ALIAS` / `RELEASE_KEY_PASSWORD`. Without them, or with a
  path that doesn't exist (Gradle warns), the release comes out unsigned (`app-release-unsigned.apk`) and every other
  build is unaffected. **Never commit the key, its passwords or its path.** A hook keeps a Claude session away from
  all of it: `.claude/hooks/guard-signing-secrets.mjs` denies reading, writing or naming in a command
  `keystore.properties`, `*.jks` / `*.keystore` / `*.p12` / `*.pfx` and anything under `.android-keys` (registered in
  this repo's `.claude/settings.json` and in the owner's `~/.claude/settings.json`, since tracker sessions usually start
  in the server repo; Gradle and `prod-release.ps1` still read them; self-test
  `node .claude/hooks/guard-signing-secrets.test.mjs`). **Losing the key, or signing with a
  different one, means every installed copy must be uninstalled to update** — and an uninstall deletes the outbox —
  so a copy of the `.jks` lives off this PC. A new signing key also needs its own Android OAuth client and its SHA-256
  in the web's `assetlinks.json` (*Auth*). The owner's phone stays on debug builds against the test server
  (`test-release`); the release build is not installed on it (decision 25).
- **Production release** (`scripts/prod-release.ps1`) **promotes what was tested; it never makes a version.** Run
  `test-release` first (its tag is the release), then `prod-release -ServerDeployed`. It refuses at the first failure:
  not on `main`; a dirty tree (only `CHANGELOG.md` may be uncommitted); `HEAD` not a `vX.Y.Z` tag — the latest on
  `HEAD`, or `-Version X.Y.Z` — or past it by anything but `CHANGELOG.md`; no `-ServerDeployed`; no release key; no
  finished `CHANGELOG.md` section. Then `testDebugUnitTest` + `assembleRelease`, and the checks: the release's
  generated servers are production's (`BuildConfig.java` and the asset statements — the guard against shipping the
  test URL), `apksigner verify` accepts the APK (and its certificate is `$expectedCertSha256` in the script, once set),
  `aapt2` reads the tag's versionName and versionCode back. It copies the APK to the gitignored
  `releases\adhd-tracker-X.Y.Z-<code>.apk`, prints its SHA-256, puts the annotated tag **`prod/vX.Y.Z`** on the release
  commit with the changelog section as its message, commits an uncommitted `CHANGELOG.md` alone, and prints the two
  `git push origin …` lines. **Never pushes git, never installs.** `-DryRun` does every check and the build and writes
  nothing (no draft, no copy, no upload, no tag, no commit).
  - **`-ServerDeployed` is your statement** that production runs the server this build needs: the auth lost-response
    recovery (without it a replayed refresh revokes every session of the account), the evening-review routes, and every
    `tracker/android/*` route the build calls. On 2026-10-30 the server's `android-tracker` work was **not** on its
    `main`.
  - **`CHANGELOG.md`**: one section per production release, newest first. A missing section is drafted from `git log`
    since the previous `prod/` tag, grouped `feat` / `fix` / the rest (docs and `chore: version` dropped), and the script
    stops; edit it and delete its `DRAFT` line.
  - **Where the APK goes after `releases\`: production's own database** (decision 21-1, self-hosted). After the copy and
    **before** the tag, the script uploads it itself: `POST https://backend.adhdtimeorganizer.com/api/android-release`
    with the raw APK, its versionCode / versionName / SHA-256, and the key from the user environment variable
    `ANDROID_RELEASE_UPLOAD_KEY` (sent from a temp header file, never on the command line). The server hashes the body
    and refuses a mismatch, answers 200 to a repeat of the same file and 409 to another build of the code or a lower code;
    a failed upload leaves no tag, so the run is simply repeated. Before the build it checks the key is set and reads
    production's `GET /api/android-release/latest` — a 404 there means the server with the release routes isn't deployed.
    `-NoUpload` releases without it and prints the `curl.exe` line that uploads the copied file later. **One-time setup:**
    generate a long random key, set it as `ANDROID_RELEASE_UPLOAD_KEY` on production (Easypanel) and as a user
    environment variable on this PC. Phones download from `GET /api/android-release/{code}/apk`; nothing is uploaded to
    GitHub or Play. The web app's public `/android` page shows the newest build of its own server with its download.
- **The update check** (decisions 21-2, 28-k). Both build types, each against its own server
  (`BuildConfig.UPDATE_CHECK`): a release build reads production, which serves release builds; a debug build reads the
  test server, which serves the debug builds `test-release -Publish` uploads, so a build is only offered one signed
  with its own key. A debug build from another PC (another debug key) would be offered one it can't install over itself;
  there is only this one. After a sync, at most once a day
  after the server last answered, `UpdateChecker` reads `GET android-release/latest` (anonymous, on `authApiService`). A
  newer versionCode shows a line on the status screen's backend card and posts **one** notification per version on the
  silent "App updates" channel; both open the download in the browser, so the app needs no `REQUEST_INSTALL_PACKAGES`
  and Android's installer checks the signature. A download URL on any host but the build's own server is ignored. The
  rules are `UpdatePolicy` (pure, `UpdatePolicyTest`). A failed call leaves the state, so the next sync asks again.
- **The minimum version** (decision 21-3). The server's `TRACKER_MINIMUM_CLIENT_VERSION_ANDROID` makes the
  tracker-went-silent notification say "update" instead of "check it runs"; it is advisory and refuses nothing. The
  owner raises it, in Easypanel while deploying the server, **only** when a production release changes the wire
  contract or fixes something an older build would otherwise blame on the app — never on every release. The `426` gate
  for incompatible builds stays a design in the server's Tracking `docs/summary.md`.

## Rules that hold everywhere

### The wire contract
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
- **The sync, rules, ignore, mapping, `/now`, capture, budget, "Phone away" card and receipt answers** (`activities`, `activityCreated`, `problem`, `distraction`,
  `appCategoryLink`, `now`, `captured`, `budgets`, `budgetClaimed`, `instead`, `receiptKnown`, `receiptScanned`), **and the requests the phone writes** (`syncRequest`, `ignoreRequest`,
  `startBlockRequest`, `skipBlockRequest`, `captureRequest`, `budgetClaimRequest`, `insteadRequest`, `receiptKnownRequest`, `receiptScanRequest`, which `WireSampleTest` must write exactly), **are pinned by `app/src/test/resources/AndroidTrackerWire.samples.json`**, a
  byte-for-byte copy of the server's `AdhdTimeOrganizer.Tracking/application/dto/response/android/` file.
  `WireSampleTest` reads it through the DTOs; the server's `AndroidTrackerWireSampleTests` checks its live routes
  against it and that this copy is identical (it finds the copy by name anywhere in this checkout — keep exactly one).
  A renamed field reads as a default and nothing complains: change the file there, copy it here, follow it in the DTOs.

### Sessions and the cursor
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

### Durability and threads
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

### Auth
- **Only the server refusing the refresh token (400/401/403) signs out.** Offline, 429 (the refresh is throttled
  per client IP; phones share carrier IPs), 409 and 5xx keep the tokens and the sync waits.
- **A refresh whose answer may have been lost is replayed only after the server's 5 s grace.** The server
  rotates on every refresh. For a token client it exchanges a replay of the rotated token again, as long as the
  successor was never used and the latest rotation is 5 s – 72 h old (`RefreshTokenService`, lost-response
  recovery). Inside the 5 s it answers 409, "rotated moments ago" (a server from before 409 answers 401, which
  would sign us out). Past 72 h it ends only this phone's session.
  `RefreshPolicy`: a failure before the request was written keeps the tokens. A failure after it, a 409 or a 5xx
  leaves the token *uncertain*: `TokenRefresher` holds every send of it back to 6 s after that failure, retries
  once, and otherwise keeps the tokens for the next sync. A lost answer never signs the phone out.
  **Deploy the server first**: against one without the recovery, the replay revokes every session of the account.
- Tokens are AES-GCM-encrypted with a Keystore key (`EncryptedSharedPreferences` is deprecated) and written with
  `commit()` — a rotated pair lost to `apply()` and a kill is a replay. Backup and device transfer exclude
  everything (`data_extraction_rules.xml`): a restored token or device id on a second phone breaks both rules above.
- The authenticator refreshes at most once per request (`priorResponse`) and serializes refreshes on one lock.
- **"Sign in with Google" is native (prompt 23, 2026-10-29)**, under the password form: Credential Manager's
  `GetSignInWithGoogleOption` → an ID token → `POST auth/tracker/login/google` (`GoogleLoginRequest`: the token and the
  phone's IANA zone, used only if this creates the account — an unknown Google address registers, as on the web). The
  answer is the password login's: the token pair, or the 2FA hand-off to the same code step. The server accepts the token
  only when its `azp` is one of our Android OAuth clients (`OAUTH2_GOOGLE_ANDROID_CLIENT_IDS`), and always issues the
  phone's session for it. **Setup outside the code:** an Android OAuth client in the server's Google Cloud project for
  each signing key (package + SHA-1; Google refuses a build whose key has none), its id in the server's env var, and the
  server's web client id as the build type's `googleServerClientId` in `app/build.gradle.kts` (blank hides the button).
- **Every Google sign-in carries a one-use nonce (prompt 40, 2026-11-30).** The button first asks
  `POST auth/tracker/login/google/nonce` (anonymous) for one, sets it on the option (`setNonce`), and sends it back beside
  the token (`GoogleLoginRequest.nonce`). Google signs it into the token; the server requires the claim to equal the
  request's nonce and spends it before anything else, so a captured token can't be sent twice. **Required by the server**:
  a build without it can't sign in with Google there. A nonce lasts five minutes and one attempt, so a new one is fetched
  on every press, never kept. No nonce, no sheet: offline → the network message, 429 → "too many attempts", 404 (a server
  from before) → "isn't available on this server". The pure half (`GoogleLoginSteps`) is tested in `GoogleLoginStepsTest`.
  **Deploy the server first.**
- **Google Password Manager offers the web's saved sign-ins** through a Digital Asset Link: the email and password
  fields carry `autofillHints`, the manifest's `asset_statements` (generated per build type from `WEB_APP_ROOT` by
  `environment(…)`) points at the web app's `/.well-known/assetlinks.json`, a static file in the
  frontend repo's `public/` listing this app's signing-key SHA-256s. **A new signing key (the release key, prompt 25)
  goes into that file and gets its own Android OAuth client**, or both features stop for builds signed with it.

### Notifications
- **One channel per purpose** (`Notifications.createChannels`, created on every app start): "Sync problems", the
  watcher's silent "Focus watch", the "Evening review" question, the high-importance "Breaks" nudge, the
  high-importance, vibrating, soundless "Time chime", "Loop check", "Drift nudge", "Start ramp" and "Daily limits", "Phone away"
  (default importance, the default sound), the default-importance, silent "Block-end heads-up", the silent, low "Tracking
  paused", and the five for what the server pushes
  (*Push from the server*) today. A channel's sound and vibration are fixed once it exists:
  getting them wrong means a new channel id.
  A feature that notifies adds its own channel and its own id, so people can mute nudges without losing the
  sync warnings. Never post on another feature's channel.
- **`POST_NOTIFICATIONS` (API 33+) is asked for only from the settings screen's Notifications card**, which says
  in one line what it is for — never as a system dialog at launch. The settings screen opens by itself once, on the
  first open of the status screen after install; after that, the gear and the status screen's amber setup banner
  (shown while the battery exemption or notifications are missing, or Android may hibernate the app) lead to it.
- **App hibernation (prompt 24):** an app not opened for a few months can be hibernated (Android 11+ revokes its
  permissions; 12+ also stops its jobs, the sync with them), and it is on by default for every app. The settings card reads
  `PackageManagerCompat.getUnusedAppRestrictionsStatus` (`HibernationState`) and offers
  `IntentCompat.createManageUnusedAppRestrictionsIntent`; hidden where there is no such feature or the status can't be read.
  A restricted app is a line in the amber banner (the owner, 2026-11-25), so every install sees it once until it's turned
  off.
- **The phone maker's background killer (prompt 24):** on Xiaomi, Samsung, Huawei, OnePlus and OPPO the settings screen has
  a card naming the vendor's own setting (Autostart, Never sleeping apps, App launch, auto-launch) and opening it. The
  screens are private activities that move between ROM versions, so `OemVendor` lists every known one and the first that
  resolves opens, else App info. Each package is in the manifest's `<queries>` (`OemVendorTest` checks it), or none would
  resolve. **Android can't tell an app whether autostart is allowed**, so the card has no tick and is not in the banner.
  **Not seen on a device**: which of the screens exist on the Xiaomi and the S23. Once the system stops showing its
  dialog, the card opens the app's notification settings instead. Every post goes through `Notifications.post`, which checks the
  permission, the app switch and the channel.
- **"Sync blocked" is one notification, posted once per condition** (`SyncBlockedDecider`): usage access off
  (wins: it is the only one that loses data), signed out by the server, signed out by the user, or waiting
  with sessions pending for 24 h — the clock restarts whenever a run sends anything. A changed condition
  replaces it at once, a resolved one clears it, and while one persists it is posted again at most once a day.
  A phone that was never signed in is setting up, not blocked. A tap opens the fix: usage-access settings,
  sign-in, or the status screen.
- The decision runs at the end of `SyncEngine.run`, so a fixed condition clears on the next sync (≤ 15 min),
  not the moment it is fixed.

### Foreground watcher
- **It never records time.** Sessions come only from the sync's read of the usage log. What the watcher reports
  (`ForegroundChange`) is a cue for a nudge; nothing it sees goes into the outbox or to the server.
- **It runs only while some feature has asked**: `ForegroundWatcher.watch(context, reason, untilMs)` starts it or
  moves that reason's end, `stop(reason)` lets go, and the service stops itself when the last reason ends. Reasons
  are kept in prefs, so a sticky restart resumes them. Listeners get every change on a background thread; register
  them in `TimeOrganizerApp.onCreate` so a restarted process has them too. `untilMs = ForegroundWatcher.INDEFINITELY`
  watches until `stop` (the time chime, the loop check); the ongoing notification then shows no end time.
- **Starting it from the background needs the battery-optimization exemption** (Android 12+). Without it, and
  outside the app, `watch` returns `false` — a feature must cope with that, not assume the watch began.
- **Mechanism (decided 2026-10-19):** a `specialUse` foreground service that polls `queryEvents` every 5 s while
  the screen is on. The SDK has no public "app came to the front" callback (`registerAppUsageObserver` is system
  only), an `AccessibilityService` is a permission Play restricts for non-accessibility use, and WorkManager can't
  run more often than every 15 min. `dataSync` doesn't fit and is capped at 6 h a day on Android 15. Play needs a
  `specialUse` declaration matching the manifest's `PROPERTY_SPECIAL_USE_FGS_SUBTYPE`.
- **Same rules as the sessions, reused, not copied**: `ForegroundTracker` drives a `SessionBuilder` and reports
  changes to its `openSessions()`. A leave is held back for the 2 s merge gap (or until another app comes to the
  front), so switching screens inside one app is not a change. Feed each event exactly once: reads are contiguous
  (`[last end, now − 1 s)`) because a repeated resume leaves an app open for good.
- **Screen off stops the polling**; one read 3 s after screen-off settles everything as left, and the first read
  after unlock carries the dark stretch from the log. The first read looks back 6 h for the app already in front.
- **Battery, estimated, not measured:** a poll is one `queryEvents` call over ~5 s of log plus a few objects,
  ~1–5 ms of CPU. 720 polls a screen-on hour ≈ 1–4 s of CPU ≈ 0.1–0.3 mWh, under 0.01 % of a ~17 Wh battery
  per hour. The screen itself draws hundreds of times more. Nothing runs while the screen is off. Measure on the
  phone (`dumpsys batterystats`) only with the user's go-ahead.
- The notification ("Focus watch on until 14:30 · Notices which app is in front so nudges arrive on
  time. Records nothing.") is on the silent "Focus watch" channel. Without `POST_NOTIFICATIONS`, or with the channel
  off, it is hidden but the service still runs. **It is not ongoing** (since 1.2.1, the owner: "a bit annoying"): on
  Android 13+ a swipe hides it and the service runs on; it is posted again only when its line changes (a new end time, the next block),
  so a reason with no end (the chime, the loop check) never brings it back. **The channel stays low importance**: on a
  minimum one Android raises a foreground service's notification back to low and adds its own "running in the
  background" notice. Only the user can minimise or turn off the channel; the Time chime and Loop check cards have
  **Hide "Focus watch on"**, which opens its system page.
- **The block countdown (prompt 32, 2026-12-01, decisions 32).** While a planned block covers now, the same notification says
  "Thesis · until 11:30" with a countdown to the block's end in its header (`setUsesChronometer` + `setChronometerCountDown`,
  `setWhen(end)`): the system ticks it, nothing redraws it. No block: the old line. `WatchNotificationText` (pure, tested)
  decides the line and when to post:
  - **Only while the watcher runs anyway** (32-1): no notification of its own. In practice the break nudge's reason keeps it
    up through every block (09-5), unless the break nudge is off, *I'm done for now* was pressed, the server is silent, or
    Android refused the start (no battery exemption).
  - **Every block covering now, started or not** (32-2). Overlapping: a started one first, then the one ending first.
  - **The blocks** are kept by `CountdownBlocks` (prefs + a flow the service follows), refreshed after every sync from
    `NowClient`'s answer: the blocks covering now and the next, none while `/now` is silent. Offline the last ones stand;
    cleared on sign-out and an account switch. The widget's copy can't be reused: it is kept only while a widget is placed.
  - **Looks again** when the reasons or the kept blocks change, at a block's start or end, and on screen-on (a `delay` runs
    late in deep sleep; without the screen-on look a countdown could sit past zero on the lock screen).
  - **A swipe** (32-4): a changed line updates a notification still in the shade, silently. One swiped away stays gone for
    the rest of that block, even when it is extended or renamed in the planner; the next block brings it back. "Still in the
    shade" is `NotificationManager.activeNotifications`. Only a line that could be posted counts as shown.
  - **The lock screen** (32-3, as 33-3): `VISIBILITY_PRIVATE`, so Android's "sensitive content" setting decides whether the name
    shows; where it hides it, a public version "Planned block · until 11:30" keeps the countdown.
  - **The status-bar chip (32-5, opt-in, Android 16+):** the status screen's "Block countdown in the status bar" card (hidden
    before Android 16; off by default; this phone's setting, kept on an account switch) makes a block's line **ongoing** and
    asks to be promoted (`setRequestPromotedOngoing`): Android 16's Live Update, a chip in the status bar. Only a block's line;
    the plain watch line stays swipeable, so the 1.2.1 rule holds for everyone else. `CountdownChip` holds the switch and reads
    `canPostPromotedNotifications` (the card says when "Live Updates" are off for the app and opens that page). Turning it on
    mid-block brings back a swiped countdown. Two seconds after a promoted post the service records in the decision log
    (source `watch`) whether Android promoted it: `chip:promoted`, `chip:not-promoted`, `chip:not-promotable`,
    `chip:off-in-settings`, `chip:not-showing`. This is why `compileSdk` is 36 and androidx.core 1.17 (the promoted calls;
    `targetSdk` stays 35), and the manifest declares `POST_PROMOTED_NOTIFICATIONS` (named in API 36.1, a normal permission).
  - **Not seen on a device**: the chronometer, the swipe check, whether a low-importance silent notification shows on the
    lock screen at all (some phones hide silent ones there; changing that would mean a new channel id), and the chip: whether
    a low-importance channel can be promoted, what the chip shows without `setShortCriticalText`, and whether a promoted
    notification can still be swiped.

### `/now` — what every nudge asks first
- **`GET tracker/android/now`** is the server's view of right now: `silentReason` (an away day, quiet hours, absent — any
  value, an unknown one included, means silent), the open blocks covering now and the next (each with its `activityId`,
  read since prompt 08, and `isOptional` / `isCritical` since prompt 10), whether a timer runs (`timerRunning`, prompt 10;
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

### Break nudge (prompt 09, 2026-10-27)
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

### Drift nudge (prompt 08, 2026-10-28)
- **What it is:** during a planned block, once a distraction app has been in front for 30 s — *"Planned: Thesis until
  11:30 · Instagram is open."* — with **Back to it** (the home screen), **Switch plan** (the web app's `day-planner`) and
  **5 more minutes**. Its own channel (`drift`: high importance, the chime's short vibration, no sound) and id. **Off by
  default**; the status screen's "Drift nudge" card has the switch.
- **All of it is `DriftPolicy`** (pure, `DriftPolicyTest`). **What counts** is `/now`'s distraction packages, less any
  whose rule maps it to the block's **own** activity (a YouTube-lectures block; the rules are the cached `GET rules`, exact
  packages). Unmapped apps and apps mapped to another activity never count: the phone has no per-minute "on plan" verdict
  like the desktop's, and unmapped time is neither on nor off the plan. **The grace:** time in front of any of them adds
  up; out of them for up to a minute pauses the count, longer starts it over; only time inside the block counts.
  Split-screen overlap once.
- **One nudge per block.** Back to it, Switch plan and a swipe end it for the block; 5 more minutes asks once more 5 min
  later if a distraction app is in front then (or once one has been for the grace again), and may be asked again. A new
  block starts everything again and withdraws the old block's nudge; the block ending withdraws it too.
- **Held, never dropped:** the server's `silentReason`, a call, DND, **car mode** (`PhoneSilence.driving`, Android Auto
  or a car dock — no permission), the loop check's "Phone away" timer (12-5's "nothing said on a pickup during it"), and
  another kind of nudge in the last 10 minutes (`NudgeGap`, below). A held nudge is said once the hold is over, if a
  distraction app is still in front. Without an answer from the server nothing starts.
- **The two buttons that leave the app in front** go through `DriftActionActivity` (`Theme.NoDisplay`, its own empty task,
  finishes in `onCreate`): since Android 12 a notification's broadcast receiver may not start an activity. "5 more minutes"
  and the swipe go to `DriftActionReceiver`.
- **When it runs (`DriftMonitor`):** a distraction app coming to the front (the watcher), the look-again the policy asks for
  (the grace running out, a hold or snooze ending, the block ending, the next block starting — an in-process delay), after
  each sync, a button, the switch, and once per process start. **The watcher** (reason `drift`) runs through every block
  covering now that isn't settled yet, and through the next block if it starts within 20 min — nothing wakes the phone at
  a block's start, so the sync before arms it. Its "Focus watch on until 11:30" notification shows meanwhile.
- **State** (`drift_nudge` prefs): the block's id and end, settled, snoozed until, showing — no names. An account switch
  resets it. Package and activity names are never logged.

### Start ramp (prompt 10, 2026-10-28)
- **What it is:** at a planned block's start, one notification — *"Thesis starts now · 1 h 30 min, until 11:30. Start the
  timer?"* (or *"Thesis started 20 min ago"*) — with **Start now**, **In 2 min** and **Not this one**. Its own channel
  (`start_ramp`: high importance, the chime's short vibration, no sound) and id 9. **On by default**; the status screen's
  "Start ramp" card has the switch and **which blocks**: *Every block* / *All but Optional* (default) / *Critical only*, from
  the planner's own importance (`/now`'s `isOptional` / `isCritical`, server-computed).
- **All of it is `StartRampPolicy`** (pure, `StartRampPolicyTest`), the desktop tracker's `StartRampPolicy` for the phone.
  **Late** it says how late, only while 10 min of the block are left (up to 3 min late always). **Settled without a word**
  when the block is already started, when the desk's last minutes inside it were on plan (`/now`'s `recent`; the desktop's own
  "under way" test, so someone who worked on it at the desk and walked away isn't asked to start it), or too late.
  **Held, never dropped:** the desk in use (`/now`'s `isIdle` false: the desktop's own ramp asks there, but it won't speak to
  an empty chair, so the phone asks once the desk goes idle, decision 10-13; the only hold without the watcher, since someone
  can sit at their desk for hours), a running countdown, pomodoro or stopwatch (`/now`'s `timerRunning`; missing on an older
  server = unknown, not held), the server's silence, a call, DND, car mode, the "Phone away" timer, another nudge in the last
  10 min.
- **The buttons.** **Start now** (`StartRampActionActivity`, unseen) posts `tracker/android/start-block` (the block goes in
  progress in the planner) and opens `WEB_APP_ROOT?track=<plannerTaskId>`, where the web app starts the countdown for the
  rest of the block (`useTrackLink`; the desktop opens the same). **In 2 min** asks exactly once more, without that button.
  **Not this one** posts `tracker/android/skip-block` (the block is cancelled, so the planner doesn't announce it as missed and
  the desk doesn't ask about it again; one try, and offline the phone's own half stands) and also keeps the drift nudge quiet
  in that block (`DriftMonitor.quietBlock` → `DriftState.quietBlockId`, decision 10-6 — the one place one nudge writes
  another's state). The block is settled the moment the ramp is posted, so a
  swipe or no answer settles it too. Withdrawn when the block is started elsewhere, ends, or leaves the plan.
- **When it runs (`StartRampMonitor`):** an **alarm at the next block's start** (`setAndAllowWhileIdle`, inexact, no
  permission; re-planned after every evaluation from `/now`'s `next`; `StartRampActionReceiver.ACTION_WAKE`), an in-process
  look at the same moment (on time for a phone in use when the alarm is late), after each sync (catches a start missed while
  asleep, in the late form), on a pickup while a due ramp is held (the watcher, reason `ramp`, only then), a button, the
  card, and once per process start. Always **before the drift nudge** (`TimeOrganizerApp`, `UsageSyncWorker`).
- **After a block-end heads-up (prompt 33, the desktop's `Announce`):** a block the heads-up named as next (starting within
  10 min of the end) isn't asked about at its start. The ramp waits `ANNOUNCED_WAIT_MS` (3 min) into it, then follows its
  usual rules: settled without a word if the user moved on (started, or the desk on plan in it), else the late form
  ("started 3 min ago"). The alarm and the in-process look move to the wait's end. `BlockEndMonitor` writes it through
  `StartRampMonitor.announce`, the second place one nudge writes another's state (after 10-6). Only this phone's heads-up
  announces: the desk's doesn't reach the phone.
- **"Last time: …" leads the body** when the block carries a `lastStopNote` (prompt 33, as the desktop's ramp):
  *"Last time: section 3.2 · 1 h 30 min, until 11:30. Start the timer?"*, the note cut at a word to 60 characters
  (`StopNoteRules.shorten`), the text in a `BigTextStyle` so it wraps.
- **State** (`start_ramp` prefs): the settled blocks as `id:end` pairs (forgotten a day after their end), the "In 2 min"
  block and time, the block on screen, the announced blocks as `id:at` pairs — no names. An account switch resets it and
  cancels the alarm.

### Block-end heads-up (prompt 33, 2026-11-30)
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

### Focus mode (prompt 30, 2026-12-01)
- **What it is:** Android's own Do Not Disturb, as a mode the app owns (`AutomaticZenRule`, "Focus: planned blocks" in Settings →
  Modes on Android 15, among the Do Not Disturb schedules below it), on for the length of each planned block. **Off by default**;
  the status screen's "Focus mode" card has the switch, **which blocks** (the ramp's three choices, its own setting, All but
  Optional by default), the **grey screen** (Android 15+ only, hidden below; off by default) and one line: "On until 11:30" with
  **End for this block**, "Off until the next block", or why it can't run. Decisions 30-1 to 30-6 in the server repo.
- **It follows the plan (`FocusModePolicy`, pure, `FocusModePolicyTest`):** on at a block's start whether or not it was started,
  or as soon as a late look finds one running; off at its end, and as soon as the block leaves `/now` (completed, cancelled,
  moved); a block extended in the planner keeps it on to its new end. Overlapping blocks: the one ending last. Without an answer
  from the server the blocks last heard (current and next, ids and instants only, `focus_mode` prefs) stand in, so an offline
  phone still goes quiet.
- **Ending it for one block (decision 30-5):** there is no system notification for a mode to put a button on. Turning the mode off
  from Android's tile or Modes page while a block runs ends it for that block (`ended-by-user` in the log); the card's **End for
  this block** does the same, and so does the start ramp's **Not this one** (`FocusModeMonitor.endBlock`, the third place one
  nudge writes another's state). The next block turns it on again. Android 15 reports the mode's own state
  (`getAutomaticZenRuleState`); below it only the filter for every mode at once, so "all" means the user turned it off.
- **What gets through (`FocusModeController.policy`, decision 30-6):** alarms, media, calls from starred contacts and repeat
  callers; no messages, conversations, reminders, events or system sounds. Silenced notifications don't peek, light, badge, wake
  the ambient display or show their status-bar icon, but stay in the shade. On Android 15+ the user may change any of it in
  Settings → Modes, and Android keeps their changes over the app's.
- **The app's own nudges get through (decision 30-3)** — all seven, the "Phone away" end and the server's timer push
  (`Notifications.FOCUS_BYPASS_CHANNELS`): `applyFocusBypass` marks those channels "override Do Not Disturb" while the feature runs
  (switch on, signed in, access) and clears the mark otherwise, and the mode allows priority channels. **Android takes the mark
  only from an app with Do Not Disturb access, and only on a channel the user hasn't changed by hand**; the card counts the ones
  that won't get through. `createChannels` at start-up clears the mark again for an app with access, so `FocusModeMonitor.install`
  runs right after it and puts it back.
- **`PhoneSilence` tells the app's mode from the user's (`DndRules`, pure, `DndRulesTest`):** priority-only while the app's mode is
  on reads as the app's own and holds nothing; the user's own Do Not Disturb, or anything stricter than the app's mode (alarms only,
  total silence), still holds every nudge. **Accepted:** the user's own priority-only Do Not Disturb turned on during a block reads
  as the app's mode until the block ends. The server's timer push doesn't ask `PhoneSilence`, so with the feature on it also rings
  through the user's own priority-only Do Not Disturb.
- **The grey screen (decision 30-4)** is the mode's `ZenDeviceEffects` grayscale, one of the four effects an app may set on Android
  15 (grayscale, dim wallpaper, dark theme, no ambient display; the rest are the system's). The switch updates the mode in place,
  only when it differs: no effects read back as `null`, which is "not grey" (`FocusRules.needsGreyUpdate`). Android answers each
  change the app makes to its mode with a status broadcast; one within 10 s of the app's own write is ignored
  (`FocusRules.isEcho`) and a burst of them is one look, so the app never answers itself.
- **Do Not Disturb access** (`ACCESS_NOTIFICATION_POLICY`, granted by the user on the system's list): turning the switch on without
  it opens that page; the card says "Needs Do Not Disturb access" with **Allow**, and the settings screen has a card for it while
  the feature is on (not in the amber banner: nothing else needs it). **Withdrawn access turns the feature off visibly**: Android
  removes the app's modes with it, the card says so, the log says `no-access`. Turned off in Android's own settings, the card says
  that instead (`rule-disabled`); the app doesn't override it.
- **When it runs (`FocusModeMonitor`):** an alarm at the running block's end or the next admitted block's start
  (`setAndAllowWhileIdle`, inexact: a few minutes late in Doze, never early; `alarm:late-…` in the log), Android's
  `ACTION_AUTOMATIC_ZEN_RULE_STATUS_CHANGED` (Android 11+) and the access broadcast (`FocusModeReceiver`, not exported), after each
  sync (**before** the nudges, so they find the mode as it should be), the card (each resume while on), the ramp's Not this one, once
  per process start. No watcher.
- **The mode's life:** made on first use (found again by its condition id if the kept id is lost, never made twice), **removed** from
  Android's settings when the switch goes off or the user signs out, turned off by an account switch (`SyncEngine.onSignedIn`; the
  switch stays, it is this phone's). The configuration activity is the status screen, which Android 15's Modes page links to.
  `TYPE_SCHEDULE_CALENDAR`; turning it on by hand is not allowed (only the plan turns it on).
- **The decision log** (source `focus`): `on`, `off`, `no-access`, `rule-disabled`, `ended-by-user`, `off:switch` / `off:signed-out`
  (when a mode was removed), the wake's `alarm:…`. Codes only.
- **The Modes API is probed, not read off the version.** `AutomaticZenRule.Builder`, `ZenDeviceEffects`,
  `getAutomaticZenRuleState`, `allowPriorityChannels` and the four-argument `Condition` are in SDK 35, but Android 15 shipped
  them behind the `modes_api` flag and **the S23's One UI 7 (Android 15, API 35) has none of them**: 1.9.0 and 1.10.0 died there
  with `NoSuchMethodError` the moment access was granted, and on every start after (the monitor runs at start-up).
  `FocusModeController.supportsGrey` now looks each one up by reflection; without them the API 29 rule is used (no grey
  screen, no own-state read, the switch hidden). **A missing method is an `Error`**: the controller's `guard` and the
  monitor's `evaluateSafely` also catch `LinkageError` (`missing-api` in the log), so the focus mode can't make the app
  unopenable again. **Any new platform call here: catch `LinkageError` too, and probe a flagged API before using it.**
- **The grey screen without the Modes API (decision 30-7, the S23):** Android's own color correction set to grayscale
  (`accessibility_display_daltonizer_enabled` = 1, `accessibility_display_daltonizer` = 0) while the mode runs for a block, through
  `WRITE_SECURE_SETTINGS`, which no app can ask for: **granted once from a computer**,
  `adb shell pm grant com.timeorganizer.usagetracker android.permission.WRITE_SECURE_SETTINGS` (it survives updates, not an
  uninstall). Without it the switch is hidden and the card shows that command. `GreyRules` (pure, `GreyRulesTest`) keeps the
  user's own values and puts them back exactly; never touches a color correction the user already has on (a color-blindness
  filter); and grey turned off by hand during a block stays off for that block. State in `focus_mode` prefs, written with
  `commit()`. Checked on the S23: those two keys turn SurfaceFlinger's color matrix grey. **An uninstall (or cleared data) while
  grey leaves the screen grey** until color correction is turned off in Accessibility; a kill is put right by the next look.
  Without the Modes API the user's turn-off from the tile is heard through `ACTION_INTERRUPTION_FILTER_CHANGED` (a run-time
  receiver, `FocusModeMonitor.install`), so the grey goes at once.
- **Seen on the S23 (One UI 7) only as that crash.** Unknown: whether One UI and MIUI (the Xiaomi, Android 13) show and honour an
  app's mode, whether they keep the channel's "override Do Not Disturb", and how late the wake comes.

### Daily limits (prompt 13, 2026-10-28)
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

### Nudges together (since prompt 08)
- **Kinds keep 10 minutes apart** (`NudgeGap`, decision 08-6, the desktop's `HyperfocusPolicy.MinGapBetweenKinds`): each of
  the chime, the loop check, the drift nudge, the start ramp and the daily limits records when it posted, and asks before
  posting whether another did within 10 min. **Held means each kind's own rule:** the drift nudge, the start ramp and the
  daily limits wait and are said after; the chime and the loop check **skip**, as they do for a call (a late "15 m" or "6 pick-ups" is wrong by then; the
  loop is still stored, `SILENCED`). **The break nudge and the block-end heads-up are exempt**: they neither record nor ask
  (the heads-up would otherwise hold back the next block's ramp, prompt 33).
- **The start ramp goes first** where several are evaluated together (a block's start doesn't come again, decision 10-8).
- Apart from that, the "Phone away" timer the drift nudge, the ramp and the heads-up read, the ramp's **Not this one**
  quieting the drift nudge for its block, and the heads-up announcing the next block to the ramp, every nudge decides alone.

### Nudge outcomes (prompt 29, 2026-11-30)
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

### Parked at night (prompt 37, 2026-12-01)
- **What for:** "Parked 23:10 · 2 checks after" on the web's nights, the good habit "in use until 01:12" can't show. The
  phone sends only when it was plugged in; the server picks each night's (the first from bed time − 1 h to the wake-up,
  decision 37-3) and counts the unlocks after. Nothing on the phone shows it.
- **No receiver, no service, no permission.** `ACTION_POWER_CONNECTED` no longer reaches a manifest receiver (API 26); a
  runtime one lives only while the watcher does; the usage log has no charging event. Instead `ChargeMonitor`:
  - reads the sticky `ACTION_BATTERY_CHANGED` at every sync (`beforeSend`, before the send) — free, and every 15 min while
    on the charger, which keeps the phone out of Doze;
  - arms a one-shot WorkManager job constrained to **charging** (`ChargeWorker`, unique `charge_plug_in`, `KEEP`) whenever a
    look finds the phone off the charger (and at the app's start); its run is the plug-in. Never armed while plugged in, or it
    would run at once.
- **Plugged in, not charging** (`EXTRA_PLUGGED != 0`: cable, wireless, dock): a battery held at 80 % by a protection mode is
  still parked. The job may not run then (Android may not call it charging): the sync's sample is the fallback.
- **Rules in `ChargeLog`:** the start is the first look that found it plugged in and never moves; a charge is queued once a
  later look sees it lasted 30 min (a top-up never leaves the phone); a silence over an hour between looks ends it at its
  last look and starts a new, inexact one; no charge starts during a pause (prompt 17); sent rows kept 7 days, unsent 30.
- **On the wire** as the fifth extras group after the nudges (`charges: [{startUtc}]`, acknowledged by `chargesStored`; a
  server that didn't acknowledge the nudges isn't sent these).
- **Not measured on a device** (decision 37-1): how soon the job runs after a plug-in, on a wireless charger, at a protection
  pause. The decision log (`charge` source) says `start:job` or `start:sample` for each charge; that is the device check.
- An account switch clears the state (`ChargeMonitor.reset`).

### Time chime (prompt 11, 2026-10-27)
- **What it is:** while you stay in the chosen apps, a short buzz and a heads-up that clears itself after 6 s — *"15 m on
  Reddit"* — at each interval: 5 / 10 / **15** / 20 / 30 min, the same interval every time (the growing number is the
  only escalation). No buttons, no tap target, no sound. Its own channel (`time_chime`) and id. **Off by default**; the
  status screen's "Time chime" card has the switch, the interval, "Choose apps" and "Vibration" (the channel's system
  page — there is no vibration-only mode and no in-app vibration switch).
- **All of it is `ChimeSchedule`** (pure, `ChimeScheduleTest`). **The chosen apps count as one stretch** (10 min of
  Reddit and 5 of Instagram is "15 m on Instagram", counted together with Reddit), split-screen overlap once. A gap out
  of them — another app, home, the screen off — **of up to 3 min pauses the count** and isn't counted; **longer starts
  over**. A chime only while one of them is in front. Missed marks are said once, for the latest. **A call or DND skips
  the chime** (`PhoneSilence`) — it is not saved for later, unlike the break nudge's — and so does another kind of nudge
  in the 10 minutes before (*Nudges together*). The server's quiet hours and away
  days do **not** mute it: it never asks the server at chime time.
- **Which apps (`ChimeChoices`):** "Chime my distraction apps" (on by default) follows the server's distraction packages
  (`/now`'s `distractionPackages`, exact names, kept in `KeptDistractions` so a restart offline still knows them, refreshed
  after each sync while on and when the screen opens), **plus** apps ticked by hand, **minus** distraction apps unticked
  by hand — an untick holds even when the server lists the app again. The screen is the week's apps (as "Ignored apps"
  lists them), distraction ones first; below, chosen apps on this phone not used this week. A distraction package not
  installed here (flagged from another device) is not shown or counted.
- **Phone use comes from the usage log**, through `SessionBuilder` (`ChimeSchedule.sittings`, 6 h back), like the break
  nudge: exact, survives a restart. The state kept is only the stretch's start and the time already chimed for.
- **The watcher runs the whole time the chime is on** (reason `chime`, `INDEFINITELY`), so the first chime lands on time;
  the cost is the silent "Focus watch on" notification all day. Armed again on every process start and after every
  sync (so a reboot or force-stop is undone); let go when the chime is off, signed out, nothing is chosen, or it has
  nothing to post with. `ChimeMonitor` runs on a chosen app coming to the front, at the next mark (an in-process delay,
  alive while the watcher's service keeps the process), after each sync and on a setting change.
- **Battery, estimated, not measured:** the chime adds no polling of its own — it is the watcher's ~0.1–0.3 mWh per
  screen-on hour (under 0.01 % of a ~17 Wh battery), now for every screen-on hour instead of only blocks and breaks, plus
  one read of 6 h of the log per chosen app coming to the front or per chime (milliseconds). Nothing runs with the
  screen off.
- **An account switch** clears the kept distraction list and the stretch; the ticks stay, they are this phone's.
  Package names are never logged.

### Loop check (prompt 12, 2026-10-27)
- **What it is:** one gentle check-in when the phone is being picked up in a loop — *"6 pick-ups in 10 minutes · Want to
  put the phone away for 20?"* (or *"6 apps in 5 minutes"*) — with **Put it away**, **I'm fine**, **Not today**. It knows
  nothing about what any app is (activity mapping stays the server's): only how the phone is used. Its own channel
  (`loop_check`: high importance so it peeks over the app, the chime's short vibration, no sound) and id. **Off by
  default**; the status screen's "Loop check" card has the switch, the away timer's length (10 / **20** / 30 min), "N loops
  today" (or "Phone away until 14:30") and "Apps that don't count".
- **The rules are `LoopDetector`** (pure, `LoopDetectorTest`, realistic event sequences), over a window ending now:
  **6 unlocks in 10 min** (`KEYGUARD_HIDDEN`; no length rule — six in ten minutes are short already), or **6 different
  apps in 5 min** in a run of sittings each ≤ 60 s going back from now (a longer one ends the run: that app was used for
  something). **Only unlocks are pickups**, so an alarm snoozed over the lock screen, a call (the proximity sensor turns the
  screen off and on), navigation showing over the lock screen and a glance at the clock never count. A phone with **no lock
  screen** never logs an unlock: until one has been seen (`LoopPreferences.sawUnlock`), a screen-on that brought an app to
  the front counts instead. The home screen, this app and apps with no launcher entry are never a loop's app; unlocking
  only to look at the home screen still counts as a pickup.
- **A chat looks exactly like a loop in the log** (six quick replies in ten minutes). **"Apps that don't count"** (ticked
  by hand, nothing ticked by default, this phone's — an account switch keeps them) fixes it: a pickup that opens only
  ticked apps is no pickup, and a hop to one is no hop (it still stays in the run). A pickup that also reaches a counted app
  counts.
- **One check-in per loop (`LoopPolicy`, `LoopPolicyTest`).** A loop begins when a rule holds and none is going on, goes on
  while one keeps holding, and **ends 15 min after the last time one did**; the next loop gets its own check-in, and nothing
  from before the last one's end counts. **A call or DND** when a loop begins skips its check-in (`PhoneSilence`) — not
  postponed, like the chime — and so does another kind of nudge in the 10 minutes before (*Nudges together*). The server's quiet hours and away days don't mute it (as 11-8): bedtime scrolling is the case.
- **The buttons.** **I'm fine** (and a swipe): silent until the loop ends. **Not today**: the loop ends, silent until the
  next local midnight; unlocks from before midnight don't count after it. **Put it away**: the loop ends and the **away
  timer** runs — no check-in meanwhile, nothing said if the phone is picked up during it, and when it is up *"20 min away is
  up"* on the `phone_away` channel **with the default sound** (the phone is away). It is an inexact
  `AlarmManager.setAndAllowWhileIdle` alarm: no permission (an exact one needs "Alarms & reminders" on Android 14), may come
  a little late in Doze, never early. A reboot clears the alarm; the timer is then let go silently 30 min after its end.
  Named "Phone away", never "chime": the time chime is another feature.
- **Something instead (prompt 34, 2026-12-01).** While the away timer runs, a **silent** notification on `phone_away`
  says *"Phone away until 14:30"* and, under it, *"Instead: Walk round the block (15 min)"*: one thing from the user's own
  leisure list, drawn by the server (`POST tracker/android/instead` `{ minutes }`, the leisure draw at low energy, one
  person, fitting the timer) and **recorded there as shown**, so the laptop's picker doesn't offer it straight after
  (decision 34-4). **Put it away** waits at most `InsteadText.TIMEOUT_MS` (3 s) for it, outside the monitor's lock, then posts
  either way: no answer, an error, nothing that fits or a server from before the route (404) is the line without
  "Instead". The "is up" notification replaces it under the same id; it times out with the timer's grace if the alarm never
  comes; an account switch clears it. **A tap does nothing** (decision 34-3: the phone was just put away). On a locked screen
  that hides sensitive content the public version shows only the time. Only on **Put it away**, never the chime (34-2).
  `InsteadText` (pure, `InsteadTextTest`) turns the answer into the card and the line: the name on one line, a blank name is
  no card, minutes only when the list states them. **The name is never logged**: the decision log says `instead:card` /
  `instead:none` / `instead:no-answer`.
- **Phone use comes from the usage log**, through `SessionBuilder` (`LoopDetector.sittings`) and `Pickups`, 1 h back. The
  watcher is only the cue: **it runs the whole time the check is on** (reason `loop`, `INDEFINITELY`, as 11-4), and any app
  coming to the front — after an unlock that is at least the home screen — wakes `LoopMonitor`; changes arriving while a look
  is pending are one look. No look-again of its own: nothing changes without an app to the front, and a loop that is over is
  closed at the next look or sync. Re-armed on every process start and after every sync; let go when off, signed out, or the
  channel / notifications are off.
- **Loops are stored on the phone** (`loops.db`, its own Room database; `PickupLoopEntity`): start, end, rule, the most
  pickups and apps counted, and the answer (`ASKED` / `AWAY` / `FINE` / `NOT_TODAY` / `SILENCED`) — **no package names**.
  30 days. **Sent with the sync since prompt 14** (`sentAtMs` once acknowledged; *The wire contract*), for the web's android
  dashboard. An account switch clears them and the state.
- **With the other nudges:** each posts on its own channel. Since prompt 08 the check, the chime and the drift nudge keep
  10 minutes apart (*Nudges together*), and the drift nudge stays quiet while the "Phone away" timer runs; otherwise none
  reads another's state. A loop during a break from the desk can still bring a break nudge (it is exempt from the gap).
- **Battery, estimated, not measured:** the watcher's ~0.1–0.3 mWh per screen-on hour (as the chime's, none extra when both
  are on), plus one read of an hour of the log per app coming to the front (milliseconds).

### Quick capture (prompt 18, 2026-10-28)
- **What it is:** park a stray thought in two taps — the **"Capture" Quick Settings tile**, the app icon's **long-press
  shortcut** (both open a one-field dialog over the app in front; Enter or Save stores it) or **"Save to Inbox" in the share
  sheet** (`ACTION_SEND`, `text/plain`; stored at once, no dialog). It becomes a to-do on the user's capture list, "Inbox"
  until they point it elsewhere. No notification and no channel: a toast says it is saved. The status screen's "Quick
  capture" card shows what is waiting, opens the field, and on Android 13+ asks the system to add the tile
  (`StatusBarManager.requestAddTileService`).
- **The server does all of it** (`POST tracker/android/capture`, `{ text, url? }`, `[AllowAndroidTracker]` only — decision
  18-2): which activity the text names (reused, an archived one restored, or made), the list, the priority, the name cut and
  the note. The phone sends words and a link and decides nothing else, as with mapping.
- **A share (`CaptureRules.shared`):** a browser sends the link as the text and the page title as the subject, so a bare
  link takes the subject as its words; otherwise the text is the thought and its first link also goes as `url` (the server
  keeps one copy in the note). Text is cut to the server's 10 000 characters, never through a surrogate pair.
- **Never lost.** Stored in `capture.db` (its own Room database, like `loops.db`) before anything else, then sent: by
  `CaptureSendWorker` (unique work, `KEEP`, needs a network — at once when online) and after every sync run. Oldest first,
  one request each. **Only a 2xx removes a row** (`added`, `alreadyOpen`, `reopened` all mean it is on the list; a resend is
  `alreadyOpen`). 400 / 413 / 422 marks it refused, keeps it, and goes on to the next; 401 and everything else (offline,
  5xx, 404, 429, 409 `noPriority`) keep it and end the pass. Signed out, nothing is sent; signing in sends it. **An account
  switch drops the queue** (`SyncEngine.onSignedIn`): those thoughts were for the other account's to-dos.
- **The text is the user's own words**: kept only until the server has it, never logged.
- **Stop notes share the queue (prompt 33):** the heads-up's "Note where I stopped" goes to `capture.db`'s own
  `pending_stop_note` table (version 2, `MIGRATION_1_2`) and is sent by the same worker and after-sync pass, after the captures
  (`CaptureSender.stopNote` / `sendAll`). 204 removes it; **400 / 413 / 422 and a 404 with `{ "reason": "noBlock" }`** (the block
  is gone or not the user's) mark it refused, and a refused note is **never sent again** (unlike a capture, whose refusal may be
  passing); a bare 404 (a server from before the route), 409, 5xx and offline wait. An account switch drops them with the
  captures.

### Pause tracking (prompt 17, 2026-10-29)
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

### Widget and pause tile (prompt 19, 2026-11-04)
- **The "Phone today" widget** (RemoteViews, no Compose — decision 19-2): today's total labelled "this phone today", the line
  under it, and the top 3 apps. A tap opens the status screen. **This phone only**: an all-devices total needs a new
  tracker route, because `activity-tracking/unified/*` refuses a tracker token (decision 19-3; `docs/ideas.md` #3).
- **The line** says one thing, first match wins: "Usage access is off" (the total shows "–"), "Paused until 15:00", "now: Thesis
  until 11:30", "Fits now: Call the insurer" (prompt 43), or nothing. A tap on it is the widget's one tap: the status screen.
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
  sign-out from the status screen; and on one inexact `setAndAllowWhileIdle(RTC)` alarm at the next moment its text is wrong (a
  block's start or end, the to-do no longer fitting, a pause's end, local midnight). `RTC`, not a wake-up: it comes when the phone is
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
- **A long press on either tile opens the status screen** (`QS_TILE_PREFERENCES` on `MainActivity`). The filter is per package,
  so the Capture tile got it too; before, it opened the system's app info.
- The pause card has **"Add the tile"** on Android 13+, like Quick capture's.
- **Not seen on a device**: the widget, its "Fits now" line, the "Do this next" card, the tile and the long press have only been built,
  and the owner's phone has its own shade (MIUI).

### Counted vs Android (prompt 20, 2026-11-24)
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

### Push from the server (prompt 22, 2026-10-30)
- **What it is:** the server's own notifications — a reminder, a to-do or routine item coming due, a timer phase ending, a
  stopwatch still running, a planned block overrunning, a daily limit reached at the desk, a tracker gone quiet — reach the
  phone through FCM, in the server's words and the user's language. **The phone's own nudges are not sent this way**: they
  are decided here (08–13), which is what makes them prompt and offline-proof. Which kinds come is the web app's
  notification settings, the **"Phone app"** column (the server's `NativePush` channel); its defaults are the server's
  (decision 22-3: time-critical or asked for on, summaries and sweeps' nudges off, the block's start off because the start
  ramp says it). The server applies its quiet hours, away hold and the rest before it sends — the phone adds no rule.
- **Firebase without a committed config (no `google-services.json`, no plugin):** `firebase.properties` beside
  `settings.gradle.kts` (gitignored; `appId`, `apiKey`, `projectId`, `senderId` of the Android app in the Firebase console)
  or `FIREBASE_*` env vars → `BuildConfig.FIREBASE_*` → `PushSetup.init` starts `FirebaseApp` by hand. Blank values build
  an app with push off that never touches Firebase. `FirebaseInitProvider` is removed in the manifest. One Firebase project
  for both build types; each server's `FCM_SERVICE_ACCOUNT_FILE` is a key of the same project, or every send is refused
  (`SENDER_ID_MISMATCH`) and the server deletes the registration.
- **Registration (`PushRegistrar`, `PushRegistrationPolicy`):** `PUT tracker/android/push-device { deviceId, token }`, the
  sync's device id and Firebase's token — through a network-bound unique job (`REPLACE`), enqueued on every app start,
  every sign-in (`SyncEngine.onSignedIn`), every new token (`onNewToken`) and after every sync; it calls only when the token
  or the account changed or a day has passed (the server's "last seen"; it forgets an install unseen for 180 days). An
  install signed into another account moves to it on the server. **Sign-out** (`MainActivity.performLogout`) first
  `DELETE`s it with the token being signed out, then deletes Firebase's token, so even a call that never arrived leaves a
  token FCM calls `UNREGISTERED`. The token is never logged.
- **A message (`PushMessage`, pure)** is data only — `id`, `type`, `title`, `body`, and when present `tag`, `url` (a web
  app route), `actions` (`[{action, title}]`) — the server's `NativePushMessage`, add-only. No id or no title → not shown; a
  bad `actions` costs the buttons only. **Signed out, every message is dropped.**
- **Channels (`ServerChannel`):** `server_reminders`, `server_timers`, `server_planner` (high importance, default sound: the
  user asked for that moment), `server_limits` (the daily limits' quiet buzz; never `daily_budget`, the phone's own — a stage
  the phone said is claimed, decision 13-1, so the server never sends it), `server_other` (default). An unknown kind goes to
  `server_other`, never dropped. Ids are fixed (`PushMessageTest`). Id 12, tag `server-id:<n>`, or `server-tag:<tag>` when the
  server gives one so a timer's next boundary replaces the last.
- **A tap** opens `WEB_APP_ROOT` + the route (a path only; anything else opens the root). **A button** (`PushActionReceiver`)
  posts `tracker/android/notifications/{id}/action/{action}` (decision 22-4): done → the notification goes; anything else
  (409 gone, 404, offline) leaves it up with a toast saying to tap it — an activity can't be started from a receiver.
- **Not verified on a device**, and not end to end: no Firebase project or service-account key exists yet.

### Evening review of unmapped time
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

### Mapped apps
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

### Ignored apps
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

### Diagnostics (prompt 24, 2026-11-25)
- **What it is:** "Diagnostics" on the status screen's sync card opens a screen with one block of text and **Copy
  diagnostics**, for a bug report: the build and server, Android and the maker / model, the device id, signed in or why
  not, the set-once settings (usage access, battery exemption, notifications, hibernation, the maker's background setting),
  the outbox's counts and three cursors, Counted vs Android's totals and flagged gaps, the last 20 sync reports and the
  decision log. Read on every resume; **nothing is sent anywhere** — the user pastes it.
- **Nothing personal, by construction** (`DiagnosticsReportTest` builds one from package names, labels, an activity name,
  an email and a token and checks none comes out): the comparison gives only figures, and the log holds only **codes**.
- **The decision log** (`DiagLog`, `DiagRing`): up to 150 lines of `source code`, newest first on screen. A code is a
  lowercase token the app makes from its own constants — `posted`, `withdrawn`, `off:switch` / `off:signed-out` /
  `off:no-channel`, `no-answer`, `held:<reasons>`, `skipped:<reasons>` (`Decisions`); anything else (a dot, a capital, a
  space, an `@`, over 64 characters) is stored as `redacted`. **Never pass a name, a package, a label or server text** to
  `DiagLog.record`. The same decision again from the same source adds to its line ("×12 since 14:02"), written at most once a
  minute; a new decision is written at once. Kept across sign-outs and account switches: it is the phone's, not the person's.
- **Who records what:** the seven nudges after each evaluation (off and why, no answer, posted, withdrawn; held with its
  reasons — exact for the start ramp and the block-end heads-up, read from the inputs for the drift and break nudges; the
  chime's and loop check's `skipped`; each daily-limit stage's claim answer, `approaching:claimed`; the heads-up's
  `left-to-desk`, `note-queued` / `note-empty`, source `block-end`), the ramp's and the heads-up's wakes (`alarm:late-3m`), the watcher
  (`started:<reason>` / `start-refused:<reason>`, the reasons being the features' constants), push (`received`,
  `dropped:signed-out`, `dropped:unreadable` — never its words or kind), the update check, the widget's draws, pauses, and the
  sync's first read of a notification interruption (`interruptions-read`, prompt 15's event 12). A new feature that decides
  something worth checking on a device records it the same way.
- **The reports** are the `SyncReport` each run writes, the last 20, beside the status screen's one.
- **"Usage log reaches back to …"** (`UsageLogReach`, item 5): the log's first event, beside the first run's 7 days, to decide
  whether `FIRST_RUN_BACKFILL_MS` is worth widening. `queryEvents` answers with a whole window, so one-day windows are
  probed from 60 days ago forwards and the first non-empty one ends it.

### Privacy and logging
- No email, name, password or token in logs. The OkHttp logger is `BASIC` in debug and off in release, with
  `Authorization` redacted. **Never `BODY`**: the login body is the password, auth bodies are tokens, a sync body
  is every app the person used.
- Package names and app labels are personal (they say what someone does on their phone); don't log them either. So is
  which apps notify and when (prompt 15): never logged, and a notification's text is never read at all.
- A suggested to-do's title and its priority's text (prompt 43) are the user's own words: never in a log, the decision log or a
  notification.

### Device identity
- `deviceId` is kept once stored. New installs use `"android-" + ANDROID_ID` (stable across reinstall, scoped to
  the signing key since Android 8), so a reinstall does not re-send its backlog as a new device and double the
  dashboards. Changing an existing install's id re-keys its dedup — don't.

## Shell

This is a Windows machine: use PowerShell. Never round-trip a file through the shell
(`Get-Content | Set-Content` and the like); edit files with the editor tools. .NET file APIs called from
PowerShell resolve relative paths against the process directory, not `Set-Location` — use absolute paths.
