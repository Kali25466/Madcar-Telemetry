package com.madplus.lobby

import com.google.gson.Gson
import io.lettuce.core.RedisClient
import io.lettuce.core.pubsub.RedisPubSubListener
import io.lettuce.core.pubsub.api.sync.RedisPubSubCommands
import java.sql.DriverManager

data class LobbyRecord(
    val id: String,
    val code: String,
    val ownerAccountId: String,
    val trackName: String,
    val maxDrivers: Int,
    val state: FlagState,
    val version: Long,
    val assignedSafetyCar: String?,
)

interface LobbyStore {
    fun create(record: LobbyRecord)
    fun find(code: String): LobbyRecord?
    fun updateState(code: String, expectedVersion: Long, state: FlagState): LobbyRecord
    fun assignSafetyCar(code: String, accountId: String?, expectedVersion: Long): LobbyRecord
}

class InMemoryLobbyStore : LobbyStore {
    private val records = java.util.concurrent.ConcurrentHashMap<String, LobbyRecord>()
    override fun create(record: LobbyRecord) {
        require(records.putIfAbsent(record.code, record) == null) { "Lobby code is already in use" }
    }
    override fun find(code: String) = records[code]
    override fun updateState(code: String, expectedVersion: Long, state: FlagState): LobbyRecord =
        records.compute(code) { _, old ->
            require(old != null && old.version == expectedVersion) { "Lobby state changed; retry" }
            old.copy(state = state, version = old.version + 1)
        }!!
    override fun assignSafetyCar(code: String, accountId: String?, expectedVersion: Long): LobbyRecord =
        records.compute(code) { _, old ->
            require(old != null && old.version == expectedVersion) { "Lobby state changed; retry" }
            old.copy(assignedSafetyCar = accountId, version = old.version + 1)
        }!!
}

class PostgresLobbyStore(private val databaseUrl: String) : LobbyStore {
    init {
        connection().use { connection ->
            connection.createStatement().use { it.execute(SCHEMA) }
        }
    }

    override fun create(record: LobbyRecord) {
        connection().use { connection ->
            connection.prepareStatement(
                """INSERT INTO lobbies
                   (id, code, owner_account_id, track_name, max_drivers, state, version, assigned_safety_car)
                   VALUES (?, ?, ?, ?, ?, ?, ?, ?)""".trimIndent(),
            ).use {
                it.setString(1, record.id); it.setString(2, record.code)
                it.setString(3, record.ownerAccountId); it.setString(4, record.trackName)
                it.setInt(5, record.maxDrivers); it.setString(6, record.state.name)
                it.setLong(7, record.version); it.setString(8, record.assignedSafetyCar)
                it.executeUpdate()
            }
        }
    }

    override fun find(code: String): LobbyRecord? =
        connection().use { connection ->
            connection.prepareStatement("SELECT * FROM lobbies WHERE code = ?").use {
                it.setString(1, code)
                it.executeQuery().use { rs -> if (!rs.next()) null else read(rs) }
            }
        }

    override fun updateState(code: String, expectedVersion: Long, state: FlagState): LobbyRecord =
        update(code, expectedVersion, state.name, null, "state = ?, assigned_safety_car = assigned_safety_car")

    override fun assignSafetyCar(code: String, accountId: String?, expectedVersion: Long): LobbyRecord =
        update(code, expectedVersion, accountId, null, "assigned_safety_car = ?, state = state")

    private fun update(
        code: String,
        expectedVersion: Long,
        value: String?,
        unused: String?,
        expression: String,
    ): LobbyRecord {
        connection().use { connection ->
            connection.prepareStatement(
                "UPDATE lobbies SET $expression, version = version + 1 WHERE code = ? AND version = ?",
            ).use {
                it.setString(1, value)
                it.setString(2, code); it.setLong(3, expectedVersion)
                require(it.executeUpdate() == 1) { "Lobby state changed; retry" }
            }
            return find(code) ?: error("Lobby disappeared")
        }
    }

