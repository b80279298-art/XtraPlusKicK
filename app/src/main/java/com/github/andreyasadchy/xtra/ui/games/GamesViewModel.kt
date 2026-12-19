package com.github.andreyasadchy.xtra.ui.games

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
import com.github.andreyasadchy.xtra.kick.datasource.KickSubcategoriesDataSource
import com.github.andreyasadchy.xtra.model.ui.Tag
import com.github.andreyasadchy.xtra.repository.GraphQLRepository
import com.github.andreyasadchy.xtra.repository.HelixRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flatMapLatest

class GamesViewModel(
    applicationContext: Context,
    private val graphQLRepository: GraphQLRepository,
    private val helixRepository: HelixRepository,
    private val kickWebApi: KickWebApi,
) : ViewModel() {

    val filter = MutableStateFlow<Filter?>(null)
    val filtersText = MutableStateFlow<CharSequence?>(null)

    val tags: Array<Tag>
        get() = filter.value?.tags ?: emptyArray()

    @OptIn(ExperimentalCoroutinesApi::class)
    val flow = filter.flatMapLatest {
        Pager(
            PagingConfig(pageSize = 30, prefetchDistance = 10, initialLoadSize = 30)
        ) {
            KickSubcategoriesDataSource(kickWebApi)
        }.flow
    }.cachedIn(viewModelScope)

    /** Fewest viewers first: Twitch only sorts by most viewers, the first categories are sorted in the app. */
    val ascending: Boolean
        get() = filter.value?.ascending == true

    /** "Recommended for you": the order Twitch chooses for the logged in user. */
    val relevance: Boolean
        get() = filter.value?.relevance == true

    fun setFilter(tags: Array<Tag>?, ascending: Boolean = this.ascending, relevance: Boolean = this.relevance) {
        filter.value = Filter(tags, ascending, relevance && !ascending)
    }

    class Filter(
        val tags: Array<Tag>?,
        val ascending: Boolean = false,
        val relevance: Boolean = false,
    )

    companion object {
        val GamesViewModelFactory = viewModelFactory {
            initializer {
                val application = (this[APPLICATION_KEY] as XtraApp)
                val xtraModule = application.xtraModule
                GamesViewModel(application.applicationContext, xtraModule.graphQLRepository, xtraModule.helixRepository, xtraModule.kickWebApi)
            }
        }
    }
}
