# AdhdTimeOrganizer — Android usage tracker

Reads the phone's usage-event log (`UsageStatsManager`), builds per-app sessions, and sends them to the
AdhdTimeOrganizer server (`POST /api/tracker/android/sync`) every 15 minutes from WorkManager.
Kotlin, Views (no Compose), Retrofit + OkHttp + Gson, Room, no DI container. minSdk 29, target 35.

The server is `../../RiderProjects/AdhdTimeOrganizer` (Tracking slice: `AdhdTimeOrganizer.Tracking/`, start
with its `docs/summary.md`). The desktop tracker is the sibling `../../RiderProjects/AdhdTimeOrganizer.ActivityTracking.Desktop`
— same server, same rules, read its `CLAUDE.md` for the shared ones. Ideas for what to build next are in
[docs/ideas.md](docs/ideas.md); the follow-up work is planned as clean-context prompts in
`../../RiderProjects/AdhdTimeOrganizer/review/androidTrackerPrompts/` (start with its `00-README.md`).

## Read before you edit

This file holds what every task needs. The full rules, with their reasons and decisions, are in `docs/claude/`. **Read the file
for the area you're about to touch before you edit it**: most of these rules fail without an error when broken. A reference to
a section of `CLAUDE.md` (in a comment, a script or a prompt) means the section in this table.

| You're about to touch… | Read | Sections in it |
|---|---|---|
| anything you can't place: the full file-by-file map; a Room entity or schema; `receipt/`, `util/` | `docs/claude/layout.md` | *Layout* |
| the version, `scripts/test-release.ps1`, `scripts/prod-release.ps1`, signing, `CHANGELOG.md`, `update/` (the update check) | `docs/claude/releasing.md` | *Versioning* |
| what goes over the wire, `SyncLimits`, `BatchSender`, `ResponseClassifier`, the wire samples | `docs/claude/wire-contract.md` | *The wire contract* |
| `SessionBuilder`, pickups, derailments, a cursor, the outbox, `SyncEngine`, WorkManager | `docs/claude/sessions-and-outbox.md` | *Sessions and the cursor*, *Durability and threads* |
| sign-in, token refresh, Google sign-in | `docs/claude/auth.md` | *Auth* |
| `notify/`: a channel, a permission, "Sync blocked", hibernation, the phone maker's background killer | `docs/claude/notifications.md` | *Notifications* |
| `watch/`: the watcher, its notification, the block countdown | `docs/claude/watcher.md` | *Foreground watcher* |
| `now/`, the 10-minute gap between nudges (`NudgeGap`), `nudge/`. **Read it for any nudge**, with the nudge's own file | `docs/claude/nudges.md` | *`/now` — what every nudge asks first*, *Nudges together*, *Nudge outcomes* |
| `breaks/` | `docs/claude/break-nudge.md` | *Break nudge* |
| `drift/`, `ramp/` | `docs/claude/drift-and-ramp.md` | *Drift nudge*, *Start ramp* |
| `blockend/`, stop notes | `docs/claude/block-end.md` | *Block-end heads-up* |
| `focus/`, Do Not Disturb, the grey screen | `docs/claude/focus-mode.md` | *Focus mode* |
| `budget/` | `docs/claude/daily-limits.md` | *Daily limits* |
| `charge/` | `docs/claude/parked-at-night.md` | *Parked at night* |
| `chime/` | `docs/claude/time-chime.md` | *Time chime* |
| `loops/`, the "Phone away" timer | `docs/claude/loop-check.md` | *Loop check* |
| `capture/` | `docs/claude/capture.md` | *Quick capture* |
| `pause/`, the widget and its "Fits now" line, the "Do this next" card | `docs/claude/pause-and-widget.md` | *Pause tracking*, *Widget and pause tile* |
| `health/`: the Meds and Energy tiles, the dose queue, the widget's Health rows, the morning energy question | `docs/claude/health.md` | *Health* |
| `today/Totals*` | `docs/claude/counted-vs-android.md` | *Counted vs Android* |
| `push/`, Firebase | `docs/claude/push.md` | *Push from the server* |
| `review/`, `mapping/`, `ignore/` | `docs/claude/mapping.md` | *Evening review of unmapped time*, *Mapped apps*, *Ignored apps* |
| `diag/`, the decision log | `docs/claude/diagnostics.md` | *Diagnostics* |

**Keeping this file short:** it loads into every session. A new feature's rules go in its `docs/claude/` file (a new file gets a
row above, and new source files a row in `layout.md`). Only a rule that applies to every task belongs here.

## Layout

Under `app/src/main/java/com/timeorganizer/usagetracker/`, one package per feature (the table above names most of them). A
feature is usually a **pure** policy (`…Policy`, `…Rules`, `…Schedule`: no clock, no Android types, unit-tested), a `…Monitor`
that runs it, a `…Notifier` and a `…Preferences`. The core is `usagestats/` (log → sessions), `sync/` (outbox → server),
`data/` (Room, prefs, Retrofit), `auth/` and `worker/`.

`app/schemas/` holds Room's exported schemas. Commit them with any entity change and write a real migration; no test runs one.
The first build of a new database or schema version can fail `kspReleaseKotlin` with a `JsonDecodingException`: run it again.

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

## Rules that hold everywhere

The short form. Each is explained, with its exceptions, in the file named.

**The wire** (`wire-contract.md`)
- A refused batch is lost data: every server rule for a session is mirrored in `SyncLimits` and applied before a session enters
  the outbox. When the server's validator changes, change `SyncLimits` with it.
- Only a payload complaint (400/413/422) may drop a row, bisected down to it. Every other status waits; never drop on a 404.
- The phone may meet an older server: a missing field or acknowledgement means "not known", never a failure or "stored".
- Activity mapping happens only on the server. Package names are identity: never rewrite one.
- A wire change starts on the server. `AndroidTrackerWire.samples.json` is an identical copy of the server's; keep exactly one here.

**Sessions, durability, auth** (`sessions-and-outbox.md`, `auth.md`)
- Policies and `SessionBuilder` stay pure: no clock, no Android types. Pass the time and the events in.
- Nothing is sent that is not in the outbox first, and the rows and the cursor commit in one transaction. The cursor rests at the
  start of the earliest open session, never at the latest event.
- A different account signing in drops the outbox and every per-account store (`SyncEngine.onSignedIn`): a new store joins that
  list, or its section says why it stays.
- Only the server refusing the refresh token (400/401/403) signs out. Deploy the server before a build that relies on it.

**Nudges and platform calls** (`nudges.md`, `notifications.md`, `watcher.md`, `focus-mode.md`)
- Each purpose has its own channel and notification id. A channel's sound and vibration are fixed once it exists. Every post goes
  through `Notifications.post`.
- A nudge asks the server through `NowClient` / `NowFacts` only, keeps the 10-minute gap (`NudgeGap`) unless its section exempts
  it, and records its post, answer and take-down in `NudgeLog`.
- The watcher never records time; sessions come only from the sync's read of the usage log.
- A flagged platform API is probed, not read off the version, and a new platform call catches `LinkageError` too: a missing
  method once made the app unopenable.
- No new sensitive or restricted permission without asking the owner first.

**Versions and secrets** (`releasing.md`)
- Never edit `versionCode` / `versionName` by hand; `scripts/test-release.ps1` changes them.
- Never uninstall the app from a phone: that deletes the outbox.
- Never commit, read or name in a command the release signing key, its passwords or its path; a hook blocks it.
- Push a tag, publish a build or run a production release only when the owner asks.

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
