package com.olzhasstik.madplus.account

sealed class AccountRole(val value: String) {
    data object DRIVER : AccountRole("DRIVER")
    data object FIA : AccountRole("FIA")
    data object BOTH : AccountRole("BOTH")

    companion object {
        fun fromValue(value: String): AccountRole = when (value) {
            DRIVER.value -> DRIVER
            FIA.value -> FIA
            BOTH.value -> BOTH
            else -> error("Unknown account role: $value")
        }
    }
}
