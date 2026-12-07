package com.auralis.music.windows.player

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import com.auralis.music.desktop.playback.DesktopPlaybackController.Queue
import com.auralis.music.domain.model.Track
import com.auralis.music.ui.components.LocalOptionsSheetHost
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlin.test.*

class QueueHistoryTest {
    private val tracks = (0..11).map { Track("song$it", "Song $it", "Artist") }

    @Test fun skippedSongsAndUnplayedDuplicateOccurrencesNeverBecomeHistory() {
        val jumped = Queue(tracks, 2, setOf(0, 2))
        assertEquals(listOf(0), jumped.history.map { it.index })
        assertEquals(listOf(0), jumped.copy(tracks = listOf(tracks[0], tracks[0], tracks[2])).history.map { it.index })
        assertTrue(Queue(tracks, 8).history.isEmpty(), "Starting midway through a list has no listened history")
    }

    @Test fun jumpingAheadContinuesFromTheChosenSongAndSkippedSongsAreNotHistory() {
        // Playing the 1st of 6, tap the 4th: Up next is 5, 6 (not 2, 3, 5, 6).
        val six = tracks.take(6)
        val jumped = Queue(six, 0, setOf(0)).copy(index = 3)
        assertEquals(six, jumped.tracks)
        assertEquals(listOf("song4", "song5"), jumped.tracks.drop(jumped.index + 1).map { it.id })
        assertEquals(listOf("song0"), jumped.history.map { it.value.id })
        val next = jumped.copy(listenedIndices = jumped.listenedIndices + jumped.index)
            .afterFinished(com.auralis.music.desktop.playback.DesktopPlaybackController.RepeatMode.OFF)!!
        assertEquals("song4", next.current?.id, "Next plays the song after the chosen one")
        assertEquals(listOf("song0", "song3"), next.history.map { it.value.id })
    }

    @Test fun clearingHistoryKeepsUnplayedSongsAndCurrentListeningState() {
        val queue = Queue(tracks.take(4), 2, setOf(0, 2)).withoutHistory()
        assertEquals(listOf("song1", "song2", "song3"), queue.tracks.map { it.id })
        assertEquals(1, queue.index)
        assertEquals(setOf(1), queue.listenedIndices)
        assertTrue(queue.history.isEmpty())
    }

    @Test fun opensAtContinuePlayingWithShortUpcomingListAndHistoryStaysAbove() {
        val queue = Queue(tracks, 11, (0..10).toSet())
        val state = LazyListState()
        val scene = ImageComposeScene(400, 600, coroutineContext = Dispatchers.Unconfined) {
            MaterialTheme { QueueList(queue, false, {}, {}, {}, {}, listState = state) }
        }
        try {
            repeat(10) { scene.render(it * 16_666_667L).close() }
            assertEquals(12, state.firstVisibleItemIndex, "History header and 11 listened rows should start above the viewport")
            assertEquals("continue_header", state.layoutInfo.visibleItemsInfo.first().key)
            runBlocking { state.scrollToItem(0) }
            repeat(5) { scene.render((it + 10) * 16_666_667L).close() }
            assertEquals("history_header", state.layoutInfo.visibleItemsInfo.first().key)
        } finally { scene.close() }
    }

    @Test fun rowOptionsOpenTheSongMenuWithoutPlayingTheTrack() {
        val state = LazyListState()
        var menuTrack: Track? = null
        var removeFromQueue: (() -> Unit)? = null
        var removedIndex: Int? = null
        var playedIndex: Int? = null
        val scene = ImageComposeScene(400, 600, coroutineContext = Dispatchers.Unconfined) {
            MaterialTheme {
                QueueList(Queue(tracks.take(3), 0), false, { playedIndex = it }, { removedIndex = it },
                    {}, {}, listState = state, songMenu = { track, remove, _ ->
                        menuTrack = track
                        removeFromQueue = remove
                    })
            }
        }
        try {
            scene.render(0L).close()
            val row = state.layoutInfo.visibleItemsInfo.first { it.key == "u1:song1" }
            val dots = Offset(378f, row.offset + row.size / 2f)
            scene.sendPointerEvent(PointerEventType.Press, dots, type = PointerType.Mouse)
            scene.sendPointerEvent(PointerEventType.Release, dots, type = PointerType.Mouse)
            scene.render(16_666_667L).close()
            assertEquals(tracks[1], menuTrack)
            assertNull(playedIndex)
            assertNotNull(removeFromQueue).invoke()
            assertEquals(1, removedIndex)
        } finally { scene.close() }
    }

