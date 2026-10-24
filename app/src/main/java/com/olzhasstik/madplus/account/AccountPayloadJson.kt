package com.olzhasstik.madplus.account

import org.json.JSONObject

object AccountPayloadJson {
    fun encode(account: AccountSyncPayload): String = JSONObject()
        .put("id", account.id)
        .put("name", account.name)
        .put("ingameName", account.ingameName)
        .put("nationalityHash", account.nationalityHash)
        .put("number", account.number)
        .put("updatedAt", account.updatedAt)
        .put("role", account.role)
        .toString()

    fun decode(payload: String): AccountSyncPayload {
        val json = JSONObject(payload)
        return AccountSyncPayload(
            id = json.getString("id"),
            name = json.getString("name"),
            ingameName = json.getString("ingameName"),
            nationalityHash = json.getString("nationalityHash"),
            number = json.getInt("number"),
            updatedAt = json.getLong("updatedAt"),
            role = json.getString("role"),
        )
    }
}
