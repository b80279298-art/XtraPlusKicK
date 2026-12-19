package com.github.andreyasadchy.xtra.kick.chat

import com.github.andreyasadchy.xtra.kick.api.KickWebApi
import com.github.andreyasadchy.xtra.kick.model.KickChatMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

/**
 * Reads chat over Centrifugo, the realtime websocket of kick.com.
 *
 * The connection URL and an anonymous connection token are minted by the
 * web API, so no account is needed to read public chat. Unofficial: the
 * protocol and channel names belong to the website and may change.
 * Reconnects with exponential backoff (1s..30s) until [disconnect].
 */
class KickCentrifugoChatTransport(
    private val okHttpClient: OkHttpClient,
    private val webApi: KickWebApi,
    private val json: Json,
) : KickChatTransport {

    @Volatile private var webSocket: WebSocket? = null
    @Volatile private var listener: KickChatListener? = null
    @Volatile private var manuallyClosed = false
    @Volatile private var retry = 0
    private var scope: CoroutineScope? = null
    private var chatroomId: Long = 0
    private var channelId: Long? = null
    private val commandId = AtomicInteger(1)
    private val deduplicator = KickMessageDeduplicator()

    override suspend fun connect(chatroomId: Long, channelId: Long?, listener: KickChatListener) {
        disconnect()
        this.chatroomId = chatroomId
        this.channelId = channelId
        this.listener = listener
        manuallyClosed = false
        retry = 0
        val reconnectScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = reconnectScope
        open()
    }

    override fun disconnect() {
        manuallyClosed = true
        webSocket?.close(1000, null)
        webSocket = null
        listener = null
        scope?.cancel()
        scope = null
    }

    private suspend fun open() {
        val currentListener = listener ?: return
        val clientId = UUID.randomUUID().toString()
        val wsUrl = runCatching { webApi.getChatConnectionUrl(channelId?.toString(), clientId) }.getOrNull()
            ?: DEFAULT_WS_URL
        val token = runCatching { webApi.getRealtimeConnectionToken(clientId) }.getOrNull()
        if (token == null) {
            scheduleReconnect()
            return
        }
        val chatroom = chatroomId
        webSocket = okHttpClient.newWebSocket(
            Request.Builder().url(wsUrl).build(),
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    retry = 0
                    webSocket.send(command("connect", buildJsonObject { put("token", token) }))
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    handle(webSocket, chatroom, text)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    if (manuallyClosed) return
                    currentListener.onDisconnected(t)
                    scheduleReconnect()
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (manuallyClosed) return
                    currentListener.onDisconnected(null)
                    scheduleReconnect()
                }
            }
        )
    }

    private fun scheduleReconnect() {
        val reconnectScope = scope ?: return
        val delayMs = (1000L shl retry.coerceAtMost(5)).coerceAtMost(30_000L)
        retry++
        reconnectScope.launch {
            delay(delayMs)
            if (!manuallyClosed) {
                open()
            }
        }
    }

    private fun command(name: String, payload: JsonObject): String = buildJsonObject {
        put("id", commandId.getAndIncrement())
        put(name, payload)
    }.toString()

    private fun handle(webSocket: WebSocket, chatroomId: Long, text: String) {
        if (text == "{}") {
            webSocket.send("{}")
            return
        }
        val root = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return
        if (root.containsKey("connect")) {
            listOf("chatrooms.$chatroomId.v2", "chatroom_$chatroomId").forEach { channel ->
                webSocket.send(command("subscribe", buildJsonObject { put("channel", channel) }))
            }
            listener?.onConnected()
            return
        }
        if (root.containsKey("subscribe")) {
            return
        }
        val pub = (root["push"] as? JsonObject)?.get("pub") as? JsonObject ?: return
        val data = pub["data"] as? JsonObject ?: return
        // Pushes carry {"event": "...", "data": {...}}; the message itself is in data.
        val messageElement = if (data.containsKey("event") && data.containsKey("data")) data["data"] else data
        val messageObject = when (messageElement) {
            is JsonObject -> messageElement
            is JsonPrimitive -> runCatching { json.parseToJsonElement(messageElement.content) as? JsonObject }.getOrNull()
            else -> null
        } ?: return
        val message = runCatching {
            json.decodeFromJsonElement(KickChatMessage.serializer(), messageObject)
        }.getOrNull() ?: return
        if (message.content.isBlank() || message.sender?.username.isNullOrBlank()) {
            return
        }
        if (deduplicator.isDuplicate(message.stableId)) {
            return
        }
        listener?.onMessage(message)
    }

    companion object {
        /** Fallback when the web API does not list a Centrifugo URL. */
        const val DEFAULT_WS_URL = "wss://realtime.us-east-1.platform.kick.com/connection/websocket"
    }
}
