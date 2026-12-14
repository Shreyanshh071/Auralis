package com.auralis.music.windows

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.auralis.music.desktop.browse.BrowsePage
import com.auralis.music.domain.model.PlaylistResult
import com.auralis.music.ui.components.DesktopModalEffect
import com.auralis.music.ui.components.PlatformBackHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.swing.Swing
import kotlin.test.*

@OptIn(androidx.compose.ui.InternalComposeUiApi::class)
class DesktopEscapeNavigationTest {
    @BeforeTest fun setUp() = com.auralis.music.ui.components.DesktopBackDispatcher.clear()

    @Test fun nestedPopupsKeepShortcutsAndHeldEscapeOffThePlaylist() {
        val menuOpen = mutableStateOf(true)
        val dialogOpen = mutableStateOf(false)
        val dialogKeys = mutableListOf<Key>()
        val playlistKeys = mutableListOf<Key>()
        val router = WindowShortcutRouter()
        val scene = ImageComposeScene(240, 160, coroutineContext = Dispatchers.Unconfined) {
            if (menuOpen.value) {
                DesktopModalEffect()
                Popup(onDismissRequest = { menuOpen.value = false }, properties = PopupProperties(focusable = true)) {
                    Box(Modifier.size(120.dp, 80.dp))
                    if (dialogOpen.value) {
                        DesktopModalEffect()
                        Popup(
                            onDismissRequest = { dialogOpen.value = false },
                            properties = PopupProperties(focusable = true),
                            onPreviewKeyEvent = {
                                if (it.type == KeyEventType.KeyDown && it.key != Key.Escape) {
                                    dialogKeys += it.key
                                    true
                                } else false
                            },
                            onKeyEvent = { false }
                        ) { Box(Modifier.size(100.dp, 60.dp)) }
                    }
                }
            }
        }
        var frame = 0L
        fun render() {
            Snapshot.sendApplyNotifications()
            scene.render(frame++ * 16_666_667L).close()
        }
        fun send(key: Key, type: KeyEventType = KeyEventType.KeyDown) {
            val event = KeyEvent(key, type)
            val handled = router.preview(event) {
                if (it.type == KeyEventType.KeyDown) {
                    playlistKeys += it.key
                    true
                } else false
            }
            if (!handled) scene.sendKeyEvent(event)
        }
        try {
            render()
            dialogOpen.value = true
            render()
            render()
            send(Key.Spacebar)
            send(Key.Spacebar, KeyEventType.KeyUp)
            send(Key.F11)
            send(Key.F11, KeyEventType.KeyUp)
            assertEquals(listOf(Key.Spacebar, Key.F11), dialogKeys)
            assertTrue(playlistKeys.isEmpty())

            send(Key.Escape)
            render()
            assertFalse(dialogOpen.value)
            assertTrue(menuOpen.value)
            send(Key.Escape)
            send(Key.Escape, KeyEventType.KeyUp)
            assertTrue(menuOpen.value, "Repeating or releasing Escape must not close the lower menu")

            send(Key.Escape)
            render()
            send(Key.Escape)
            send(Key.Escape, KeyEventType.KeyUp)
            assertFalse(menuOpen.value)
            assertTrue(playlistKeys.isEmpty(), "The playlist must not receive either modal's key press")

            send(Key.Escape)
            assertEquals(listOf(Key.Escape), playlistKeys)
        } finally {
            scene.close()
        }
    }

    @Test fun escapeCollapsesPlayerThenReturnsSettingsLibraryHomeEvenWhileTyping() = runBlocking(Dispatchers.Swing) {
        val navigation = DesktopNavigation()
        val home = DesktopRoute(DesktopDestination.HOME, emptyList())
        val library = DesktopRoute(DesktopDestination.LIBRARY, emptyList())
        val settings = DesktopRoute(DesktopDestination.SETTINGS, emptyList())
        listOf(home, library, settings).forEach(navigation::record)
        val route = mutableStateOf(settings)
        val sectionOpen = mutableStateOf(true)
        var playerOpen = true
        val scene = ImageComposeScene(100, 100, coroutineContext = Dispatchers.Swing) {
            PlatformBackHandler(enabled = navigation.canGoBack) {
                route.value = navigation.back()!!
            }
            if (route.value.destination == DesktopDestination.SETTINGS) {
                PlatformBackHandler(enabled = sectionOpen.value) { sectionOpen.value = false }
            }
        }
        val actions = object : ShortcutActions {
            override fun closePlayer() = handleEscapeBack(playerOpen) { playerOpen = false }
            override fun togglePlayPause() = error("Escape must not affect playback")
            override fun next() = Unit
            override fun previous() = Unit
            override fun seekBy(deltaMs: Long) = Unit
            override fun volumeBy(delta: Float) = Unit
            override fun toggleMute() = Unit
            override fun focusSearch() = Unit
            override fun togglePlayer() = Unit
            override fun showLyrics() = Unit
            override fun showQueue() = Unit
        }
        var frame = 0L
        fun render() {
            Snapshot.sendApplyNotifications()
            scene.render(frame++ * 16_666_667L).close()
        }
        fun escape(released: Boolean = false): Boolean = handleShortcut(
            KeyEvent(Key.Escape, if (released) KeyEventType.KeyUp else KeyEventType.KeyDown),
            typing = true, actions = actions
        )
        try {
            render()
            assertTrue(escape())
            assertFalse(playerOpen)
            assertEquals(settings, route.value, "Collapsing the player must preserve the current page")
            assertTrue(sectionOpen.value)
            assertFalse(escape(released = true), "Key release must not perform a second back step")
            assertTrue(escape())
            assertFalse(sectionOpen.value, "A settings subpage closes before leaving Settings")
            assertEquals(settings, route.value)
            render()
            assertTrue(escape())
            assertEquals(library, route.value)
            render()
            assertTrue(escape())
            assertEquals(home, route.value)
            render()
            assertFalse(escape(), "At the start of history Escape must leave Home open")
            assertEquals(library, navigation.forward(), "Escape must preserve forward history")
            val album = library.copy(pages = listOf(BrowsePage.Album(PlaylistResult("album", "Album"))))
            navigation.record(album)
            route.value = album
            render()
            assertTrue(escape())
            assertEquals(library, route.value)
            render()
            assertTrue(escape())
            assertEquals(home, route.value, "Returning from an album must not add a new history entry that reopens it")
        } finally { scene.close() }
        assertFalse(handleEscapeBack(false) {}, "Disposed page handlers must not receive later Escape presses")
    }
}
