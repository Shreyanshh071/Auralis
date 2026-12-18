package com.auralis.music.windows.media

import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.toBitmap
import com.auralis.music.desktop.playback.DesktopPlaybackController
import com.auralis.music.desktop.playback.VlcAudioPlayer
import com.auralis.music.domain.model.Track
import com.auralis.music.domain.repository.LibraryRepository
import com.auralis.music.ui.components.DesktopArtworkRenderer
import com.auralis.music.ui.components.getOptimizedThumbnailUrl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.image.BufferedImage
import javax.imageio.ImageIO

internal data class TrayPlaylist(val id: String, val title: String)

internal data class TrayTrackState(
    val track: Track? = null,
    val playing: Boolean = false,
    val canGoNext: Boolean = false,
    val inRoom: Boolean = false,
    val shuffled: Boolean = false,
    val repeat: DesktopPlaybackController.RepeatMode = DesktopPlaybackController.RepeatMode.OFF,
    val muted: Boolean = false,
    val liked: Boolean = false,
    val playlists: List<TrayPlaylist> = emptyList()
)

internal interface TrayControls {
    val reducedMotion: Boolean
    fun playPause()
    fun previous()
    fun next()
    fun shuffle()
    fun repeat()
    fun mute()
    fun like(track: Track)
    fun addToPlaylist(track: Track, playlist: TrayPlaylist)
}
internal class TrayPlayback(
    private val playback: DesktopPlaybackController,
    private val library: LibraryRepository,
    private val scope: CoroutineScope,
    override val reducedMotion: Boolean
) : TrayControls {
    val state = combine(
        merge(playback.queue, playback.mediaState, playback.roomActive, playback.shuffleEnabled,
            playback.repeatMode, playback.volume).map { Unit },
        library.getFavoriteTracks(), library.getPlaylists()
    ) { _, favorites, playlists ->
        val queue = playback.queue.value
        val track = queue.current
        val media = playback.mediaState.value
        val inRoom = playback.roomActive.value
        val repeat = playback.repeatMode.value
        TrayTrackState(track, track != null && media.trackId == track.id && media.state == VlcAudioPlayer.State.PLAYING,
            queue.hasNext || (track != null && !inRoom && repeat == DesktopPlaybackController.RepeatMode.ALL),
            inRoom, playback.shuffleEnabled.value, repeat, playback.volume.value == 0f,
            favorites.any { it.id == track?.id }, playlists.filter { it.isCustom }.map { TrayPlaylist(it.id, it.title) })
    }.distinctUntilChanged()

    override fun playPause() = playback.togglePlayPause()
    override fun previous() = playback.previous()
    override fun next() = playback.next()
    override fun shuffle() = playback.toggleShuffle()
    override fun repeat() = playback.cycleRepeatMode()
    override fun mute() = playback.toggleMute()
    override fun like(track: Track) { scope.launch { library.toggleFavorite(track) } }
    override fun addToPlaylist(track: Track, playlist: TrayPlaylist) {
        scope.launch { library.addTrackToPlaylist(playlist.id, track) }
    }
}

internal suspend fun trayArtwork(track: Track): BufferedImage? = withContext(Dispatchers.IO) {
    val source = track.thumbnail.takeIf { it.isNotBlank() } ?: return@withContext null
    val context = PlatformContext.INSTANCE
    val request = DesktopArtworkRenderer.request(context, getOptimizedThumbnailUrl(source) ?: source, 160, false)
    val result = SingletonImageLoader.get(context).execute(request).image ?: return@withContext null
    org.jetbrains.skia.Image.makeFromBitmap(result.toBitmap()).use { image ->
        image.encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)?.use { png ->
            ImageIO.read(png.bytes.inputStream())
        }
    }
}
