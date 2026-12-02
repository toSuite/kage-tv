package com.tosuite.kagetv

import com.tosuite.kagetv.data.EmbyItem
import com.tosuite.kagetv.data.MediaSource
import com.tosuite.kagetv.data.MediaStream
import com.tosuite.kagetv.data.TICKS_PER_SECOND
import com.tosuite.kagetv.data.UserItemData
import com.tosuite.kagetv.data.YearPreset
import com.tosuite.kagetv.data.buildYearPresets
import com.tosuite.kagetv.data.defaultAudioIndex
import com.tosuite.kagetv.data.defaultSubtitleIndex
import com.tosuite.kagetv.data.filterAndSortWorks
import com.tosuite.kagetv.data.resolveTrackSelection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CoreLogicTest {

    @Test
    fun resolveTrackSelection_handlesEmbeddedExternalAndOffSubtitles() {
        val src = MediaSource(
            id = "src1",
            mediaStreams = listOf(
                MediaStream(index = 0, type = "Video", codec = "hevc"),
                MediaStream(index = 1, type = "Audio", codec = "dts", language = "eng", isDefault = false),
                MediaStream(index = 2, type = "Audio", codec = "ac3", language = "chi", isDefault = true),
                MediaStream(index = 3, type = "Subtitle", codec = "subrip", language = "eng", isExternal = true, isDefault = false),
                MediaStream(index = 4, type = "Subtitle", codec = "pgssub", language = "chi", isExternal = false, isDefault = true),
                MediaStream(index = 5, type = "Subtitle", codec = "ass", language = "jpn", isExternal = false, isDefault = false)
            )
        )

        // Default selection (useSelectedTracks = false)
        assertEquals(1, defaultAudioIndex(src))
        assertEquals(1, defaultSubtitleIndex(src))
        val def = resolveTrackSelection(src, audioIdx = 0, subIdx = 0, useSelectedTracks = false)
        assertEquals(1, def.audioIdx)
        assertEquals(1, def.embeddedAudioOrdinal)
        assertEquals(1, def.subIdx)
        // Embedded sub ordinal skips external sub at index 3, so index 4 is ordinal 0
        assertEquals(0, def.embeddedSubOrdinal)

        // Selecting external subtitle -> embeddedSubOrdinal = -1
        val ext = resolveTrackSelection(src, audioIdx = 0, subIdx = 0, useSelectedTracks = true)
        assertEquals(0, ext.embeddedAudioOrdinal)
        assertEquals(-1, ext.embeddedSubOrdinal)
        assertEquals(true, ext.chosenSub?.isExternal)

        // Selecting second embedded subtitle (subIdx = 2) -> embeddedSubOrdinal = 1
        val emb2 = resolveTrackSelection(src, audioIdx = 1, subIdx = 2, useSelectedTracks = true)
        assertEquals(1, emb2.embeddedSubOrdinal)

        // Selecting Off (subIdx == subs.size) -> embeddedSubOrdinal = -2
        val off = resolveTrackSelection(src, audioIdx = 1, subIdx = 3, useSelectedTracks = true)
        assertEquals(-2, off.embeddedSubOrdinal)
        assertNull(off.chosenSub)
    }

    @Test
    fun filterAndSortWorks_filtersByYearAndGenreAndSortsCorrectly() {
        val works = listOf(
            EmbyItem(id = "1", name = "Beta", productionYear = 2024, communityRating = 7.5, genres = listOf("Drama", "Sci-Fi")),
            EmbyItem(id = "2", name = "Alpha", productionYear = 2018, communityRating = 8.9, genres = listOf("Action")),
            EmbyItem(id = "3", name = "Gamma", productionYear = 2025, communityRating = 8.1, genres = listOf("Drama"))
        )

        val allByYearDesc = filterAndSortWorks(works, sortIdx = 0, sortDesc = true, yearPreset = YearPreset("year_all", 0, 0), genre = "")
        assertEquals(listOf("3", "1", "2"), allByYearDesc.map { it.id })

        val byRatingDesc = filterAndSortWorks(works, sortIdx = 1, sortDesc = true, yearPreset = YearPreset("year_all", 0, 0), genre = "")
        assertEquals(listOf("2", "3", "1"), byRatingDesc.map { it.id })

        val byNameAsc = filterAndSortWorks(works, sortIdx = 2, sortDesc = false, yearPreset = YearPreset("year_all", 0, 0), genre = "")
        assertEquals(listOf("2", "1", "3"), byNameAsc.map { it.id })

        val drama2020s = filterAndSortWorks(works, sortIdx = 0, sortDesc = true, yearPreset = YearPreset("year_2020s", 2020, 2026), genre = "drama")
        assertEquals(listOf("3", "1"), drama2020s.map { it.id })
    }

    @Test
    fun buildYearPresets_computesDynamicRanges() {
        val presets2028 = buildYearPresets(2028)
        val recent = presets2028.first { it.labelKey == "year_recent3" }
        val twenties = presets2028.first { it.labelKey == "year_2020s" }
        assertEquals(2026, recent.minYear)
        assertEquals(2028, recent.maxYear)
        assertEquals(2020, twenties.minYear)
        assertEquals(2028, twenties.maxYear)
    }

    @Test
    fun embyItemHelpers_computeMetadataAccurately() {
        val item = EmbyItem(
            id = "m1",
            name = "Inception",
            type = "Movie",
            productionYear = 2010,
            communityRating = 8.8,
            runTimeTicks = 148L * 60L * TICKS_PER_SECOND,
            userData = UserItemData(playbackPositionTicks = 74L * 60L * TICKS_PER_SECOND)
        )
        assertEquals(2010, item.year())
        assertEquals(148, item.durationMinutes())
        assertEquals(0.5f, item.progressFraction(), 0.001f)
        assertEquals("★ 8.8", item.ratingText())
        assertEquals("Inception (2010)", item.displayTitle())
    }
}
