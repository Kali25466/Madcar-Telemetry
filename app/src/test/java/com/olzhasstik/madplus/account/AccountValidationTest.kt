package com.olzhasstik.madplus.account

import kotlin.test.Test
import kotlin.test.assertFailsWith

class AccountValidationTest {
    @Test
    fun acceptsValidAlpha2NationalityAndNumber() {
        AccountValidation.validate(
            CreateAccountRequest("A", "Driver", "gb", 1, AccountRole.DRIVER)
        )
    }

    @Test
    fun rejectsInvalidNationality() {
        assertFailsWith<IllegalArgumentException> {
            AccountValidation.validate(
                CreateAccountRequest("A", "Driver", "GBR", 1, AccountRole.DRIVER)
            )
        }
    }

    @Test
    fun rejectsOutOfRangeNumber() {
        assertFailsWith<IllegalArgumentException> {
            AccountValidation.validate(
                CreateAccountRequest("A", "Driver", "GB", 100, AccountRole.DRIVER)
            )
        }
    }
}
