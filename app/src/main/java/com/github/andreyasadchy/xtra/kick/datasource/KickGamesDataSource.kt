package com.github.andreyasadchy.xtra.kick.datasource

import androidx.paging.PagingSource
import androidx.paging.PagingState
import com.github.andreyasadchy.xtra.kick.KickUiMapper
import com.github.andreyasadchy.xtra.kick.api.KickApi
import com.github.andreyasadchy.xtra.model.ui.Game

/**
 * Categories from the official Kick API (`GET /public/v2/categories`), exposed as
 * the same `PagingSource<Int, Game>` the existing screens use.
 */
class KickGamesDataSource(
    private val api: KickApi,
) : PagingSource<Int, Game>() {

    private val cursors = mutableListOf<String?>(null)

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, Game> {
        val page = params.key ?: 1
        val cursor = cursors.getOrNull(page - 1)
        return try {
            val result = api.getCategories(cursor = cursor, limit = params.loadSize.coerceIn(1, 100))
            result.nextCursor?.let { if (cursors.size == page) cursors += it }
            LoadResult.Page(
                data = result.items.map(KickUiMapper::toGame),
                prevKey = if (page == 1) null else page - 1,
                nextKey = if (result.nextCursor != null) page + 1 else null,
            )
        } catch (e: Exception) {
            LoadResult.Error(e)
        }
    }

    override fun getRefreshKey(state: PagingState<Int, Game>): Int? {
        val anchor = state.anchorPosition ?: return null
        val page = state.closestPageToPosition(anchor) ?: return null
        return page.prevKey?.plus(1) ?: page.nextKey?.minus(1)
    }
}
