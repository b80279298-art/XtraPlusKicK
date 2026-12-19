package com.github.andreyasadchy.xtra.kick.datasource

import androidx.paging.PagingSource
import androidx.paging.PagingState
import com.github.andreyasadchy.xtra.kick.KickUiMapper
import com.github.andreyasadchy.xtra.kick.api.KickApi
import com.github.andreyasadchy.xtra.model.ui.Stream

/**
 * Live streams from the official Kick API (`GET /public/v2/livestreams`),
 * exposed as the same `PagingSource<Int, Stream>` the existing screens use.
 *
 * The cursor of each page is kept locally because the UI paging key is an Int.
 * Requires a Kick app or user token (a 401 surfaces as [LoadResult.Error]).
 */
class KickStreamsDataSource(
    private val api: KickApi,
    private val categoryIds: List<Long> = emptyList(),
    private val languages: List<String> = emptyList(),
) : PagingSource<Int, Stream>() {

    private val cursors = mutableListOf<String?>(null)

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, Stream> {
        val page = params.key ?: 1
        val cursor = cursors.getOrNull(page - 1)
        return try {
            val result = api.getLivestreams(
                categoryIds = categoryIds,
                languages = languages,
                cursor = cursor,
                limit = params.loadSize.coerceIn(1, 100),
            )
            result.nextCursor?.let { if (cursors.size == page) cursors += it }
            LoadResult.Page(
                data = result.items.map(KickUiMapper::toStream),
                prevKey = if (page == 1) null else page - 1,
                nextKey = if (result.nextCursor != null) page + 1 else null,
            )
        } catch (e: Exception) {
            LoadResult.Error(e)
        }
    }

    override fun getRefreshKey(state: PagingState<Int, Stream>): Int? {
        val anchor = state.anchorPosition ?: return null
        val page = state.closestPageToPosition(anchor) ?: return null
        return page.prevKey?.plus(1) ?: page.nextKey?.minus(1)
    }
}
