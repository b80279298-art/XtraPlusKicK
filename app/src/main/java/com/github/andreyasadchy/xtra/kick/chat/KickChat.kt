package com.github.andreyasadchy.xtra.kick.chat

import com.github.andreyasadchy.xtra.kick.KickConfig
import com.github.andreyasadchy.xtra.kick.api.KickApi
import com.github.andreyasadchy.xtra.kick.api.KickApiException
import com.github.andreyasadchy.xtra.kick.api.KickWebApi
import com.github.andreyasadchy.xtra.kick.model.KickChatMessage
import com.github.andreyasadchy.xtra.kick.model.KickSentMessage
import com.github.andreyasadchy.xtra.kick.player.KickPlaybackRepository
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

class KickChatException(message: String, cause: Throwable? = null) : KickApiException(message, cause = cause)

/** Something that happened in chat that is not a chat message (subscription, gift, ban, deletion...). */
data class KickChatEvent(val name: String, val payload: String)

interface KickChatListener {
    fun onConnected()
    fun onMessage(message: KickChatMessage)
    fun onEvent(event: KickChatEvent) {}
    fun onDisconnected(cause: Throwable?)
}

/**
 * Source of live chat messages for one chatroom.
 *
 * The official way to receive chat from Kick is the `chat.message.sent` webhook,
 * which needs a public backend. [KickCentrifugoChatTransport] implements the
 * realtime channel used by kick.com (Centrifugo), and [KickPusherChatTransport]
 * keeps the legacy Pusher channel; both are unofficial and replaceable by a
 * webhook-fed transport later.
 */
interface KickChatTransport {
    suspend fun connect(chatroomId: Long, channelId: Long? = null, listener: KickChatListener)
    fun disconnect()
}

/**
 * Reads chat over Pusher (the websocket the kick.com web player uses).
 *
 * Unofficial: the app key/channel names belong to the website and may change.
 * Reconnects with exponential backoff (1s..30s) until [disconnect].
 */
class KickPusherChatTransport(
    private val okHttpClient: OkHttpClient,
    private val json: Json,
    private val appKey: String = DEFAULT_PUSHER_KEY,
) : KickChatTransport {
    @Volatile private var webSocket: WebSocket? = null
    @Volatile private var listener: KickChatListener? = null
    @Volatile private var chatroomId: Long = 0
    @Volatile private var retry = 0
    @Volatile private var manuallyClosed = false
    private var scheduler: ScheduledExecutorService? = null

    override suspend fun connect(chatroomId: Long, channelId: Long?, listener: KickChatListener) {
        disconnect()
        this.chatroomId = chatroomId
        this.listener = listener
        manuallyClosed = false
        retry = 0
        scheduler = Executors.newSingleThreadScheduledExecutor()
        open()
    }

    override fun disconnect() {
        manuallyClosed = true
        webSocket?.close(1000, null)
        webSocket = null
        listener = null
        scheduler?.shutdownNow()
        scheduler = null
    }

    private fun open() {
        val url = "$PUSHER_WS/$appKey?protocol=7&client=js&version=8.4.0&flash=false"
        webSocket = okHttpClient.newWebSocket(
            Request.Builder().url(url).build(),
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    webSocket.send(subscribeFrame(chatroomId))
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    handleFrame(text)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    if (manuallyClosed) return
                    listener?.onDisconnected(t)
                    scheduleReconnect()
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (manuallyClosed) return
                    listener?.onDisconnected(null)
                    scheduleReconnect()
                }
            }
        )
    }

    private fun scheduleReconnect() {
        val delay = (1L shl retry.coerceAtMost(5)).coerceAtMost(30)
        retry++
        scheduler?.schedule({ if (!manuallyClosed) open() }, delay, TimeUnit.SECONDS)
    }

    private fun handleFrame(text: String) {
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
        val event = root["event"]?.jsonPrimitive?.contentOrNull ?: return
        val data = root["data"]?.jsonPrimitive?.contentOrNull.orEmpty()
        when {
            event == "pusher:ping" -> webSocket?.send("""{"event":"pusher:pong","data":{}}""")
            event == "pusher_internal:subscription_succeeded" -> {
                retry = 0
                listener?.onConnected()
            }
            event == CHAT_MESSAGE_EVENT -> {
                runCatching { json.decodeFromString(KickChatMessage.serializer(), data) }
                    .onSuccess { listener?.onMessage(it) }
                    .onFailure { listener?.onEvent(KickChatEvent(event, data)) }
            }
            event.startsWith("App\\Events\\") -> listener?.onEvent(KickChatEvent(event, data))
        }
    }

    private fun subscribeFrame(chatroomId: Long): String =
        """{"event":"pusher:subscribe","data":{"auth":"","channel":"chatrooms.$chatroomId.v2"}}"""

    companion object {
        /** Public key of the kick.com web client, not a secret. */
        const val DEFAULT_PUSHER_KEY = "32cbd69e4b950bf97679"
        private val PUSHER_WS = KickConfig.PUSHER_WS_BASE_URL
        private const val CHAT_MESSAGE_EVENT = "App\\Events\\ChatMessageEvent"
    }
}

/**
 * Hooks the existing chat UI to Kick: connects the reader transport and sends
 * messages through the official API (POST /public/v1/chat, scope chat:write).
 */
class KickChatClient(
    private val transportFactory: () -> KickChatTransport,
    private val api: KickApi,
    private val playbackRepository: KickPlaybackRepository,
    private val webApi: KickWebApi,
) {
    private var transport: KickChatTransport? = null

    suspend fun connect(channelSlug: String, listener: KickChatListener) {
        val channel = webApi.getChannel(channelSlug)
            ?: throw KickChatException("Kick channel not found for $channelSlug")
        val chatroomId = channel.chatroom?.id
            ?: throw KickChatException("Kick chatroom not found for $channelSlug")
        disconnect()
        transportFactory().also { transport = it }.connect(chatroomId, channel.id, listener)
    }

    fun disconnect() {
        transport?.disconnect()
        transport = null
    }

    suspend fun send(
        broadcasterUserId: Long,
        content: String,
        replyToMessageId: String? = null,
    ): KickSentMessage = api.sendChatMessage(
        broadcasterUserId = broadcasterUserId,
        content = content,
        replyToMessageId = replyToMessageId,
    )
}

/**
 * Drops repeated chat events: webhooks can deliver the same event more than once
 * (Kick-Event-Message-Id is the idempotency key) and reconnects can replay frames.
 */
class KickMessageDeduplicator(private val maxEntries: Int = 512) {
    private val seen = object : LinkedHashMap<String, Boolean>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?): Boolean = size > maxEntries
    }

    @Synchronized
    fun isDuplicate(id: String?): Boolean {
        if (id.isNullOrBlank()) return false
        if (seen.containsKey(id)) return true
        seen[id] = true
        return false
    }
}
