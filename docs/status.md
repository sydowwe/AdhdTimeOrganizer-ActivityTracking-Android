# Status / handoff

What a new session needs in order to pick up where the last one stopped. Keep it short: replace stale lines rather
than adding to them, and drop finished items once they are committed and nothing more is owed on them. The rules
live in `CLAUDE.md` and the behaviour in KDoc, not here.

_Last updated: 2026-11-24._

## Where things stand

- `main` at **1.7.1 (code 11), tag `v1.7.1`** (`569e4f2`): 1.7.0 plus the review fixes (`145919d`..`4cd1021`).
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
- 569 tests pass; `lintDebug` exits 0.
- **Install from the website (prompt 28, decision 28-k), built, never run:** `test-release -Publish` uploads the debug
  build to the test server, the web app's public `/android` page (frontend `dev`) offers it, and debug builds now run
  the update check against the test server. **Waiting on the owner:** the upload key (`CLAUDE.md` → *Publishing a test
  release*, one-time setup), the frontend deployed to the test site, then `test-release -Bump minor -Publish` for 1.8.0
  with their OK (it is public at once), and installing it on the S23 from `https://test.adhdtimeorganizer.com/android`.
  Don't bump to 1.8.0 without publishing: `-Publish` refuses `-NoBump`, so that version could no longer be published.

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
2. Diagnostics screen (privacy-safe ring buffer + "Copy diagnostics"), then a device pass over the six unverified
   features and the fixes above. The export should carry the comparison's flagged gaps (prompt 20,
   `TotalsComparison.rows` where `flagged`), without package names unless the owner says otherwise.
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
