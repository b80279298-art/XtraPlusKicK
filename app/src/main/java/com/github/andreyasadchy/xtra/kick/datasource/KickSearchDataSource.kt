package com.github.andreyasadchy.xtra.kick.datasource

import androidx.paging.PagingSource
import androidx.paging.PagingState
import com.github.andreyasadchy.xtra.kick.api.KickSearchResponse
import com.github.andreyasadchy.xtra.kick.api.KickWebApi

/**
 * Search of the kick.com website, exposed as UI items by [mapper]. The
 * endpoint is not paginated: the first load returns everything it has.
 */
class KickSearchDataSource<T : Any>(
    private val kickWebApi: KickWebApi,
    private val query: String,
    private val mapper: (KickSearchResponse) -> List<T>,
) : PagingSource<Int, T>() {

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, T> {
        return try {
            val response = kickWebApi.search(query)
            LoadResult.Page(
                data = mapper(response),
                prevKey = null,
                nextKey = null,
            )
        } catch (e: Exception) {
            LoadResult.Error(e)
        }
    }

    override fun getRefreshKey(state: PagingState<Int, T>): Int? = null
}
