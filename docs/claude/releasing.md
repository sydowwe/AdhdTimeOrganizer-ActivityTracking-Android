# Versioning and releases

Moved out of `CLAUDE.md`, whose index says which file holds a section named here in quotes or italics.

## Versioning

- **One place.** `versionCode` (an integer) and `versionName` (`"X.Y.Z"`) are literals in `app/build.gradle.kts`;
  nothing else carries a version. Never edit them by hand — `scripts/test-release.ps1` is what changes them (the
  `/test-release` command wraps it, so a session can call it too).
- **`versionName` is X.Y.Z; `versionCode` is +1 on every bump** — never reused, never lowered (Android refuses a
  downgrade with `INSTALL_FAILED_VERSION_DOWNGRADE`, and the next install over it would need an uninstall, which
  deletes the outbox).
  - **patch** (1.1.1 → 1.1.2): a fix, or a UI change with no new behaviour a user must learn.
  - **minor** (1.1.2 → 1.2.0): a new feature, a new permission or switch, a new server route the app calls.
  - **major** (1.2.0 → 2.0.0): the wire contract or the stored data changes incompatibly (a Room migration that
    drops data, a server that must be deployed first for the app to work at all).
- **A bump is one commit and one tag.** The commit is `chore: version X.Y.Z (code N)` and touches only
  `app/build.gradle.kts`; the annotated tag `vX.Y.Z` is on it. The tree is clean before it, so the tag is exactly
  what was built and installed. The script refuses a dirty tree (`-AllowDirty` overrides, and says the tag will not
  contain the dirt).
- **Test release** (`scripts/test-release.ps1`, for the phone on the desk: a debug build, so the test server):
  bump → `testDebugUnitTest` + `assembleDebug` → commit → tag → `adb install -r` → read the installed version back.
  A failed build restores the version file and commits nothing. `-NoBump` rebuilds and reinstalls without a commit
  or tag (dev iteration — most installs are this); bump when a build is worth naming, e.g. a fix you will verify on
  the phone, or before handing a build to someone. `-Bump minor|major`, `-Version X.Y.Z`, `-NoInstall`, `-SkipTests`
  and `-Serial` are there when needed. It **never uninstalls**; a signature mismatch stops with a message.
