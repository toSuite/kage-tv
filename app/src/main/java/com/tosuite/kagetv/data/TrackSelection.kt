package com.tosuite.kagetv.data

import kotlinx.serialization.Serializable

@Serializable
data class PlaybackTrackPref(
    val mediaSourceId: String = "",
    val sourceIdx: Int = 0,
    val sourceQualityTag: String = "",
    val audioStreamIndex: Int? = null,
    val audioIdx: Int = 0,
    val audioLang: String = "",
    val audioTitle: String = "",
    val subStreamIndex: Int? = null,
    val subIdx: Int = 0,
    val subLang: String = "",
    val subTitle: String = "",
    val subOff: Boolean = false,
    val updatedAtMs: Long = 0L
)

data class MatchedTrackIndices(
    val sourceIdx: Int,
    val audioIdx: Int,
    val subIdx: Int
)

data class ResolvedTracks(
    val audioIdx: Int,
    val subIdx: Int,
    val chosenAudio: MediaStream?,
    val chosenSub: MediaStream?,
    val embeddedAudioOrdinal: Int, // >= 0 selects Nth embedded audio track, -1 = default/none
    val embeddedSubOrdinal: Int    // >= 0 selects Nth embedded subtitle, -2 = explicitly off, -1 = default/external
)

fun sourceQualitySignature(source: MediaSource): String {
    val video = source.mediaStreams.firstOrNull { it.type == "Video" } ?: return ""
    val res = when {
        video.height >= 2000 || video.width >= 3800 -> "4K"
        video.height >= 1000 || video.width >= 1900 -> "1080p"
        video.height >= 700 -> "720p"
        else -> ""
    }
    return listOf(res, video.codec.lowercase()).filter { it.isNotBlank() }.joinToString("|")
}

fun buildTrackPref(
    sources: List<MediaSource>,
    sourceIdx: Int,
    audioIdx: Int,
    subIdx: Int
): PlaybackTrackPref {
    val safeSrcIdx = sourceIdx.coerceIn(0, (sources.size - 1).coerceAtLeast(0))
    val src = sources.getOrNull(safeSrcIdx) ?: return PlaybackTrackPref()
    val audios = src.audioStreams()
    val subs = src.subtitleStreams()
    val chosenAudio = audios.getOrNull(audioIdx)
    val subOff = subs.isNotEmpty() && subIdx >= subs.size
    val chosenSub = if (!subOff && subIdx in subs.indices) subs[subIdx] else null
    return PlaybackTrackPref(
        mediaSourceId = src.id,
        sourceIdx = safeSrcIdx,
        sourceQualityTag = sourceQualitySignature(src),
        audioStreamIndex = chosenAudio?.index,
        audioIdx = audioIdx.coerceIn(0, (audios.size - 1).coerceAtLeast(0)),
        audioLang = chosenAudio?.language.orEmpty().lowercase(),
        audioTitle = (chosenAudio?.displayTitle?.ifBlank { chosenAudio.title }).orEmpty().lowercase(),
        subStreamIndex = if (subOff) -2 else chosenSub?.index,
        subIdx = subIdx.coerceIn(0, subs.size),
        subLang = chosenSub?.language.orEmpty().lowercase(),
        subTitle = (chosenSub?.displayTitle?.ifBlank { chosenSub.title }).orEmpty().lowercase(),
        subOff = subOff,
        updatedAtMs = System.currentTimeMillis()
    )
}

private fun scoreAudioForLanguage(stream: MediaStream, preferredLang: String): Int {
    val lang = stream.language.lowercase()
    val text = "${stream.displayTitle} ${stream.title} $lang".lowercase()
    val base = when (preferredLang) {
        "zh" -> when {
            listOf("国语", "國語", "普通话", "普通話", "mandarin", "cmn", "zh-cn", "zh-hans").any { text.contains(it) } -> 300
            lang in setOf("chi", "zho", "zh") || listOf("中文", "chinese", "汉语", "華語").any { text.contains(it) } -> {
                if (listOf("粤", "粵", "cantonese", "yue").any { text.contains(it) }) 180 else 250
            }
            listOf("粤", "粵", "cantonese", "yue").any { text.contains(it) } -> 180
            else -> 0
        }
        "zh-TW" -> when {
            listOf("國語", "国语", "台灣", "台湾", "mandarin", "cmn", "zh-tw", "zh-hant").any { text.contains(it) } -> 300
            listOf("粵", "粤", "cantonese", "yue", "zh-hk").any { text.contains(it) } -> 240
            lang in setOf("chi", "zho", "zh") || listOf("中文", "chinese", "華語", "汉语").any { text.contains(it) } -> 220
            else -> 0
        }
        "ja" -> if (lang in setOf("jpn", "ja") || listOf("japanese", "日本", "日语", "日語").any { text.contains(it) }) 260 else 0
        "es" -> if (lang in setOf("spa", "es") || listOf("spanish", "español", "espanol", "castellano", "latino").any { text.contains(it) }) 260 else 0
        "de" -> if (lang in setOf("deu", "ger", "de") || listOf("german", "deutsch").any { text.contains(it) }) 260 else 0
        else -> if (lang in setOf("eng", "en") || text.contains("english")) 250 else 0
    }
    if (base == 0) return 0
    return base + (if (stream.isDefault) 10 else 0)
}