    private fun connection() =
        DriverManager.getConnection(normalizeDatabaseUrl(databaseUrl))

    private fun read(rs: java.sql.ResultSet) = LobbyRecord(
        rs.getString("id"), rs.getString("code"), rs.getString("owner_account_id"),
        rs.getString("track_name"), rs.getInt("max_drivers"),
        FlagState.valueOf(rs.getString("state")), rs.getLong("version"),
        rs.getString("assigned_safety_car"),
    )

    companion object {
        private const val SCHEMA = """
            CREATE TABLE IF NOT EXISTS lobbies (
              id TEXT PRIMARY KEY, code VARCHAR(6) UNIQUE NOT NULL,
              owner_account_id TEXT NOT NULL, track_name TEXT NOT NULL,
              max_drivers INTEGER NOT NULL CHECK (max_drivers BETWEEN 2 AND 30),
              state TEXT NOT NULL, version BIGINT NOT NULL,
              assigned_safety_car TEXT, created_at TIMESTAMPTZ NOT NULL DEFAULT now()
            )
        """
    }
}

object LobbyStoreFactory {
    fun fromEnvironment(): LobbyStore =
        System.getenv("DATABASE_URL")?.takeIf { it.isNotBlank() }?.let(::PostgresLobbyStore)
            ?: InMemoryLobbyStore()
}

interface LobbyEventBus {
    fun publish(code: String, envelope: Envelope)
    fun subscribe(handler: (String, Envelope) -> Unit)
}

class LocalLobbyEventBus : LobbyEventBus {
    override fun publish(code: String, envelope: Envelope) = Unit
    override fun subscribe(handler: (String, Envelope) -> Unit) = Unit
}

class RedisLobbyEventBus(redisUrl: String) : LobbyEventBus {
    private val gson = Gson()
    private val channel = "madplus:lobby-events"
    private val client = RedisClient.create(redisUrl)
    private val connection = client.connectPubSub()
    private val publisher = client.connect()
    override fun publish(code: String, envelope: Envelope) {
        publisher.sync().publish(channel, gson.toJson(Wire(code, envelope)))
    }
    override fun subscribe(handler: (String, Envelope) -> Unit) {
        connection.addListener(object : RedisPubSubListener<String, String> {
            override fun message(channel: String, message: String) {
                val wire = gson.fromJson(message, Wire::class.java)
                handler(wire.code, wire.envelope)
            }
            override fun message(pattern: String, channel: String, message: String) = Unit
            override fun subscribed(channel: String, count: Long) = Unit
            override fun psubscribed(pattern: String, count: Long) = Unit
            override fun unsubscribed(channel: String, count: Long) = Unit
            override fun punsubscribed(pattern: String, count: Long) = Unit
        })
        connection.async().subscribe(channel)
    }
    private data class Wire(val code: String, val envelope: Envelope)
}

fun eventBusFromEnvironment(): LobbyEventBus =
    System.getenv("REDIS_URL")?.takeIf { it.isNotBlank() }?.let(::RedisLobbyEventBus)
        ?: LocalLobbyEventBus()





internal fun normalizeDatabaseUrl(value: String): String {
    if (value.startsWith("jdbc:")) return value
    val uri = runCatching { java.net.URI(value) }.getOrNull() ?: return value
    if (uri.scheme != "postgres" && uri.scheme != "postgresql") return value
    val host = uri.host ?: return value
    val port = if (uri.port > 0) ":${uri.port}" else ""
    val params = mutableListOf<String>()
    uri.userInfo?.split(":", limit = 2)?.let { parts ->
        params += "user=" + java.net.URLEncoder.encode(parts[0], "UTF-8")
        if (parts.size == 2) params += "password=" + java.net.URLEncoder.encode(parts[1], "UTF-8")
    }
    uri.rawQuery?.takeIf { it.isNotBlank() }?.let { params += it }
    val query = if (params.isEmpty()) "" else "?" + params.joinToString("&")
    return "jdbc:postgresql://$host$port${uri.rawPath.orEmpty()}$query"
}
