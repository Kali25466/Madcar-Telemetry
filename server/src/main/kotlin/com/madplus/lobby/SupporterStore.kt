package com.madplus.lobby

import com.google.gson.JsonParser
import com.mongodb.client.MongoClients
import com.mongodb.client.MongoCollection
import com.mongodb.client.model.Filters
import com.mongodb.client.model.IndexOptions
import com.mongodb.client.model.Indexes
import com.mongodb.client.model.UpdateOptions
import com.mongodb.client.model.Updates
import org.bson.Document
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.MessageDigest
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

/** Result of asking Gumroad whether a license key is a valid, unrefunded purchase. */
sealed interface LicenseCheck {
    data object Valid : LicenseCheck
    data class Invalid(val reason: String) : LicenseCheck
    data class Unavailable(val reason: String) : LicenseCheck
}

fun interface LicenseVerifier {
    fun verify(licenseKey: String): LicenseCheck
}

/** Verifies keys against the Gumroad license API. The public verify call needs no secret. */
class GumroadLicenseVerifier(
    private val productId: String,
    private val http: HttpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build(),
) : LicenseVerifier {
    override fun verify(licenseKey: String): LicenseCheck {
        fun enc(value: String) = URLEncoder.encode(value, Charsets.UTF_8)
        val request = HttpRequest.newBuilder(URI.create("https://api.gumroad.com/v2/licenses/verify"))
            .timeout(Duration.ofSeconds(15))
            .header("Content-Type", "application/x-www-form-urlencoded")
            .POST(
                HttpRequest.BodyPublishers.ofString(
                    "product_id=${enc(productId)}&license_key=${enc(licenseKey)}&increment_uses_count=false",
                ),
            )
            .build()
        val response = try {
            http.send(request, HttpResponse.BodyHandlers.ofString())
        } catch (error: Exception) {
            return LicenseCheck.Unavailable("Could not reach Gumroad")
        }
        if (response.statusCode() >= 500) return LicenseCheck.Unavailable("Gumroad is not available right now")
        val body = runCatching { JsonParser.parseString(response.body()).asJsonObject }.getOrNull()
            ?: return LicenseCheck.Unavailable("Unexpected answer from Gumroad")
        val success = body.get("success")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: false
        if (!success) return LicenseCheck.Invalid("That key was not found")
        val purchase = body.getAsJsonObject("purchase") ?: return LicenseCheck.Invalid("That key was not found")
        fun flag(name: String) = purchase.get(name)?.takeIf { it.isJsonPrimitive }?.asBoolean ?: false
        if (flag("refunded")) return LicenseCheck.Invalid("This purchase was refunded")
        if (flag("chargebacked")) return LicenseCheck.Invalid("This purchase was charged back")
        if (flag("disputed") && !flag("dispute_won")) return LicenseCheck.Invalid("This purchase is under dispute")
        return LicenseCheck.Valid
    }
}

/**
 * Supporters: accounts that redeemed a valid Gumroad license key. A key can be tied to at most
 * [MAX_ACCOUNTS_PER_KEY] accounts so a leaked key cannot unlock everyone. Only a hash of the key is stored.
 */
class SupporterStore private constructor(
    private val accounts: MongoCollection<Document>?,
    private val keys: MongoCollection<Document>?,
    private val verifier: LicenseVerifier,
) {
    val available: Boolean get() = accounts != null && keys != null

    private val attempts = ConcurrentHashMap<String, ArrayDeque<Long>>()

    init {
        accounts?.createIndex(Indexes.ascending("accountId"), IndexOptions().unique(true))
        keys?.createIndex(Indexes.ascending("keyHash"), IndexOptions().unique(true))
    }

    fun isSupporter(accountId: String): Boolean =
        accounts?.find(Filters.eq("accountId", accountId))?.first() != null

    sealed interface Redeem {
        data object Ok : Redeem
        data class Rejected(val reason: String) : Redeem
        data class Unavailable(val reason: String) : Redeem
    }

    fun redeem(accountId: String, rawKey: String, nowMs: Long = System.currentTimeMillis()): Redeem {
        val accountsCol = accounts
        val keysCol = keys
        if (accountsCol == null || keysCol == null) return Redeem.Unavailable("Supporter storage is not configured")
        val key = rawKey.trim()
        if (key.length !in MIN_KEY_LENGTH..MAX_KEY_LENGTH) return Redeem.Rejected("That does not look like a license key")
        if (isSupporter(accountId)) return Redeem.Ok
        if (!allowAttempt(accountId, nowMs)) return Redeem.Rejected("Too many attempts. Try again later")

        val hash = hashKey(key)
        val bound = keysCol.find(Filters.eq("keyHash", hash)).first()
        val boundAccounts = bound?.getList("accounts", String::class.java).orEmpty()
        if (accountId !in boundAccounts && boundAccounts.size >= MAX_ACCOUNTS_PER_KEY) {
            return Redeem.Rejected("This key is already used on the maximum number of accounts")
        }

        when (val check = verifier.verify(key)) {
            is LicenseCheck.Invalid -> return Redeem.Rejected(check.reason)
            is LicenseCheck.Unavailable -> return Redeem.Unavailable(check.reason)
            LicenseCheck.Valid -> Unit
        }

        keysCol.updateOne(
            Filters.eq("keyHash", hash),
            Updates.combine(
                Updates.addToSet("accounts", accountId),
                Updates.setOnInsert("createdAt", nowMs),
            ),
            UpdateOptions().upsert(true),
        )
        accountsCol.updateOne(
            Filters.eq("accountId", accountId),
            Updates.combine(
                Updates.setOnInsert("since", nowMs),
                Updates.set("keyHash", hash),
            ),
            UpdateOptions().upsert(true),
        )
        return Redeem.Ok
    }

    /** At most [MAX_ATTEMPTS] tries per account per hour. */
    private fun allowAttempt(accountId: String, nowMs: Long): Boolean {
        val queue = attempts.computeIfAbsent(accountId) { ArrayDeque() }
        synchronized(queue) {
            while (queue.isNotEmpty() && nowMs - queue.first() > WINDOW_MS) queue.removeFirst()
            if (queue.size >= MAX_ATTEMPTS) return false
            queue.addLast(nowMs)
            return true
        }
    }

    companion object {
        const val MAX_ACCOUNTS_PER_KEY = 2
        private const val MAX_ATTEMPTS = 10
        private const val WINDOW_MS = 60L * 60L * 1000L
        private const val MIN_KEY_LENGTH = 8
        private const val MAX_KEY_LENGTH = 100
        const val DEFAULT_PRODUCT_ID = "5TXUQRz_zd_Xjl76169u1g=="

        internal fun hashKey(key: String): String =
            MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
                .joinToString("") { "%02x".format(it) }

        fun fromEnvironment(): SupporterStore {
            val productId = System.getenv("GUMROAD_PRODUCT_ID")?.takeIf { it.isNotBlank() } ?: DEFAULT_PRODUCT_ID
            val verifier = GumroadLicenseVerifier(productId)
            val uri = System.getenv("MONGO_URI")?.takeIf { it.isNotBlank() }
                ?: return SupporterStore(null, null, verifier)
            val database = System.getenv("MONGO_DB_NAME")?.takeIf { it.isNotBlank() } ?: "madplus"
            val db = MongoClients.create(uri).getDatabase(database)
            return SupporterStore(db.getCollection("supporters"), db.getCollection("supporter_keys"), verifier)
        }
    }
}

data class SupporterRedeemRequest(val licenseKey: String? = null)

data class SupporterStatusResponse(val supporter: Boolean)
