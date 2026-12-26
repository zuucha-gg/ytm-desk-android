package app.ytmdesk.android.playback

import app.ytmdesk.android.catalog.MusicCollection
import app.ytmdesk.android.catalog.OfflineLibrarySnapshotData
import app.ytmdesk.android.catalog.OfflineLibrarySnapshotStore
import app.ytmdesk.android.catalog.Track
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class OfflineEnhancementsTest {
    @Test
    fun offlineQueueAutoSkipFindsNextAndPrevPlayableTracks() {
        val queue = listOf("a1111111111", "b2222222222", "c3333333333", "d4444444444", "local:song1")
        val downloaded = setOf("a1111111111", "d4444444444")
        val playable: (String) -> Boolean = { id ->
            OfflineQueueNavigator.isTrackPlayableOffline(id, hasOfflineAudio = { it in downloaded })
        }

        // Forward from 0 skips 1 and 2, lands on 3
        assertEquals(
            3,
            OfflineQueueNavigator.findNextPlayableIndex(queue, 0, direction = 1, repeatMode = OfflineQueueNavigator.REPEAT_OFF, isPlayable = playable),
        )
        // Forward from 3 lands on local track 4
        assertEquals(
            4,
            OfflineQueueNavigator.findNextPlayableIndex(queue, 3, direction = 1, repeatMode = OfflineQueueNavigator.REPEAT_OFF, isPlayable = playable),
        )
        // Forward from 4 with REPEAT_OFF returns null
        assertNull(
            OfflineQueueNavigator.findNextPlayableIndex(queue, 4, direction = 1, repeatMode = OfflineQueueNavigator.REPEAT_OFF, isPlayable = playable),
        )
        // Forward from 4 with REPEAT_ALL wraps to 0
        assertEquals(
            0,
            OfflineQueueNavigator.findNextPlayableIndex(queue, 4, direction = 1, repeatMode = OfflineQueueNavigator.REPEAT_ALL, isPlayable = playable),
        )
        // Backward from 3 skips 2 and 1, lands on 0
        assertEquals(
            0,
            OfflineQueueNavigator.findNextPlayableIndex(queue, 3, direction = -1, repeatMode = OfflineQueueNavigator.REPEAT_OFF, isPlayable = playable),
        )
        // Backward from 0 with REPEAT_ALL wraps to 4
        assertEquals(
            4,
            OfflineQueueNavigator.findNextPlayableIndex(queue, 0, direction = -1, repeatMode = OfflineQueueNavigator.REPEAT_ALL, isPlayable = playable),
        )
    }

    @Test
    fun offlineQueueAutoSkipNeverLoopsWhenZeroTracksDownloaded() {
        val queue = listOf("a1111111111", "b2222222222", "c3333333333")
        var checks = 0
        val playable: (String) -> Boolean = {
            checks++
            false
        }

        assertNull(
            OfflineQueueNavigator.findNextPlayableIndex(queue, 0, direction = 1, repeatMode = OfflineQueueNavigator.REPEAT_ALL, isPlayable = playable),
        )
        assertTrue("Guard must bound checks to queue size", checks <= queue.size)

        checks = 0
        assertNull(
            OfflineQueueNavigator.findNextPlayableIndex(queue, 1, direction = -1, repeatMode = OfflineQueueNavigator.REPEAT_ALL, isPlayable = playable),
        )
        assertTrue("Guard must bound reverse checks to queue size", checks <= queue.size)

        // Empty queue returns null safely
        assertNull(
            OfflineQueueNavigator.findNextPlayableIndex(emptyList(), 0, direction = 1, repeatMode = OfflineQueueNavigator.REPEAT_ALL, isPlayable = playable),
        )
    }

    @Test
    fun offlineLibrarySnapshotRoundTripsAtomically() = runBlocking {
        val dir = Files.createTempDirectory("offline-snapshot-test").toFile()
        try {
            val file = dir.resolve("offline_library_snapshot.json")
            val store = OfflineLibrarySnapshotStore(file)
            val playlists = listOf(
                MusicCollection("VLPL123", "Road Trip", "Playlist", "https://example.com/p1.jpg"),
                MusicCollection("MPREb_abc", "Night Album", "Album", "https://example.com/a1.jpg", artist = "Artist A"),
            )
            val liked = listOf(
                Track("abcdefghijk", "Liked One", "Artist 1", "https://example.com/t1.jpg"),
                Track("lmnopqrstuv", "Liked Two", "Artist 2", "https://example.com/t2.jpg"),
            )
            val playlistTracks = listOf(
                Track("12345678901", "Track A", "Band A", "https://example.com/ta.jpg"),
            )

            store.savePlaylists(playlists)
            store.saveLikedTracks(liked)
            store.saveCollectionTracks("VLPL123", playlistTracks)

            // Re-open with a fresh store instance to verify disk persistence
            val reloaded = OfflineLibrarySnapshotStore(file).read()
            assertEquals(playlists, reloaded.playlists)
            assertEquals(liked, reloaded.likedTracks)
            assertEquals(playlistTracks, reloaded.collectionTracks["VLPL123"])
            assertEquals(liked, reloaded.collectionTracks["VLLM"])
            assertTrue(reloaded.updatedAtMs > 0L)

            // Corrupt JSON decodes safely to null
            assertNull(OfflineLibrarySnapshotData.decode("{not-valid-json"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun batchDownloadFilterDeduplicatesAndSkipsDownloadedAndLocal() {
        val tracks = listOf(
            Track("a1111111111", "Song 1", "Artist 1"),
            Track("b2222222222", "Song 2", "Artist 2"),
            Track("b2222222222", "Song 2 Duplicate", "Artist 2"),
            Track("local:12345", "Local Song", "Local Artist"),
            Track("c3333333333", "Song 3", "Artist 3"),
            Track("", "Empty ID", "Unknown"),
        )
        val alreadyDownloaded = setOf("a1111111111")

        val pending = OfflineQueueNavigator.filterBatchDownloadCandidates(tracks, alreadyDownloaded)
        assertEquals(listOf("b2222222222", "c3333333333"), pending.map { it.id })
    }

    @Test
    fun networkQualityTrackerHandlesBandwidthCooldownRebufferAndRecovery() {
        var now = 100_000L
        val tracker = app.ytmdesk.android.core.NetworkQualityTracker(clockMs = { now })

        // Healthy validated high-bandwidth connection -> GOOD
        assertEquals(
            app.ytmdesk.android.core.NetworkQuality.GOOD,
            tracker.updateConnectivity(hasInternet = true, validated = true, downstreamKbps = 25_000),
        )

        // Low bandwidth (1..1500 kbps) -> POOR
        assertEquals(
            app.ytmdesk.android.core.NetworkQuality.POOR,
            tracker.updateConnectivity(hasInternet = true, validated = true, downstreamKbps = 800),
        )

        // Connected but unvalidated -> POOR
        assertEquals(
            app.ytmdesk.android.core.NetworkQuality.POOR,
            tracker.updateConnectivity(hasInternet = true, validated = false, downstreamKbps = 10_000),
        )

        // Restore good connectivity
        assertEquals(
            app.ytmdesk.android.core.NetworkQuality.GOOD,
            tracker.updateConnectivity(hasInternet = true, validated = true, downstreamKbps = 15_000),
        )

        // HTTP failure enters 45s POOR cooldown
        assertEquals(app.ytmdesk.android.core.NetworkQuality.POOR, tracker.recordFailure())
        now += 20_000L
        assertEquals(app.ytmdesk.android.core.NetworkQuality.POOR, tracker.current())
        // Fast successful request (<1500ms) auto-recovers to GOOD
        assertEquals(app.ytmdesk.android.core.NetworkQuality.GOOD, tracker.recordSuccess(420L))

        // Repeated rebuffering (2 within 20s) enters POOR cooldown
        assertEquals(app.ytmdesk.android.core.NetworkQuality.GOOD, tracker.recordRebuffer())
        now += 5_000L
        assertEquals(app.ytmdesk.android.core.NetworkQuality.POOR, tracker.recordRebuffer())
        // Expires naturally after cooldown
        now += app.ytmdesk.android.core.NetworkQualityTracker.POOR_COOLDOWN_MS + 1L
        assertEquals(app.ytmdesk.android.core.NetworkQuality.GOOD, tracker.current())

        // Manual offline overrides to OFFLINE
        assertEquals(app.ytmdesk.android.core.NetworkQuality.OFFLINE, tracker.updateManualOffline(true))
    }

    @Test
    fun adaptiveStreamQualityStepsDownOnlyForAutoOnPoorNetwork() {
        assertEquals(
            com.metrolist.innertubex.extraction.AudioQuality.LOW,
            app.ytmdesk.android.core.NetworkQualityTracker.selectAdaptiveStreamQuality(
                com.metrolist.innertubex.extraction.AudioQuality.AUTO,
                app.ytmdesk.android.core.NetworkQuality.POOR,
            ),
        )
        assertEquals(
            com.metrolist.innertubex.extraction.AudioQuality.AUTO,
            app.ytmdesk.android.core.NetworkQualityTracker.selectAdaptiveStreamQuality(
                com.metrolist.innertubex.extraction.AudioQuality.AUTO,
                app.ytmdesk.android.core.NetworkQuality.GOOD,
            ),
        )
        assertEquals(
            com.metrolist.innertubex.extraction.AudioQuality.HIGH,
            app.ytmdesk.android.core.NetworkQualityTracker.selectAdaptiveStreamQuality(
                com.metrolist.innertubex.extraction.AudioQuality.HIGH,
                app.ytmdesk.android.core.NetworkQuality.POOR,
            ),
        )
    }

    @Test
    fun retryTransientRecoversOnSocketTimeoutAndFailsFastOnNonTransient() = runBlocking {
        var attempts = 0
        val delays = mutableListOf<Long>()
        val result = app.ytmdesk.android.core.NetworkQualityTracker.retryTransient(
            maxRetries = 2,
            baseDelayMs = 200L,
            delayFn = { delays += it },
        ) {
            attempts++
            if (attempts < 3) throw java.net.SocketTimeoutException("slow subway")
            "ok"
        }
        assertEquals("ok", result)
        assertEquals(3, attempts)
        assertEquals(listOf(200L, 400L), delays)

        // Non-transient error fails immediately without retries
        var nonTransientAttempts = 0
        try {
            app.ytmdesk.android.core.NetworkQualityTracker.retryTransient(
                maxRetries = 2,
                baseDelayMs = 200L,
                delayFn = {},
            ) {
                nonTransientAttempts++
                throw IllegalArgumentException("bad input")
            }
            fail("Expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
            assertEquals(1, nonTransientAttempts)
        }
    }

    @Test
    fun logoutClearsAccountSnapshotWhilePreservingOfflineFilesAndSettings() = runBlocking {
        val dir = Files.createTempDirectory("logout-snapshot-test").toFile()
        try {
            val snapshotFile = dir.resolve("offline_library_snapshot.json")
            val offlineAudioDir = dir.resolve("offline/abcdefghijk").apply { mkdirs() }
            val offlineAudioFile = offlineAudioDir.resolve("audio").apply { writeText("local-audio-bytes") }
            val store = OfflineLibrarySnapshotStore(snapshotFile)

            store.savePlaylists(listOf(MusicCollection("VLPL999", "My Private Playlist", "Playlist")))
            store.saveLikedTracks(listOf(Track("abcdefghijk", "Liked Track", "Artist")))
            store.saveCollectionTracks("VLPL999", listOf(Track("12345678901", "Song 1", "Artist")))
            assertTrue(snapshotFile.exists())

            // Simulate logout: clears account-scoped snapshot data only
            store.clearAccountData()

            val afterLogout = OfflineLibrarySnapshotStore(snapshotFile).read()
            assertTrue(afterLogout.playlists.isEmpty())
            assertTrue(afterLogout.likedTracks.isEmpty())
            assertTrue(afterLogout.collectionTracks.isEmpty())
            assertFalse(snapshotFile.exists())

            // Offline downloaded audio must remain completely untouched
            assertTrue(offlineAudioFile.isFile)
            assertEquals("local-audio-bytes", offlineAudioFile.readText())
        } finally {
            dir.deleteRecursively()
        }
    }
}
