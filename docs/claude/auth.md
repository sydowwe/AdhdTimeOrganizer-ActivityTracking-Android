# Auth

Moved out of `CLAUDE.md`, whose index says which file holds a section named here in quotes or italics.

## Auth
- **Only the server refusing the refresh token (400/401/403) signs out.** Offline, 429 (the refresh is throttled
  per client IP; phones share carrier IPs), 409 and 5xx keep the tokens and the sync waits.
- **A refresh whose answer may have been lost is replayed only after the server's 5 s grace.** The server
  rotates on every refresh. For a token client it exchanges a replay of the rotated token again, as long as the
  successor was never used and the latest rotation is 5 s – 72 h old (`RefreshTokenService`, lost-response
  recovery). Inside the 5 s it answers 409, "rotated moments ago" (a server from before 409 answers 401, which
  would sign us out). Past 72 h it ends only this phone's session.
  `RefreshPolicy`: a failure before the request was written keeps the tokens. A failure after it, a 409 or a 5xx
  leaves the token *uncertain*: `TokenRefresher` holds every send of it back to 6 s after that failure, retries
  once, and otherwise keeps the tokens for the next sync. A lost answer never signs the phone out.
  **Deploy the server first**: against one without the recovery, the replay revokes every session of the account.
- Tokens are AES-GCM-encrypted with a Keystore key (`EncryptedSharedPreferences` is deprecated) and written with
  `commit()` — a rotated pair lost to `apply()` and a kill is a replay. Backup and device transfer exclude
  everything (`data_extraction_rules.xml`): a restored token or device id on a second phone breaks both rules above.
- The authenticator refreshes at most once per request (`priorResponse`) and serializes refreshes on one lock.
- **"Sign in with Google" is native (prompt 23, 2026-10-29)**, under the password form: Credential Manager's
  `GetSignInWithGoogleOption` → an ID token → `POST auth/tracker/login/google` (`GoogleLoginRequest`: the token and the
  phone's IANA zone, used only if this creates the account — an unknown Google address registers, as on the web). The
  answer is the password login's: the token pair, or the 2FA hand-off to the same code step. The server accepts the token
  only when its `azp` is one of our Android OAuth clients (`OAUTH2_GOOGLE_ANDROID_CLIENT_IDS`), and always issues the
  phone's session for it. **Setup outside the code:** an Android OAuth client in the server's Google Cloud project for
  each signing key (package + SHA-1; Google refuses a build whose key has none), its id in the server's env var, and the
  server's web client id as the build type's `googleServerClientId` in `app/build.gradle.kts` (blank hides the button).
- **Every Google sign-in carries a one-use nonce (prompt 40, 2026-11-30).** The button first asks
  `POST auth/tracker/login/google/nonce` (anonymous) for one, sets it on the option (`setNonce`), and sends it back beside
  the token (`GoogleLoginRequest.nonce`). Google signs it into the token; the server requires the claim to equal the
  request's nonce and spends it before anything else, so a captured token can't be sent twice. **Required by the server**:
  a build without it can't sign in with Google there. A nonce lasts five minutes and one attempt, so a new one is fetched
  on every press, never kept. No nonce, no sheet: offline → the network message, 429 → "too many attempts", 404 (a server
  from before) → "isn't available on this server". The pure half (`GoogleLoginSteps`) is tested in `GoogleLoginStepsTest`.
  **Deploy the server first.**
- **Google Password Manager offers the web's saved sign-ins** through a Digital Asset Link: the email and password
  fields carry `autofillHints`, the manifest's `asset_statements` (generated per build type from `WEB_APP_ROOT` by
  `environment(…)`) points at the web app's `/.well-known/assetlinks.json`, a static file in the
  frontend repo's `public/` listing this app's signing-key SHA-256s. **A new signing key (the release key, prompt 25)
  goes into that file and gets its own Android OAuth client**, or both features stop for builds signed with it.
