package com.vickymianbox.rommanager.accounts

import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.RSASSASigner
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuthException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPrivateKey
import java.util.Base64
import java.util.Date

class LicenseVerifierTest {
    private val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private val publicKey = "-----BEGIN PUBLIC KEY-----\n" +
        Base64.getEncoder().encodeToString(keys.public.encoded) + "\n-----END PUBLIC KEY-----"
    private val now = System.currentTimeMillis()

    private fun token(owner: Boolean, expires: Long?, trial: Boolean = false): String {
        val claims = JWTClaimsSet.Builder().issuer("vickymianbox-accounts").audience("vickymianbox-app")
            .subject("uid").claim("device", "device").claim("owner", owner).issueTime(Date(now))
        if (trial) claims.claim("trial", true)
        if (expires != null) claims.expirationTime(Date(expires))
        val jwt = SignedJWT(JWSHeader(JWSAlgorithm.RS256), claims.build())
        jwt.sign(RSASSASigner(keys.private as RSAPrivateKey))
        return jwt.serialize()
    }

    @Test
    fun trialLicensesRequireTheExpectedTypeAndExpiration() {
        val trial = token(false, now + 60_000, trial = true)
        assertTrue(LicenseVerifier.verify(trial, publicKey, "uid", "device", now, expectTrial = true).trial)
        assertTrue(runCatching { LicenseVerifier.verify(trial, publicKey, "uid", "device", now) }.isFailure)
        assertTrue(runCatching {
            LicenseVerifier.verify(token(false, now + 60_000), publicKey, "uid", "device", now, expectTrial = true)
        }.isFailure)
        assertTrue(runCatching {
            LicenseVerifier.verify(token(true, null, trial = true), publicKey, "uid", "device", now, expectTrial = true)
        }.isFailure)
        assertTrue(runCatching {
            LicenseVerifier.verify(token(false, now - 60_000, trial = true), publicKey, "uid", "device", now, expectTrial = true)
        }.isFailure)
    }

    @Test
    fun acceptsValidAndOwnerLicenses() {
        assertFalse(LicenseVerifier.verify(token(false, now + 60_000), publicKey, "uid", "device", now).owner)
        assertTrue(LicenseVerifier.verify(token(true, null), publicKey, "uid", "device", now).owner)
        assertTrue(LicenseVerifier.verify(token(true, null), publicKey, "uid", "device", 0).owner)
    }

    @Test
    fun rejectsExpiredOrDifferentDevice() {
        val expired = runCatching { LicenseVerifier.verify(token(false, now - 60_000), publicKey, "uid", "device", now) }
        val wrongDevice = runCatching { LicenseVerifier.verify(token(false, now + 60_000), publicKey, "uid", "other", now) }
        val noExpiration = runCatching { LicenseVerifier.verify(token(false, null), publicKey, "uid", "device", now) }
        assertTrue(expired.isFailure)
        assertTrue(wrongDevice.isFailure)
        assertTrue(noExpiration.isFailure)
    }

    @Test
    fun rememberedSessionRequiresTheSameSignedInUser() {
        assertTrue(matchesRememberedUser("uid", "uid"))
        assertFalse(matchesRememberedUser("uid", "another-user"))
        assertFalse(matchesRememberedUser("uid", null))
        assertFalse(matchesRememberedUser(null, null))
        assertFalse(matchesRememberedUser("", ""))
    }

    @Test
    fun registrationRequiresMatchingPasswordsAndCanRetryAfterAccountCreation() {
        assertTrue(registrationValidationError("  ", "user@example.invalid", "secret", "secret", false) != null)
        assertTrue(registrationValidationError("Player", "user@example.invalid", "secret", "different", false) != null)
        assertTrue(registrationValidationError("Player", "user@example.invalid", "123", "123", false) != null)
        assertNull(registrationValidationError("Player", "user@example.invalid", "secret", "secret", false))
        assertNull(registrationValidationError("Player", "user@example.invalid", "", "", true))
    }

    @Test
    fun loginErrorsAreTranslatedWithoutExposingFirebaseMessages() {
        assertEquals(
            "El correo o la contraseña son incorrectos.",
            loginErrorMessage(FirebaseAuthException("ERROR_INVALID_CREDENTIAL", "English detail"))
        )
        assertEquals(
            "No se pudo conectar. Comprueba tu conexión e inténtalo nuevamente.",
            loginErrorMessage(FirebaseNetworkException("Network error"))
        )
        assertEquals(
            "No se pudo iniciar sesión. Inténtalo nuevamente.",
            loginErrorMessage(FirebaseAuthException("ERROR_UNKNOWN", "English detail"))
        )
    }

    @Test
    fun relaunchRequiresConfirmationWithoutResettingAnAlreadyLockedScreen() {
        val gate = AccountsGateState()
        gate.access = LicenseAccess(owner = false, expiresAt = now + 60_000)
        gate.initialized = true
        gate.lockForLauncher()
        assertNull(gate.access)
        assertFalse(gate.initialized)
        assertEquals(1, gate.launchGeneration)
        gate.lockForLauncher()
        assertEquals(1, gate.launchGeneration)
    }
}
