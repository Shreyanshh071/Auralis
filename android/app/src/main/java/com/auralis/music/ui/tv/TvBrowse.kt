package com.auralis.music.ui.tv

import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.auralis.music.domain.model.*
import com.auralis.music.service.SurfaceLibrary
import com.auralis.music.ui.viewmodel.*
import kotlinx.coroutines.*

private typealias Play = (List<Track>, Int) -> Unit
private typealias Open = (TvCollection) -> Unit

@Composable
private fun <T> Load(key: Any, fetch: suspend () -> T, content: @Composable (T) -> Unit) {
    var retry by remember(key) { mutableIntStateOf(0) }
    val result by produceState<Result<T>?>(null, key, retry) {
        value = null
        try {
            value = Result.success(withContext(Dispatchers.IO) { fetch() })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            value = Result.failure(e)
        }
    }
    val data = result
    when {
        data == null -> CircularProgressIndicator()
        data.isFailure -> TvButton("Couldn’t load music · Retry") { retry++ }
        else -> content(data.getOrThrow())
    }
}

@Composable
private fun Cover(title: String, subtitle: String?, art: String?, round: Boolean = false, click: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = if (round) CircleShape else RoundedCornerShape(12.dp)
    Column(Modifier.width(129.dp).onFocusChanged { focused = it.isFocused }.clickable(onClick = click)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(shape).background(Panel)
            .border(3.dp, if (focused) Accent else Color.Transparent, shape)) {
            Icon(Icons.Default.MusicNote, null, Modifier.align(Alignment.Center).size(34.dp), tint = Muted)
            AsyncImage(art, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (focused) {
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(.52f)))))
                Icon(if (round) Icons.Default.Person else Icons.Default.PlayArrow, null,
                    Modifier.align(Alignment.BottomEnd).padding(12.dp).background(Accent, CircleShape).padding(7.dp).size(23.dp),
                    tint = Night)
            }
        }
        Text(title, color = if (focused) Accent else Color.White, fontSize = 15.sp,
            fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp))
        if (!subtitle.isNullOrBlank()) Text(subtitle, color = Muted, fontSize = 12.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Shelf(title: String, content: LazyListScope.() -> Unit) {
    Text(title, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Medium)
    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(top = 9.dp, bottom = 18.dp), content = content)
}

private fun LazyListScope.songs(title: String, tracks: List<Track>, play: Play) {
    if (tracks.isNotEmpty()) item {
        Shelf(title) {
            itemsIndexed(tracks) { index, song ->
                Cover(song.title, song.artist, song.thumbnail) { play(tracks, index) }
            }
        }
    }
}

private fun LazyListScope.albums(
    title: String, albums: List<PlaylistResult>, models: AppViewModelProvider, open: Open
) {
    if (albums.isNotEmpty()) item {
        Shelf(title) {
            items(albums) { album ->
                Cover(album.title, album.author, album.thumbnail) {
                    open(TvCollection(album.title) { models.searchRepository.getAlbumTracks(album) })
                }
            }
        }
    }
}

@Composable
internal fun TvHome(home: HomeViewModel, models: AppViewModelProvider, open: Open, play: Play, search: () -> Unit) {
    val state by home.uiState.collectAsState()
    LazyColumn(Modifier.fillMaxSize()) {
        val recent = state.keepListening.ifEmpty { state.recentTracks.map { it.track } }
        item {
            Row(Modifier.fillMaxWidth().padding(bottom = 7.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Heading(when (java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)) {
                    in 0..4 -> "Good night"
                    in 5..11 -> "Good morning"
                    in 12..17 -> "Good afternoon"
                    else -> "Good evening"
                })
                TvButton("Find music", Modifier.width(202.dp), Icons.Default.Search, onClick = search)
            }
        }
        if (recent.isNotEmpty()) item {
            Text("Recents", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(bottom = 8.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(bottom = 17.dp)) {
                itemsIndexed(recent) { index, song -> Cover(song.title, song.artist, song.thumbnail) { play(recent, index) } }
            }
        }
        if (state.quickPicks.isNotEmpty()) item {
            Shelf("Quick picks") {
                itemsIndexed(state.quickPicks.chunked(3)) { group, songs ->
                    Column(Modifier.width(340.dp)) {
                        songs.forEachIndexed { i, song ->
                            SongRow(song, group * 3 + i, false) { play(state.quickPicks, group * 3 + i) }
                        }
                    }
                }
            }
        }
        songs("Daily discovery", state.dailyDiscover.map { it.recommendation }, play)
        state.similarRecommendations.forEach { group ->
            songs(group.artistName?.let { "More like $it" } ?: "Recommended for you", group.items, play)
        }
        val top = state.topPlayedTracks.map { it.track }
        if (top.map { it.id }.toSet() != state.recentTracks.map { it.track.id }.toSet()) {
            songs("On repeat", top, play)
        }
        songs("Rediscover", state.forgottenFavorites, play)
        albums("Community playlists", state.communityPlaylists, models, open)
        state.dynamicSections.forEach {
            songs(it.title, it.items, play)
            albums(it.title, it.albums, models, open)
        }
        item {
            if (state.isLoading) CircularProgressIndicator()
            else TvButton("Refresh home") { home.refresh() }
        }
    }
}

@Composable
internal fun TvExplore(models: AppViewModelProvider, open: Open, play: Play) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Heading("Explore")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Pop", "Rock", "Chill", "Workout", "Party").forEach { label ->
                TvButton(label) {
                    open(TvCollection(label) { models.searchRepository.searchSongs("$label music") })
                }
            }
        }
        Load(Unit, { models.innerTubeClient.getExplore() }) { sections ->
            LazyColumn(Modifier.fillMaxSize()) {
                sections.forEach {
                    songs(it.title, it.items, play)
                    albums(it.title, it.albums, models, open)
                }
                if (sections.isEmpty()) item { Text("Choose a category above to explore music.", color = Muted) }
            }
        }
    }
}

