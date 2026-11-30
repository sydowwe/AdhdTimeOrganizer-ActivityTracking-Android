package com.timeorganizer.usagetracker.auth

import com.google.gson.Gson
import com.google.gson.JsonParser
import com.timeorganizer.usagetracker.auth.GoogleLoginSteps.NonceStep
import com.timeorganizer.usagetracker.data.api.dto.GoogleNonceResponse
import org.junit.Assert.assertEquals
import org.junit.Test

class GoogleLoginStepsTest {

    private val nonce = "Zm9vYmFyYmF6cXV4cXV1eGNvcmdlZ3JhdWx0Z2FycGx5"

    @Test
    fun aNonceFromTheServer_opensTheSheetWithIt() {
        assertEquals(NonceStep.Ready(nonce), GoogleLoginSteps.nonceFrom(200, GoogleNonceResponse(nonce, "2026-11-30T11:05:00Z")))
    }

    @Test
    fun noAnswer_isOffline() {
        assertEquals(NonceStep.Offline, GoogleLoginSteps.nonceFrom(null, null))
    }

    /** The server's anonymous sign-in routes are throttled per IP, and phones share carrier IPs. */
    @Test
    fun throttled_saysTryLater() {
        assertEquals(NonceStep.Throttled, GoogleLoginSteps.nonceFrom(429, null))
    }

    /** A server from before prompt 40 has no nonce route, and refuses a Google login without one anyway. */
    @Test
    fun aServerWithoutTheRoute_isUnavailable() {
        assertEquals(NonceStep.Unavailable, GoogleLoginSteps.nonceFrom(404, null))
    }

    @Test
    fun aSuccessWithoutANonce_neverOpensTheSheet() {
        assertEquals(NonceStep.Failed(200), GoogleLoginSteps.nonceFrom(200, null))
        assertEquals(NonceStep.Failed(200), GoogleLoginSteps.nonceFrom(200, GoogleNonceResponse(null)))
        assertEquals(NonceStep.Failed(200), GoogleLoginSteps.nonceFrom(200, GoogleNonceResponse("  ")))
    }

    @Test
    fun aServerError_fails() {
        assertEquals(NonceStep.Failed(500), GoogleLoginSteps.nonceFrom(500, null))
    }

    /** The server answers camelCase; Gson must fill the nonce, or every sign-in stops at the first step. */
    @Test
    fun theServersAnswer_parses() {
        val parsed = Gson().fromJson("""{"nonce":"$nonce","expiresAt":"2026-11-30T11:05:00Z"}""", GoogleNonceResponse::class.java)
        assertEquals(NonceStep.Ready(nonce), GoogleLoginSteps.nonceFrom(200, parsed))
    }

    /** The login sends the very nonce the sheet was shown with: the server compares it to the token's claim. */
    @Test
    fun theLogin_carriesTheTokenTheNonceAndTheZone() {
        val json = JsonParser.parseString(Gson().toJson(GoogleLoginSteps.loginRequest("id-token", nonce, "Europe/Bratislava")))
            .asJsonObject

        assertEquals(setOf("idToken", "timezone", "nonce"), json.keySet())
        assertEquals("id-token", json["idToken"].asString)
        assertEquals(nonce, json["nonce"].asString)
        assertEquals("Europe/Bratislava", json["timezone"].asString)
    }
}