private fun scoreSubtitleForLanguage(stream: MediaStream, preferredLang: String): Int {
    val lang = stream.language.lowercase()
    val text = "${stream.displayTitle} ${stream.title} $lang".lowercase()
    val base = when (preferredLang) {
        "zh" -> when {
            listOf("简体", "简中", "简日", "简英", "简繁", "chs", "zh-cn", "zh-hans", "simplified", "gb").any { text.contains(it) } -> 300
            listOf("繁体", "繁體", "繁中", "繁日", "繁英", "cht", "zh-tw", "zh-hk", "zh-hant", "traditional", "big5", "粤", "粵").any { text.contains(it) } -> 180
            lang in setOf("chi", "zho", "zh", "cmn") || listOf("中文", "chinese", "双语", "雙語").any { text.contains(it) } -> 240
            else -> 0
        }
        "zh-TW" -> when {
            listOf("繁體", "繁体", "繁中", "繁日", "繁英", "cht", "zh-tw", "zh-hk", "zh-hant", "traditional", "big5").any { text.contains(it) } -> 300
            listOf("简体", "简中", "chs", "zh-cn", "zh-hans", "simplified").any { text.contains(it) } -> 180
            lang in setOf("chi", "zho", "zh", "cmn") || listOf("中文", "chinese", "雙語", "双语").any { text.contains(it) } -> 240
            else -> 0
        }
        "ja" -> if (lang in setOf("jpn", "ja") || listOf("japanese", "日本", "日文", "日语", "日語").any { text.contains(it) }) 260 else 0
        "es" -> if (lang in setOf("spa", "es") || listOf("spanish", "español", "espanol", "castellano", "latino").any { text.contains(it) }) 260 else 0
        "de" -> if (lang in setOf("deu", "ger", "de") || listOf("german", "deutsch").any { text.contains(it) }) 260 else 0
        else -> when {
            lang in setOf("eng", "en") || text.contains("english") -> {
                if (listOf("sdh", "cc", "forced").any { text.contains(it) }) 200 else 250
            }
            else -> 0
        }
    }
    if (base == 0) return 0
    return base + (if (stream.isDefault) 10 else 0)
}

fun defaultAudioIndex(source: MediaSource, preferredLang: String = I18n.currentLang()): Int {
    val audios = source.audioStreams()
    if (audios.isEmpty()) return 0
    val bestIdx = audios.indices
        .map { idx -> idx to scoreAudioForLanguage(audios[idx], preferredLang) }
        .filter { it.second > 0 }
        .maxByOrNull { it.second }
        ?.first
    if (bestIdx != null) return bestIdx

    source.defaultAudioStreamIndex?.let { defStreamIdx ->
        val matched = audios.indexOfFirst { it.index == defStreamIdx }
        if (matched >= 0) return matched
    }
    return audios.indexOfFirst { it.isDefault }.let { if (it >= 0) it else 0 }
}

fun defaultSubtitleIndex(source: MediaSource, preferredLang: String = I18n.currentLang()): Int {
    val subs = source.subtitleStreams()
    if (subs.isEmpty()) return 0
    val bestIdx = subs.indices
        .map { idx -> idx to scoreSubtitleForLanguage(subs[idx], preferredLang) }
        .filter { it.second > 0 }
        .maxByOrNull { it.second }
        ?.first
    if (bestIdx != null) return bestIdx

    source.defaultSubtitleStreamIndex?.let { defStreamIdx ->
        if (defStreamIdx < 0) return subs.size // server recommends subtitles off
        val matched = subs.indexOfFirst { it.index == defStreamIdx }
        if (matched >= 0) return matched
    }
    return subs.indexOfFirst { it.isDefault }.let { if (it >= 0) it else 0 }
}

/**
 * Matches a saved or sticky [PlaybackTrackPref] onto a list of [MediaSource]s.
 * Exact ID/stream-index match is preferred (same item); language/title/quality/ordinal
 * fallback is used when following across different episodes of a Series.
 */
