# Diagnostics

Moved out of `CLAUDE.md`, whose index says which file holds a section named here in quotes or italics.

## Diagnostics (prompt 24, 2026-11-25)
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
  sync's first read of a notification interruption (`interruptions-read`, prompt 15's event 12), and Health (source `health`):
  `sent` / `refused` for a queued row, `posted` / `off:no-channel` for the morning question, **never what, which or how much**. A new
  feature that decides
  something worth checking on a device records it the same way.
- **The reports** are the `SyncReport` each run writes, the last 20, beside the status screen's one.
- **"Usage log reaches back to …"** (`UsageLogReach`, item 5): the log's first event, beside the first run's 7 days, to decide
  whether `FIRST_RUN_BACKFILL_MS` is worth widening. `queryEvents` answers with a whole window, so one-day windows are
  probed from 60 days ago forwards and the first non-empty one ends it.
