# Time chime

Moved out of `CLAUDE.md`, whose index says which file holds a section named here in quotes or italics.

## Time chime (prompt 11, 2026-10-27)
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