fun applyTrackPref(sources: List<MediaSource>, pref: PlaybackTrackPref?): MatchedTrackIndices {
    if (sources.isEmpty()) return MatchedTrackIndices(0, 0, 0)
    if (pref == null) {
        val first = sources.first()
        return MatchedTrackIndices(0, defaultAudioIndex(first), defaultSubtitleIndex(first))
    }

    // 1. Match MediaSource
    val exactSrcIdx = if (pref.mediaSourceId.isNotBlank()) {
        sources.indexOfFirst { it.id == pref.mediaSourceId }
    } else -1
    val sameSource = exactSrcIdx >= 0
    val matchedSrcIdx = when {
        sameSource -> exactSrcIdx
        pref.sourceQualityTag.isNotBlank() -> {
            sources.indexOfFirst { sourceQualitySignature(it) == pref.sourceQualityTag }
                .takeIf { it >= 0 }
                ?: pref.sourceIdx.coerceIn(0, sources.lastIndex)
        }
        else -> pref.sourceIdx.coerceIn(0, sources.lastIndex)
    }

    val src = sources[matchedSrcIdx]
    val audios = src.audioStreams()
    val subs = src.subtitleStreams()

    // 2. Match Audio stream
    val matchedAudioIdx = if (audios.isEmpty()) {
        0
    } else {
        val exact = if (sameSource && pref.audioStreamIndex != null) {
            audios.indexOfFirst { it.index == pref.audioStreamIndex }
        } else -1
        when {
            exact >= 0 -> exact
            pref.audioLang.isNotBlank() && pref.audioTitle.isNotBlank() -> {
                audios.indexOfFirst {
                    it.language.equals(pref.audioLang, ignoreCase = true) &&
                        it.displayTitle.ifBlank { it.title }.equals(pref.audioTitle, ignoreCase = true)
                }.takeIf { it >= 0 }
                    ?: audios.indexOfFirst { it.language.equals(pref.audioLang, ignoreCase = true) }
                        .takeIf { it >= 0 }
                    ?: pref.audioIdx.takeIf { it in audios.indices }
                    ?: defaultAudioIndex(src)
            }
            pref.audioLang.isNotBlank() -> {
                audios.indexOfFirst { it.language.equals(pref.audioLang, ignoreCase = true) }
                    .takeIf { it >= 0 }
                    ?: pref.audioIdx.takeIf { it in audios.indices }
                    ?: defaultAudioIndex(src)
            }
            pref.audioTitle.isNotBlank() -> {
                audios.indexOfFirst { it.displayTitle.ifBlank { it.title }.equals(pref.audioTitle, ignoreCase = true) }
                    .takeIf { it >= 0 }
                    ?: pref.audioIdx.takeIf { it in audios.indices }
                    ?: defaultAudioIndex(src)
            }
            pref.audioIdx in audios.indices -> pref.audioIdx
            else -> defaultAudioIndex(src)
        }
    }

    // 3. Match Subtitle stream
    val matchedSubIdx = when {
        subs.isEmpty() -> 0
        pref.subOff || pref.subStreamIndex == -2 -> subs.size
        else -> {
            val exact = if (sameSource && pref.subStreamIndex != null && pref.subStreamIndex >= 0) {
                subs.indexOfFirst { it.index == pref.subStreamIndex }
            } else -1
            when {
                exact >= 0 -> exact
                pref.subLang.isNotBlank() && pref.subTitle.isNotBlank() -> {
                    subs.indexOfFirst {
                        it.language.equals(pref.subLang, ignoreCase = true) &&
                            it.displayTitle.ifBlank { it.title }.equals(pref.subTitle, ignoreCase = true)
                    }.takeIf { it >= 0 }
                        ?: subs.indexOfFirst { it.language.equals(pref.subLang, ignoreCase = true) }
                            .takeIf { it >= 0 }
                        ?: pref.subIdx.takeIf { it in subs.indices }
                        ?: defaultSubtitleIndex(src)
                }
                pref.subLang.isNotBlank() -> {
                    subs.indexOfFirst { it.language.equals(pref.subLang, ignoreCase = true) }
                        .takeIf { it >= 0 }
                        ?: pref.subIdx.takeIf { it in subs.indices }
                        ?: defaultSubtitleIndex(src)
                }
                pref.subTitle.isNotBlank() -> {
                    subs.indexOfFirst { it.displayTitle.ifBlank { it.title }.equals(pref.subTitle, ignoreCase = true) }
                        .takeIf { it >= 0 }
                        ?: pref.subIdx.takeIf { it in subs.indices }
                        ?: defaultSubtitleIndex(src)
                }
                pref.subIdx in subs.indices -> pref.subIdx
                else -> defaultSubtitleIndex(src)
            }
        }
    }

    return MatchedTrackIndices(matchedSrcIdx, matchedAudioIdx, matchedSubIdx)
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

fun formatResumeTime(posSec: Long): String {
    val safe = posSec.coerceAtLeast(0L)
    val h = safe / 3600L
    val m = (safe % 3600L) / 60L
    val s = safe % 60L
    return if (h > 0L) {
        String.format("%02d:%02d:%02d", h, m, s)
    } else {
        String.format("%02d:%02d", m, s)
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
