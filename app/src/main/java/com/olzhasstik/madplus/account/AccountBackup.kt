package com.olzhasstik.madplus.account

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.charset.StandardCharsets

class AccountBackupService(
    private val context: Context,
    private val database: AccountDatabase,
    private val cipher: AccountCipher = AccountCipher(),
) {
    private val backupFile: File
        get() = File(context.filesDir, "madcar_accounts.backup")

    suspend fun backup(): File {
        val accounts = database.accountDao().getAllAccounts()
        val roles = database.roleDao().getAllRoles()
        val sessions = database.sessionDao().getAllSessions()
        val json = JSONObject()
            .put("version", 1)
            .put("accounts", JSONArray().apply {
                accounts.forEach { put(accountJson(it)) }
            })
            .put("roles", JSONArray().apply {
                roles.forEach {
                    put(JSONObject()
                        .put("accountId", it.accountId)
                        .put("role", it.role)
                        .put("createdAt", it.createdAt))
                }
            })
            .put("sessions", JSONArray().apply {
                sessions.forEach {
                    put(JSONObject()
                        .put("sessionId", it.sessionId)
                        .put("accountId", it.accountId)
                        .put("loginTime", it.loginTime)
                        .put("logoutTime", it.logoutTime ?: JSONObject.NULL)
                        .put("clientId", it.clientId))
                }
            })
        val encrypted = cipher.encrypt(json.toString(), "madcar-account-backup-v1")
        backupFile.writeText(encrypted, StandardCharsets.UTF_8)
        return backupFile
    }

    suspend fun exportTo(uri: Uri) {
        val source = backup()
        context.contentResolver.openOutputStream(uri)?.use { output ->
            source.inputStream().use { input -> input.copyTo(output) }
        } ?: error("Unable to open backup destination")
    }

    suspend fun restore(file: File = backupFile) {
        require(file.exists()) { "Backup file does not exist" }
        val json = JSONObject(
            cipher.decrypt(
                file.readText(StandardCharsets.UTF_8),
                "madcar-account-backup-v1",
            )
        )
        require(json.getInt("version") == 1) { "Unsupported backup version" }
        val accounts = json.getJSONArray("accounts").toEntities()
        val roles = json.getJSONArray("roles").toRoles()
        val sessions = json.getJSONArray("sessions").toSessions()
        database.withTransaction {
            database.accountDao().deleteAll()
            database.roleDao().deleteAll()
            database.sessionDao().deleteAll()
            database.accountDao().insertAccounts(accounts)
            database.roleDao().insertRoles(roles)
            sessions.forEach { database.sessionDao().logSession(it) }
        }
    }

    suspend fun restoreFrom(uri: Uri) {
        val temporary = File.createTempFile("madcar-account-restore-", ".backup", context.cacheDir)
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                temporary.outputStream().use { output -> input.copyTo(output) }
            } ?: error("Unable to open backup source")
            restore(temporary)
        } finally {
            temporary.delete()
        }
    }

    private fun accountJson(account: AccountEntity) = JSONObject()
        .put("id", account.id)
        .put("name", account.name)
        .put("ingameName", account.ingameName)
        .put("nationality", account.nationality)
        .put("number", account.number)
        .put("createdAt", account.createdAt)
        .put("lastActive", account.lastActive)
        .put("updatedAt", account.updatedAt)
        .put("deviceFingerprint", account.deviceFingerprint)
        .put("isActive", account.isActive)
        .put("deletedAt", account.deletedAt)

    private fun JSONArray.toEntities() = List(length()) { index ->
        val item = getJSONObject(index)
        AccountEntity(
            id = item.getString("id"),
            name = item.getString("name"),
            ingameName = item.getString("ingameName"),
            nationality = item.getString("nationality"),
            number = item.getInt("number"),
            createdAt = item.getLong("createdAt"),
            lastActive = item.getLong("lastActive"),
            updatedAt = item.getLong("updatedAt"),
            deviceFingerprint = item.getString("deviceFingerprint"),
            isActive = item.optBoolean("isActive", true),
            deletedAt = if (item.isNull("deletedAt")) null else item.optLong("deletedAt"),
        )
    }

    private fun JSONArray.toRoles() = List(length()) { index ->
        val item = getJSONObject(index)
        AccountRoleEntity(item.getString("accountId"), item.getString("role"), item.getLong("createdAt"))
    }

    private fun JSONArray.toSessions() = List(length()) { index ->
        val item = getJSONObject(index)
        SessionEntity(
            item.getString("sessionId"),
            item.getString("accountId"),
            item.getLong("loginTime"),
            if (item.isNull("logoutTime")) null else item.getLong("logoutTime"),
            item.getString("clientId"),
        )
    }
}
