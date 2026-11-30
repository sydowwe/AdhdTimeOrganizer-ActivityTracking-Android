package com.timeorganizer.usagetracker.data.api.dto

/**
 * `client` names the tracker signing in. The server refuses a login without it, and the session it issues may call
 * the phone's routes only (`/activity-tracking/android/...` and the shared ones).
 */
data class LoginRequest(
    val email: String,
    val password: String,
    val client: String = "AndroidTracker"
)

/**
 * `TrackerGoogleLoginRequest`: the ID token Credential Manager returned. The server always issues the phone's session
 * for it (the token must have been issued to our Android client), so there is no `client`. `timezone` (IANA) is used
 * only when this sign-in creates the account. `nonce` is the one fetched before the sheet and set on Google's request
 * (prompt 40): the server requires the token to carry it, and spends it.
 */
data class GoogleLoginRequest(
    val idToken: String,
    val timezone: String,
    val nonce: String
)

/** `TrackerGoogleNonceResponse` (prompt 40): one login's nonce. Nullable because Gson fills what the server sent. */
data class GoogleNonceResponse(
    val nonce: String?,
    val expiresAt: String? = null
)

data class RefreshRequest(
    val refreshToken: String
)

/**
 * `TrackerLoginResponse`: either the token pair, or `requiresTwoFactor` with a `pendingAuthToken` for the
 * second step. `requiresTwoFactorSetup` means the account must enable 2FA first, which only the web app can do.
 */
data class AuthResponse(
    val accessToken: String?,
    val refreshToken: String?,
    val requiresTwoFactor: Boolean = false,
    val requiresTwoFactorSetup: Boolean = false,
    val pendingAuthToken: String? = null
)

/** `TwoFactorAuthLoginRequest` — `token` is the 6-digit code or a recovery code. */
data class TwoFactorLoginRequest(
    val token: String,
    val pendingAuthToken: String,
    val stayLoggedIn: Boolean = true
)

data class LogoutRequest(
    val refreshToken: String
)
