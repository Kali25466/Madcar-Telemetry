package com.olzhasstik.madplus.account

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.ArrayDeque
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ThreadFactory
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.min

interface LobbyRealtimeListener {
    fun onConnected()
    fun onDisconnected(cause: Throwable?)
    fun onMessage(envelope: LobbyRealtimeEnvelope)
}

class LobbyRealtimeClient(
    private val endpoint: String,
    private val accessToken: String,
    private val listener: LobbyRealtimeListener,
    private val client: OkHttpClient = defaultClient(),
    private val scheduler: ScheduledExecutorService =
        Executors.newSingleThreadScheduledExecutor(ThreadFactory { runnable ->
            Thread(runnable, "MadPlus-Lobby-Reconnect").apply { isDaemon = true }
        }),
) : AutoCloseable {
    private val lock = Any()
    private val closed = AtomicBoolean(false)
    private val reconnectAttempt = AtomicLong(0)
    private val pending = ArrayDeque<String>(MAX_PENDING_MESSAGES)
    private var socket: WebSocket? = null

    fun connect() {
        if (closed.get()) return
        synchronized(lock) {
            if (socket != null) return
            socket = client.newWebSocket(
                Request.Builder()
                    .url(endpoint)
                    .header("Authorization", "Bearer $accessToken")
                    .build(),
                socketListener,
            )
        }
    }

    fun send(envelope: LobbyRealtimeEnvelope): Boolean {
        val raw = LobbyRealtimeJson.encode(envelope)
        synchronized(lock) {
            if (socket?.send(raw) == true) return true
            if (envelope.type == LobbyRealtimeMessageType.FLAG_COMMAND ||
                envelope.type == LobbyRealtimeMessageType.ASSIGN_SAFETY_CAR ||
                envelope.type == LobbyRealtimeMessageType.AUTHORITY_EVENT ||
                envelope.type == LobbyRealtimeMessageType.TELEMETRY
            ) return false
            if (pending.size == MAX_PENDING_MESSAGES) pending.removeFirst()
            pending.addLast(raw)
            return false
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        scheduler.shutdownNow()
        synchronized(lock) {
            pending.clear()
            socket?.close(1000, "client closed")
            socket = null
        }
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
    }

    private fun flushPending(active: WebSocket) {
        synchronized(lock) {
            while (pending.isNotEmpty()) {
                if (!active.send(pending.removeFirst())) break
            }
        }
    }

    private fun reconnect(cause: Throwable?) {
        if (closed.get()) return
        listener.onDisconnected(cause)
        val attempt = reconnectAttempt.incrementAndGet().coerceAtMost(6)
        scheduler.schedule({
            synchronized(lock) { socket = null }
            connect()
        }, min(30_000L, 500L shl attempt.toInt()), TimeUnit.MILLISECONDS)
    }

    private val socketListener = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            reconnectAttempt.set(0)
            listener.onConnected()
            flushPending(webSocket)
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            runCatching { LobbyRealtimeJson.decode(text) }
                .onSuccess(listener::onMessage)
                .onFailure { reconnect(it) }
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            synchronized(lock) { if (socket === webSocket) socket = null }
            reconnect(null)
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            synchronized(lock) { if (socket === webSocket) socket = null }
            reconnect(t)
        }
    }

    companion object {
        private const val MAX_PENDING_MESSAGES = 32

        private fun defaultClient(): OkHttpClient =
            OkHttpClient.Builder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(0, TimeUnit.MILLISECONDS)
                .writeTimeout(5, TimeUnit.SECONDS)
                .pingInterval(15, TimeUnit.SECONDS)
                .build()
    }
}
