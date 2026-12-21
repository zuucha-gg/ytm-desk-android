package app.ytmdesk.android.playback

import app.ytmdesk.android.catalog.Track

internal object OfflineQueueNavigator {
    const val REPEAT_OFF = 0
    const val REPEAT_ONE = 1
    const val REPEAT_ALL = 2

    fun isLocalTrack(trackId: String): Boolean = trackId.startsWith("local:")

    fun isTrackPlayableOffline(
        trackId: String,
        hasOfflineAudio: (String) -> Boolean,
        isCached: (String) -> Boolean = { false },
    ): Boolean {
        if (trackId.isBlank()) return false
        return isLocalTrack(trackId) || hasOfflineAudio(trackId) || isCached(trackId)
    }

    /**
     * Finds the next playable track index in [direction] (+1 for next, -1 for previous)
     * without ever looping infinitely. Returns null if no other track in the queue is playable
     * (or if 0 tracks in the queue are playable offline).
     */
    fun findNextPlayableIndex(
        trackIds: List<String>,
        currentIndex: Int,
        direction: Int,
        repeatMode: Int,
        includeCurrentOnWrap: Boolean = false,
        isPlayable: (String) -> Boolean,
    ): Int? {
        val size = trackIds.size
        if (size == 0) return null
        val stepDir = if (direction >= 0) 1 else -1
        val wrap = repeatMode == REPEAT_ALL
        val start = currentIndex.coerceIn(-1, size)
        val maxSteps = if (includeCurrentOnWrap && wrap) size else (size - 1).coerceAtLeast(0)
        var cursor = start
        for (step in 1..maxSteps) {
            cursor += stepDir
            if (cursor < 0 || cursor >= size) {
                if (!wrap) return null
                cursor = ((cursor % size) + size) % size
            }
            if (!includeCurrentOnWrap && cursor == currentIndex) return null
            if (isPlayable(trackIds[cursor])) return cursor
        }
        return null
    }

    /**
     * Deduplicates batch download candidates by track ID, skipping local files
     * and tracks already present in [alreadyDownloadedIds].
     */
    fun filterBatchDownloadCandidates(
        tracks: List<Track>,
        alreadyDownloadedIds: Set<String>,
    ): List<Track> {
        val seen = HashSet<String>(alreadyDownloadedIds.size + tracks.size)
        seen.addAll(alreadyDownloadedIds)
        val result = ArrayList<Track>(tracks.size)
        for (track in tracks) {
            val id = track.id
            if (id.isBlank() || isLocalTrack(id)) continue
            if (seen.add(id)) {
                result.add(track)
            }
        }
        return result
    }
}
