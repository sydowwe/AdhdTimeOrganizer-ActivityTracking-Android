# Android tracker — ideas

What could come next for the phone tracker, beyond the 2026-10-18 fixes (session building per app, the
open-session cursor, the Room outbox, server-rule mirroring, auth that survives a bad network, 2FA, the status
card). The desktop tracker's list is `../../RiderProjects/AdhdTimeOrganizer/review/ideas.md`; the ones that
carry over are restated here with what changes on a phone.

Each idea lists **why** it matters for an ADHD time organizer, **how** it could be built on what exists on both
sides, and the **catches** worth deciding up front. Rough order: value first.

Two constraints shape almost every idea below:

- **The phone does not know what an app *means*.** Mapping a package to an activity happens only on the server
  (`AndroidMappingRuleSet`). Any feature that needs "this is YouTube = Distraction" asks the server, or gets it
  pushed down — it never re-implements the matcher.
- **The phone's nudges are decided on the phone.** Since prompt 22 (2026-10-30) the server can push the app too (its
  `NativePush` channel over FCM, #10), but that carries the server's own notifications — reminders, timers, desk-crossed
  limits. A nudge about what the phone is doing right now stays a local notification: prompt, and working offline.

---

## 1. Focus-block nudge — "you planned Thesis until 11:30, Instagram is open" — built 2026-10-28 (prompt 08)

**What was built.** The drift nudge: during a planned block, once `/now`'s distraction apps have been in front for 30 s
(time in several adds up; a minute away starts over), one nudge per block — "Planned: Thesis until 11:30 · Instagram is
open." — with Back to it (home screen) / Switch plan (the web planner) / 5 more minutes. An app mapped to the block's own
activity doesn't count. Held, never dropped, during calls, DND, car mode, quiet hours, a "Phone away" timer and the 10 min
after another kind of nudge (the new shared gap). Off by default. See `CLAUDE.md` → "Drift nudge" and "Nudges together".
The design below is kept as it was written; where it differs (one nudge per block, not per package; the watcher instead of
a WorkManager job at the block's start) the built one is in `CLAUDE.md`.

**Not built, still open.**
- **Apps mapped to another activity** (Email during a Thesis block) as drift. Left out: judging "off plan" fairly needs the
  server's per-minute verdict, which the phone's time doesn't get until the sync; unmapped apps stay neither on nor off.
- **The grace and the gap as settings** (30 s and 1 min are constants), and a grace per app.
- **Car mode for the other nudges**: only drift reads it today; the chime and the loop check might want it too.
- **Activity Recognition for driving** (Play services + a permission) if car mode proves too narrow.
- **Opening the block's timer** from Back to it (`?track=<id>`, as the start ramp's Start now does).

**Why.** The planner knows what the user meant to do right now; the phone sees them open the app that derails
it. A phone is where drift happens fastest — one notification, one tap, twenty minutes. Catching it at the
moment of opening is worth far more than seeing it on tomorrow's dashboard.

**How.**
- **Server:** `GET /api/tracker/android/now` returning the planner block covering *now* (activity,
  end time) and the user's **distraction list resolved to packages**: every exact-package android rule whose
  target activity/category the user flagged as a distraction. Exact packages only — that is a set lookup, not a
  matcher, so the single-matcher rule holds. Pattern rules stay server-side; the phone simply doesn't nudge on
  them.
- **Phone:** fetch it at block start (WorkManager one-off scheduled at the block's start) and cache it. Detecting
  the open needs either polling `queryEvents` for the last few seconds every ~10 s while a block is active (a
  short-lived foreground service with a "Focus block running" notification — honest and allowed), or an
  `AccessibilityService` (instant, but a heavy permission that Play scrutinises — avoid).
- Show a local notification: *"Planned: Thesis (until 11:30). You opened Instagram."* Actions: **Back to it**
  (go home), **Switch plan** (deep link to the planner), **5 minutes** (snooze this package for the block).

**Catches.**
- Off by default; at most one nudge per package per block; never during a call (`AudioManager.mode`), never
  while driving (Android Auto projection), respect DND.
- The foreground service needs `FOREGROUND_SERVICE_SPECIAL_USE` (or `_DATA_SYNC`) on Android 14+ with a
  declared reason — decide which before building.
- Must not count time itself. The service only *watches*; sessions still come from the usage log.

## 2. App-time budgets on the phone — "45 min of TikTok today, 15 left" — built 2026-10-28 (prompt 13)

**Built as** `budget/` (CLAUDE.md → *Daily limits*): the server's total with this phone's synced part swapped for its own
count from the usage log (not the outbox, which is nearly always empty between runs), said at 80 % and the limit while an
app of the budget is in front, claimed on the server first so its push stays quiet (decision 13-1). No full-screen card
(13-2), nothing more on reopening past the limit (13-3). What was left open:
- **A tap target.** The server's push opens the tracking dashboard on that day; the phone's opens nothing. `WEB_APP_ROOT` +
  the dashboard's route would do it, once the route is settled.
- **A line on reopening past the limit**, at most hourly — the rejected half of 13-3, if one notification a day turns out
  too easy to swipe and forget.
- **The bell row.** A limit the phone said writes no row in the web's notification bell (the claim stops the server's send
  entirely). A "said elsewhere" bell-only write would need a dispatcher option the framework doesn't have.
- **Say it in the UI that this isn't Digital Wellbeing** (below): ours counts the activity across devices.
- **WorkManager's expedited work** for the catch-up sync: today it is the ordinary "Sync now". Expedited work on Android 11
  and below runs as a foreground service and needs `getForegroundInfo`, which the worker doesn't have.

The original write-up:

**Why.** Budgets already exist server-side (P3-08, `ActivityDailyBudget`): a daily limit per activity or
category, 80 % warning and limit notification, fed by every source including this sync. But the phone syncs
every 15 minutes, so the "limit reached" push lands up to 15 minutes late — and as Web Push, not on the phone
where the scrolling is happening.

**How.**
- **Server:** `GET /api/activity-tracking/android/budgets` — for each budget, the exact packages that resolve to
  its activity/category (same exact-package restriction as #1), the limit, and today's total *excluding* the
  phone's not-yet-synced time (the server can't know it).
- **Phone:** add today's local, unsynced time per package from the outbox to the server's total, so the phone's
  number is ahead of the server's. Warn locally at 80 % and 100 %. Optional: a gentle full-screen "you're over"
  card when a budgeted app is opened past its limit (the same open detection as #1).
- **Sync sooner near a limit:** when a budgeted app has been foreground for a while, request an expedited sync so
  the server's budget notifications and the web dashboard catch up.

**Catches.**
- Double notification: the server also sends its budget push. Either the phone suppresses its own when it knows
  the user has Web Push on the phone's browser, or the server learns that the phone handles budgets for
  phone-only targets. Decide which one owns the notification.
- Overlaps Digital Wellbeing's app timers (see #8); ours count by *activity* across devices, theirs by app on one
  device. Say that in the UI.

## 3. Home-screen widget and Quick Settings tile — built 2026-11-04 (prompt 19), not yet seen on a device

**Why.** The lowest-effort feedback loop on a phone. "Phone today: 2 h 10 m · Planned now: Thesis" next to the
clock keeps the data in sight without opening anything. A tile gives quick pause (#6).

**What was built.** The "Phone today" widget (RemoteViews, so still no Compose in the project): today's total, labelled "this
phone today", the top 3 apps, and the block planned now or the pause going. It reads the usage log rather than the outbox,
which keeps only about the last run, and keeps its own blocks from `/now`. The "Pause tracking" tile: a tap offers the four
lengths while recording and resumes at once while paused; a long press on either tile opens the status screen. See *Widget
and pause tile* in `CLAUDE.md`; decisions in the server repo's `review/androidTrackerPrompts/decisions.md` → 19.

**Added 2026-12-16 (prompt 43, tasks gaps G1-7).** With nothing planned, the line says *"Fits now: Call the insurer"*, and the status
screen has a "Do this next" card with up to three to-dos, each opening the web app, which starts the timer. The server picks them
(`/now`'s `nextActions`). Decisions 43.

**Not built, still open.**
- **An all-devices number** ("today: 6 h 40 m, all devices"). `activity-tracking/unified/*` refuses a tracker token, so it needs
  a new `[AllowAndroidTracker]` route on `UnifiedSpan` under `tracker/android/*`, with token tests in both directions and a
  wire sample. Not on `/now`: that is polled every minute, and a day's merge doesn't belong in it (decision 19-3).
- **A "Sync now" tile.** The tile went to pause, as the prompt said it should once 17 existed.
- **A fresher total.** It is up to a sync old, about 15 minutes. The watcher could redraw it, but only while it is running
  anyway.

## 4. Unlock count and first-pickup time — built 2026-10-29 (prompt 14), server half; the web's view is a frontend prompt

**Why.** How often someone *picks up* the phone is a stronger compulsion signal than total minutes — 90 unlocks
of 30 seconds each is a different day from one long video. "First pickup at 06:12, before getting up" is a
morning-routine signal.

**What was built.** Every pickup the usage log shows (start, end, unlocked or a glance) goes to the server with the sync,
**one row per pickup** rather than per-hour counts (decision 14-1: a length and a minute are the point), through the pure
`PickupCounter` on 12's `Pickups`, with a cursor of its own. The loop check's loops go with them (#16). The server answers
`POST /activity-tracking/android/pickups`: per day pickups / unlocks / glances / short checks (< 30 s) / median unlock /
first unlock from 04:00 / last unlock / longest phone-free stretch / loops, per hour of the day, the loops by rule and
answer, and a "typically" baseline. See `CLAUDE.md` → "The wire contract" and "Sessions and the cursor".

**Not built, still open.**
- **The web's view.** The frontend prompt `prompts/activity-tracking/android-pickups-dashboard.md` in the frontend repo; it
  ends with a research step for what else the dashboard could show.
- **The morning briefing's line** (decision 14-2: left out). At wake-up time the phone's last sync is often older than the
  first unlock, and "you just picked the phone up" tells nothing. A later line could say yesterday's, or the week's trend
  ("first pickup ~40 min before you got up this week").
- **Pickups inside planned blocks** against outside them — a strong signal. Prompt 15 added the range lookup it needs
  (`IPlannedBlockLookup.PlannedOverAsync`) for the notifications; pickups weren't added to it.
- **Pickups on the phone's own status screen** ("42 pickups today, first 06:12"): the counter has everything; no card yet.

## 5. Screen time before bed — server half built 2026-10-30 (prompt 16); the web's view is in a frontend prompt

**Why.** ADHD and sleep are tightly linked, and late phone use is the most common delay. "Phone in use until 01:12
last night" is a fact the user can't easily see anywhere else.

**What was built (server only, no phone change).** The night is the server's sleep night: the day's bed time (its own
calendar row, else `DefaultBedTime`) to the next day's wake-up, after midnight when bed time is at or before the wake-up.
The stored sessions inside it give the minutes after bed time, "in use until" (the end of the first run of use, split by a
phone-free hour) and the top apps, on each day of `POST /activity-tracking/android/pickups` (`night`), and a morning-briefing
line — "Phone in use until 01:12 last night", a time, never the minutes — from 30 minutes after bed time, riding only on a
briefing that goes out anyway. Every stored app counts: ignore an app to leave it out. The web's view was added to the
frontend prompt `prompts/activity-tracking/android-pickups-dashboard.md`. Decisions: the server repo's
`review/androidTrackerPrompts/decisions.md` → 16.

**Not built, still open.**
- **A wind-down nudge** at bed time − 15 min while a distraction app is in front (decision 16-5: a later prompt, not 16).
  What it needs: the day's bed time on `/now` (beside `nextWakeUpAt`, the same calendar read), a `wind_down` channel, its place
  in the 10-minute gap between nudge kinds (`NudgeGap`, probably waiting like drift), the watcher armed from the sync before
  bed time as the drift nudge arms for the next block, and its buttons (*Putting it down* / *5 more minutes*). Wait until
  the nudges already built have been seen on the phone.
- **A setting to leave an app out of the night only** (an e-reader, a meditation app) without ignoring it everywhere.
- **The laptop after bed time** — the desktop tracker's minutes through the unified dashboards; the briefing would then say
  "screens", not "phone".
- **Syncs at night**: Doze defers the 15-minute sync, so a briefing at wake-up can miss the night's last minutes. Whether it
  does on the owner's Xiaomi is not yet seen.

## 6. Pause and privacy before upload — pause built 2026-10-29 (prompt 17), not yet seen on a device

**Why.** (From the desktop list.) A phone carries the most private usage there is — dating, health, banking,
messaging. "It never leaves the phone" beats "it's deleted on arrival".

**How.**
- ~~**Pause for…**~~ — **done (prompt 17, 2026-10-29)**: 15 min / 1 h / until morning (the planner's wake-up, from `/now`) /
  until I resume, from the status screen; a "Tracking paused · Resume" notification while it runs. Sessions clipped at the
  pause's edges, everything else touching it dropped, no cursor moved; nudges run on; no marker on the server; an empty sync
  every 6 h while paused. See *Pause tracking* in `CLAUDE.md`. The tile starts one too (#3, prompt 19).
- ~~**Never-send list**~~ and ~~**sync server ignore rules down**~~ — **done (prompt 26c, 2026-10-25)** as one
  thing, decided with the owner: there is no phone-only kind of ignore. Ignoring is the server's ordinary rule
  (`PUT tracker/android/ignored/{packageName}`), the phone downloads every rule (`GET tracker/android/rules`, exact
  packages only since 26a) and drops the ignored packages before the outbox. See *Ignored apps* in `CLAUDE.md`. The
  generic `"private"` package was not built.

**Catches.** Dropping sessions silently changes totals; make "private" vs "drop" an explicit choice — decided "drop"
for the pause (decision 17-2: a "paused" marker would itself say something private happened). Paused time must not
look like the tracker went silent — the empty sync is built.

## 7. Notification-interruption counts — built 2026-10-29 (prompt 15), not yet seen on a device; the web's view is a frontend prompt

**Why.** Notifications are the main way a phone pulls someone out of focus. "Slack interrupted you 34 times
today, 9 of them during your Thesis block" is directly actionable (mute it during blocks).

**What was built.** The usage log's `NOTIFICATION_INTERRUPTION` (12) — a notification that sounded, vibrated or peeked — read
for its package and instant only, **never its text** (decision 15-5). The constant is `@SystemApi` (the SDK hides it, which
the prompt didn't know); the platform blanks only the channel id for an app like this one, so the event should arrive. The
pure `DerailmentLinker` turns them into **derailments**: the app opened within a minute, until the user went back to the app
they were in, the screen went off, or two hours (decision 15-2: on the phone, which has the timing). Both go to the server one
row each (decision 15-3), in requests of their own after the pickups; `POST /activity-tracking/android/interruptions` answers
per day, per hour, per app, the longest derailments, and per planned activity the interruptions inside its blocks. See
`CLAUDE.md` → "The wire contract" and "Sessions and the cursor".

**Not built, still open.**
- **Seeing it on a device.** Whether MIUI (or any OEM) writes the event at all: `adb shell dumpsys usagestats` lists
  `NOTIFICATION_INTERRUPTION` rows if it does; then the `android_notification_interruption` rows on the test DB. If it
  doesn't, the alternative is a `NotificationListenerService` reading only package and instant — a Play-sensitive
  permission and a privacy ask; decide with the owner first.
- **The web's view.** The frontend prompt `prompts/activity-tracking/android-notifications-dashboard.md` in the frontend repo.
- **Acting on it from the phone:** "Slack interrupted 9 times in Thesis — mute it during blocks?" (Android can't mute
  another app's notifications without a listener; it could open that app's notification settings, or suggest DND rules).
- **A baseline** ("typically 40 a day"), as the pickups dashboard has.
- **Pickups that weren't opened by a notification** against those that were: a pickup within a minute of an interruption
  that opened something else is today neither a derailment nor counted apart.

## 8. Digital Wellbeing overlap

**In the app since prompt 20 (2026-11-24):** the status screen's "Today" card, the "Counted vs Android" screen with the
"why they differ" list, and the Digital Wellbeing shortcut there (not beside the budgets card). See `CLAUDE.md` → *Counted vs
Android*. The web's android dashboard explains the same rules in an info tooltip beside its title (frontend `ab9bc690`).
The flagged gaps are in the diagnostics export since prompt 24 (figures only, no app names). **Still open:** gaps kept over days,
if one phone's figures turn out to differ systematically.

**Why.** Users will compare our phone total with Digital Wellbeing's and they will differ. If we don't explain
why, they'll distrust both.

**How.**
- Document the differences on the android dashboard's info tooltip and in the app: we drop glances under 5 s,
  merge returns within 2 s, count split-screen apps both, don't count PiP, and end sessions at screen-off; DW has
  its own rules and counts some system UI.
- Offer "open Digital Wellbeing app timers" as a shortcut next to our budgets (#2) — DW's timers *block* the app,
  ours nudge. They complement.
- Optional: `UsageStatsManager.queryAndAggregateUsageStats` gives the OS's own per-app totals for a day; showing
  "OS says 2 h 31 m, we counted 2 h 18 m" on the status screen is a cheap accuracy check (and a good bug detector).

**Catches.** DW can't be read directly; aggregated stats are coarse (bucketed, sometimes off by an hour around
day boundaries). Use them as a sanity check, never as data.

## 9. Distribution, updates and client version — built 2026-11-03 (prompt 21), not yet run against production

**Why.** (From the desktop list.) Every fix only reaches a phone that gets the new APK. Today that means building
it from Android Studio.

**How.**
- **Self-hosted, chosen 2026-11-03 (prompt 21)** over Play internal testing (`QUERY_ALL_PACKAGES`,
  `PACKAGE_USAGE_STATS` and `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` would each need a declaration and a review) and
  GitHub Releases (workable — the repo is public — but the phone's check would then depend on GitHub's API and its
  anonymous rate limit, and the upload on `gh` auth on this PC). `prod-release.ps1` uploads the APK to production's database; the release build
  checks `android-release/latest` once a day and opens the download in the browser, so "install unknown apps" is the
  browser's, granted once, and the app asks for no install permission (`CLAUDE.md` → *Versioning*).
- **Send the client version** — built 2026-10-30 (prompt 25): `X-Client-Version: android/1.4.0 (7)` on every request;
  the server keeps it on `TrackerSourceStatus` and calls a silent old build "out of date" (`CLAUDE.md` → *The wire
  contract*).
- A minimum-version gate (426) for wire-contract changes — still a design only. The advisory minimum is raised by the
  owner only for a wire change or a fix an old build would blame on the app (decision 21-3).

**Catches.** The release signing key — set up 2026-10-30 (prompt 25): kept outside the repo, read from
`keystore.properties`; losing it still means users must uninstall (and lose the outbox) to update (`CLAUDE.md` →
*Versioning*). Settled 2026-11-03: the channel and the in-app update check (prompt 21). Still open: the first real
upload, once production runs the server's `android-tracker` work and has `ANDROID_RELEASE_UPLOAD_KEY`.

## 10. A push channel to the phone (FCM) — built 2026-10-30

Built by prompt 22: the server's `NativePush` channel (the device table and every delivery rule in `Sydowwe.Notifications`,
the FCM transport in the opt-in `Sydowwe.Notifications.Fcm`), the "Phone app" column in the web app's notification
settings, and the phone's registration, channels and buttons. See `CLAUDE.md` → *Push from the server*. The phone's own
nudges (#1, #2, …) stay local, deliberately: decided here, they are prompt and work offline.

**Not built, still open.**
- **Setup outside the code:** a Firebase project with this Android app, its values in `firebase.properties`, and its
  service-account key on each server (`FCM_SERVICE_ACCOUNT_FILE`). Until then the column reads "not set up".
- **A "late" line** for a delivery held by quiet hours (the server sends `originallyDueAt`; the phone shows nothing of it yet).
- **The notification's subject** (`subjectKind` / `subjectId`) to open the web app on the exact item, as its bell does; the
  phone opens the producer's route or the web app's root today.
- **A status-screen line** saying whether push is set up and registered.

## 11. "Sync blocked" notification

**Why.** The status card explains a stall only when the user opens the app. Usage access revoked, signed out,
or nothing sent for a day — each silently stops the data, and the server's
tracker-silence push needs 48 h and a browser.

**How.** Local notification from `SyncEngine.run` when the report's state is `SIGNED_OUT` or `NO_USAGE_ACCESS`,
or `WAITING` for more than 24 h with sessions pending. Once per condition, cleared when it resolves. Needs the
`POST_NOTIFICATIONS` runtime permission (Android 13+), requested from the status screen with an explanation.

**Catches.** Don't nag: once per condition per day at most.

## 12. Browser-based sign-in — replaced by native Google sign-in, 2026-10-29

> **Built differently (prompt 23):** no browser. "Sign in with Google" through Credential Manager sends an ID token to
> `POST auth/tracker/login/google`; the password form gains autofill hints and an asset link to the web app, so Google
> Password Manager offers the web's saved sign-ins. See `CLAUDE.md` → *Auth*. What follows is the original idea.

**Why.** (From the desktop list.) Accounts created with Google have no password. The phone can't sign them in.

**How.** Custom Tabs + an app-link redirect (`https://…/auth/android/callback`) or a custom scheme, PKCE, and a
server endpoint pair to issue and exchange a one-time code for the usual tracker token pair. Same server work
as the desktop's loopback flow — build them together.

**Catches.** Revisits the 2026-10-12 decision against pairing codes; decide it explicitly. App links need
`assetlinks.json` on the server's domain.

## 13. Evening review of unmapped phone time — built 2026-10-19

**Why.** Every nudge, budget and attribution depends on packages being mapped to activities, and unmapped phone
time is invisible in History. A two-minute evening ritual — "1 h 40 m on your phone today isn't mapped: Reddit
50 m, Chrome 30 m" — raises coverage where the time actually went, one tap per app.

**What was built.** A local notification at the user's evening-shutdown moment opens a review screen: one card per
unmapped app, mapped with a tap to the activity the user's timers suggest, to another they pick, ignored,
snoozed or skipped. See `CLAUDE.md` → "Evening review" for the rules; the server side is the Tracking slice's
`AndroidTrackerUnmappedEndpoint` / `CreateAndroidTrackerRuleEndpoint`.

**Built since (prompt 27, 2026-10-26).** Mapping is managed from the phone. "+ New activity" in every picker (an
existing role, "Phone app" by default, an optional existing category, the distraction flag as follow / yes / no). A
"Mapped apps" screen to change, unlink or flag each mapping, and to map a recently used app before it is ever unmapped.
App-category links filter the picker. "Also add this week's time" when mapping (today + 6 days before). Snooze on a
review card. The review and "Mapped apps" are both on the status screen.

**Not built, still open.** A line about it in the web evening-shutdown push (the push would have to stop being
"tomorrow only"; a web push also cannot deep-link into this app). Mapping by app *label* or pattern stays a web-app
thing on purpose, and so do roles, categories and un-archiving an activity.

## 14. Breaks that don't end — built 2026-10-27

**Why.** A "quick break" from the desk turns into 40 minutes on the phone. Digital Wellbeing doesn't know about the desk
and the desktop tracker doesn't know about the phone; the server sees both. The desk going quiet and the phone coming out
is a break starting, with a known start and a known thing being left.

**What was built.** The first phone reader of `/now` (`now/NowClient`, `NowFacts`) and a pure `BreakPolicy`: once the
break has run its length (5–30 min, default 10, counted from the desk's last minute), one nudge — "Break's been 25 m.
Thesis is still open on your desktop." — with Back to it / 5 more minutes / I'm done for now; silent during calls, DND,
quiet hours, away days; cleared when the desk is used again. The watcher runs through planned blocks and for 30 min after
desk use so a pickup is seen within seconds. See `CLAUDE.md` → "Break nudge". The server needed no new field: `/now`'s
desk part (prompt 06) already said when the desk stopped, what it was and whether it was on the plan.

**Not built, still open.**
- A *planned* break. The planner has no break concept; a gap between two blocks could be one ("break until 11:00"), which
  would set the length and the subject (the next block) instead of the setting.
- Acting on "Back to it" beyond ending the nudging — e.g. opening the web app's timer for the block (`?track=<id>`), the
  desktop start ramp's link.
- Telling a dead desktop tracker from a break. `/now` can't (idle, a shut laptop and a stopped tracker look the same);
  `TrackerSourceStatus` is hourly. A desk whose tracker stopped mid-block reads as a break that never ends.
- A sooner end: the desk's return is seen within a minute while the phone is in use or a nudge is up, otherwise at the next
  sync.

## 15. Time chime in distracting apps — built 2026-10-27

**Why.** Time blindness: twenty minutes of scrolling feels like three. A budget speaks once, at the limit; a soft chime at
each interval of staying in the app keeps time visible without blocking anything.

**What was built.** A short buzz and a self-clearing heads-up — "15 m on Reddit" — at each interval (5–30 min, default 15,
never escalating) while the chosen apps stay in front; the chosen apps count as one stretch, a gap of up to 3 min pauses
it, a longer one starts over; skipped during calls and DND. The apps are the server's distraction apps (followed as the
flags change, each one can be unticked) plus any ticked by hand. See `CLAUDE.md` → "Time chime".

**Not built, still open.** Everything is one setting for all chosen apps today; each of these could become per app:
- **A separate count per app** instead of one stretch across the chosen apps (Reddit and Instagram each from zero).
- **An interval per app** (5 min for TikTok, 30 for YouTube).
- **The notification style per app** (heads-up or only a buzz). A vibration-only mode was considered and left out
  (2026-10-27): it needs `VIBRATE` and its own checks of silent mode and the system's notification-vibration setting.
- **Escalation**, either kind: chimes closer together the longer the stretch runs (15, then +10, then every 5), or a heavier
  chime after an hour (one that stays until dismissed, a longer buzz). Left out because a chime that nags gets its channel
  muted, and then it does nothing.
- **The server's silence.** Quiet hours and away days don't mute the chime today (it never asks the server at chime time,
  and scrolling past bedtime is exactly the time-blind stretch). Options: honour away days; or *strengthen* the chime after
  the user's bedtime rather than mute it (#5's wind-down nudge).
- **The reset gap as a setting** (3 min today, a constant).

## 16. Pick-up loop check — built 2026-10-27

**Why.** Per-app totals hide the loop: pick up → feed → put down → pick up again 90 s later, six times in ten minutes, or a
chain of apps hopped through without purpose. That pattern *is* the derailment, and spotting it needs no app→activity
mapping at all.

**What was built.** One check-in per loop — "6 pick-ups in 10 minutes · Want to put the phone away for 20?" with Put it
away / I'm fine / Not today — when the phone is unlocked 6 times in 10 min, or 6 apps are hopped through in 5 min with none
used over a minute. "Put it away" runs a "Phone away" timer (10 / 20 / 30 min) that sounds when it is up. Chat apps ticked
under "Apps that don't count" make no pickups. Loops are kept on the phone for 30 days. Off by default; the watcher runs
while it is on. See `CLAUDE.md` → "Loop check".

**Since prompt 14 (2026-10-29) the loops are sent** with the sync, to `android_pickup_loop` on the server; the pickups
dashboard counts them per day and per hour and by rule and answer ("3 loops today, mostly 21:00–23:00" is read off it).

**Not built, still open.**
- **The thresholds as settings.** 6 unlocks / 10 min and 6 apps / 5 min / 60 s are constants, chosen conservative before any
  data. Tune them from a week of stored loops first; a setting only if one size really doesn't fit. **Since prompt 29
  (2026-11-30) there is data:** each check-in's answer and the unlocks in the 30 min after it reach the server
  (`tracker_nudge`, `POST activity-tracking/android/nudges`).
- **Telling a chat from a loop without the list.** The log can't (same timing). A `NotificationListenerService` (prompt 15's
  notification interruptions) could see that a pickup followed a message, and not count it; it is a permission of its own.
- **Pre-ticking the obvious chat apps** — the default SMS app (`RoleManager.ROLE_SMS`) and the dialer — instead of starting
  with nothing ticked.
- **Using the server's distraction flags** to weight a loop ("6 pick-ups, 5 of them Instagram"), or to check in sooner when the
  loop is in distraction apps. Left out: the check must work without knowing what an app is. (The flags are kept for every
  nudge in `now/KeptDistractions` since prompt 08.)
- **An exact away timer** (on the minute) needs the "Alarms & reminders" permission on Android 14; the inexact one may come a
  little late in Doze. A reboot during the timer loses its sound.
- **The server's silence.** Like the chime, quiet hours and away days don't mute it; honouring away days is an option.
- **Ending the away timer early** (a "Back now" on the card), or saying something when the phone is picked up during it.
  Left out so the timer never shames.

## 17. Start ramp — "Thesis starts now. Start the timer?" — built 2026-10-28 (prompt 10)

**Why.** Starting is the hard part with ADHD; a drift nudge arrives after the slip. At a block's start one tap turns the
plan into a running timer.

**What was built.** At a planned block's start (an alarm, or the next pickup / sync, "started 20 min ago", while 10 min are
left) one notification with Start now / In 2 min / Not this one. Start now starts the block in the planner
(`tracker/android/start-block`) and opens the web app's `?track=<id>`, which starts the countdown. Which blocks: every block,
all but Optional (default) or Critical only, from the planner's importance. Not this one cancels the block in the planner
(`tracker/android/skip-block`). Skipped when the block is already started or was worked on at the desk; held while the desk is
in use, while a timer or stopwatch runs and under the usual silences. On by default. See `CLAUDE.md` → "Start ramp".

**Not built, still open.**
- **Web Push to the installed PWA** instead of, or beside, the app. Considered with the owner on 2026-10-28: the server's
  notification module already sends "your block starts in 10 min" with Start / Skip, and a "starts now" kind would reach
  every subscribed device. Not chosen because the owner's account had no push subscription on the test server at all, Web
  Push delivery on the Xiaomi was unproven, Chrome shows at most two action buttons, and it wouldn't join the phone's
  10-minute gap. **Worth doing separately:** install the PWA on the phone, allow notifications, and check delivery with the
  server's `POST /notification/test` (admin) — the planner's existing pushes would then reach the phone too.
- **An exact wake.** The alarm is inexact (`setAndAllowWhileIdle`): in Doze it can come late, and then the in-process look
  (a phone in use) or the next sync says it in the late form. On the minute needs `SCHEDULE_EXACT_ALARM` ("Alarms &
  reminders", denied by default on Android 14) — a permission the owner hasn't been asked about.
- **Skip short blocks** (under 15 min, say). A 10-minute email block may still be worth the nudge; left until the ramp has
  been lived with.
- **"Not today"** on the notification. Android shows at most three buttons, and the three are taken.
- **Per-activity exclusions** ("never for Lunch"). Importance covers most of it.

**Built since (2026-11-08):** Not this one as Skip in the planner, a running stopwatch holding the ramp, the desk's use holding
rather than settling, and the desktop following the importance choice (server `review/androidTrackerPrompts/decisions.md`, 10-11
to 10-15).

---

## 18. Quick capture — park a thought in two taps — built 2026-10-28 (prompt 18)

**Why.** Mid-focus, a stray thought ("email the landlord") either derails the block or is lost. Capturing it instead of
acting on it is a standard ADHD technique, and the phone is always at hand.

**What was built.** The "Capture" Quick Settings tile, the app icon's long-press shortcut and "Save to Inbox" in the share
sheet. The thought is queued in `capture.db` and sent to `POST tracker/android/capture`, which makes it a to-do on the user's
capture list ("Inbox", made on the first capture). Never lost offline or signed out. See `CLAUDE.md` → "Quick capture".

**Not built, still open.**
- **The desktop's hotkey** (desktop prompt 08): the same route, moved to `/tracker/capture` with both trackers' attributes —
  one route, never a twin. The phone's path changes with it (one line in `ApiService`).
- **Choosing the capture list in the web app.** The server has the setting (`UserTodoListSettings.CaptureTodoListId`) but no
  picker writes it; until one does, captures go to "Inbox". A frontend change, raised with the owner.
- **A triage view** (an "inbox" page that sorts captures into lists, dates and priorities). Decided against for now (18-3):
  the Inbox is an ordinary list, and "Move to list" already exists.
- **Editing a share before it is saved.** A share saves at once (two taps); a "Save and edit" path would cost a third.
- **Capture from a nudge** ("park the thought that pulled you away" on the drift nudge). Android shows three buttons and the
  drift nudge's are taken.
- **Voice capture** (a tile long-press into speech recognition). The keyboard's own mic does it today.

---

## 19. Block-end heads-up — "Thesis ends in 5 min · Next: Email at 11:30." — built 2026-11-30 (prompt 33), not yet seen on a device

**Why.** The start ramp helps someone start a block; nothing helped them stop. A block ends unnoticed and the next starts late;
transitions are where ADHD loses the most time. The desktop has had it since 2026-11-23 (desktop prompt 24); the phone is where
a block spent away from the desk is lived.

**What was built.** The desktop's `BlockEndPolicy` for the phone: 5 min before the end of a block the user is in (started, the
desk on plan inside it in the last 10 min, or an app mapped to its activity in front on the phone in the last 10 min), one
silent notification on its own `block_end` channel, with **OK** and **Note where I stopped** (an inline reply into the shared
`POST tracker/stop-note`, queued in `capture.db`). Blocks of 20 min or more, its own filter (All but Optional). The desk speaks
when it was in use as the warning came due; the phone otherwise, once the desk is idle. A next block starting within 10 min of
the end is announced to the phone's ramp, which waits 3 min into it. The ramp leads with "Last time: …". Decisions 33-1 to 33-4
in the server repo's `review/androidTrackerPrompts/decisions.md`; see `CLAUDE.md` → "Block-end heads-up".

**Not built, still open.**
- **"10 more minutes".** No tracker route extends a block (the desktop left it out for the same reason). A shared
  `POST tracker/extend-block` adding to the current end is the follow-up if it's missed.
- **A cross-device "already warned".** The phone can't tell that the desk spoke; it infers it from the desk being in use when the
  warning came due. A desk whose own heads-up is off, or filters differently, then says nothing and neither does the phone.
  A `/now` field for the desk's last heads-up (block id) would make it exact.
- **The desk's ramp after the phone's heads-up.** Only the phone's ramp is announced; someone who heard it on the phone and then
  sits down at the desk can still get the desk's ramp at the next block's start.
- **Blocks lived away from both screens** (paper, a call, an errand) that nobody started: no evidence of being in them, so no
  warning. Starting the block (the ramp's Start now) is the way in.
- **An exact wake**, as for the ramp: `setAndAllowWhileIdle` may come a few minutes late in Doze; held past the last minute
  the warning is let go.
- **The stop-note request on the wire sample.** `POST tracker/stop-note` is pinned in the desktop's sample (`stopNoteRequest`,
  `stopNoteRefused`), not in the android one, so a rename would read as a 400 here. Adding it is a server test-resource change.
- **Seeing the queue.** A note waiting to be sent (offline) shows nowhere; captures have the Quick capture card's count.

---

## 20. Which nudges work — built 2026-11-30 (prompt 29), not yet seen on a device; the web's card is a frontend prompt

**Why.** Seven kinds of nudge, each tuned by guesswork. Without knowing what followed each one, nobody can tell which help and
which are noise — and the loop check's thresholds said "tune from data first" with no data to tune from.

**What was built.** Every nudge writes a row on the phone (`nudges.db`): when it went up, the answer (a button, a swipe, gone on
its own, withdrawn) and what followed — drift and the chime: left the apps within 2 min; a limit: minutes in its apps to
midnight; the loop check: unlocks in the next 30 min; the ramp: started / skipped / neither. The break's outcome (the desk used
again within 10 min) is read on the server from the desk's minutes. Sent once settled; the server answers a "Nudges" card per
kind with plain counts ("12 this week · back within 2 min 9 times"), and one app's history counts the drift nudges and chimes
that named it. Decisions 29-1 to 29-6 in the server repo's `review/androidTrackerPrompts/decisions.md`; see `CLAUDE.md` →
"Nudge outcomes".

**Not built, still open.**
- **The status screen's own "Nudges" line** ("4 today, 3 times back within 2 min"), read from `nudges.db` without the server.
- **Drift's counted set minus the block's own mapped apps.** Drift's "left" is read over every distraction package at the post.
  Someone who leaves Reddit for YouTube because the block *is* a lecture on YouTube went back to work, yet reads as "stayed".
  Leaving out the apps mapped to the block's activity would fix it; rare enough to wait for a case.
- **The desktop's nudges.** The server's table has a `source` column for them; the desktop writes nothing yet.
- **Tuning from the data.** The drift window, the chime's interval, the break's length and the loop thresholds are all still the
  first guesses. A few weeks of rows first.

---

## 21. Block countdown — "Thesis · until 11:30", ticking down — built 2026-12-01 (prompt 32), not yet seen on a device

**Why.** Time blindness: 40 minutes into a block, "how long have I got?" meant opening the planner. The phone is picked up
mid-block anyway; a countdown in the shade and on the lock screen makes the remaining time visible at the moment attention slips.

**What was built.** The foreground watcher's notification, already up during most blocks (decision 09-5), says the block covering
now and counts down to its end with the system's chronometer, so nothing redraws it. Every block, started or not; the started
one, else the one ending first, when they overlap. A swiped countdown stays gone for that block; the next one brings it back. The
lock screen follows Android's "sensitive content" setting, with a neutral "Planned block" version where names are hidden.
On Android 16 an opt-in, "Block countdown in the status bar", makes it a Live Update (a promoted ongoing notification, a
status-bar chip) for the length of the block; `compileSdk` went to 36 and androidx.core to 1.17 for it. Decisions 32-1 to 32-5 in
the server repo's `review/androidTrackerPrompts/decisions.md`; see `CLAUDE.md` → "Foreground watcher".

**Not built, still open.**
- **The chip's text.** No `setShortCriticalText`: the chip is left to show what Android makes of the chronometer. If the device
  shows only the app icon, a short "23m" would need a redraw each minute, which this design avoids.
- **Live Updates on maker skins.** Samsung's Now Bar and Xiaomi's own island may or may not take Google's promoted notifications;
  the decision log's `chip:*` line says what happened on each phone.
- **A countdown when the watcher isn't running** (break nudge off, *I'm done for now*, no battery exemption). Its own ongoing
  notification would cover it, at the cost of one more permanent line in the shade (rejected for now, 32-1).
- **The lock screen at all.** The "Focus watch" channel is low importance and silent; some phones hide silent notifications on
  the lock screen. If the device pass finds it hidden, the fix is a new channel id with default importance and no sound.
- **The block's end when offline.** A block extended in the planner while the phone is offline counts down to the old end, then
  reads as no block, until the next sync.

---

## 22. Focus mode during planned blocks — Android's own Do Not Disturb, and the grey screen — built 2026-12-01 (prompt 30), not yet seen on a device

**Why.** The interruptions card (prompt 15) counts how often notifications pulled the user out of a block. The app reads `/now`,
so it knows when each block runs, and Android lets an app own a "mode" (an automatic Do Not Disturb rule) and switch it. Turning
one on for each block removes the cause the card measures; on Android 15 the same mode can turn the screen grey, which takes the
pull out of a feed without blocking anything.

**What was built.** An off-by-default "Focus mode" card on the status screen: the switch, which blocks (the ramp's three choices,
its own setting, All but Optional), the grey screen (Android 15+), and a line saying until when it is on, or why it isn't. The mode
follows the plan: on at a block's start whether or not it was started, off at its end or as soon as the block leaves `/now`. It
lets alarms, media, starred contacts and repeat callers through, and the app's own nudges and the server's timer push. Turning it
off from the tile ends it for that block. Needs Do Not Disturb access, asked for from the card (and a Settings card while the
feature is on). Decisions 30-1 to 30-6 in the server repo's `review/androidTrackerPrompts/decisions.md`; see `CLAUDE.md` →
"Focus mode".

**Not built, still open.**
- **A bed-time mode** (prompt 41's wind-down): the same controller with a second rule, `TYPE_BEDTIME`, grey screen on. Decide there
  whether the nudge or the mode does the work.
- **Dim wallpaper and dark theme** — the two other effects an app may set on Android 15 — as switches beside the grey screen.
- **Which people get through, from the app.** Starred contacts and repeat callers are fixed; on Android 15+ the user changes it in
  Settings → Modes, below it only by editing the rule's policy in code.
- **The user's own priority-only Do Not Disturb during a block** reads as the app's own mode (Android reports one filter for every
  mode), so the nudges speak through it until the block ends. Android 15's own-state read narrows it only for the app's mode.
- **The server's timer and Health pushes (Health since 2026-12-24) ring through the user's own priority-only Do Not Disturb** while
  the feature is on, since their channels override Do Not Disturb and they don't ask `PhoneSilence`.
- **An exact wake.** The mode turns on with an inexact alarm, so in Doze it can come a few minutes into the block.
- **A block's start offline for a block never heard of.** The kept blocks are `/now`'s current and next only.

---

## 23. Something instead — "Instead: Walk round the block (15 min)" — built 2026-12-01 (prompt 34), not yet seen on a device

**Why.** For ADHD, "stop scrolling" works far worse than "do this instead": the urge needs somewhere to go. The user has already
written their own list of things they'd rather do (the web's leisure backlog, projects and bucket list), and the server already
knows how to pick from it for right now. The moment someone puts the phone down is the moment to offer one.

**What was built.** **Put it away** on the loop check now posts a silent "Phone away until 14:30" notification for the length of
the timer, with "Instead: …" under it: one card from the server's leisure draw (`POST tracker/android/instead`) that fits the
timer, at low energy, for one person. In practice that is the backlog: projects need an hour, the bucket list two. The server
records the card as shown, so the laptop's picker doesn't offer it straight after. No answer within 3 s (or a server without the
route) is the line without the card. A tap does nothing. Decisions 34-1 to 34-4 in the server repo's
`review/androidTrackerPrompts/decisions.md`; see `CLAUDE.md` → "Loop check".

**Not built, still open.**
- **The chime.** A 6-second heads-up is too short for a second line (decision 34-2); a chime that has been ignored three times
  could offer one instead.
- **A tap that opens this card in the web's picker.** `/leisure/pick` draws three from settings and a seed; it can't open one card
  without a frontend change (decision 34-3 chose nothing for now).
- **The user's energy and place.** The phone sends neither; the server assumes low energy, anywhere. A "how are you?" choice on the
  check-in, or the time of day, could fill them in.
- **"Done" from the notification.** Whether the user did the thing is only known if they record it on the web; a **Did it** button
  would need a fourth action Android won't show on the check-in, but the away notification has none yet.

---

## Smaller ideas

- **Diagnostics export — done 2026-11-25 (prompt 24)**, as a screen with a decision log (`CLAUDE.md` → *Diagnostics*).
  Not done: the drift and break nudges' "held" is read from their inputs, not said by the policies, and the daily limits
  don't log a hold at all; a `heldBy` on each policy's step would make it exact.
- **OEM battery-killer guidance.** On Xiaomi / Huawei / Samsung / OnePlus, link the specific "autostart" or
  "never sleeping apps" setting (dontkillmyapp.com has the list). Battery-optimization exclusion alone doesn't
  cover them.
- **App hibernation.** An app never opened for months can be hibernated (Android 12+), which stops its jobs.
  Check `PackageManagerCompat.getUnusedAppRestrictionsStatus` and offer the "pause app activity if unused"
  setting from the status screen.
- **Launcher time — done 2026-10-22, on the phone.** Time on the home screen and in Recents was recorded as the
  launcher's package (a few-second row between every two apps). `UsageStatsCollector.collect` now drops every
  installed home app's sessions (`10a53b3`), instead of a server-side ignore suggestion per launcher. Rows sent
  before that stay on the server.
- **Backfill on first sign-in.** The first run reads 7 days of the usage log; the OS sometimes keeps more.
  `queryEvents` from 14 or 30 days back is free to try on first run. **Measured first (prompt 24 item 5):** the diagnostics
  say "Usage log reaches back to …" (`UsageLogReach`). Widen `Constants.FIRST_RUN_BACKFILL_MS` only once the Xiaomi's and
  the S23's figures are in, and to no more than they reach.
- **The phone's data in the GDPR export (server) — done 2026-11-30 (prompt 40, server `3baaa39b`).** All seven of the
  phone's tables are in `GET /user/data-export` under `activityTracking.androidTracking`, with every column; the desktop and
  web ledgers now carry theirs too (they had only ids), and the file is streamed.
- **Expedited sync on app close.** When the status screen goes to the background, enqueue an expedited one-off
  sync so what the user just saw counted is on the server a minute later rather than fifteen.