@Composable
internal fun TvSearch(models: AppViewModelProvider, open: Open, play: Play) {
    val vm = remember(models) { models.getSearchViewModel() }
    val state by vm.uiState.collectAsState()
    val field = remember { FocusRequester() }
    val filters = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var category by rememberSaveable { mutableStateOf("All") }
    val search = models.searchRepository
    LaunchedEffect(Unit) {
        if (state.hasSubmittedSearch) filters.requestFocus() else field.requestFocus()
    }
    fun submit(query: String) {
        if (query.isBlank()) return
        keyboard?.hide()
        category = "All"
        vm.performSearch(query)
        filters.requestFocus()
    }
    fun artistPage(artist: Artist) {
        open(TvCollection(artist.name) { search.getArtistPage(artist)?.topSongs.orEmpty() })
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(state.query, vm::onQueryChange, Modifier.weight(1f).focusRequester(field)
                .onPreviewKeyEvent {
                    if (it.type == KeyEventType.KeyDown && it.key == Key.DirectionDown) {
                        keyboard?.hide()
                        filters.requestFocus()
                        true
                    } else false
                }, singleLine = true, shape = CircleShape,
                leadingIcon = { Icon(Icons.Default.Search, null, tint = Muted) },
                placeholder = { Text("Find songs, artists, albums and playlists") },
                colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = Frost, unfocusedContainerColor = Frost,
                    unfocusedBorderColor = Color.Transparent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submit(state.query) }))
            if (state.query.isNotEmpty()) ActionIcon(Icons.Default.Close, "Clear search") {
                vm.clearSearch()
                field.requestFocus()
            }
            TvButton("Search", enabled = state.query.isNotBlank()) { submit(state.query) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf("All", "Songs", "Artists", "Albums", "Playlists").forEach { label ->
                TvButton(label, if (label == category) Modifier.focusRequester(filters) else Modifier,
                    selected = label == category) {
                    if (!state.hasSubmittedSearch) submit(state.query)
                    category = label
                }
            }
            if (state.isSearching) CircularProgressIndicator(Modifier.size(20.dp))
        }
        val results = state.searchResults
        val submitted = state.hasSubmittedSearch
        val artists = if (submitted) results.artists else state.liveArtistSuggestions
        val tracks = if (submitted) results.songs else state.liveSongRecommendations
        key(category, submitted, state.query) {
            LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (state.query.isBlank()) {
                    item { Heading(if (state.recentQueries.isEmpty()) "Find music" else "Recent searches") }
                    items(state.recentQueries) { query ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            NavItem(query, Icons.Default.History, modifier = Modifier.weight(1f)) { submit(query) }
                            ActionIcon(Icons.Default.Close, "Remove $query") { vm.removeRecentQuery(query) }
                        }
                    }
                } else {
                    if (!submitted && state.suggestions.isNotEmpty()) item {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(state.suggestions) { term -> TvButton(term, icon = Icons.Default.Search) { submit(term) } }
                        }
                    }
                    if (category == "All" || category == "Songs") {
                        val songs = if (category == "All" && submitted) tracks.take(4) else tracks
                        if (songs.isNotEmpty()) item { Heading(if (submitted) "Songs" else "Top matches") }
                        itemsIndexed(songs) { i, song -> SongRow(song, i, false) { play(tracks, i) } }
                    }
                    if ((category == "Artists" || category == "All") && artists.isNotEmpty()) item {
                        Shelf("Artists") {
                            items(artists) { artist -> Cover(artist.name, artist.subscribers, artist.thumbnail, true) { artistPage(artist) } }
                        }
                    }
                    if (submitted) {
                        if (category == "All" || category == "Albums") albums("Albums", results.albums, models, open)
                        if (category == "All" || category == "Playlists") albums("Playlists", results.playlists, models, open)
                        if (!state.isSearching && when (category) {
                            "Songs" -> tracks.isEmpty()
                            "Artists" -> artists.isEmpty()
                            "Albums" -> results.albums.isEmpty()
                            "Playlists" -> results.playlists.isEmpty()
                            else -> tracks.isEmpty() && artists.isEmpty() && results.albums.isEmpty() && results.playlists.isEmpty()
                        }) item { TvButton("No matches · Retry") { submit(state.query) } }
                    }
                }
            }
        }
    }
}

