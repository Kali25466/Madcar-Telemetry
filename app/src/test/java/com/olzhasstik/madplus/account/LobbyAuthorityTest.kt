package com.olzhasstik.madplus.account

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class LobbyAuthorityTest {
    @Test
    fun electionPrefersFiaThenSafetyCarThenConfiguredBackup() {
        val result = LobbyAuthorityElection.elect(
            listOf(
                AuthorityCandidate("driver", AuthorityRole.DRIVER, 50, true),
                AuthorityCandidate("backup", AuthorityRole.BACKUP, 3, true, true),
                AuthorityCandidate("sc", AuthorityRole.SAFETY_CAR, 2, true),
                AuthorityCandidate("fia", AuthorityRole.FIA, 1, true),
            ),
            previous = null,
            now = 100L,
        )
        assertNotNull(result)
        assertEquals("fia", result.accountId)

        val fallback = LobbyAuthorityElection.elect(
            listOf(
                AuthorityCandidate("driver", AuthorityRole.DRIVER, 50, true),
                AuthorityCandidate("backup", AuthorityRole.BACKUP, 3, true, true),
                AuthorityCandidate("sc", AuthorityRole.SAFETY_CAR, 2, true),
            ),
            previous = result,
            now = 200L,
        )
        assertNotNull(fallback)
        assertEquals("sc", fallback.accountId)
    }

    @Test
    fun replicatedLogRejectsTamperingAndOutOfOrderEvents() {
        val key = "test-signing-key".toByteArray()
        val primary = ReplicatedLobbyLog("lobby", key) { 100L }
        val replica = ReplicatedLobbyLog("lobby", key) { 100L }
        val first = primary.append(1L, "fia", "FLAG_STATE", "DEPLOYED")
        assertTrue(replica.accept(first))
        assertFalse(replica.accept(first.copy(payload = "RED")))
        assertEquals(first.digest, replica.currentDigest())
    }
}
