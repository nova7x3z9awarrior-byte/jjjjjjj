package com.nexaplay.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PlaybackLogicUnitTest {

    @Test
    fun seekCoordinator_dispatchesImmediateSeekAndSuppressesReleaseDuplicate() {
        val coord = SeekCoordinator()
        val first = coord.requestSeek(300_000L, 600_000L, 1_000L, false)
        assertTrue(first.dispatchNow)
        assertEquals(300_000L, first.targetMs)
        assertEquals(0L, first.scheduleFlushDelayMs)

        // Single tap on SeekBar emits onStopTrackingTouch milliseconds later with same progress
        val release = coord.requestSeek(300_000L, 600_000L, 1_015L, true)
        assertFalse(release.dispatchNow)
        assertEquals(0L, release.scheduleFlushDelayMs)
    }

    @Test
    fun seekCoordinator_coalescesRapidRepeatedSeeksWithoutFlooding() {
        val coord = SeekCoordinator()
        val s1 = coord.requestSeek(300_000L, 600_000L, 1_000L, false)
        assertTrue(s1.dispatchNow)
        assertEquals(300_000L, s1.targetMs)

        val s2 = coord.requestSeek(210_000L, 600_000L, 1_030L, false)
        assertFalse(s2.dispatchNow)
        assertTrue(s2.scheduleFlushDelayMs > 0L)

        val s3 = coord.requestSeek(120_000L, 600_000L, 1_060L, true)
        assertFalse(s3.dispatchNow)
        assertEquals(0L, s3.scheduleFlushDelayMs)

        val flushed = coord.popPendingFlush(1_120L)
        assertTrue(flushed.dispatchNow)
        assertEquals(120_000L, flushed.targetMs)
    }

    @Test
    fun seekCoordinator_filtersStaleTimeChangedUntilDecoderConverges() {
        val coord = SeekCoordinator()
        coord.requestSeek(300_000L, 600_000L, 2_000L, false)

        assertTrue(coord.shouldIgnoreTimeChanged(120_000L, 2_120L))
        assertEquals(300_000L, coord.getAnchorTime(120_000L, 2_120L))

        assertFalse(coord.shouldIgnoreTimeChanged(300_400L, 2_180L))
        assertFalse(coord.shouldIgnoreTimeChanged(300_650L, 2_430L))
    }

    @Test
    fun resumeResolver_usesPerFolderHistoryInsideFolderAndGlobalAtHome() {
        val a1 = VideoItem().apply { path = "/storage/A/a1.mp4"; title = "a1"; folderName = "FolderA" }
        val a2 = VideoItem().apply { path = "/storage/A/a2.mp4"; title = "a2"; folderName = "FolderA" }
        val b1 = VideoItem().apply { path = "/storage/B/b1.mp4"; title = "b1"; folderName = "FolderB" }
        val c1 = VideoItem().apply { path = "/storage/C/c1.mp4"; title = "c1"; folderName = "FolderC" }

        val folderA = FolderItem("FolderA").apply { videos.addAll(listOf(a1, a2)) }
        val folderB = FolderItem("FolderB").apply { videos.addAll(listOf(b1)) }
        val folderC = FolderItem("FolderC").apply { videos.addAll(listOf(c1)) }
        val allVideos = listOf(a1, a2, b1, c1)
        val globalHistory = arrayOf(b1.path, a2.path)

        assertEquals(a2.path, PrefsManager.resolveResumeTarget(folderA, a2.path, globalHistory, allVideos)?.path)
        assertEquals(a2.path, PrefsManager.resolveResumeTarget(folderA, null, globalHistory, allVideos)?.path)
        assertEquals(b1.path, PrefsManager.resolveResumeTarget(folderB, b1.path, globalHistory, allVideos)?.path)
        assertNull(PrefsManager.resolveResumeTarget(folderC, null, globalHistory, allVideos))
        assertEquals(b1.path, PrefsManager.resolveResumeTarget(null, null, globalHistory, allVideos)?.path)
    }

    @Test
    fun decoderPolicy_picksHardwareFor1080pHevc10BitAndX264AndSwOnlyForTinySdClipsOrFilters() {
        val hevc1080 = MediaProbeHelper.ProbeInfo().apply {
            hasVideo = true
            width = 1920
            height = 1080
            videoMime = "video/hevc"
            videoProfile = android.media.MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10
        }
        assertEquals(
            MediaProbeHelper.DECODER_HW,
            MediaProbeHelper.resolveAutoDecoderDecision(MediaProbeHelper.DECODER_AUTO, hevc1080, 120_000L, false)
        )
        // Even a short 5s 1080p x265 HEVC clip stays on HW
        assertEquals(
            MediaProbeHelper.DECODER_HW,
            MediaProbeHelper.resolveAutoDecoderDecision(MediaProbeHelper.DECODER_AUTO, hevc1080, 5_000L, false)
        )

        val x264_1080 = MediaProbeHelper.ProbeInfo().apply {
            hasVideo = true
            width = 1920
            height = 1080
            videoMime = "video/avc"
        }
        assertEquals(
            MediaProbeHelper.DECODER_HW,
            MediaProbeHelper.resolveAutoDecoderDecision(MediaProbeHelper.DECODER_AUTO, x264_1080, 5_000L, false)
        )

        // Short SD non-HEVC clip uses SW to guarantee instant video frame display
        val sdClip = MediaProbeHelper.ProbeInfo().apply {
            hasVideo = true
            width = 854
            height = 480
            videoMime = "video/avc"
        }
        assertEquals(
            MediaProbeHelper.DECODER_SW,
            MediaProbeHelper.resolveAutoDecoderDecision(MediaProbeHelper.DECODER_AUTO, sdClip, 6_000L, false)
        )

        // Active color/deinterlace filters force SW so software pipeline applies cleanly
        assertEquals(
            MediaProbeHelper.DECODER_SW,
            MediaProbeHelper.resolveAutoDecoderDecision(MediaProbeHelper.DECODER_AUTO, x264_1080, 120_000L, true)
        )

        val audioOnly = MediaProbeHelper.ProbeInfo().apply {
            hasVideo = false
            hasAudio = true
        }
        assertEquals(
            MediaProbeHelper.DECODER_SW,
            MediaProbeHelper.resolveAutoDecoderDecision(MediaProbeHelper.DECODER_AUTO, audioOnly, 180_000L, false)
        )
    }

    @Test
    fun libraryScanner_sortsFiltersAndDeduplicatesCorrectly() {
        val v1 = VideoItem().apply { title = "Alpha.mp4"; path = "/v/alpha.mp4"; duration = 45_000L; size = 40_000_000L; dateAdded = 100L; dateModified = 200L; width = 1280; height = 720 }
        val v2 = VideoItem().apply { title = "Zeta_4K.mkv"; path = "/v/zeta.mkv"; duration = 1_800_000L; size = 900_000_000L; dateAdded = 300L; dateModified = 150L; width = 3840; height = 2160 }
        val v3 = VideoItem().apply { title = "MidClip.webm"; path = "/v/mid.webm"; duration = 220_000L; size = 120_000_000L; dateAdded = 250L; dateModified = 250L; width = 1920; height = 1080 }

        val list = arrayListOf(v2, v3, v1)
        MediaLibraryScanner.sortVideos(list, MediaLibraryScanner.SORT_NAME, true, null)
        assertEquals(listOf("Alpha.mp4", "MidClip.webm", "Zeta_4K.mkv"), list.map { it.title })

        MediaLibraryScanner.sortVideos(list, MediaLibraryScanner.SORT_DURATION, false, null)
        assertEquals(listOf("Zeta_4K.mkv", "MidClip.webm", "Alpha.mp4"), list.map { it.title })

        MediaLibraryScanner.sortVideos(list, MediaLibraryScanner.SORT_DATE_MOD, false, null)
        assertEquals(listOf("MidClip.webm", "Alpha.mp4", "Zeta_4K.mkv"), list.map { it.title })

        val spec4k = MediaLibraryScanner.FilterSpec().apply {
            resolutionBucket = MediaLibraryScanner.FILTER_RES_4K
            minSizeBytes = 200L * 1024 * 1024
        }
        val fourKFiltered = MediaLibraryScanner.filterVideos(list, "zeta", spec4k)
        assertEquals(listOf("Zeta_4K.mkv"), fourKFiltered.map { it.title })

        assertEquals("ns:clip.mp4:1024", MediaLibraryScanner.dedupKey("content://tree/doc/clip.mp4", "Clip.mp4", 1024L))
    }

    @Test
    fun prefsHelpers_computeResumeBackstepAndSortScopeKeyAnd4KCheck() {
        assertEquals(0L, PrefsManager.computeResumeBackstepMs(2_500L, 120_000L))
        assertEquals(4_200L, PrefsManager.computeResumeBackstepMs(4_200L, 120_000L))
        assertEquals(25_000L, PrefsManager.computeResumeBackstepMs(30_000L, 120_000L))
        assertEquals(0L, PrefsManager.computeResumeBackstepMs(119_000L, 120_000L))

        assertEquals("__HOME__", PrefsManager.sortScopeKey(null, 0))
        assertEquals("F:Movies", PrefsManager.sortScopeKey(FolderItem("Movies"), 0))
        assertEquals("C:3", PrefsManager.sortScopeKey(null, 3))

        val landscape4k = VideoItem().apply { width = 3840; height = 2160 }
        val portrait4k = VideoItem().apply { width = 2160; height = 3840 }
        val hd1080 = VideoItem().apply { width = 1920; height = 1080 }
        assertTrue(landscape4k.is4K())
        assertTrue(portrait4k.is4K())
        assertFalse(hd1080.is4K())
    }

    @Test
    fun playlistHolder_movesAndRemovesItemsWhilePreservingCurrentIndex() {
        val i0 = VideoItem().apply { path = "p0"; title = "0" }
        val i1 = VideoItem().apply { path = "p1"; title = "1" }
        val i2 = VideoItem().apply { path = "p2"; title = "2" }
        PlaylistHolder.currentList = arrayListOf(i0, i1, i2)
        PlaylistHolder.currentIndex = 1 // i1

        assertTrue(PlaylistHolder.moveItem(2, 0)) // [i2, i0, i1]
        assertEquals(2, PlaylistHolder.currentIndex)
        assertEquals("p1", PlaylistHolder.currentList[PlaylistHolder.currentIndex].path)

        assertTrue(PlaylistHolder.removeItem(0)) // removes i2 -> [i0, i1]
        assertEquals(1, PlaylistHolder.currentIndex)
        assertEquals("p1", PlaylistHolder.currentList[PlaylistHolder.currentIndex].path)
    }

    @Test
    fun bookmarksJson_roundTripsCleanly() {
        val orig = listOf(
            BookmarkItem(12_500L, "Intro", 1000L),
            BookmarkItem(94_000L, "Action Scene", 2000L)
        )
        val json = PrefsManager.serializeBookmarksJson(orig)
        val parsed = PrefsManager.parseBookmarksJson(json)
        assertEquals(2, parsed.size)
        assertEquals(12_500L, parsed[0].positionMs)
        assertEquals("Intro", parsed[0].label)
        assertEquals(94_000L, parsed[1].positionMs)
        assertEquals("Action Scene", parsed[1].label)
    }

    @Test
    fun mainLayout_hasNoGrantPermissionButtonAndRetainsEmptyText() {
        val layoutFile = listOf(
            File("src/main/res/layout/activity_main.xml"),
            File("app/src/main/res/layout/activity_main.xml")
        ).first { it.exists() }
        val xml = layoutFile.readText()
        assertFalse(xml.contains("btnEmptyAction"))
        assertFalse(xml.contains("Grant Storage Permission"))
        assertTrue(xml.contains("tvEmpty"))
    }

    @Test
    fun stringsXml_hasSuiiPlayerAppName() {
        val stringsFile = listOf(
            File("src/main/res/values/strings.xml"),
            File("app/src/main/res/values/strings.xml")
        ).first { it.exists() }
        val xml = stringsFile.readText()
        assertTrue(xml.contains("<string name=\"app_name\">Suii Player</string>"))
    }

    @Test
    fun manifest_retainsMainActivityConfigChangesAndStaysStrictlyOffline() {
        val manifestFile = listOf(
            File("src/main/AndroidManifest.xml"),
            File("app/src/main/AndroidManifest.xml")
        ).first { it.exists() }
        val xml = manifestFile.readText()
        assertTrue(xml.contains(".MainActivity"))
        assertTrue(xml.contains("android:configChanges=\"orientation|screenSize|screenLayout|smallestScreenSize|keyboardHidden\""))
        assertTrue(xml.contains("READ_MEDIA_VIDEO"))
        assertFalse(xml.contains("READ_MEDIA_AUDIO"))
        assertFalse(xml.contains("android.permission.INTERNET"))
    }

    @Test
    fun playerLayoutAndDimens_keepZeroBottomInsetAndBalancedPanelProportions() {
        val landDimens = listOf(
            File("src/main/res/values-land/dimens.xml"),
            File("app/src/main/res/values-land/dimens.xml")
        ).first { it.exists() }.readText()
        assertTrue(landDimens.contains("<dimen name=\"player_bottom_controls_padding_bottom\">0dp</dimen>"))
        assertFalse(landDimens.contains("80dp"))

        val portDimens = listOf(
            File("src/main/res/values/dimens.xml"),
            File("app/src/main/res/values/dimens.xml")
        ).first { it.exists() }.readText()
        assertTrue(portDimens.contains("<dimen name=\"player_bottom_controls_padding_bottom\">0dp</dimen>"))
    }
}
