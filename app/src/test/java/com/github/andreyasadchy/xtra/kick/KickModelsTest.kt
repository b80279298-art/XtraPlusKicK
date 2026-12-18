package com.github.andreyasadchy.xtra.kick

import com.github.andreyasadchy.xtra.kick.chat.KickMessageDeduplicator
import com.github.andreyasadchy.xtra.kick.model.KickChatMessage
import com.github.andreyasadchy.xtra.kick.model.KickChatSegment
import com.github.andreyasadchy.xtra.kick.model.KickEnvelope
import com.github.andreyasadchy.xtra.kick.model.KickLivestream
import com.github.andreyasadchy.xtra.kick.model.parseKickChatContent
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KickModelsTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun parsesChannelEnvelope() {
        val body = """
            {"data":[{"broadcaster_user_id":123,"slug":"example","stream_title":"Hi",
            "category":{"id":10,"name":"Just Chatting","thumbnail":"https://cdn/cat.jpg"},
            "stream":{"is_live":true,"viewer_count":42,"url":"https://hls.example/master.m3u8",
            "language":"pt","start_time":"2026-01-01T00:00:00Z"}}],"message":"OK"}
        """.trimIndent()
        val envelope = json.decodeFromString<KickEnvelope<List<com.github.andreyasadchy.xtra.kick.model.KickChannel>>>(body)
        val channel = envelope.data!!.single()
        assertEquals(123L, channel.broadcasterUserId)
        assertEquals("example", channel.slug)
        assertTrue(channel.stream!!.isLive)
        assertEquals(42, channel.stream!!.viewerCount)
        assertEquals("https://hls.example/master.m3u8", channel.stream!!.url)
    }

    @Test
    fun parsesPaginatedLivestreams() {
        val body = """
            {"data":[{"id":"uuid-1","title":"Live","viewer_count":7,"language_code":"en",
            "broadcaster_user":{"id":1,"username":"caster","profile_picture":"https://cdn/p.png"},
            "category":{"id":2,"name":"Gaming"},"channel":{"slug":"caster"}}],
            "message":"OK","pagination":{"next_cursor":"abc"}}
        """.trimIndent()
        val envelope = json.decodeFromString<KickEnvelope<List<KickLivestream>>>(body)
        assertEquals("abc", envelope.pagination?.nextCursor)
        assertEquals("caster", envelope.data!!.single().channel?.slug)
    }

    @Test
    fun parsesWebChannelWithVerifiedFieldTypes() {
        // Trimmed from a real 200 response of kick.com/api/v2/channels/xqc (2026-12-18):
        // followers_count is a string, banner/chatroom/livestream are nested objects.
        val body = """
            {"id":668,"slug":"xqc","followers_count":"2033401","verified":true,
            "playback_url":"https://example.invalid/master.m3u8",
            "banner_image":{"url":"https://files.kick.com/images/channel/668/banner"},
            "chatroom":{"id":668},"livestream":null,
            "user":{"id":676,"username":"xQc","profile_pic":"https://files.kick.com/images/user/676/pic.webp"}}
        """.trimIndent()
        val channel = json.decodeFromString<com.github.andreyasadchy.xtra.kick.api.KickWebChannel>(body)
        assertEquals(2033401, channel.followersCount?.toInt())
        assertEquals(668L, channel.chatroom?.id)
        assertEquals(676L, channel.user?.id)
        assertTrue(channel.verified == true)
        assertNull(channel.livestream)
    }

    @Test
    fun parsesChatWebhook() {
        val body = """
            {"message_id":"msg-1","content":"hello [emote:4148074:HYPERCLAP]",
            "created_at":"2025-01-14T16:08:06Z",
            "sender":{"user_id":9,"username":"viewer","identity":{"username_color":"#FF5733",
            "badges":[{"text":"Moderator","type":"moderator"}]}},
            "replies_to":{"message_id":"msg-0","content":"parent","sender":{"user_id":8,"username":"other"}}}
        """.trimIndent()
        val message = json.decodeFromString(KickChatMessage.serializer(), body)
        assertEquals("msg-1", message.stableId)
        assertEquals("Moderator", message.sender?.identity?.badges?.single()?.text)
        assertEquals("msg-0", message.repliesTo?.messageId)
    }

    @Test
    fun parsesPusherChatMessageUsingId() {
        val body = """{"id":"pusher-1","content":"hi","type":"message","sender":{"id":5,"username":"x"}}"""
        val message = json.decodeFromString(KickChatMessage.serializer(), body)
        assertEquals("pusher-1", message.stableId)
        assertNull(message.messageId)
    }

    @Test
    fun splitsTextAndEmotes() {
        val segments = parseKickChatContent("a [emote:1:KEKW] b [emote:2:Pog]")
        assertEquals(4, segments.size)
        assertEquals(KickChatSegment.Text("a "), segments[0])
        assertEquals(KickChatSegment.Emote("1", "KEKW"), segments[1])
        assertEquals(KickChatSegment.Text(" b "), segments[2])
        assertEquals(KickChatSegment.Emote("2", "Pog"), segments[3])
    }

    @Test
    fun deduplicatorDropsRepeatedIds() {
        val dedup = KickMessageDeduplicator(maxEntries = 2)
        assertFalse(dedup.isDuplicate("a"))
        assertTrue(dedup.isDuplicate("a"))
        assertFalse(dedup.isDuplicate("b"))
        assertFalse(dedup.isDuplicate(null))
    }
}
