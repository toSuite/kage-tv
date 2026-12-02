package com.tosuite.kagetv.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

const val TICKS_PER_SECOND = 10_000_000L

@Serializable
data class AuthUser(
    @SerialName("Id") val id: String = "",
    @SerialName("Name") val name: String = ""
)

@Serializable
data class AuthResponse(
    @SerialName("AccessToken") val accessToken: String = "",
    @SerialName("ServerId") val serverId: String = "",
    @SerialName("User") val user: AuthUser = AuthUser()
)

@Serializable
data class UserData(
    @SerialName("PlaybackPositionTicks") val playbackPositionTicks: Long = 0L,
    @SerialName("PlayedPercentage") val playedPercentage: Double = 0.0,
    @SerialName("Played") val played: Boolean = false,
    @SerialName("PlayCount") val playCount: Int = 0,
    @SerialName("UnplayedItemCount") val unplayedItemCount: Int = 0,
    @SerialName("IsFavorite") val isFavorite: Boolean = false
)

@Serializable
data class MediaStream(
    @SerialName("Index") val index: Int = 0,
    @SerialName("Type") val type: String = "",
    @SerialName("Codec") val codec: String = "",
    @SerialName("Language") val language: String = "",
    @SerialName("DisplayTitle") val displayTitle: String = "",
    @SerialName("Title") val title: String = "",
    @SerialName("Channels") val channels: Int = 0,
    @SerialName("Width") val width: Int = 0,
    @SerialName("Height") val height: Int = 0,
    @SerialName("IsDefault") val isDefault: Boolean = false,
    @SerialName("IsExternal") val isExternal: Boolean = false,
    @SerialName("DeliveryUrl") val deliveryUrl: String = ""
) {
    fun label(extTag: String): String {
        if (displayTitle.isNotBlank()) {
            return if (isExternal) "$displayTitle $extTag" else displayTitle
        }
        val parts = mutableListOf<String>()
        if (title.isNotBlank()) parts += title
        if (language.isNotBlank()) parts += language.uppercase()
        if (codec.isNotBlank()) parts += codec.uppercase()
        if (channels > 0) parts += "${channels}ch"
        if (isExternal) parts += extTag
        return if (parts.isEmpty()) "Track #$index" else parts.joinToString(" · ")
    }
}

@Serializable
data class MediaSource(
    @SerialName("Id") val id: String = "",
    @SerialName("Name") val name: String = "",
    @SerialName("Container") val container: String = "",
    @SerialName("Size") val size: Long = 0L,
    @SerialName("Bitrate") val bitrate: Int = 0,
    @SerialName("DirectStreamUrl") val directStreamUrl: String = "",
    @SerialName("DefaultAudioStreamIndex") val defaultAudioStreamIndex: Int? = null,
    @SerialName("DefaultSubtitleStreamIndex") val defaultSubtitleStreamIndex: Int? = null,
    @SerialName("MediaStreams") val mediaStreams: List<MediaStream> = emptyList()
) {
    fun audioStreams(): List<MediaStream> = mediaStreams.filter { it.type == "Audio" }
    fun subtitleStreams(): List<MediaStream> = mediaStreams.filter { it.type == "Subtitle" }

    fun displayLabel(): String {
        val tags = mutableListOf<String>()
        val video = mediaStreams.firstOrNull { it.type == "Video" }
        if (video != null) {
            when {
                video.height >= 2000 || video.width >= 3800 -> tags += "4K"
                video.height >= 1000 || video.width >= 1900 -> tags += "1080p"
                video.height >= 700 -> tags += "720p"
            }
            if (video.codec.isNotBlank()) tags += video.codec.uppercase()
        }
        if (size > 0) {
            val gb = size.toDouble() / (1024.0 * 1024.0 * 1024.0)
            tags += if (gb >= 1.0) String.format("%.1f GB", gb) else String.format("%.0f MB", size.toDouble() / (1024.0 * 1024.0))
        }
        val base = name.ifBlank { id }
        return if (tags.isNotEmpty()) "$base [${tags.joinToString(" · ")}]" else base
    }
}

@Serializable
data class PersonRef(
    @SerialName("Id") val id: String = "",
    @SerialName("Name") val name: String = "",
    @SerialName("Role") val role: String = "",
    @SerialName("Type") val type: String = ""
)

