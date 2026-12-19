package com.github.andreyasadchy.xtra.ui.channel

import androidx.fragment.app.Fragment
import androidx.viewpager2.adapter.FragmentStateAdapter
import com.github.andreyasadchy.xtra.ui.channel.about.ChannelAboutFragment
import com.github.andreyasadchy.xtra.ui.channel.clips.ChannelClipsFragment
import com.github.andreyasadchy.xtra.ui.channel.schedule.ChannelScheduleFragment
import com.github.andreyasadchy.xtra.ui.channel.suggestions.ChannelSuggestionsFragment
import com.github.andreyasadchy.xtra.ui.channel.videos.ChannelVideosFragment
import com.github.andreyasadchy.xtra.ui.chat.ChatFragment
import kotlin.math.max

class ChannelPagerAdapter(
    private val fragment: Fragment,
    private val args: ChannelPagerFragmentArgs,
    private val tabs: List<String>,
    private val isKick: Boolean = false,
) : FragmentStateAdapter(fragment) {

    override fun createFragment(position: Int): Fragment {
        return when (tabs.getOrNull(position)) {
            "0" -> ChannelSuggestionsFragment().apply { arguments = fragment.arguments }
            "1" -> ChannelVideosFragment().apply { arguments = fragment.arguments }
            "2" -> ChannelClipsFragment().apply { arguments = fragment.arguments }
            "3" -> ChatFragment.newInstance(
                channelId = args.channelId,
                channelLogin = args.channelLogin,
                channelName = args.channelName,
                streamId = args.streamId,
                isKick = isKick
            )
            "4" -> ChannelAboutFragment().apply { arguments = fragment.arguments }
            "5" -> ChannelScheduleFragment().apply { arguments = fragment.arguments }
            else -> ChannelVideosFragment().apply { arguments = fragment.arguments }
        }
    }

    override fun getItemCount(): Int = max(tabs.size, 1)

    // each page is kept by its tab, not by its place: when a tab is hidden in the settings, the next tab does not get the
    // page of the hidden one back (the videos shown in the channels tab)
    override fun getItemId(position: Int): Long {
        val tab = tabs.getOrNull(position) ?: return position.toLong()
        // The Kick chat is another page than the Twitch chat: never reuse its fragment.
        return if (isKick && tab == "3") KICK_CHAT_ITEM_ID else tab.toLongOrNull() ?: position.toLong()
    }

    override fun containsItem(itemId: Long): Boolean = if (tabs.isEmpty()) {
        itemId == 0L
    } else {
        tabs.any { tab -> tab.toLongOrNull() == itemId || (isKick && tab == "3" && itemId == KICK_CHAT_ITEM_ID) }
    }

    private companion object {
        const val KICK_CHAT_ITEM_ID = 1003L
    }
}
