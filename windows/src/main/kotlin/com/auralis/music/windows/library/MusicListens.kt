package com.auralis.music.windows.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import com.auralis.music.data.network.YouTubeShortsFilter
import com.auralis.music.desktop.library.DesktopListeningStats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext

@Composable
internal fun musicListens(stats: DesktopListeningStats): State<List<DesktopListeningStats.Listen>> =
    produceState(emptyList(), stats) {
        stats.listens.collectLatest { listens ->
            value = withContext(Dispatchers.Default) {
                val tracks = listens.asSequence().map { it.track }.distinctBy { it.id }.toList()
                val ids = YouTubeShortsFilter.filter(tracks).mapTo(HashSet()) { it.id }
                listens.filter { it.track.id in ids }
            }
        }
    }
