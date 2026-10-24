package com.olzhasstik.madplus.account






class LobbyAccountSwitchHooks(
    private val disconnect: suspend () -> Unit,
    private val rejoin: suspend (CurrentAccount) -> Unit,
    private val purgeSessionMemory: suspend () -> Unit,
) : AccountSwitchHooks {
    override suspend fun beforeSwitch(from: CurrentAccount?, to: CurrentAccount) {
        disconnect()
        purgeSessionMemory()
    }

    override suspend fun afterSwitch(account: CurrentAccount) {
        rejoin(account)
    }

    override suspend fun onDeleted(accountId: String) {
        disconnect()
        purgeSessionMemory()
    }
}
