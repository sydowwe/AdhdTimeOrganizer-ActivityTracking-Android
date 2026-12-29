# Status / handoff

What a new session needs in order to pick up where the last one stopped. Keep it short: replace stale lines rather
than adding to them, and drop finished items once they are committed and nothing more is owed on them. The rules
live in `CLAUDE.md` and the behaviour in KDoc, not here.

_Last updated: 2026-12-29._

## Where things stand

- **The newest version is 1.10.0 (code 14), tag `v1.10.0`** (2026-12-01), after 1.9.0 (code 13) the same day. The last install this
  file knows of is **1.8.0 on the S23** (from the test site's `/android` page, 2026-11-25); whether 1.9.0 or 1.10.0 was published or
  installed isn't recorded here, so ask the owner. Local `main` is ahead of `origin/main`.
- **Built after 1.10.0, in no version yet:** the grey screen through colour correction (prompt 30), charges (37), the receipt
  scanner (finance RI05), "Do this next" (43), Health and voice capture (both below).
- **Voice capture is built** (prompt 44, 2026-12-29; `docs/claude/capture.md`) and needs no server deploy. **Nobody has seen it on a
  device.** To check: the "Speak a thought" tile on a locked and an unlocked phone; the shortcut; a Slovak sentence with diacritics; a
  second sentence added to the first; that Enter still saves and the field shows several lines; that the keyboard stays down after a
  result and comes up after backing out; airplane mode; a rotation while it listens; whether a phone with two speech apps (Samsung's
  and Google's) asks which one each time.
- **Health on the phone is built** (server health 4P, 2026-12-24; `CLAUDE.md` → *Health*): the Meds and Energy tiles, the dose queue,
  the widget's two rows, the `server_health` channel, the morning energy question. **Nobody has seen any of it on a device, and it has
  never talked to a real server**, only to the wire sample.
  **Order:** the test database's migrations first, then the test server's deploy (its Health routes), then a build with this on a
  phone. Without the routes the app shows nothing and keeps a tapped dose for a day.
  On the device: add both tiles; one tap with one open dose, the picker with two, a second tap ("Already taken at …"); airplane mode
  ("Saved, will send", then sent); the widget's rows at its smallest size; a reminder on a locked screen with sensitive content hidden,
  and one ringing during a focus-mode block;
  the question's five buttons, collapsed and expanded, on MIUI and One UI; the decision log's `health` lines.
- **Built since 1.7.1 and never confirmed on a device:** the review fixes, "Counted vs Android" (20), Diagnostics (24), the block-end
  heads-up and stop notes (33), the block countdown and its status-bar chip (32), focus mode and its grey screen (30), nudge outcomes
  (29), the "Instead" card (34) and the five above. What to look at is in their `docs/claude/` files, except for the block-end heads-up:
  its alarm at `end − 5`, the inline reply on both phones (MIUI's shade too), the desk hand-off, the ramp waiting 3 min after it, and
  `capture.db` going to version 2 on the first start; its notes need the server's `tracker/stop-note` route with its `StopNote`
  migration, or they wait. Also unverified: the update notification on a phone. Copy the diagnostics from both
  phones on the next install: the reach-back line decides whether the 7-day first read is widened (decision 24-2), and the `chip:*`
  line (source `watch`) says whether Android 16 promoted the countdown.
- 867 tests pass (2026-12-29); `assembleDebug` and `lintDebug` pass. **`assembleRelease` still ends at `packageRelease`** with "keystore
  password was incorrect": that is the owner's signing setup, off-limits to a session. R8 (`minifyReleaseWithR8`), which checks the
  keep rules, runs before it and passes.

## Review follow-up ([review-2026-11-10.md](review-2026-11-10.md))

**Done:** the whole *Fix first* list (items 1–7), one `fix:` commit each. Their mechanisms are in the KDoc and, for
the breaker, in `CLAUDE.md` (*The wire contract*). Things a later change must respect:
- Every receiver's `goAsync()` goes through `util/Broadcasts.kt` `holdBroadcastFor(job)` (an 8 s budget). Use it for
  any new receiver too.
- A `BatchSender` is created once per run (per extras group), never per page: the breaker counts per sender.

**Next, in this order:**
1. CI workflow (`testDebugUnitTest`, `lintDebug`, `minifyReleaseWithR8` or an unsigned release); check that
   Robolectric + `MigrationTestHelper` can run the Room migrations; a `SyncEngine` test with a fake `ApiService`,
   including the breaker end to end. There is no `kotlinx-coroutines-test` dependency yet.
2. ~~Diagnostics screen~~ built 2026-11-25 (prompt 24, `CLAUDE.md` → *Diagnostics*), with the flagged gaps. Next: a
   device pass over the six unverified features and the fixes above, reading the decision log on each phone.
3. Status-screen reshape, plus the review's UX and security points. Prompt 20's "Today" card is its own card on
   purpose, so the reshape can move it.
   Optional cleanups: the shared monitor runner; a status-screen line when the breaker tripped (today it shows as
   an ordinary "waiting").

## Open questions for the owner

- Item 3 reuses `SESSION_ENDED`, so a lost Keystore key is notified as "Signed out by the server". The text below
  that title is right, the title isn't quite. Its own reason and wording, or fine as it is?
- The server-body check for 400s (item 2's second guard) was not done. Worth it later?

## Gotchas found while working

- A string set only from a layout is never formatted, so `%%` in it shows as `%%`. Use `formatted="false"` to quiet
  lint's `StringFormatInvalid`.
- Gson fills a field missing from the JSON with `null`, even where Kotlin's type is non-null. Anything read back from
  prefs needs a completeness check inside the `try` (see `BudgetPreferences.requireComplete`).
