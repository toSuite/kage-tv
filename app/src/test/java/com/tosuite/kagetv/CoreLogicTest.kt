package com.tosuite.kagetv

import com.tosuite.kagetv.data.EmbyItem
import com.tosuite.kagetv.data.I18n
import com.tosuite.kagetv.data.ItemCountsResponse
import com.tosuite.kagetv.data.MediaSource
import com.tosuite.kagetv.data.MediaStream
import com.tosuite.kagetv.data.PersonRef
import com.tosuite.kagetv.data.TICKS_PER_SECOND
import com.tosuite.kagetv.data.UserData
import com.tosuite.kagetv.data.YearPreset
import com.tosuite.kagetv.data.applyTrackPref
import com.tosuite.kagetv.data.buildTrackPref
import com.tosuite.kagetv.data.buildYearPresets
import com.tosuite.kagetv.data.defaultAudioIndex
import com.tosuite.kagetv.data.defaultSubtitleIndex
import com.tosuite.kagetv.data.filterAndSortWorks
import com.tosuite.kagetv.data.formatResumeTime
import com.tosuite.kagetv.data.resolveTrackSelection
import com.tosuite.kagetv.data.upsertSearchEntry
import com.tosuite.kagetv.ui.GridDirection
import com.tosuite.kagetv.ui.Screen
import com.tosuite.kagetv.ui.buildBreadcrumbSegments
import com.tosuite.kagetv.ui.computeGridNextIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CoreLogicTest {

    @Test
    fun resolveTrackSelection_handlesEmbeddedExternalAndOffSubtitles() {
        I18n.init("zh")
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
            userData = UserData(playbackPositionTicks = 74L * 60L * TICKS_PER_SECOND)
        )
        assertEquals(2010, item.year())
        assertEquals(148, item.durationMinutes())
        assertEquals(0.5f, item.progressFraction(), 0.001f)
        assertEquals("★8.8", item.ratingText())
        assertEquals("Inception (2010)", item.displayTitle())
    }

    @Test
    fun applyTrackPref_matchesExactAndCrossEpisodePreferences() {
        val ep1Sources = listOf(
            MediaSource(
                id = "ep1_1080p",
                mediaStreams = listOf(
                    MediaStream(index = 0, type = "Video", codec = "h264", width = 1920, height = 1080),
                    MediaStream(index = 1, type = "Audio", codec = "aac", language = "eng", isDefault = true),
                    MediaStream(index = 2, type = "Subtitle", codec = "srt", language = "eng")
                )
            ),
            MediaSource(
                id = "ep1_4k",
                mediaStreams = listOf(
                    MediaStream(index = 0, type = "Video", codec = "hevc", width = 3840, height = 2160),
                    MediaStream(index = 1, type = "Audio", codec = "ac3", language = "eng", isDefault = true),
                    MediaStream(index = 2, type = "Audio", codec = "dts", language = "jpn", displayTitle = "Japanese DTS"),
                    MediaStream(index = 3, type = "Subtitle", codec = "ass", language = "chi", displayTitle = "Simplified"),
                    MediaStream(index = 4, type = "Subtitle", codec = "ass", language = "chi", displayTitle = "Traditional")
                )
            )
        )

        // User picks 4K source (idx 1), Japanese audio (idx 1), Traditional Chinese sub (idx 1)
        val pref = buildTrackPref(ep1Sources, sourceIdx = 1, audioIdx = 1, subIdx = 1)

        // 1. Exact match when reopening ep1
        val reopenEp1 = applyTrackPref(ep1Sources, pref)
        assertEquals(1, reopenEp1.sourceIdx)
        assertEquals(1, reopenEp1.audioIdx)
        assertEquals(1, reopenEp1.subIdx)

        // 2. Cross-episode follow onto ep2 where stream order & IDs differ
        val ep2Sources = listOf(
            MediaSource(
                id = "ep2_4k",
                mediaStreams = listOf(
                    MediaStream(index = 0, type = "Video", codec = "hevc", width = 3840, height = 2160),
                    MediaStream(index = 1, type = "Audio", codec = "dts", language = "jpn", displayTitle = "Japanese DTS"),
                    MediaStream(index = 2, type = "Audio", codec = "ac3", language = "eng"),
                    MediaStream(index = 3, type = "Subtitle", codec = "ass", language = "chi", displayTitle = "Traditional"),
                    MediaStream(index = 4, type = "Subtitle", codec = "ass", language = "chi", displayTitle = "Simplified")
                )
            ),
            MediaSource(
                id = "ep2_1080p",
                mediaStreams = listOf(
                    MediaStream(index = 0, type = "Video", codec = "h264", width = 1920, height = 1080)
                )
            )
        )
        val followEp2 = applyTrackPref(ep2Sources, pref)
        assertEquals(0, followEp2.sourceIdx) // Matched 4K HEVC even though it's at index 0
        assertEquals(0, followEp2.audioIdx)  // Matched Japanese DTS at index 0
        assertEquals(0, followEp2.subIdx)    // Matched Traditional Chinese at index 0

        // 3. Explicit Subtitle Off persists across episodes
        val prefOff = buildTrackPref(ep1Sources, sourceIdx = 1, audioIdx = 1, subIdx = 2)
        val followOff = applyTrackPref(ep2Sources, prefOff)
        assertEquals(2, followOff.subIdx) // subs.size == 2 -> Off
    }

    @Test
    fun formatResumeTime_formatsOptionalHoursAndTwoDigitParts() {
        assertEquals("00:05", formatResumeTime(5L))
        assertEquals("42:05", formatResumeTime(42L * 60L + 5L))
        assertEquals("01:02:03", formatResumeTime(3600L + 2L * 60L + 3L))
    }

    @Test
    fun buildBreadcrumbSegments_handlesAllPathsAndEdgeCases() {
        I18n.init("en")
        val lib = EmbyItem(id = "lib1", name = "Movies")
        val movie = EmbyItem(id = "m1", name = "Inception", type = "Movie")
        val ep = EmbyItem(id = "e1", name = "Pilot", type = "Episode", seriesName = "Patlabor")
        val person = PersonRef(id = "p1", name = "Christopher Nolan")
        val movie2 = EmbyItem(id = "m2", name = "Interstellar", type = "Movie")

        // Home & unauthenticated Login -> empty
        assertEquals(emptyList<String>(), buildBreadcrumbSegments("NAS", listOf(Screen.Home)))
        assertEquals(emptyList<String>(), buildBreadcrumbSegments("", listOf(Screen.Login())))

        // 2-level Library
        assertEquals(listOf("NAS", "Movies"), buildBreadcrumbSegments("NAS", listOf(Screen.Home, Screen.Library(lib))))

        // Home -> Detail (Continue Watching virtual level + Episode unified to Series name)
        assertEquals(
            listOf("NAS", "Continue Watching", "Patlabor"),
            buildBreadcrumbSegments("NAS", listOf(Screen.Home, Screen.Detail(ep)))
        )

        // Standard 3-level Library -> Detail
        assertEquals(
            listOf("NAS", "Movies", "Inception"),
            buildBreadcrumbSegments("NAS", listOf(Screen.Home, Screen.Library(lib), Screen.Detail(movie)))
        )

        // Deeply nested Detail -> Person -> Detail collapses to Server › … › Parent › Current
        assertEquals(
            listOf("NAS", "…", "Christopher Nolan", "Interstellar"),
            buildBreadcrumbSegments(
                "NAS",
                listOf(
                    Screen.Home,
                    Screen.Library(lib),
                    Screen.Detail(movie),
                    Screen.PersonWorks(person),
                    Screen.Detail(movie2)
                )
            )
        )

        // ItemCountsResponse totalVideoTitles sums MovieCount + SeriesCount
        assertEquals(965, ItemCountsResponse(movieCount = 820, seriesCount = 145, episodeCount = 4310).totalVideoTitles())
    }

    @Test
    fun upsertSearchEntry_deduplicatesMovesToTopAndCapsAtMax() {
        var list = upsertSearchEntry(emptyList(), "Nolan", listOf(EmbyItem(id = "1", name = "Inception")), maxEntries = 3)
        list = upsertSearchEntry(list, "Matrix", listOf(EmbyItem(id = "2", name = "The Matrix")), maxEntries = 3)
        list = upsertSearchEntry(list, "Ghibli", listOf(EmbyItem(id = "3", name = "Spirited Away")), maxEntries = 3)
        assertEquals(listOf("Ghibli", "Matrix", "Nolan"), list.map { it.query })

        // Re-searching "nolan" (case-insensitive) moves it to top without duplicating
        list = upsertSearchEntry(list, "nolan", listOf(EmbyItem(id = "1", name = "Inception"), EmbyItem(id = "4", name = "Tenet")), maxEntries = 3)
        assertEquals(listOf("nolan", "Ghibli", "Matrix"), list.map { it.query })
        assertEquals(2, list.first().items.size)

        // Adding a 4th distinct query evicts the oldest ("Matrix")
        list = upsertSearchEntry(list, "Patlabor", listOf(EmbyItem(id = "5", name = "Patlabor")), maxEntries = 3)
        assertEquals(listOf("Patlabor", "nolan", "Ghibli"), list.map { it.query })
    }

    @Test
    fun computeGridNextIndex_navigatesColumnsAndWrapsRows() {
        // 14 items in 6 columns: Row 0 [0..5], Row 1 [6..11], Row 2 [12..13]
        assertEquals(8, computeGridNextIndex(2, 14, 6, GridDirection.DOWN))
        assertEquals(2, computeGridNextIndex(8, 14, 6, GridDirection.UP))
        // Row 0 UP -> null (return to filter bar)
        assertNull(computeGridNextIndex(3, 14, 6, GridDirection.UP))
        // Row 1 col 4 (idx 10) DOWN onto partial Row 2 -> clamps to last item (13)
        assertEquals(13, computeGridNextIndex(10, 14, 6, GridDirection.DOWN))
        // Row 2 DOWN -> null
        assertNull(computeGridNextIndex(12, 14, 6, GridDirection.DOWN))
        // Left on first column (idx 6) wraps to previous row last item (5)
        assertEquals(5, computeGridNextIndex(6, 14, 6, GridDirection.LEFT))
        assertNull(computeGridNextIndex(0, 14, 6, GridDirection.LEFT))
        // Right on last column (idx 5) wraps to next row first item (6)
        assertEquals(6, computeGridNextIndex(5, 14, 6, GridDirection.RIGHT))
        // Right on non-edge column -> null (handled natively)
        assertNull(computeGridNextIndex(4, 14, 6, GridDirection.RIGHT))
    }

    @Test
    fun defaultTrackSelection_matchesDisplayLanguageSmartly() {
        val animeSrc = MediaSource(
            id = "anime1",
            mediaStreams = listOf(
                MediaStream(index = 0, type = "Audio", codec = "aac", language = "jpn", isDefault = true),
                MediaStream(index = 1, type = "Subtitle", codec = "ass", language = "eng", displayTitle = "English", isDefault = true),
                MediaStream(index = 2, type = "Subtitle", codec = "ass", language = "chi", displayTitle = "繁体中文"),
                MediaStream(index = 3, type = "Subtitle", codec = "ass", language = "chi", displayTitle = "简体中文")
            )
        )
        // Chinese UI: keeps Japanese default audio (no zh audio), picks Simplified Chinese sub over Traditional & English
        assertEquals(0, defaultAudioIndex(animeSrc, "zh"))
        assertEquals(2, defaultSubtitleIndex(animeSrc, "zh"))
        // Traditional Chinese UI: picks Traditional Chinese sub
        assertEquals(1, defaultSubtitleIndex(animeSrc, "zh-TW"))
        // English UI: picks English sub
        assertEquals(0, defaultSubtitleIndex(animeSrc, "en"))
        // Japanese UI: matches Japanese audio
        assertEquals(0, defaultAudioIndex(animeSrc, "ja"))

        val bilingualMovie = MediaSource(
            id = "movie1",
            mediaStreams = listOf(
                MediaStream(index = 0, type = "Audio", codec = "ac3", language = "eng", displayTitle = "English", isDefault = true),
                MediaStream(index = 1, type = "Audio", codec = "ac3", language = "chi", displayTitle = "粤语"),
                MediaStream(index = 2, type = "Audio", codec = "ac3", language = "chi", displayTitle = "国语")
            )
        )
        assertEquals(2, defaultAudioIndex(bilingualMovie, "zh")) // Prefers Mandarin over Cantonese & English
        assertEquals(0, defaultAudioIndex(bilingualMovie, "en")) // Prefers English
    }
}
