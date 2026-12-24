# Notifications

Moved out of `CLAUDE.md`, whose index says which file holds a section named here in quotes or italics.

## Notifications
- **One channel per purpose** (`Notifications.createChannels`, created on every app start): "Sync problems", the
  watcher's silent "Focus watch", the "Evening review" question, the high-importance "Breaks" nudge, the
  high-importance, vibrating, soundless "Time chime", "Loop check", "Drift nudge", "Start ramp" and "Daily limits", "Phone away"
  (default importance, the default sound), the default-importance, silent "Block-end heads-up", the silent, low "Tracking
  paused", the silent, low "Morning energy question" (*Health*), and the six for what the server pushes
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
