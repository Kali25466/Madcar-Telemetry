package com.olzhasstik.madplus.account

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

data class AuthChallenge(
    val challengeId: String,
    val deviceFingerprint: String,
    val code: String,
    val expiresAt: Long,
)

class PasswordlessAuthenticator(
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val random: SecureRandom = SecureRandom(),
) {
    private val challenges = ConcurrentHashMap<String, AuthChallenge>()

    fun issue(deviceFingerprint: String, ttlMs: Long = 120_000L): AuthChallenge {
        require(deviceFingerprint.isNotBlank()) { "Device fingerprint is required" }
        val challenge = AuthChallenge(
            challengeId = randomToken(),
            deviceFingerprint = deviceFingerprint,
            code = "%06d".format(random.nextInt(1_000_000)),
            expiresAt = clock() + ttlMs,
        )
        challenges[challenge.challengeId] = challenge
        return challenge
    }

    fun verify(challengeId: String, deviceFingerprint: String, code: String): Boolean {
        val challenge = challenges.remove(challengeId) ?: return false
        if (challenge.expiresAt < clock() || challenge.deviceFingerprint != deviceFingerprint) {
            return false
        }
        return MessageDigest.isEqual(
            challenge.code.toByteArray(),
            code.toByteArray(),
        )
    }

    private fun randomToken(): String {
        val bytes = ByteArray(18).also(random::nextBytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