- **Publishing a test release** (decision 28-k): `test-release -Publish` also uploads the debug build to the **test
  server's** own release routes (the same `POST /api/android-release` production has), after the build and **before**
  the commit and tag, so a failed upload restores the version file and commits nothing. It refuses `-NoBump`, a dirty
  tree and a build generated for production, and checks the test server's `latest` is below the new code. The key is
  the user environment variable **`ANDROID_TEST_RELEASE_UPLOAD_KEY`** (the test server's `ANDROID_RELEASE_UPLOAD_KEY`;
  its own name so a leaked test key can't publish to production), sent from a temp header file. It prints the APK's
  SHA-256 and the download page. **A published build is public at once** (the routes are anonymous): publish only
  with the owner's OK. Nothing goes to GitHub, and no tag is pushed.
  - **Installing from the phone:** open `https://test.adhdtimeorganizer.com/android` in the phone's browser and tap
    Download. Android asks once to let that browser (or Files) "Install unknown apps" (Samsung: Settings → Apps →
    the browser → Install unknown apps; on Xiaomi, accept the same prompt when it appears), and Play Protect may
    warn about an unknown developer ("Install anyway"). The page shows the SHA-256 to compare. A debug build installs
    over a debug build from this PC (same debug key); over a release build, or one from another PC, it is refused.
  - **One-time setup:** generate a long random key on this PC without printing it, store it as the user variable
    `ANDROID_TEST_RELEASE_UPLOAD_KEY`, and set the same value as `ANDROID_RELEASE_UPLOAD_KEY` in the test server's
    Easypanel env (redeploy). Until then the test server answers the upload 404.
- **Tags** are annotated, `v`-prefixed, and local. A tag that was never pushed may be moved (`git tag -f -a`); a
  pushed one never is. Push only when the owner asks, by name (`git push origin vX.Y.Z`, never `--tags`).
  `v1.0` is the first build, `v1.1` the durable-outbox rewrite.
- **Release signing.** The release build is signed with the owner's key, kept outside the repo. `app/build.gradle.kts`
  reads its path, alias and passwords from the gitignored `keystore.properties` at the repo root (`storeFile`,
  `storePassword`, `keyAlias`, `keyPassword`; forward slashes in the path, a backslash is an escape there), or from
  `RELEASE_STORE_FILE` / `RELEASE_STORE_PASSWORD` / `RELEASE_KEY_ALIAS` / `RELEASE_KEY_PASSWORD`. Without them, or with a
  path that doesn't exist (Gradle warns), the release comes out unsigned (`app-release-unsigned.apk`) and every other
  build is unaffected. **Never commit the key, its passwords or its path.** A hook keeps a Claude session away from
  all of it: `.claude/hooks/guard-signing-secrets.mjs` denies reading, writing or naming in a command
  `keystore.properties`, `*.jks` / `*.keystore` / `*.p12` / `*.pfx` and anything under `.android-keys` (registered in
  this repo's `.claude/settings.json` and in the owner's `~/.claude/settings.json`, since tracker sessions usually start
  in the server repo; Gradle and `prod-release.ps1` still read them; self-test
  `node .claude/hooks/guard-signing-secrets.test.mjs`). **Losing the key, or signing with a
  different one, means every installed copy must be uninstalled to update** — and an uninstall deletes the outbox —
  so a copy of the `.jks` lives off this PC. A new signing key also needs its own Android OAuth client and its SHA-256
  in the web's `assetlinks.json` (*Auth*). The owner's phone stays on debug builds against the test server
  (`test-release`); the release build is not installed on it (decision 25).
- **Production release** (`scripts/prod-release.ps1`) **promotes what was tested; it never makes a version.** Run
  `test-release` first (its tag is the release), then `prod-release -ServerDeployed`. It refuses at the first failure:
  not on `main`; a dirty tree (only `CHANGELOG.md` may be uncommitted); `HEAD` not a `vX.Y.Z` tag — the latest on
  `HEAD`, or `-Version X.Y.Z` — or past it by anything but `CHANGELOG.md`; no `-ServerDeployed`; no release key; no
  finished `CHANGELOG.md` section. Then `testDebugUnitTest` + `assembleRelease`, and the checks: the release's
  generated servers are production's (`BuildConfig.java` and the asset statements — the guard against shipping the
  test URL), `apksigner verify` accepts the APK (and its certificate is `$expectedCertSha256` in the script, once set),
  `aapt2` reads the tag's versionName and versionCode back. It copies the APK to the gitignored
  `releases\adhd-tracker-X.Y.Z-<code>.apk`, prints its SHA-256, puts the annotated tag **`prod/vX.Y.Z`** on the release
  commit with the changelog section as its message, commits an uncommitted `CHANGELOG.md` alone, and prints the two
  `git push origin …` lines. **Never pushes git, never installs.** `-DryRun` does every check and the build and writes
  nothing (no draft, no copy, no upload, no tag, no commit).
  - **`-ServerDeployed` is your statement** that production runs the server this build needs: the auth lost-response
    recovery (without it a replayed refresh revokes every session of the account), the evening-review routes, and every
    `tracker/android/*` route the build calls. On 2026-10-30 the server's `android-tracker` work was **not** on its
    `main`.
  - **`CHANGELOG.md`**: one section per production release, newest first. A missing section is drafted from `git log`
    since the previous `prod/` tag, grouped `feat` / `fix` / the rest (docs and `chore: version` dropped), and the script
    stops; edit it and delete its `DRAFT` line.
  - **Where the APK goes after `releases\`: production's own database** (decision 21-1, self-hosted). After the copy and
    **before** the tag, the script uploads it itself: `POST https://backend.adhdtimeorganizer.com/api/android-release`
    with the raw APK, its versionCode / versionName / SHA-256, and the key from the user environment variable
    `ANDROID_RELEASE_UPLOAD_KEY` (sent from a temp header file, never on the command line). The server hashes the body
    and refuses a mismatch, answers 200 to a repeat of the same file and 409 to another build of the code or a lower code;
    a failed upload leaves no tag, so the run is simply repeated. Before the build it checks the key is set and reads
    production's `GET /api/android-release/latest` — a 404 there means the server with the release routes isn't deployed.
    `-NoUpload` releases without it and prints the `curl.exe` line that uploads the copied file later. **One-time setup:**
    generate a long random key, set it as `ANDROID_RELEASE_UPLOAD_KEY` on production (Easypanel) and as a user
    environment variable on this PC. Phones download from `GET /api/android-release/{code}/apk`; nothing is uploaded to
    GitHub or Play. The web app's public `/android` page shows the newest build of its own server with its download.
- **The update check** (decisions 21-2, 28-k). Both build types, each against its own server
  (`BuildConfig.UPDATE_CHECK`): a release build reads production, which serves release builds; a debug build reads the
  test server, which serves the debug builds `test-release -Publish` uploads, so a build is only offered one signed
  with its own key. A debug build from another PC (another debug key) would be offered one it can't install over itself;
  there is only this one. After a sync, at most once a day
  after the server last answered, `UpdateChecker` reads `GET android-release/latest` (anonymous, on `authApiService`). A
  newer versionCode shows a line on the status screen's backend card and posts **one** notification per version on the
  silent "App updates" channel; both open the download in the browser, so the app needs no `REQUEST_INSTALL_PACKAGES`
  and Android's installer checks the signature. A download URL on any host but the build's own server is ignored. The
  rules are `UpdatePolicy` (pure, `UpdatePolicyTest`). A failed call leaves the state, so the next sync asks again.
- **The minimum version** (decision 21-3). The server's `TRACKER_MINIMUM_CLIENT_VERSION_ANDROID` makes the
  tracker-went-silent notification say "update" instead of "check it runs"; it is advisory and refuses nothing. The
  owner raises it, in Easypanel while deploying the server, **only** when a production release changes the wire
  contract or fixes something an older build would otherwise blame on the app — never on every release. The `426` gate
  for incompatible builds stays a design in the server's Tracking `docs/summary.md`.
