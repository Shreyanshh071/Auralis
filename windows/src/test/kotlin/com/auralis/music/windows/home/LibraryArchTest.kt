package com.auralis.music.windows.home

import com.auralis.music.desktop.playback.DesktopPlaybackController.Queue
import com.auralis.music.domain.model.Track
import com.auralis.music.windows.player.showPreviews
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.*
import com.auralis.music.domain.model.PlaylistResult
import kotlinx.coroutines.Dispatchers
import kotlin.test.*

class LibraryArchTest {
    @Test fun cardsFollowTheQuadraticStringAcrossTheViewport() {
        for (pixel in 0..1100) {
            val t = pixel / 1100f
            // Quadratic Bezier through the two ends with its control point above the middle.
            val y = (1-t)*(1-t) - 2*t*(1-t) + t*t
            assertEquals(y, archDrop(t), .00001f)
            assertEquals(archDrop(t), archDrop(1-t), .00001f)
        }
    }

    @Test fun wheelAnimatesOnlyWhenCardsOverflow() {
        for (count in listOf(4, 12)) {
            val state = LazyListState()
            val hover = MutableInteractionSource()
            val items = List(count) { PlaylistResult("id$it", "Playlist $it", null, null) }
            val scene = ImageComposeScene(680, 300, coroutineContext = Dispatchers.Unconfined) {
                LibraryArch(items, emptyMap(), state, hover, {}, {})
            }
            try {
                var frame = 0L
                fun render() = scene.render(frame++ * 16_666_667L).close()
                repeat(3) { render() }
                scene.sendPointerEvent(PointerEventType.Scroll, Offset(300f, 100f),
                    scrollDelta = Offset(0f, 2f), type = PointerType.Mouse)
                val offsets = List(24) { render(); state.firstVisibleItemScrollOffset }
                if (count == 4) assertTrue(offsets.all { it == 0 })
                else assertTrue(offsets.distinct().size > 3)
            } finally { scene.close() }
        }
    }

    @Test fun previewsRequireACurrentTrackAndANeighbour() {
        val tracks = List(3) { Track(id = "$it", title = "Song $it", artist = "Artist") }
        assertFalse(Queue().showPreviews)
        assertFalse(Queue(tracks, -1).showPreviews)
        assertFalse(Queue(tracks.take(1), 0).showPreviews)
        tracks.indices.forEach { assertTrue(Queue(tracks, it).showPreviews) }
    }
}
