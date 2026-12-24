package com.vickymianbox.rommanager.accounts

import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.crypto.RSASSAVerifier
import com.nimbusds.jwt.SignedJWT
import java.security.KeyFactory
import java.security.interfaces.RSAPublicKey
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

data class LicenseAccess(val owner: Boolean, val expiresAt: Long?, val trial: Boolean = false)

object LicenseVerifier {
    fun verify(
        token: String, publicKeyPem: String, uid: String, device: String, nowMs: Long,
        expectTrial: Boolean = false
    ): LicenseAccess {
        val encoded = publicKeyPem.replace("-----BEGIN PUBLIC KEY-----", "")
            .replace("-----END PUBLIC KEY-----", "").replace(Regex("\\s"), "")
        val key = KeyFactory.getInstance("RSA").generatePublic(
            X509EncodedKeySpec(Base64.getDecoder().decode(encoded))
        ) as RSAPublicKey
        val jwt = SignedJWT.parse(token)
        require(jwt.header.algorithm == JWSAlgorithm.RS256 && jwt.verify(RSASSAVerifier(key))) {
            "La licencia no tiene una firma válida."
        }
        val claims = jwt.jwtClaimsSet
        require(claims.issuer == "vickymianbox-accounts" &&
            claims.audience.contains("vickymianbox-app") &&
            claims.subject == uid && claims.getStringClaim("device") == device) {
            "La licencia no corresponde a esta cuenta y dispositivo."
        }
        val owner = claims.getBooleanClaim("owner") == true
        val trial = claims.getBooleanClaim("trial") == true
        require(trial == expectTrial && !(trial && owner)) { "El tipo de licencia no es válido." }
        require(claims.issueTime != null && (owner || claims.issueTime.time <= nowMs + 60_000L)) {
            "La fecha de la licencia no es válida."
        }
        val expiration = claims.expirationTime?.time
        require(owner || (expiration != null && expiration > nowMs)) {
            "La licencia sin conexión ha vencido."
        }
        return LicenseAccess(owner, expiration, trial)
    }
}
