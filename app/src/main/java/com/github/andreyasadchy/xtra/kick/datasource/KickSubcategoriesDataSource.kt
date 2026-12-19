package com.github.andreyasadchy.xtra.kick.datasource

import androidx.paging.PagingSource
import androidx.paging.PagingState
import com.github.andreyasadchy.xtra.kick.KickUiMapper
import com.github.andreyasadchy.xtra.kick.api.KickWebApi
import com.github.andreyasadchy.xtra.model.ui.Game

/**
 * Categories of the Kick web directory (legacy subcategories endpoint) as UI
 * games. The endpoint is page numbered and reports the last page.
 */
class KickSubcategoriesDataSource(
    private val kickWebApi: KickWebApi,
) : PagingSource<Int, Game>() {

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, Game> {
        return try {
            val page = params.key ?: 1
            val result = kickWebApi.getSubcategories(page = page, limit = params.loadSize)
            val lastPage = result.lastPage
            LoadResult.Page(
                data = result.data.map { KickUiMapper.toGame(it) },
                prevKey = if (page == 1) null else page - 1,
                nextKey = if (lastPage != null && page < lastPage) page + 1 else null,
            )
        } catch (e: Exception) {
            LoadResult.Error(e)
        }
    }

    override fun getRefreshKey(state: PagingState<Int, Game>): Int? = null
}
