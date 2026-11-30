# Status / handoff

What a new session needs in order to pick up where the last one stopped. Keep it short: replace stale lines rather
than adding to them, and drop finished items once they are committed and nothing more is owed on them. The rules
live in `CLAUDE.md` and the behaviour in KDoc, not here.

_Last updated: 2026-11-24._

## Where things stand

- **1.7.1 (code 11), tag `v1.7.1`** (`569e4f2`), now followed by 1.8.0 (below): 1.7.0 plus the review fixes (`145919d`..`4cd1021`).
  Built and tested, **not installed**: no authorized device was connected. To install it, connect the phone and run
  `test-release -NoBump`, with the owner's uncommitted work stashed first. `-NoBump` doesn't check the tree, so
  without the stash it would build their work into a "1.7.1" that `v1.7.1` doesn't contain.
  **None of the fixes has been seen on a device.**
- **The release build can't be signed here:** `packageRelease` fails with "keystore password was incorrect" for
  `adhd-tracker`. That is the owner's setup (`keystore.properties`), off-limits to a session. R8 (`minifyReleaseWithR8`)
  runs before signing and passes, and that is the step that checks the keep rules.
- **Prompt 20, "Counted vs Android", is built on top of 1.7.1** (unreleased, not installed): the status screen's "Today"
  card and its comparison screen (`CLAUDE.md` → *Counted vs Android*). **Not seen on a device**, and which Android figure
  is least wrong around midnight wants a look on the phone.
- **Prompt 24 is built on top of 1.8.0** (2026-11-25, unreleased, not installed): the Diagnostics screen and its decision log,
  the hibernation and maker cards in Settings, the sync on leaving the app, "Usage log reaches back to …". On the next install,
  copy the diagnostics from both phones: the reach-back line decides whether the 7-day first read is widened (decision 24-2).
- **Prompt 33 is built on top of that** (2026-11-30, unreleased, not installed): the block-end heads-up (`CLAUDE.md` →
  *Block-end heads-up*), its inline "Note where I stopped" into the shared `tracker/stop-note`, the ramp's "Last time: …" and
  its wait after a heads-up named the block. `capture.db` goes to version 2 on the first start. The test server must carry
  desktop prompt 27's route and its migration (`StopNote` on the planner task), or notes wait (bare 404) and `lastStopNote` is
  absent. On the device: the alarm at `end − 5`, the inline reply on both phones (MIUI's shade too), the desk hand-off, and the
  ramp waiting 3 min after a heads-up.
- **Prompt 32 is built on top of that** (2026-12-01, unreleased, not installed): the watcher's notification says the block
  covering now and counts down to its end (`CLAUDE.md` → *Foreground watcher*). On the device: the chronometer ticking in the
  shade and on the lock screen (whether a silent low-importance notification shows there at all), a swipe keeping it gone
  until the next block, and the neutral version with "hide sensitive content" on.
  **Its status-bar chip** (decision 32-5, after 1.9.0, opt-in, Android 16 only) moved `compileSdk` to 36 and androidx.core to
  1.17. On an Android 16 phone: turn on "Block countdown in the status bar", wait for a block, and read the decision log's
  `chip:*` line (source `watch`): it says whether Android promoted it.
- 721 tests pass (2026-12-01, prompt 32's chip); `lintDebug` exits 0.
- **1.8.0 (code 12), tag `v1.8.0`, is published on the test server** (prompt 28, decision 28-k): `test-release -Publish`
  uploaded it 2026-11-25, SHA-256 `cb120e94…c39711`. It carries prompt 20 and the debug update check. The web app's
  public `/android` page offers it once the test site's deploy carries it (it didn't yet when checked); the direct
  download is `https://test.backend.adhdtimeorganizer.com/api/android-release/12/apk`. **Installed on the S23 from the
  page** (owner, 2026-11-25), its first build. The page is live on the test site. Unverified: the update notification on a
  phone (the first is due with 1.8.1) and 1.8.0 on the Xiaomi.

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