@Serializable
data class EmbyItem(
    @SerialName("Id") val id: String = "",
    @SerialName("Name") val name: String = "",
    @SerialName("OriginalTitle") val originalTitle: String = "",
    @SerialName("Type") val type: String = "",
    @SerialName("SeriesName") val seriesName: String = "",
    @SerialName("SeriesId") val seriesId: String = "",
    @SerialName("SeasonId") val seasonId: String = "",
    @SerialName("SeasonName") val seasonName: String = "",
    @SerialName("IndexNumber") val indexNumber: Int = 0,
    @SerialName("ParentIndexNumber") val parentIndexNumber: Int = 0,
    @SerialName("ProductionYear") val productionYear: Int = 0,
    @SerialName("PremiereDate") val premiereDate: String = "",
    @SerialName("CommunityRating") val communityRating: Double = 0.0,
    @SerialName("Genres") val genres: List<String> = emptyList(),
    @SerialName("RunTimeTicks") val runTimeTicks: Long = 0L,
    @SerialName("Overview") val overview: String = "",
    @SerialName("CollectionType") val collectionType: String = "",
    @SerialName("RecursiveItemCount") val recursiveItemCount: Int = 0,
    @SerialName("ChildCount") val childCount: Int = 0,
    @SerialName("People") val people: List<PersonRef> = emptyList(),
    @SerialName("ProviderIds") val providerIds: Map<String, String> = emptyMap(),
    @SerialName("UserData") val userData: UserData = UserData(),
    @SerialName("MediaSources") val mediaSources: List<MediaSource> = emptyList()
) {
    fun providerId(key: String): String =
        providerIds.entries.firstOrNull { it.key.equals(key, ignoreCase = true) }?.value?.trim().orEmpty()

    fun imdbId(): String = providerId("Imdb")
    fun tmdbId(): String = providerId("Tmdb")
    fun doubanId(): String = providerId("Douban")
    fun year(): Int {
        if (productionYear > 0) return productionYear
        if (premiereDate.length >= 4) {
            return premiereDate.substring(0, 4).toIntOrNull() ?: 0
        }
        return 0
    }

    fun ratingText(): String = if (communityRating > 0.0) String.format("★%.1f", communityRating) else ""

    fun displayTitle(): String = when (type) {
        "Episode" -> {
            val code = if (parentIndexNumber > 0 || indexNumber > 0) {
                String.format("S%02dE%02d", parentIndexNumber, indexNumber)
            } else ""
            listOf(seriesName, code, name).filter { it.isNotBlank() }.joinToString(" ")
        }
        else -> {
            val y = year()
            if (y > 0 && type == "Movie") "$name ($y)" else name
        }
    }

    fun shortTitle(): String = when (type) {
        "Episode" -> {
            val code = if (parentIndexNumber > 0 || indexNumber > 0) {
                String.format("S%02dE%02d", parentIndexNumber, indexNumber)
            } else ""
            if (seriesName.isNotBlank()) "$seriesName $code".trim() else "$code $name".trim()
        }
        else -> name
    }

    fun progressFraction(): Float {
        if (userData.playedPercentage > 0) {
            return (userData.playedPercentage / 100.0).toFloat().coerceIn(0f, 1f)
        }
        if (runTimeTicks > 0 && userData.playbackPositionTicks > 0) {
            return (userData.playbackPositionTicks.toDouble() / runTimeTicks.toDouble()).toFloat().coerceIn(0f, 1f)
        }
        return 0f
    }

    fun durationMinutes(): Int = if (runTimeTicks > 0) (runTimeTicks / TICKS_PER_SECOND / 60).toInt() else 0

    fun isContainer(): Boolean = type in setOf("Series", "Season", "BoxSet", "CollectionFolder", "Folder")
}

@Serializable
data class ItemsResponse(
    @SerialName("Items") val items: List<EmbyItem> = emptyList(),
    @SerialName("TotalRecordCount") val totalRecordCount: Int = 0
)

@Serializable
data class ItemCountsResponse(
    @SerialName("MovieCount") val movieCount: Int = 0,
    @SerialName("SeriesCount") val seriesCount: Int = 0,
    @SerialName("EpisodeCount") val episodeCount: Int = 0,
    @SerialName("BoxSetCount") val boxSetCount: Int = 0
) {
    fun totalVideoTitles(): Int = movieCount + seriesCount
}

@Serializable
data class PlaybackInfoResponse(
    @SerialName("MediaSources") val mediaSources: List<MediaSource> = emptyList(),
    @SerialName("PlaySessionId") val playSessionId: String = ""
)

@Serializable
data class PlaybackStatePayload(
    @SerialName("ItemId") val itemId: String,
    @SerialName("MediaSourceId") val mediaSourceId: String,
    @SerialName("PlaySessionId") val playSessionId: String,
    @SerialName("PositionTicks") val positionTicks: Long,
    @SerialName("AudioStreamIndex") val audioStreamIndex: Int? = null,
    @SerialName("SubtitleStreamIndex") val subtitleStreamIndex: Int? = null,
    @SerialName("IsPaused") val isPaused: Boolean = false,
    @SerialName("IsMuted") val isMuted: Boolean = false,
    @SerialName("CanSeek") val canSeek: Boolean = true,
    @SerialName("PlayMethod") val playMethod: String = "DirectPlay"
)
