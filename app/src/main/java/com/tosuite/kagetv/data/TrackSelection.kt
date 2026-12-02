package com.tosuite.kagetv.data

data class ResolvedTracks(
    val audioIdx: Int,
    val subIdx: Int,
    val chosenAudio: MediaStream?,
    val chosenSub: MediaStream?,
    val embeddedAudioOrdinal: Int, // >= 0 selects Nth embedded audio track, -1 = default/none
    val embeddedSubOrdinal: Int    // >= 0 selects Nth embedded subtitle, -2 = explicitly off, -1 = default/external
)

fun defaultAudioIndex(source: MediaSource): Int {
    val audios = source.audioStreams()
    return audios.indexOfFirst { it.isDefault }.let { if (it >= 0) it else 0 }
}

fun defaultSubtitleIndex(source: MediaSource): Int {
    val subs = source.subtitleStreams()
    return if (subs.isEmpty()) 0 else subs.indexOfFirst { it.isDefault }.let { if (it >= 0) it else 0 }
}

fun resolveTrackSelection(
    source: MediaSource,
    audioIdx: Int,
    subIdx: Int,
    useSelectedTracks: Boolean = true
): ResolvedTracks {
    val audios = source.audioStreams()
    val subs = source.subtitleStreams()

    val chosenAudioIdx = if (useSelectedTracks && audios.isNotEmpty()) {
        audioIdx.coerceIn(0, audios.lastIndex)
    } else {
        defaultAudioIndex(source)
    }
    val chosenSubIdx = if (useSelectedTracks) {
        subIdx.coerceIn(0, subs.size)
    } else {
        defaultSubtitleIndex(source)
    }

    val chosenAudio = audios.getOrNull(chosenAudioIdx)
    val embeddedAudioOrdinal = if (chosenAudio != null && !chosenAudio.isExternal) {
        audios.filter { !it.isExternal }.indexOfFirst { it.index == chosenAudio.index }
    } else -1

    val chosenSub = if (chosenSubIdx in subs.indices) subs[chosenSubIdx] else null
    val subExplicitlyOff = subs.isNotEmpty() && chosenSubIdx >= subs.size
    val embeddedSubOrdinal = when {
        subExplicitlyOff -> -2
        chosenSub != null && !chosenSub.isExternal ->
            subs.filter { !it.isExternal }.indexOfFirst { it.index == chosenSub.index }
        else -> -1
    }

    return ResolvedTracks(
        audioIdx = chosenAudioIdx,
        subIdx = chosenSubIdx,
        chosenAudio = chosenAudio,
        chosenSub = chosenSub,
        embeddedAudioOrdinal = embeddedAudioOrdinal,
        embeddedSubOrdinal = embeddedSubOrdinal
    )
}

fun formatSourceChipLabel(sources: List<MediaSource>, sourceIdx: Int, suffix: String = ""): String {
    if (sources.isEmpty()) return "${I18n.t("lbl_source")} 0/0"
    val idx = sourceIdx.coerceIn(0, sources.lastIndex)
    return "${I18n.t("lbl_source")} ${idx + 1}/${sources.size}: ${sources[idx].displayLabel()}$suffix"
}

fun formatAudioChipLabel(source: MediaSource, audioIdx: Int, suffix: String = ""): String {
    val audios = source.audioStreams()
    if (audios.isEmpty()) {
        return "${I18n.t("lbl_audio")} 0/0: ${I18n.t("none_track")}"
    }
    val idx = audioIdx.coerceIn(0, audios.lastIndex)
    return "${I18n.t("lbl_audio")} ${idx + 1}/${audios.size}: ${audios[idx].label(I18n.t("tag_external"))}$suffix"
}

fun formatSubtitleChipLabel(source: MediaSource, subIdx: Int, suffix: String = ""): String {
    val subs = source.subtitleStreams()
    return when {
        subs.isEmpty() -> "${I18n.t("lbl_subtitle")} 0/0: ${I18n.t("sub_off")}"
        subIdx in subs.indices ->
            "${I18n.t("lbl_subtitle")} ${subIdx + 1}/${subs.size}: ${subs[subIdx].label(I18n.t("tag_external"))}$suffix"
        else -> "${I18n.t("lbl_subtitle")} 0/${subs.size}: ${I18n.t("sub_off")}$suffix"
    }
}

fun filterAndSortWorks(
    works: List<EmbyItem>,
    sortIdx: Int,
    sortDesc: Boolean,
    yearPreset: YearPreset,
    genre: String
): List<EmbyItem> {
    val base = works.filter { item ->
        val y = item.year()
        val matchYear = (yearPreset.minYear == 0 || y >= yearPreset.minYear) &&
            (yearPreset.maxYear == 0 || (y in 1..yearPreset.maxYear))
        val matchGenre = genre.isBlank() || item.genres.any { it.equals(genre, ignoreCase = true) }
        matchYear && matchGenre
    }
    return when (sortIdx) {
        0 -> if (sortDesc) base.sortedWith(compareByDescending<EmbyItem> { it.year() }.thenBy { it.name })
        else base.sortedWith(compareBy<EmbyItem> { it.year() }.thenBy { it.name })
        1 -> if (sortDesc) base.sortedWith(compareByDescending<EmbyItem> { it.communityRating }.thenBy { it.name })
        else base.sortedWith(compareBy<EmbyItem> { it.communityRating }.thenBy { it.name })
        else -> if (sortDesc) base.sortedByDescending { it.name.lowercase() }
        else base.sortedBy { it.name.lowercase() }
    }
}
