package com.auralis.music.ui.tv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import coil.compose.AsyncImage
import com.auralis.music.data.service.AuralisAudioPlayer
import com.auralis.music.domain.model.Track
import com.auralis.music.service.SurfaceLibrary
import kotlinx.coroutines.CancellationException

@UnstableApi
class TvActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val player = AuralisAudioPlayer.getInstance(applicationContext)
        val library = SurfaceLibrary(applicationContext)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFFD4B8FF), background = Color(0xFF12101A))) {
                TvScreen(library, player)
            }
        }
    }
}

@Composable
private fun TvScreen(library: SurfaceLibrary, player: AuralisAudioPlayer) {
    var section by remember { mutableStateOf(SurfaceLibrary.RECENT) }
    var query by remember { mutableStateOf("") }
    var submittedQuery by remember { mutableStateOf("") }
    var tracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val playlists by produceState(initialValue = emptyList<com.auralis.music.data.local.entity.PlaylistEntity>(), library, section) { value = library.playlists() }
    val current by player.currentTrack.collectAsState()
    val playing by player.isPlaying.collectAsState()
    val buffering by player.isBuffering.collectAsState()
    val playbackError by player.playbackError.collectAsState()
    val position by player.playbackPositionMs.collectAsState()
    val duration by player.durationMs.collectAsState()
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { firstFocus.requestFocus() }
    LaunchedEffect(section, submittedQuery) {
        loading = true; error = false; tracks = emptyList()
        try { tracks = if (section == "search") library.find(submittedQuery) else library.tracks(section) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = true }
        finally { loading = false }
    }
    BackHandler(section.startsWith(SurfaceLibrary.PLAYLIST_PREFIX)) { section = SurfaceLibrary.PLAYLISTS }
    Row(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(32.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        Column(Modifier.width(168.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Auralis", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.headlineMedium)
            TvButton("Recent", Modifier.focusRequester(firstFocus)) { section = SurfaceLibrary.RECENT }
            TvButton("Liked songs") { section = SurfaceLibrary.FAVORITES }
            TvButton("Playlists") { section = SurfaceLibrary.PLAYLISTS }
            TvButton("Downloads") { section = SurfaceLibrary.DOWNLOADS }
            TvButton("Search") { section = "search" }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(when (section) { "search" -> "Search"; SurfaceLibrary.FAVORITES -> "Liked songs"; SurfaceLibrary.RECENT -> "Recently played"; SurfaceLibrary.PLAYLISTS -> "Playlists"; SurfaceLibrary.DOWNLOADS -> "Downloads"; else -> "Playlist" }, style = MaterialTheme.typography.headlineSmall, color = Color.White)
            if (section == "search") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(query, { query = it }, Modifier.weight(1f), singleLine = true, label = { Text("Songs or artists") })
                    TvButton("Find") { submittedQuery = query }
                }
            }
            if (section == SurfaceLibrary.PLAYLISTS) {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(playlists, key = { it.id }) { playlist -> TvButton(playlist.title) { section = SurfaceLibrary.PLAYLIST_PREFIX + playlist.id } }
                }
            } else if (loading) CircularProgressIndicator()
            else if (error || tracks.isEmpty()) Text(if (error) "Unable to load music. Try again." else "No songs here yet.", color = Color.LightGray)
            else LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(tracks) { track ->
                    var focused by remember { mutableStateOf(false) }
                    Button(onClick = { player.playTrack(track, tracks, tracks.indexOf(track)) }, modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }, colors = ButtonDefaults.buttonColors(containerColor = if (focused) MaterialTheme.colorScheme.primary else Color(0xFF282435), contentColor = if (focused) Color.Black else Color.White), shape = RoundedCornerShape(12.dp)) {
                        AsyncImage(track.thumbnail, null, Modifier.size(48.dp), contentScale = ContentScale.Crop)
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(track.artist, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        Column(Modifier.weight(0.85f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            AsyncImage(current?.thumbnail, "Album artwork", Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(18.dp)).background(Color(0xFF282435)), contentScale = ContentScale.Crop)
            Spacer(Modifier.height(14.dp))
            Text(current?.title ?: "Nothing playing", style = MaterialTheme.typography.titleLarge, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(current?.artist.orEmpty(), color = Color.LightGray)
            if (buffering) Text("Loading audio…", color = MaterialTheme.colorScheme.primary)
            playbackError?.let { Text(it, color = MaterialTheme.colorScheme.error, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            if (current != null) {
                LinearProgressIndicator(progress = { (position.toFloat() / duration.coerceAtLeast(1)).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().padding(vertical = 15.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TvButton("Previous") { player.previous() }
                    TvButton(if (playing) "Pause" else "Play") { player.togglePlayPause() }
                    TvButton("Next") { player.next() }
                }
            }
        }
    }
}

@Composable
private fun TvButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Button(onClick, modifier.onFocusChanged { focused = it.isFocused }, colors = ButtonDefaults.buttonColors(containerColor = if (focused) MaterialTheme.colorScheme.primary else Color(0xFF282435), contentColor = if (focused) Color.Black else Color.White), shape = RoundedCornerShape(12.dp)) { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}
