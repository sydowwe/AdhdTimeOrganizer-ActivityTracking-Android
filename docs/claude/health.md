# Health on the phone

The phone's side of the server's Health (its `review/healthPrompts/`, phase 4P): log a dose, note the energy. The server's rules are in
its `AdhdTimeOrganizer.Health/docs/`; the phone repeats only what it must know offline.

## Health (server health 4P, 2026-12-24)

**Health data. Three rules everywhere:** a medication's **name** is never on a tile, the widget, a notification of the phone's own, on
disk, or in a log (the server's own pushes carry the words the user chose); no value (a time, a level, an id) is ever logged, only
"sent" / "refused"; nothing says "missed", counts, or advises.

- **The two tiles.** **Meds**: "08:00" while a dose is open, lit with "08:12 ✓" once none is, "Saved, will send" while one waits.
  **Energy**: no state shown; opens five buttons, an optional mood and Done, and works also when nothing asks today. Locked: the unlock
  first.
- **One tap logs** (the owner, 2026-12-24: "Log it at once") when it can only mean one medication (`HealthPlan.tap`): exactly one with
  an open dose, or nothing open and the only medication there is has times today. Otherwise the picker (`MedsActivity`), the only place a
  name shows: read from the server when it opens, in memory only, so **offline it can't list them**. **An as-needed medication is never
  logged by one tap**: the server always stores it as an extra dose, with no "already taken" to stop a double tap.
- **The server picks the slot**: a tap sends no `slotId`. The nearest untaken slot within 3 h, else `AlreadyLogged` when there is a dose
  that day, else an extra dose. `AlreadyLogged` → "Already taken at 08:12. Log another?"; **Log another** is a new `writeId` with a
  written `"slotId": null`. **Left out and `null` mean different things**, and Gson leaves nulls out, so `HealthDoseRequestAdapter`
  writes that one.
- **Open** (`HealthPlan`): `NotYet` with no dose of that medication at or after the slot's time. The 08:00 pill taken at 14:00 is an
  extra dose on the server and its slot stays `NotYet`; only `lastTakenAt` says it is done. 00:30 comes after 23:00.
- **The Health day turns at 04:00** (`HealthDay`), the server's rule. A kept answer about another day says nothing at all, so
  yesterday's "taken" never shows.
- **What is kept** (`KeptHealth`, prefs `health`): ids, times, states, `day`, the two switches, the `ETag`. An answer changed on the
  phone (a dose just taken) is kept **without** its `ETag`, or a 304 would confirm what the server never said.
- **The queue** (`HealthSender`, `health.db`): stored first, then sent at once, when a network is there, and after every sync. One
  `writeId` and one `at` per tap, the same on every retry. `HealthSendRules`: 2xx removes the row at the first answer (a resend after
  the user undid it on the web would store it again); 400, a 404 with a JSON body and 422 drop it; `DoseInFuture` / `CheckInInFuture`
  wait (the clock is ahead); 409 and a bare 404 wait and let the next row go; offline, 401, 429, 5xx end the pass.
  **A row a day old is dropped**: its day is over and the user may have corrected it by hand.
  **Known gap:** the server's 404 for a deleted medication has no body, so it looks like a server from before the route: that row waits
  out its day, unseen (the tile ignores a dose of a medication that is gone).
- **The widget's two rows**, only while there is something to say: "Meds · 08:12 ✓" for an hour after a dose unless another is due by
  then, else "Meds · 20:00"; a tap logs (through `MedsActivity`, since a receiver can't open a dialog). "Energy now 1–5" while
  `askEnergy`; a tap is the check-in. See *Widget and pause tile*.
- **Reminders** come from the server on the `server_health` channel. See *Push from the server*. A dose logged on the phone doesn't take
  down a ring already showing; the server sends no second one for it.
- **The morning question** (`MorningQuestion`, `EnergyQuestion`): "How much energy do you have now?" with five buttons, while the web's
  first-unlock switch and the daily question are on. Asked **at the first sync after the wake-up that finds an unlock in the usage log**
  (the owner's choice: within about 15 min, no new permission, nothing listening overnight), so it needs usage access.
  - The wake-up is the planner's, **kept from the evening before**, because `/now` names only the next one; none kept: 04:00.
  - Once per Health day, never repeated, and only within 3 h of that unlock. Gone at 04:00, or once a check-in exists anywhere (at the
    next sync for one made elsewhere).
  - Its own silent, low channel, id 15. Not a nudge: see *Nudges together*. A phone with no lock screen counts the first app opened.
- **An account switch or a sign-out by hand clears everything**, the queue too (`HealthMonitor.reset`). When the server ends the session
  only the kept day goes: the taps wait a day for the same person to sign in again.
- **A server without the routes** (404) or without the migration (500): nothing shows, the tiles stay blank, the picker says it couldn't
  load.
- **Not seen on a device, and not run against a real server** (the test server had no Health on 2026-12-24): the tiles, both dialogs,
  the widget's rows on a small widget (the energy row needs about 40 dp), the question's five buttons on MIUI and One UI, and what a
  locked screen shows.
