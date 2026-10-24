package com.olzhasstik.madplus.account

import android.content.Context

object AccountExample {
    suspend fun createDriver(context: Context): Account {
        val fingerprint = DeviceFingerprint(context).value()
        val database = AccountDatabase.get(context)
        return AccountRepository(database).createAccount(
            CreateAccountRequest(
                name = "Alex Driver",
                ingameName = "AlexM+",
                nationality = "GB",
                number = 27,
                role = AccountRole.DRIVER,
            ),
            fingerprint,
        )
    }
}
