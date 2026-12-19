package dev.goodmood.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.security.MessageDigest

/** Векторы сгенерированы веб-версией (src/lib/crypto.js). Тест проверяет совместимость Android ↔ веб. */
class CryptoCompatTest {
    @Test fun derivationMatchesWeb() {
        val d = Crypto.deriveFromPassword("  Аня_Test ", "пароль-123 😊")
        assertEquals("Zx9PQqsDuOrBSckolCbxZFWHEzdLqM8oXJxPU9yN36g", d.authPassword)
        assertEquals("IPT4DsqH7_C5BzStXqPRNCtcFnlIhrgZGIzI2A3SdoQ", Crypto.b64url(d.masterRaw))
        assertEquals("d0b0d0bdd18f5f74657374@users.goodmood.invalid", Crypto.usernameToEmail("  Аня_Test ", "users.goodmood.invalid"))
        assertEquals("аня_test", Crypto.emailToUsername("d0b0d0bdd18f5f74657374@users.goodmood.invalid"))
    }
    @Test fun opensWebCiphertexts() {
        val master = Crypto.unb64url("IPT4DsqH7_C5BzStXqPRNCtcFnlIhrgZGIzI2A3SdoQ")
        assertEquals("Втыкаю 🌿 {\"note\":\"тест\"}", Crypto.openText(master, "v1.qoW5fx_0kfnMkROGG5n1xZeZZWrVmbwzFORrJGFCQAoNhDdrcfrXd_LxnUkruiJiQPiV2fjNnGMuBNdj_ZWBb6w"))
        val couple = Crypto.unb64url("Zgw7xnr30c-PzM22_b-mkahnQZBSaqz9BihW3EAY12M")
        assertEquals("Zgw7xnr30c-PzM22_b-mkahnQZBSaqz9BihW3EAY12M", Crypto.b64url(Crypto.openInvite("4BXC6UUXS3AQY9YX", "v1.pBfPuZ3YmwKQ5EIibhtwcVZK56WUE1OYDwXIfBgR7hpUiN1HeMWS17btZpnF6Vg2apLvHPVYagOfMFZQ")))
        val token = Crypto.recoveryToken("MP8M-V9HZ-6YSS-EJ8W")!!
        val hash = MessageDigest.getInstance("SHA-256").digest(token.toByteArray()).joinToString("") { "%02x".format(it) }
        assertEquals("922598f48fd0baeea8ea0a3752fb6a8bfe34eaa48743f6fd0ebeb130f154f837", hash)
        assertEquals("Zgw7xnr30c-PzM22_b-mkahnQZBSaqz9BihW3EAY12M", Crypto.b64url(Crypto.openRecoveryPayload("MP8M-V9HZ-6YSS-EJ8W", "v1.kKIfD3TERXfxclBhA-mA84iJ85pQUrXoVGeuFkpGNULsbjv87tWiiMVhnjZ_1cqQCuPhJjcffpFdKchj")))
        assertEquals("3tndmJqOUH5Ur7nW6sXBYkneZQNInRVs5p3ZMxpQ4io", Crypto.b64url(Crypto.openEscrow(couple, "v1.UZgfsEWh1A_7v5DWO96NrTJh2DBtilhmum_11C5Qo2IzfbwR3xZK3PtHZOwxUqVqQzye0TPv7Ur7GTBO")))
    }
    @Test fun roundTripAndCodes() {
        val k = Crypto.randomBytes()
        assertEquals("привет", Crypto.openText(k, Crypto.seal(k, "привет")))
        val inv = Crypto.makeInvite(k)
        val (code, secret) = Crypto.parseInvite(Crypto.formatInvite("ABC234", inv.secret))!!
        assertEquals("ABC234", code)
        assertEquals(Crypto.b64url(k), Crypto.b64url(Crypto.openInvite(secret, inv.inviteKeyEnc)))
    }
}
