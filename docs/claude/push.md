# Push from the server

Moved out of `CLAUDE.md`, whose index says which file holds a section named here in quotes or italics.

## Push from the server (prompt 22, 2026-10-30)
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
  the phone said is claimed, decision 13-1, so the server never sends it), `server_health` (below), `server_other` (default). An
  unknown kind goes to
  `server_other`, never dropped. Ids are fixed (`PushMessageTest`). Id 12, tag `server-id:<n>`, or `server-tag:<tag>` when the
  server gives one so a timer's next boundary replaces the last.
- **`server_health`** (server health 4P): high importance, the default sound, seven kinds (`MedicationDoseDue`,
  `MedicationDoseFollowUp`, `MedicationWearingOff`, `MedicationRefillDue`, `PrescriptionExpiring`, `AppointmentUpcoming`,
  `CheckupDue`). **Private on a locked screen**: where the user hides sensitive content it says only "Health"
  (`setPublicVersion`). The second ring for a dose carries the first one's `tag`, so it replaces it. After Done on one, the Meds tile
  and the widget are read again and redrawn. **It gets through the app's focus mode** (the owner, 2026-12-24, for the dose
  reminders), all seven kinds, as the timers do. See *Focus mode*.
- **A tap** opens `WEB_APP_ROOT` + the route (a path only; anything else opens the root). **A button** (`PushActionReceiver`)
  posts `tracker/android/notifications/{id}/action/{action}` (decision 22-4): done → the notification goes; anything else
  (409 gone, 404, offline) leaves it up with a toast saying to tap it — an activity can't be started from a receiver.
- **Not verified on a device**, and not end to end: no Firebase project or service-account key exists yet.