@Composable
internal fun TvLibrary(library: SurfaceLibrary, open: Open) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Heading("Your library")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf(
                Triple("Liked songs", Icons.Default.Favorite, SurfaceLibrary.FAVORITES),
                Triple("Downloads", Icons.Default.Download, SurfaceLibrary.DOWNLOADS),
                Triple("Recent", Icons.Default.History, SurfaceLibrary.RECENT),
                Triple("Top played", Icons.Default.GraphicEq, SurfaceLibrary.TOP_PLAYED)
            ).forEachIndexed { i, (label, icon, id) ->
                var focused by remember { mutableStateOf(false) }
                val tint = listOf(Color(0xFFF1AD9D), Accent, Color(0xFFFFC7AA), Color(0xFFA4C6FF))[i]
                Column(Modifier.weight(1f).height(91.dp).clip(RoundedCornerShape(14.dp))
                    .background(Brush.linearGradient(if (focused) listOf(tint, Color.White)
                        else listOf(tint.copy(.32f), tint.copy(.08f))))
                    .onFocusChanged { focused = it.isFocused }
                    .clickable { open(TvCollection(label) { library.tracks(id) }) }.padding(14.dp),
                    verticalArrangement = Arrangement.SpaceBetween) {
                    Icon(icon, null, tint = if (focused) Night else tint)
                    Text(label, color = if (focused) Night else Color.White, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Load(Unit, { library.playlists() }) { playlists ->
            Text("Playlists", color = Color.White, fontSize = 19.sp)
            LazyColumn(verticalArrangement = Arrangement.spacedBy(15.dp)) {
                if (playlists.isEmpty()) item { Text("Your saved playlists will appear here.", color = Muted) }
                items(playlists.chunked(5)) { group ->
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        group.forEach { playlist ->
                            Cover(playlist.title, playlist.description, playlist.coverUrl) {
                                open(TvCollection(playlist.title) { library.tracks(SurfaceLibrary.PLAYLIST_PREFIX + playlist.id) })
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Empty() = Text("No results here yet.", color = Muted)

@Composable
internal fun TrackList(tracks: List<Track>, play: Play, active: Int = -1) {
    val list = rememberLazyListState(initialFirstVisibleItemIndex = active.coerceAtLeast(0))
    val initialFocus = remember { FocusRequester() }
    val initialIndex = remember { active }
    val hasFocused = remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxWidth(), state = list, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (tracks.isEmpty()) item { Empty() }
        itemsIndexed(tracks) { index, song ->
            val modifier = if (index == initialIndex) Modifier.focusRequester(initialFocus) else Modifier
            if (index == initialIndex && !hasFocused.value) {
                LaunchedEffect(Unit) {
                    initialFocus.requestFocus()
                    hasFocused.value = true
                }
            }
            SongRow(song, index, index == active, modifier) { play(tracks, index) }
        }
    }
}

@Composable
internal fun TvDetail(detail: TvCollection, player: PlayerViewModel, back: () -> Unit, play: Play) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    var playing by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Heading(detail.title)
        TvButton("Back", Modifier.focusRequester(focus), onClick = back)
        Load(detail, detail.load) { songs ->
            if (songs.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TvButton("Play all") { player.setShuffle(false); play(songs, 0) }
                    TvButton("Shuffle") { player.setShuffle(true); play(songs.shuffled(), 0) }
                    TvButton(if (playing) "Added to queue" else "Add to queue", enabled = !playing) {
                        player.addToQueue(songs)
                        playing = true
                    }
                }
            }
            TrackList(songs, play)
        }
    }
}

@Composable
private fun SongRow(song: Track, index: Int, active: Boolean, modifier: Modifier = Modifier, click: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
        .background(if (focused) Color.White.copy(.21f) else if (active) Accent.copy(.11f) else Color.Transparent)
        .onFocusChanged { focused = it.isFocused }.clickable(onClick = click).padding(7.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (focused || active) Icon(if (focused) Icons.Default.PlayArrow else Icons.Default.GraphicEq, null,
            Modifier.size(21.dp), tint = Accent)
        else Text((index + 1).toString(), Modifier.width(21.dp), color = Muted, fontSize = 13.sp)
        AsyncImage(song.thumbnail, null, Modifier.size(43.dp).clip(RoundedCornerShape(7.dp)), contentScale = ContentScale.Crop)
        Column(Modifier.weight(1f)) {
            Text(song.title, color = if (active) Accent else Color.White, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp)
            Text(song.artist, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp)
        }
        if (song.duration > 0) Text("%d:%02d".format(song.duration / 60, song.duration % 60), color = Muted, fontSize = 13.sp)
    }
}
