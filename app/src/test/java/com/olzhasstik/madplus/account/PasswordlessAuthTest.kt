package com.olzhasstik.madplus.account

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PasswordlessAuthTest {
    @Test
    fun challengeIsSingleUseAndDeviceBound() {
        val auth = PasswordlessAuthenticator(clock = { 1_000L })
        val challenge = auth.issue("device-a")
        assertFalse(auth.verify(challenge.challengeId, "device-b", challenge.code))
        val second = auth.issue("device-a")
        assertTrue(auth.verify(second.challengeId, "device-a", second.code))
        assertFalse(auth.verify(second.challengeId, "device-a", second.code))
    }
}
