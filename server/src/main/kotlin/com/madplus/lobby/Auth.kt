package com.madplus.lobby

import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import java.security.MessageDigest
import java.util.Base64

data class LobbyPrincipal(
    val accountId: String,
    val role: String,
    val expiresAt: Long,
)

data class IssuedToken(
    val accessToken: String,
    val accountId: String,
    val role: String,
    val expiresAt: Long,
)

interface TokenVerifier {
    fun verify(token: String): LobbyPrincipal
}

interface TokenIssuer {
    fun issue(accountId: String, role: String, ttlMs: Long): IssuedToken
}





class HmacTokenVerifier(private val secret: String) : TokenVerifier, TokenIssuer {
    override fun verify(token: String): LobbyPrincipal {
        val parts = token.split(".")
        require(parts.size == 2) { "Malformed access token" }
        val body = parts[0]
        val suppliedSignature = parts[1]
        val expected = sign(body)
        require(constantTimeEquals(expected, suppliedSignature)) { "Invalid access token" }
        val claims = String(Base64.getUrlDecoder().decode(body), Charsets.UTF_8)
            .split("|")
        require(claims.size == 3) { "Malformed access token claims" }
        val principal = LobbyPrincipal(claims[0], claims[1], claims[2].toLong())
        require(principal.accountId.isNotBlank() && principal.role.isNotBlank()) {
            "Invalid access token claims"
        }
        require(principal.expiresAt > System.currentTimeMillis()) { "Access token expired" }
        return principal
    }

    override fun issue(accountId: String, role: String, ttlMs: Long): IssuedToken {
        require(!accountId.contains('|') && !role.contains('|')) { "Invalid token claims" }
        val expiresAt = System.currentTimeMillis() + ttlMs
        val body = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("$accountId|$role|$expiresAt".toByteArray(Charsets.UTF_8))
        return IssuedToken("$body.${sign(body)}", accountId, role, expiresAt)
    }

    private fun sign(body: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(), "HmacSHA256"))
        return Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal(body.toByteArray()))
    }

    private fun constantTimeEquals(left: String, right: String): Boolean =
        MessageDigest.isEqual(left.toByteArray(), right.toByteArray())
}

data class TokenRequest(
    val accountId: String,
    val role: String,
)





class AuthService(
    private val issuer: TokenIssuer,
    private val stewardKey: String?,
    private val ttlMs: Long = DEFAULT_TTL_MS,
) {
    fun issueToken(request: TokenRequest, suppliedStewardKey: String?): IssuedToken {
        val accountId = request.accountId.trim()
        val role = request.role.trim().uppercase()
        require(accountId.isNotBlank() && accountId.length <= 96) { "Account id is required" }
        require(ACCOUNT_ID.matches(accountId)) { "Account id contains invalid characters" }
        require(role in ROLES) { "Role must be one of DRIVER, FIA, BOTH" }
        if (role != "DRIVER") {
            val expected = stewardKey?.takeIf { it.isNotBlank() }
                ?: throw SecurityException("Steward access is not enabled on this server")
            val supplied = suppliedStewardKey?.trim().orEmpty()
            if (supplied.isEmpty() ||
                !MessageDigest.isEqual(expected.toByteArray(), supplied.toByteArray())
            ) {
                throw SecurityException("Steward key is invalid")
            }
        }
        return issuer.issue(accountId, role, ttlMs)
    }

    companion object {
        const val DEFAULT_TTL_MS = 12L * 60L * 60L * 1000L
        private val ROLES = setOf("DRIVER", "FIA", "BOTH")
        private val ACCOUNT_ID = Regex("^[A-Za-z0-9_.:-]+$")
    }
}
