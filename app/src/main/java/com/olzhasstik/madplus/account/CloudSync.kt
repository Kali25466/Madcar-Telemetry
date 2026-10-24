package com.olzhasstik.madplus.account

import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import retrofit2.Retrofit
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.PUT
import retrofit2.http.Path
import java.util.concurrent.TimeUnit

data class AccountSyncPayload(
    val id: String,
    val name: String,
    val ingameName: String,
    val nationalityHash: String,
    val number: Int,
    val updatedAt: Long,
    val role: String,
)

data class SyncResult(
    val applied: Boolean,
    val conflict: Boolean = false,
    val serverUpdatedAt: Long? = null,
)

interface CloudSyncManager {
    suspend fun sync(): Result<Unit>
    suspend fun pullAccounts(): Result<List<AccountSyncPayload>>
    suspend fun pushAccount(account: AccountSyncPayload): Result<SyncResult>
}

class LocalOnlyCloudSyncManager : CloudSyncManager {
    override suspend fun sync(): Result<Unit> = Result.success(Unit)
    override suspend fun pullAccounts(): Result<List<AccountSyncPayload>> =
        Result.success(emptyList())
    override suspend fun pushAccount(account: AccountSyncPayload): Result<SyncResult> =
        Result.success(SyncResult(applied = false))
}

interface AccountCloudApi {
    @GET("accounts")
    suspend fun pullAccounts(): List<AccountSyncPayload>

    @PUT("accounts/{accountId}")
    suspend fun pushAccount(
        @Path("accountId") accountId: String,
        @Body account: AccountSyncPayload,
    ): SyncResult
}

class BearerAuthInterceptor(
    private val tokenProvider: () -> String?,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val token = tokenProvider()
        val request = chain.request().newBuilder()
            .apply { if (!token.isNullOrBlank()) addHeader("Authorization", "Bearer $token") }
            .apply {
                if (!token.isNullOrBlank()) header("Authorization", "Bearer " + token)
            }
            .build()
        return chain.proceed(request)
    }
}

object AccountCloudClient {
    fun create(baseUrl: String, tokenProvider: () -> String?): AccountCloudApi {
        val http = OkHttpClient.Builder()
            .addInterceptor(BearerAuthInterceptor(tokenProvider))
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .build()
        return Retrofit.Builder()
            .baseUrl(baseUrl.trimEnd('/') + "/")
            .client(http)
            .addConverterFactory(retrofit2.converter.gson.GsonConverterFactory.create())
            .build()
            .create(AccountCloudApi::class.java)
    }
}

class DeferredCloudSyncManager(
    private val api: AccountCloudApi,
    private val repository: AccountRepository,
) : CloudSyncManager {
    override suspend fun sync(): Result<Unit> = runCatching {
        val pending = repository.queuedSyncOperations()
        var firstFailure: Throwable? = null
        pending.forEach { operation ->
            runCatching {
                if (operation.operation == "DELETE") {
                    error("Delete sync endpoint is not configured")
                } else {
                    val payload = AccountPayloadJson.decode(operation.payload)
                    api.pushAccount(operation.accountId, payload).also { result ->
                        if (result.conflict) error("Conflict for ${operation.accountId}")
                    }
                }
            }.onSuccess { repository.markSyncComplete(operation.operationId) }
                .onFailure {
                    firstFailure = firstFailure ?: it
                    repository.markSyncFailed(operation.operationId, it.message.orEmpty())
                }
        }
        firstFailure?.let { throw it }
    }

    override suspend fun pullAccounts(): Result<List<AccountSyncPayload>> =
        runCatching { api.pullAccounts() }

    override suspend fun pushAccount(account: AccountSyncPayload): Result<SyncResult> =
        runCatching { api.pushAccount(account.id, account) }
}