    @Test fun wheelOverTheQueueScrollsOnTheFirstEventAndFadesTheSongMenu() {
        val state = LazyListState()
        var opened = false
        var shown = false
        var dismissed = false
        val scene = ImageComposeScene(400, 400, coroutineContext = Dispatchers.Unconfined) {
            MaterialTheme {
                QueueList(Queue(tracks, 0), false, {}, {}, {}, {}, listState = state, songMenu = { _, _, dismiss ->
                    opened = true
                    checkNotNull(LocalOptionsSheetHost.current)({
                        dismissed = true
                        dismiss()
                    }) {
                        shown = true
                        Text("Song actions")
                    }
                })
            }
        }
        try {
            var frame = 0L
            fun render() { scene.render(frame++ * 16_666_667L).close() }
            render()
            val row = state.layoutInfo.visibleItemsInfo.first { it.key == "u1:song1" }
            val dots = Offset(378f, row.offset + row.size / 2f)
            scene.sendPointerEvent(PointerEventType.Press, dots, type = PointerType.Mouse)
            scene.sendPointerEvent(PointerEventType.Release, dots, type = PointerType.Mouse)
            Snapshot.sendApplyNotifications()
            repeat(6) { render() }
            assertTrue(opened, "Clicking the row's three dots should open the song menu")
            assertTrue(shown, "The song popup should be open before sending the wheel event")

            val queuePosition = Offset(30f, 200f)
            scene.sendPointerEvent(PointerEventType.Move, queuePosition, type = PointerType.Mouse)
            scene.sendPointerEvent(PointerEventType.Scroll, queuePosition, type = PointerType.Mouse,
                scrollDelta = Offset(0f, 1f))
            Snapshot.sendApplyNotifications()
            repeat(4) { render() }
            assertTrue(state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 0)
            assertFalse(dismissed, "The menu should still be fading")
            repeat(12) { render() }
            assertTrue(dismissed)
        } finally { scene.close() }
    }

    @Test fun sequentialAdvancementMovesPlayedSongToHistoryWithoutReorderingOrLooping() {
        val songList = listOf(Track("self_aware", "Self Aware", "Temper City"), Track("stateside", "Stateside", "PinkPantheress"), Track("love_me_not", "Love Me Not", "Ravyn Lenae"))
        val queue = Queue(songList, 0, emptySet())

        // Advancing to next: mark current song as heard and advance index
        val withHeard = queue.copy(listenedIndices = queue.listenedIndices + queue.index)
        val nextQueue = withHeard.copy(index = withHeard.index + 1)

        // Queue order must be strictly preserved
        assertEquals(listOf("self_aware", "stateside", "love_me_not"), nextQueue.tracks.map { it.id })
        assertEquals("stateside", nextQueue.current?.id)
        // Self Aware MUST be in history
        assertEquals(listOf("self_aware"), nextQueue.history.map { it.value.id })
        // Up Next MUST be Love Me Not, NOT Self Aware!
        assertEquals("love_me_not", nextQueue.tracks.getOrNull(nextQueue.index + 1)?.id)

        // Advancing again: Stateside also goes to history
        val withHeard2 = nextQueue.copy(listenedIndices = nextQueue.listenedIndices + nextQueue.index)
        val nextQueue2 = withHeard2.copy(index = withHeard2.index + 1)

        assertEquals(listOf("self_aware", "stateside", "love_me_not"), nextQueue2.tracks.map { it.id })
        assertEquals("love_me_not", nextQueue2.current?.id)
        assertEquals(listOf("self_aware", "stateside"), nextQueue2.history.map { it.value.id })
        assertNull(nextQueue2.tracks.getOrNull(nextQueue2.index + 1))
    }
}
