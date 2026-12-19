package com.github.andreyasadchy.xtra.kick.datasource

import androidx.paging.PagingSource
import androidx.paging.PagingState
import com.github.andreyasadchy.xtra.kick.KickUiMapper
import com.github.andreyasadchy.xtra.kick.api.KickWebApi
import com.github.andreyasadchy.xtra.model.ui.Stream
import com.github.andreyasadchy.xtra.repository.LocalChannelFollowsRepository
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Live streams of the locally followed channels, resolved on Kick (the local
 * follows are Kick slugs). Used when there are no Twitch credentials, so the
 * list never shows a same-named Twitch channel. One page holds everything,
 * 4 channels are resolved at a time.
 */
class KickFollowedStreamsDataSource(
    private val localChannelFollowsRepository: LocalChannelFollowsRepository,
    private val kickWebApi: KickWebApi,
    private val sort: String = "viewers",
) : PagingSource<Int, Stream>() {

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, Stream> {
        return try {
            val logins = localChannelFollowsRepository.getAll()
                .mapNotNull { it.userLogin?.trim()?.takeIf { login -> login.isNotBlank() } }
                .distinct()
            val semaphore = Semaphore(4)
            val streams = coroutineScope {
                logins.map { login ->
                    async {
                        semaphore.withPermit {
                            runCatching { kickWebApi.getChannel(login) }.getOrNull()?.let { channel ->
                                KickUiMapper.toStream(channel)
                            }
                        }
                    }
                }.awaitAll().filterNotNull()
            }.let { list ->
                when (sort) {
                    "alpha" -> list.sortedBy { it.channelName?.lowercase() }
                    else -> list.sortedByDescending { it.viewerCount ?: 0 }
                }
            }
            LoadResult.Page(data = streams, prevKey = null, nextKey = null)
        } catch (e: Exception) {
            LoadResult.Error(e)
        }
    }

    override fun getRefreshKey(state: PagingState<Int, Stream>): Int? = null
}
