package com.auralis.music.windows.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import com.auralis.music.desktop.library.BlockedArtist
import com.auralis.music.desktop.library.DesktopBlockedArtists
import com.auralis.music.desktop.library.DesktopListeningStats
import com.auralis.music.domain.model.Track
import com.auralis.music.domain.search.SearchQueryMatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class HomeListeningSummary(
    val timeBySong: Map<String, Long> = emptyMap(),
    val quickPicks: List<Track> = emptyList(),
    val artists: List<FamiliarArtistStats> = emptyList(),
    val recents: List<Track> = emptyList()
)

@Composable
internal fun rememberHomeListeningSummary(
    listens: List<DesktopListeningStats.Listen>,
    blockedArtists: List<BlockedArtist>
) = produceState(HomeListeningSummary(), listens, blockedArtists) {
    value = withContext(Dispatchers.Default) { summarizeHomeListens(listens, blockedArtists) }
}

private fun summarizeHomeListens(
    allListens: List<DesktopListeningStats.Listen>,
    blockedArtists: List<BlockedArtist>
): HomeListeningSummary {
    val listenedTimeBySong = run {
        val totals = mutableMapOf<String, Long>()
        for (listen in allListens) {
            val key = DesktopListeningStats.songKey(listen.track)
            totals[key] = totals.getOrDefault(key, 0L) + listen.timeMs
        }
        totals.toMap()
    }
    val quickPicks = run {
        fun ranked(listens: List<DesktopListeningStats.Listen>) =
            listens.groupBy { DesktopListeningStats.songKey(it.track) }.values
                .sortedWith(compareByDescending<List<DesktopListeningStats.Listen>> { l -> l.count { it.countsAsPlay } }
                    .thenByDescending { l -> l.sumOf { it.timeMs } })
                .map { l -> l.groupBy { it.track.id }.values.maxBy { v -> v.sumOf { it.timeMs } }.first().track }
        val recent = ranked(allListens.filter { it.startedAt >= System.currentTimeMillis() - 30L * 86_400_000L })
        (if (recent.size >= 12) recent else (recent + ranked(allListens)).distinctBy { it.id }).take(12)
    }
    // Familiar Artists (Li Music): top artists by the listener's own play count, with their photo
    // and channel. Portraits load independently of YouTube and successful lookups survive restarts.
    val topArtistCandidates = run {
        val stats = eligibleFamiliarArtistStats(computeFamiliarArtistStats(
            listens = allListens,
            blockedTracks = { DesktopBlockedArtists.blocksTrack(it, blockedArtists) }
        ))
        rankFamiliarArtistStats(stats)
            .distinctBy { SearchQueryMatcher.normalize(it.name) }
            .take(20)
    }
    val recents = allListens.sortedByDescending { it.startedAt }.asSequence()
        .map { it.track }.distinctBy { it.id }.take(40).toList()
    return HomeListeningSummary(listenedTimeBySong, quickPicks, topArtistCandidates, recents)
}
