package com.github.andreyasadchy.xtra.ui.top

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.cachedIn
import com.github.andreyasadchy.xtra.XtraApp
import com.github.andreyasadchy.xtra.kick.api.KickWebApi
import com.github.andreyasadchy.xtra.kick.datasource.KickWebStreamsDataSource
import com.github.andreyasadchy.xtra.model.ui.GameSort
import com.github.andreyasadchy.xtra.model.ui.SavedFilter
import com.github.andreyasadchy.xtra.repository.GameSortRepository
import com.github.andreyasadchy.xtra.repository.GraphQLRepository
import com.github.andreyasadchy.xtra.repository.HelixRepository
import com.github.andreyasadchy.xtra.repository.SavedFiltersRepository
import com.github.andreyasadchy.xtra.ui.common.StreamsSortDialog
import com.github.andreyasadchy.xtra.util.C
import com.github.andreyasadchy.xtra.util.TwitchApiHelper
import com.github.andreyasadchy.xtra.util.prefs
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flatMapLatest

class TopStreamsViewModel(
    private val applicationContext: Context,
    private val gameSortRepository: GameSortRepository,
    private val savedFiltersRepository: SavedFiltersRepository,
    private val graphQLRepository: GraphQLRepository,
    private val helixRepository: HelixRepository,
    private val kickWebApi: KickWebApi,
) : ViewModel() {

    val filter = MutableStateFlow<Filter?>(null)
    val sortText = MutableStateFlow<CharSequence?>(null)
    val filtersText = MutableStateFlow<CharSequence?>(null)

    val sort: String
        get() = filter.value?.sort ?: StreamsSortDialog.SORT_VIEWERS
    val tags: Array<String>
        get() = filter.value?.tags ?: emptyArray()
    val languages: Array<String>
        get() = filter.value?.languages ?: emptyArray()

    @OptIn(ExperimentalCoroutinesApi::class)
    val flow = filter.flatMapLatest {
        Pager(
            if (applicationContext.prefs().getString(C.COMPACT_STREAMS, "disabled") == "all") {
                PagingConfig(pageSize = 30, prefetchDistance = 10, initialLoadSize = 30)
            } else {
                PagingConfig(pageSize = 30, prefetchDistance = 3, initialLoadSize = 30)
            }
        ) {
            createSource()
        }.flow
    }.cachedIn(viewModelScope)

    /** Source of the list with the current sort and filters, also used by the player to load the list again (the other streams, left / right). */
    fun createSource(): androidx.paging.PagingSource<Int, com.github.andreyasadchy.xtra.model.ui.Stream> {
        if (sort == com.github.andreyasadchy.xtra.ui.tv.TvRecommendedStreams.SORT_SUGGESTED) {
            return com.github.andreyasadchy.xtra.ui.tv.TvRecommendedStreams.createPagingSource(
                context = applicationContext,
                graphQLRepository = graphQLRepository,
                localChannelFollowsRepository = (applicationContext as? XtraApp)?.xtraModule?.localChannelFollowsRepository,
                gqlHeaders = TwitchApiHelper.getGQLHeaders(applicationContext),
                enableIntegrity = applicationContext.prefs().getBoolean(C.ENABLE_INTEGRITY, false),
                networkLibrary = applicationContext.prefs().getString(C.NETWORK_LIBRARY, C.OKHTTP),
                maxSeeds = 12,
                maxEnrich = 60,
            )
        }
        return KickWebStreamsDataSource(
            kickWebApi = kickWebApi,
            // The web directory only accepts ISO codes (en, pt, pt-br...).
            languages = languages.map { it.replace('_', '-').lowercase() }.distinct(),
        )
    }

    suspend fun getGameSort(id: String): GameSort? {
        return gameSortRepository.getById(id)
    }

    suspend fun saveGameSort(item: GameSort) {
        gameSortRepository.save(item)
    }

    suspend fun saveFilters(item: SavedFilter) {
        savedFiltersRepository.save(item)
    }

    fun setFilter(sort: String?, tags: Array<String>?, languages: Array<String>?) {
        filter.value = Filter(sort, tags, languages)
    }

    class Filter(
        val sort: String?,
        val tags: Array<String>?,
        val languages: Array<String>?,
    )

    companion object {
        val TopStreamsViewModelFactory = viewModelFactory {
            initializer {
                val application = (this[APPLICATION_KEY] as XtraApp)
                val xtraModule = application.xtraModule
                TopStreamsViewModel(application.applicationContext, xtraModule.gameSortRepository, xtraModule.savedFiltersRepository, xtraModule.graphQLRepository, xtraModule.helixRepository, xtraModule.kickWebApi)
            }
        }
    }
}
