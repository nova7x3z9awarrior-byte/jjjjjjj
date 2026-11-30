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
        // 2:00 -> 5:00 dispatches immediately
        val s1 = coord.requestSeek(300_000L, 600_000L, 1_000L, false)
        assertTrue(s1.dispatchNow)
        assertEquals(300_000L, s1.targetMs)

        // Rapid seek to 3:30 during cooldown schedules one flush
        val s2 = coord.requestSeek(210_000L, 600_000L, 1_030L, false)
        assertFalse(s2.dispatchNow)
        assertTrue(s2.scheduleFlushDelayMs > 0L)

        // Rapid seek back to 2:00 coalesces into same scheduled flush
        val s3 = coord.requestSeek(120_000L, 600_000L, 1_060L, true)
        assertFalse(s3.dispatchNow)
        assertEquals(0L, s3.scheduleFlushDelayMs)

        // Scheduled flush dispatches only final 2:00 target
        val flushed = coord.popPendingFlush(1_120L)
        assertTrue(flushed.dispatchNow)
        assertEquals(120_000L, flushed.targetMs)
    }

    @Test
    fun seekCoordinator_filtersStaleTimeChangedUntilDecoderConverges() {
        val coord = SeekCoordinator()
        coord.requestSeek(300_000L, 600_000L, 2_000L, false)

        // Old 2:00 TimeChanged event arrives shortly after seek -> ignored
        assertTrue(coord.shouldIgnoreTimeChanged(120_000L, 2_120L))
        assertEquals(300_000L, coord.getAnchorTime(120_000L, 2_120L))

        // Decoder lands near 5:00 -> accepted and guard clears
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

        // Inside FolderA, even though global last video is b1, FolderA resumes a2
        assertEquals(a2.path, PrefsManager.resolveResumeTarget(folderA, a2.path, globalHistory, allVideos)?.path)
        // Inside FolderA with no folder-specific key yet, history fallback still restricts to FolderA
        assertEquals(a2.path, PrefsManager.resolveResumeTarget(folderA, null, globalHistory, allVideos)?.path)
        // Inside FolderB, resumes b1
        assertEquals(b1.path, PrefsManager.resolveResumeTarget(folderB, b1.path, globalHistory, allVideos)?.path)
        // Inside FolderC (no played videos), returns null instead of another folder's video
        assertNull(PrefsManager.resolveResumeTarget(folderC, null, globalHistory, allVideos))
        // Outside folders (Home), returns globally last played b1
        assertEquals(b1.path, PrefsManager.resolveResumeTarget(null, null, globalHistory, allVideos)?.path)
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
    fun manifest_retainsMainActivityConfigChangesToPreserveScrollAcrossOrientationChanges() {
        val manifestFile = listOf(
            File("src/main/AndroidManifest.xml"),
            File("app/src/main/AndroidManifest.xml")
        ).first { it.exists() }
        val xml = manifestFile.readText()
        assertTrue(xml.contains(".MainActivity"))
        assertTrue(xml.contains("android:configChanges=\"orientation|screenSize|screenLayout|smallestScreenSize|keyboardHidden\""))
    }
}
