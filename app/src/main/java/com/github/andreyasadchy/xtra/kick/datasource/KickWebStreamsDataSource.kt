package com.github.andreyasadchy.xtra.kick.datasource

import androidx.paging.PagingSource
import androidx.paging.PagingState
import com.github.andreyasadchy.xtra.kick.KickUiMapper
import com.github.andreyasadchy.xtra.kick.api.KickWebApi
import com.github.andreyasadchy.xtra.model.ui.Stream

/**
 * Live streams of the Kick web directory (unofficial browse API), exposed as
 * the UI stream model. Keys are page numbers; the API cursor is kept for the
 * next page, so only forward paging is supported.
 */
class KickWebStreamsDataSource(
    private val kickWebApi: KickWebApi,
    private val categoryId: String? = null,
    private val languages: List<String> = emptyList(),
) : PagingSource<Int, Stream>() {

    private var cursor: String? = null

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, Stream> {
        return try {
            val page = params.key ?: 1
            if (page == 1) cursor = null
            val result = kickWebApi.getLivestreams(
                categoryId = categoryId,
                languages = languages,
                after = cursor,
                limit = params.loadSize,
            )
            cursor = result.pagination.nextCursor
            LoadResult.Page(
                data = result.livestreams.map { KickUiMapper.toStream(it) },
                prevKey = null,
                nextKey = if (cursor != null) page + 1 else null,
            )
        } catch (e: Exception) {
            LoadResult.Error(e)
        }
    }

    override fun getRefreshKey(state: PagingState<Int, Stream>): Int? = null
}
