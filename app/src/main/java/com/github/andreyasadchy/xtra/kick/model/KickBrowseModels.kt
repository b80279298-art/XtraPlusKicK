package com.github.andreyasadchy.xtra.kick.model

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNames

/**
 * Models of the unofficial Kick browse API used by the kick.com directory
 * (https://web.kick.com/api/v1/livestreams). Not part of the documented API.
 */
@Serializable
data class KickBrowseResponse(val data: KickBrowsePage = KickBrowsePage())

@Serializable
data class KickBrowsePage(
    val livestreams: List<KickBrowseLivestream> = emptyList(),
    val pagination: KickPagination = KickPagination(),
)

@Serializable
@OptIn(ExperimentalSerializationApi::class)
data class KickBrowseLivestream(
    val id: String,
    val title: String? = null,
    @JsonNames("language_code") val language: String? = null,
    @SerialName("viewer_count") val viewerCount: Int? = null,
    @SerialName("show_view_count") val showViewCount: Boolean = true,
    @SerialName("start_time") val startTime: String? = null,
    @JsonNames("custom_tags") val tags: List<String>? = null,
    @SerialName("is_mature") val isMature: Boolean = false,
    val thumbnail: KickBrowseThumbnail? = null,
    val category: KickBrowseCategory? = null,
    val channel: KickBrowseChannel? = null,
)

@Serializable
data class KickBrowseThumbnail(val src: String? = null)

@Serializable
data class KickBrowseCategory(
    val id: Long? = null,
    val name: String? = null,
    val slug: String? = null,
)

@Serializable
data class KickBrowseChannel(
    val id: Long? = null,
    val slug: String? = null,
    val username: String? = null,
    @SerialName("profile_pic") val profilePic: String? = null,
)

/** Laravel paginator of the legacy subcategories endpoint (the category list). */
@Serializable
data class KickSubcategoriesResponse(
    @SerialName("current_page") val currentPage: Int = 1,
    val data: List<KickSubcategory> = emptyList(),
    @SerialName("last_page") val lastPage: Int? = null,
)

@Serializable
data class KickSubcategory(
    val id: Long? = null,
    val name: String? = null,
    val slug: String? = null,
    val tags: List<String> = emptyList(),
    @SerialName("is_mature") val isMature: Boolean = false,
    val viewers: Int? = null,
    val banner: KickSubcategoryBanner? = null,
)

@Serializable
data class KickSubcategoryBanner(val url: String? = null)
