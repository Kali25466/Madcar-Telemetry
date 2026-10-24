package com.olzhasstik.madplus.account

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AccountRoleTest {
    @Test
    fun roleValuesRoundTrip() {
        assertEquals(AccountRole.DRIVER, AccountRole.fromValue("DRIVER"))
        assertEquals(AccountRole.FIA, AccountRole.fromValue("FIA"))
        assertEquals(AccountRole.BOTH, AccountRole.fromValue("BOTH"))
    }

    @Test
    fun unknownRoleIsRejected() {
        assertFailsWith<IllegalStateException> {
            AccountRole.fromValue("ADMIN")
        }
    }
}
