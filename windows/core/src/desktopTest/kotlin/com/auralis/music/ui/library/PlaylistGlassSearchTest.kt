package com.auralis.music.ui.library

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlin.test.*

class PlaylistGlassSearchTest {
    @Test fun searchCollapsesAndReopensWithoutMovingTheList() {
        val list = LazyListState()
        val opened = mutableStateOf(false)
        val query = mutableStateOf("song")
        var width = 0
        val scene = ImageComposeScene(600, 400, coroutineContext = Dispatchers.Unconfined) {
            MaterialTheme {
                Box(Modifier.fillMaxSize()) {
                    LazyColumn(state = list) {
                        item { Spacer(Modifier.height(240.dp)) }
                        item(key = "playlist_toolbar") { Spacer(Modifier.height(46.dp)) }
                        items(40) { Spacer(Modifier.height(60.dp)) }
                    }
                    PlaylistGlassSearch(list, opened.value, { opened.value = it }, query.value, { query.value = it },
                        Modifier.align(Alignment.TopEnd).onSizeChanged { width = it.width })
                }
            }
        }
        try {
            var time = 0L
            fun advance(count: Int) = repeat(count) {
                scene.render(time).close()
                time += 16_666_667L
            }
            advance(5)
            assertEquals(260, width)
            runBlocking { list.scrollToItem(8) }
            advance(8)
            assertTrue(width in 47..259)
            advance(16)
            assertEquals(46, width)
            scene.sendPointerEvent(PointerEventType.Press, Offset(577f, 35f))
            scene.sendPointerEvent(PointerEventType.Release, Offset(577f, 35f))
            advance(22)
            assertTrue(opened.value)
            assertEquals(260, width)
            assertEquals(8, list.firstVisibleItemIndex)
            assertEquals("song", query.value)
        } finally {
            scene.close()
        }
    }
}
