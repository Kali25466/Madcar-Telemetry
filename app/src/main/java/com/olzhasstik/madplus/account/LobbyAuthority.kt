package com.olzhasstik.madplus.account

import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

enum class AuthorityRole {
    FIA,
    SAFETY_CAR,
    BACKUP,
    DRIVER,
}

data class AuthorityCandidate(
    val accountId: String,
    val role: AuthorityRole,
    val priority: Int,
    val connected: Boolean,
    val explicitlyPromoted: Boolean = false,
)

data class LobbyAuthority(
    val accountId: String,
    val epoch: Long,
    val electedAt: Long,
    val reason: String,
)

data class SignedLobbyEvent(
    val lobbyId: String,
    val epoch: Long,
    val sequence: Long,
    val eventId: String = UUID.randomUUID().toString(),
    val issuedAt: Long,
    val issuedBy: String,
    val type: String,
    val payload: String,
    val previousDigest: String,
    val digest: String,
)

data class LobbySnapshot(
    val lobbyId: String,
    val epoch: Long,
    val sequence: Long,
    val authorityAccountId: String,
    val flagState: FlagState,
    val issuedAt: Long,
    val eventDigest: String,
)

object LobbyAuthorityElection {
    fun elect(
        candidates: Collection<AuthorityCandidate>,
        previous: LobbyAuthority?,
        now: Long,
    ): LobbyAuthority? {
        val selected = candidates
            .asSequence()
            .filter { it.connected }
            .sortedWith(
                compareBy<AuthorityCandidate> { roleRank(it.role) }
                    .thenBy { if (it.role == AuthorityRole.BACKUP && it.explicitlyPromoted) 0 else 1 }
                    .thenBy { it.priority }
                    .thenBy { it.accountId },
            )
            .firstOrNull()
            ?: return null
        return LobbyAuthority(
            accountId = selected.accountId,
            epoch = (previous?.epoch ?: 0L) + 1L,
            electedAt = now,
            reason = if (previous?.accountId == selected.accountId) "authority-refresh" else "authority-failover",
        )
    }

    private fun roleRank(role: AuthorityRole): Int = when (role) {
        AuthorityRole.FIA -> 0
        AuthorityRole.SAFETY_CAR -> 1
        AuthorityRole.BACKUP -> 2
        AuthorityRole.DRIVER -> 3
    }
}

class ReplicatedLobbyLog(
    private val lobbyId: String,
    private val signingKey: ByteArray,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val sequence = AtomicLong(0L)
    @Volatile private var previousDigest = GENESIS_DIGEST
    @Volatile private var acceptedEpoch = 0L

    @Synchronized
    fun append(
        epoch: Long,
        issuedBy: String,
        type: String,
        payload: String,
    ): SignedLobbyEvent {
        require(epoch >= acceptedEpoch) { "Cannot append to an older authority epoch" }
        acceptedEpoch = epoch
        val nextSequence = sequence.incrementAndGet()
        val issuedAt = clock()
        val digest = digest(
            "$lobbyId|$epoch|$nextSequence|$issuedBy|$type|$payload|$previousDigest|$issuedAt",
        )
        return SignedLobbyEvent(
            lobbyId = lobbyId,
            epoch = epoch,
            sequence = nextSequence,
            issuedAt = issuedAt,
            issuedBy = issuedBy,
            type = type,
            payload = payload,
            previousDigest = previousDigest,
            digest = digest,
        ).also { previousDigest = digest }
    }

    @Synchronized
    fun accept(event: SignedLobbyEvent): Boolean {
        if (event.lobbyId != lobbyId ||
            event.epoch < acceptedEpoch ||
            event.sequence != sequence.get() + 1L ||
            event.previousDigest != previousDigest
        ) {
            return false
        }
        val expected = digest(
            "${event.lobbyId}|${event.epoch}|${event.sequence}|${event.issuedBy}|" +
                "${event.type}|${event.payload}|${event.previousDigest}|${event.issuedAt}",
        )
        if (!MessageDigest.isEqual(expected.toByteArray(), event.digest.toByteArray())) {
            return false
        }
        acceptedEpoch = event.epoch
        sequence.set(event.sequence)
        previousDigest = event.digest
        return true
    }

    fun currentDigest(): String = previousDigest

    private fun digest(value: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(signingKey, "HmacSHA256"))
        return mac.doFinal(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    companion object {
        private val GENESIS_DIGEST = "0".repeat(64)
    }
}
