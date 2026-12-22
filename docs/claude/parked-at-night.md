# Parked at night

Moved out of `CLAUDE.md`, whose index says which file holds a section named here in quotes or italics.

## Parked at night (prompt 37, 2026-12-01)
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
