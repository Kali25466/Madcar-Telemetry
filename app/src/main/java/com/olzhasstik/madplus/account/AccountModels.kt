package com.olzhasstik.madplus.account

data class Account(
    val id: String,
    val name: String,
    val ingameName: String,
    val nationality: String,
    val number: Int,
    val createdAt: Long,
    val lastActive: Long,
    val roles: Set<AccountRole>,
)

data class CreateAccountRequest(
    val name: String,
    val ingameName: String,
    val nationality: String,
    val number: Int,
    val role: AccountRole,
)

data class LoginSession(
    val sessionId: String,
    val account: Account,
    val loginTime: Long,
    val clientId: String,
)
