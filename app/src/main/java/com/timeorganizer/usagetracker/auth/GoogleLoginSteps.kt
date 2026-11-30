package com.timeorganizer.usagetracker.auth

import com.timeorganizer.usagetracker.data.api.dto.GoogleLoginRequest
import com.timeorganizer.usagetracker.data.api.dto.GoogleNonceResponse

/**
 * The pure half of "Sign in with Google" (prompt 40). The order is: a nonce from the server
 * (`auth/tracker/login/google/nonce`), Google's sheet with that nonce set on its request ([GoogleSignIn.requestIdToken]),
 * then the login with the token **and the same nonce**. Google signs the nonce into the token; the server requires the two to
 * match and spends the nonce, so a token captured on the way can't be sent a second time.
 *
 * A nonce is good for one attempt and five minutes, so a new one is fetched every time the button is pressed, never kept.
 */
object GoogleLoginSteps {

    sealed interface NonceStep {
        /** Show Google's sheet with this nonce. */
        data class Ready(val nonce: String) : NonceStep

        /** The request never reached the server. */
        data object Offline : NonceStep

        /** 429: the anonymous sign-in routes are throttled per client IP. */
        data object Throttled : NonceStep

        /** 404: a server from before the nonce, which has no Google sign-in this phone can use. */
        data object Unavailable : NonceStep

        /** Anything else, a 2xx without a nonce included. */
        data class Failed(val httpCode: Int) : NonceStep
    }

    /** The nonce route's answer, as the next step. [httpCode] null: the call failed before an answer. */
    fun nonceFrom(httpCode: Int?, body: GoogleNonceResponse?): NonceStep {
        val nonce = body?.nonce
        return when {
            httpCode == null -> NonceStep.Offline
            httpCode in 200..299 && !nonce.isNullOrBlank() -> NonceStep.Ready(nonce)
            httpCode == 429 -> NonceStep.Throttled
            httpCode == 404 -> NonceStep.Unavailable
            else -> NonceStep.Failed(httpCode)
        }
    }

    /** The login: Google's token, the nonce its sheet was shown with, and the phone's zone (used only if this creates the account). */
    fun loginRequest(idToken: String, nonce: String, timezone: String): GoogleLoginRequest =
        GoogleLoginRequest(idToken = idToken, timezone = timezone, nonce = nonce)
}
