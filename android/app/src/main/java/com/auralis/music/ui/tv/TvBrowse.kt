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
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.catch
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.automirrored.filled.QueueMusic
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
private fun <T> Observe(source: kotlinx.coroutines.flow.Flow<T>, content: @Composable (T) -> Unit) {
    var retry by remember(source) { mutableIntStateOf(0) }
    val result by produceState<Result<T>?>(null, source, retry) {
        value = null
        source.flowOn(Dispatchers.IO).catch { value = Result.failure(it) }
            .collect { value = Result.success(it) }
    }
    val data = result
    when {
        data == null -> CircularProgressIndicator()
        data.isFailure -> TvButton("Couldn’t load music · Retry") { retry++ }
        else -> content(data.getOrThrow())
    }
}

@Composable
private fun Cover(title: String, subtitle: String?, art: String?, round: Boolean = false, active: Boolean = false, click: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = if (round) CircleShape else RoundedCornerShape(12.dp)
    Column(Modifier.width(129.dp).onFocusChanged { focused = it.isFocused }.clickable(onClick = click)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(shape).background(Panel)
            .border(3.dp, if (focused) Accent else Color.Transparent, shape)) {
            Icon(Icons.Default.MusicNote, null, Modifier.align(Alignment.Center).size(34.dp), tint = Muted)
            AsyncImage(art, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (active && !focused) {
                Icon(Icons.Default.GraphicEq, "Current song",
                    Modifier.align(Alignment.BottomEnd).padding(8.dp).background(Night.copy(.82f), CircleShape)
                        .padding(6.dp).size(20.dp), tint = Accent)
            }
            if (focused) {
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(.52f)))))
                Icon(if (round) Icons.Default.Person else Icons.Default.PlayArrow, null,
                    Modifier.align(Alignment.BottomEnd).padding(12.dp).background(Accent, CircleShape).padding(7.dp).size(23.dp),
                    tint = Night)
            }
        }
        Text(title, color = if (focused || active) Accent else Color.White, fontSize = 15.sp,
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
                    open(TvCollection(
                        album.title,
                        kotlinx.coroutines.flow.flow { emit(models.searchRepository.getAlbumTracks(album)) },
                        TvRelease(album.thumbnail, album.author, "tv:remote:" + album.id)
                    ))
                }
            }
        }
    }
}

@Composable
internal fun TvHome(home: HomeViewModel, models: AppViewModelProvider, library: SurfaceLibrary, options: TvOptions, currentId: String?, open: Open, play: Play, search: () -> Unit) {
    val state by home.uiState.collectAsState()
    val history by remember(library) { library.observeTracks(SurfaceLibrary.RECENT).flowOn(Dispatchers.IO) }
        .collectAsState(initial = emptyList())
    LazyColumn(Modifier.fillMaxSize()) {
        val recent = (history.take(20) + state.keepListening).distinctBy { it.id }.take(20)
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
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Recents", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                ActionIcon(
                    if (options.compactRecents) Icons.Default.GridView else Icons.Default.ViewList,
                    if (options.compactRecents) "Show covers" else "Show compact rows"
                ) {
                    options.compactRecents = !options.compactRecents
                    options.save()
                }
            }
            if (options.compactRecents) {
                CompactTracks(recent, currentId, play)
            } else {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(bottom = 14.dp)) {
                    itemsIndexed(recent) { index, song ->
                        Cover(song.title, song.artist, song.thumbnail, active = song.id == currentId) { play(recent, index) }
                    }
                }
            }
        }
        if (state.quickPicks.isNotEmpty()) item {
            Text("Quick picks", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Medium)
            CompactTracks(state.quickPicks, currentId, play)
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
        Observe(remember(models) { kotlinx.coroutines.flow.flow { emit(models.innerTubeClient.getExplore()) } }) { sections ->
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
        open(TvCollection(artist.name, kotlinx.coroutines.flow.flowOf(emptyList()), artist = artist))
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
private fun TvArtistPage(artist: Artist, models: AppViewModelProvider, back: () -> Unit, open: Open, play: Play) {
    val focus = remember { FocusRequester() }
    val source = remember(artist.id) {
        kotlinx.coroutines.flow.flow { emit(models.searchRepository.getArtistPage(artist)) }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            Heading(artist.name)
            TvButton("Back", Modifier.focusRequester(focus), onClick = back)
        }
        LaunchedEffect(Unit) { focus.requestFocus() }
        Observe(source) { page ->
            if (page == null) {
                Text("Artist details unavailable.", color = Muted)
            } else {
                var allAlbums by remember { mutableStateOf<List<PlaylistResult>?>(null) }
                var allSingles by remember { mutableStateOf<List<PlaylistResult>?>(null) }
                var loading by remember { mutableStateOf<String?>(null) }
                var error by remember { mutableStateOf<String?>(null) }
                val scope = rememberCoroutineScope()
                LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(22.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            AsyncImage(page.artist.thumbnail ?: artist.thumbnail ?: page.bannerUrl, null,
                                Modifier.size(126.dp).clip(CircleShape).background(Frost), contentScale = ContentScale.Crop)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(page.monthlyAudience ?: page.subscribers ?: "Artist", color = Muted, fontSize = 15.sp)
                                if (!page.description.isNullOrBlank()) Text(page.description.orEmpty(), color = Color.White,
                                    maxLines = 3, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
                                if (page.topSongs.isNotEmpty()) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        TvButton("Play popular songs", icon = Icons.Default.PlayArrow) { play(page.topSongs, 0) }
                                        TvButton("Shuffle", icon = Icons.Default.Shuffle) { play(page.topSongs.shuffled(), 0) }
                                    }
                                }
                            }
                        }
                    }
                    songs("Popular songs", page.topSongs, play)
                    if (page.albumsMore != null && allAlbums == null) item {
                        TvButton(if (loading == "albums") "Loading albums…" else "Show all albums",
                            enabled = loading == null) {
                            scope.launch {
                                loading = "albums"; error = null
                                try {
                                    allAlbums = models.innerTubeClient.getArtistReleases(checkNotNull(page.albumsMore), artist.name)
                                        .ifEmpty { page.albums }
                                } catch (e: CancellationException) { throw e }
                                catch (_: Exception) { error = "Couldn't load all albums. Try again." }
                                finally { loading = null }
                            }
                        }
                    }
                    albums("Albums", allAlbums ?: page.albums, models, open)
                    if (page.singlesMore != null && allSingles == null) item {
                        TvButton(if (loading == "singles") "Loading singles…" else "Show all singles & EPs",
                            enabled = loading == null) {
                            scope.launch {
                                loading = "singles"; error = null
                                try {
                                    allSingles = models.innerTubeClient.getArtistReleases(checkNotNull(page.singlesMore), artist.name)
                                        .ifEmpty { page.singles }
                                } catch (e: CancellationException) { throw e }
                                catch (_: Exception) { error = "Couldn't load all singles. Try again." }
                                finally { loading = null }
                            }
                        }
                    }
                    albums("Singles & EPs", allSingles ?: page.singles, models, open)
                    page.shelves.forEach { shelf ->
                        songs(shelf.title, shelf.tracks, play)
                        albums(shelf.title, shelf.playlists, models, open)
                    }
                    if (page.similarArtists.isNotEmpty()) item {
                        Shelf("Similar artists") {
                            items(page.similarArtists) { similar ->
                                Cover(similar.name, similar.subscribers, similar.thumbnail, true) {
                                    open(TvCollection(similar.name, kotlinx.coroutines.flow.flowOf(emptyList()), artist = similar))
                                }
                            }
                        }
                    }
                    error?.let { message -> item { Text(message, color = Muted) } }
                }
            }
        }
    }
}

@Composable
internal fun TvLibrary(library: SurfaceLibrary, models: AppViewModelProvider, open: Open) {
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
                    .clickable { open(TvCollection(label, library.observeTracks(id), downloads = id == SurfaceLibrary.DOWNLOADS)) }.padding(14.dp),
                    verticalArrangement = Arrangement.SpaceBetween) {
                    Icon(icon, null, tint = if (focused) Night else tint)
                    Text(label, color = if (focused) Night else Color.White, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Observe(remember(library) { library.observePlaylists() }) { playlists ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Playlists", color = Color.White, fontSize = 19.sp)
                CreateTvPlaylistButton(models.libraryRepository)
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(15.dp)) {
                if (playlists.isEmpty()) item { Text("Your saved playlists will appear here.", color = Muted) }
                items(playlists.chunked(5)) { group ->
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        group.forEach { playlist ->
                            Cover(playlist.title, playlist.description, playlist.coverUrl) {
                                open(TvCollection(
                                    playlist.title,
                                    library.observeTracks(SurfaceLibrary.PLAYLIST_PREFIX + playlist.id),
                                    TvRelease(playlist.coverUrl, playlist.description, playlist.id, localPlaylist = true)
                                ))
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
internal fun TvDetail(detail: TvCollection, models: AppViewModelProvider, player: PlayerViewModel, back: () -> Unit, open: Open, play: Play) {
    if (detail.artist != null) {
        key(detail.artist.id) { TvArtistPage(detail.artist, models, back, open, play) }
        return
    }
    if (detail.downloads) {
        TvDownloads(back, play)
        return
    }
    if (detail.release != null) {
        key(detail) {
            if (detail.release.localPlaylist) {
                Observe(remember(detail.release.id) { models.libraryRepository.getPlaylist(detail.release.id) }) { playlist ->
                    if (playlist == null) {
                        TvButton("Back", onClick = back)
                    } else {
                        ReleasePage(playlist.title, detail.release.copy(cover = playlist.coverUrl, subtitle = playlist.description),
                            playlist.tracks, player, back, play)
                    }
                }
            } else Observe(detail.songs) { songs ->
                ReleasePage(detail.title, detail.release, songs, player, back, play)
            }
        }
        return
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    var playing by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Heading(detail.title)
        TvButton("Back", Modifier.focusRequester(focus), onClick = back)
        Observe(detail.songs) { songs ->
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

private fun List<Track>.releaseSummary(): String {
    val count = if (size == 1) "1 song" else "$size songs"
    val seconds = sumOf { it.duration.toLong().coerceAtLeast(0) }
    return when {
        seconds == 0L -> count
        seconds < 60 -> "$count, $seconds sec"
        seconds < 3600 -> "$count, ${seconds / 60} min"
        else -> "$count, ${seconds / 3600} hr ${seconds / 60 % 60} min"
    }
}

@Composable
private fun ReleasePage(
    title: String,
    release: TvRelease,
    songs: List<Track>,
    player: PlayerViewModel,
    back: () -> Unit,
    play: Play
) {
    val state by player.uiState.collectAsState()
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val initial = remember { FocusRequester() }
    var entered by remember { mutableStateOf(false) }
    var added by remember(songs) { mutableStateOf(false) }
    val summary = remember(songs) { songs.releaseSummary() }
    val artwork = release.cover?.takeIf { it.isNotBlank() }
        ?: songs.firstOrNull { !it.thumbnail.isNullOrBlank() }?.thumbnail
    LazyColumn(Modifier.fillMaxSize(), state = list,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp)) {
        item(key = "header") {
            Row(Modifier.fillMaxWidth().padding(bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(28.dp),
                verticalAlignment = Alignment.Bottom) {
                val shape = RoundedCornerShape(10.dp)
                Box(Modifier.size(202.dp).shadow(16.dp, shape).clip(shape).background(Panel),
                    contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.MusicNote, null, Modifier.size(56.dp), tint = Muted)
                    AsyncImage(artwork, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
                Column(Modifier.weight(1f)) {
                    Text(title, color = Color.White, fontWeight = FontWeight.ExtraBold,
                        fontSize = 31.sp, lineHeight = 36.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (!release.subtitle.isNullOrBlank()) {
                        Text(release.subtitle, Modifier.padding(top = 5.dp), fontSize = 16.sp,
                            color = Color(0xFFFF7080), fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(summary, Modifier.padding(top = 3.dp), color = Color.White.copy(.78f), fontSize = 14.sp)
                    Spacer(Modifier.height(19.dp))
                    if (songs.isEmpty()) {
                        TvButton("Back", Modifier.focusRequester(initial), onClick = back)
                    } else {
                        Row(Modifier.onFocusChanged {
                            if (it.hasFocus && list.firstVisibleItemScrollOffset > 0) {
                                scope.launch { list.animateScrollToItem(0) }
                            }
                        }.focusGroup(), horizontalArrangement = Arrangement.spacedBy(18.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            ReleaseAction(Icons.Default.Shuffle, "Shuffle") {
                                player.setShuffle(true)
                                play(songs.shuffled(), 0)
                            }
                            ReleaseAction(Icons.Default.PlayArrow, "Play all", Modifier.focusRequester(initial), primary = true) {
                                player.setShuffle(false)
                                play(songs, 0)
                            }
                            ReleaseAction(if (added) Icons.Default.Check else Icons.AutoMirrored.Filled.QueueMusic,
                                if (added) "Added to queue" else "Add to queue") {
                                if (!added) {
                                    player.addToQueue(songs)
                                    added = true
                                }
                            }
                            PlaylistDownloadAction(release.id, title, songs)
                        }
                    }
                    if (release.localPlaylist) {
                        Spacer(Modifier.height(6.dp))
                        RenameTvPlaylistButton(release.id, title)
                    }
                    LaunchedEffect(Unit) {
                        if (!entered) {
                            initial.requestFocus()
                            entered = true
                        }
                    }
                }
            }
        }
        itemsIndexed(songs, key = { index, track -> "$index:${track.id}" }) { index, song ->
            ReleaseTrack(song, state.currentTrack?.id == song.id, index < songs.lastIndex,
                playlistId = release.id.takeIf { release.localPlaylist }) {
                play(songs, index)
            }
        }
    }
}

@Composable
internal fun ReleaseAction(
    icon: ImageVector, label: String, modifier: Modifier = Modifier,
    primary: Boolean = false, click: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val fill = when {
        primary -> Color(0xFFED344E)
        focused -> Color.White
        else -> Color.White.copy(.16f)
    }
    Box(modifier.size(if (primary) 58.dp else 43.dp).clip(CircleShape).background(fill)
        .then(if (focused) Modifier.border(3.dp, Color.White, CircleShape) else Modifier)
        .onFocusChanged { focused = it.isFocused }.clickable(onClick = click),
        contentAlignment = Alignment.Center) {
        Icon(icon, label, Modifier.size(if (primary) 32.dp else 21.dp),
            tint = if (focused && !primary) Night else Color.White)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ReleaseTrack(song: Track, current: Boolean, divider: Boolean, playlistId: String? = null, play: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    if (menu) TvSongDownloadMenu(song, playlistId = playlistId) { menu = false }
    var focused by remember { mutableStateOf(false) }
    val rowFocus = remember { FocusRequester() }
    val menuFocus = remember { FocusRequester() }
    val ink = if (focused) Night else Color.White
    Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(9.dp))
            .background(if (focused) Color.White else Color.Transparent)
            .focusRequester(rowFocus)
            .focusProperties { right = menuFocus }
            .onFocusChanged { focused = it.isFocused }
            .combinedClickable(onClick = play, onLongClick = { menu = true }).padding(horizontal = 11.dp),
            horizontalArrangement = Arrangement.spacedBy(11.dp), verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(song.thumbnail, null, Modifier.size(34.dp).clip(RoundedCornerShape(5.dp))
                .background(Frost), contentScale = ContentScale.Crop)
            Column(Modifier.weight(1f)) {
                Text(song.title, color = ink, fontSize = 15.sp, lineHeight = 18.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(song.artist, color = ink.copy(.72f), fontSize = 13.sp, lineHeight = 16.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (current) Icon(Icons.Default.GraphicEq, "Current song", Modifier.size(18.dp), tint = ink)
            if (song.duration > 0) Text("%d:%02d".format(song.duration / 60, song.duration % 60),
                color = ink.copy(.76f), fontSize = 13.sp)
        }
        ActionIcon(Icons.Default.MoreHoriz, "Song options",
            Modifier.focusRequester(menuFocus).focusProperties { left = rowFocus }) { menu = true }
    }
    if (divider) HorizontalDivider(Modifier.padding(start = 56.dp, end = 11.dp), color = Color.White.copy(.12f))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SongRow(song: Track, index: Int, active: Boolean, modifier: Modifier = Modifier, compact: Boolean = false, click: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    if (menu) TvSongDownloadMenu(song) { menu = false }
    var focused by remember { mutableStateOf(false) }
    Row(modifier.fillMaxWidth().then(if (compact) Modifier.height(52.dp) else Modifier).clip(RoundedCornerShape(12.dp))
        .background(if (focused) Color.White.copy(.21f) else if (active) Accent.copy(.11f) else Color.Transparent)
        .onFocusChanged { focused = it.isFocused }.combinedClickable(onClick = click, onLongClick = { menu = true }).padding(horizontal = 7.dp, vertical = if (compact) 4.dp else 7.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (!compact && (focused || active)) Icon(if (focused) Icons.Default.PlayArrow else Icons.Default.GraphicEq, null,
            Modifier.size(21.dp), tint = Accent)
        else if (!compact) Text((index + 1).toString(), Modifier.width(21.dp), color = Muted, fontSize = 13.sp)
        AsyncImage(song.thumbnail, null, Modifier.size(if (compact) 40.dp else 43.dp).clip(RoundedCornerShape(7.dp)), contentScale = ContentScale.Crop)
        Column(Modifier.weight(1f)) {
            Text(song.title, color = if (active) Accent else Color.White, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp, lineHeight = 18.sp)
            Text(song.artist, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, lineHeight = 16.sp)
        }
        if (song.duration > 0) Text("%d:%02d".format(song.duration / 60, song.duration % 60), color = Muted, fontSize = 13.sp)
    }
}

@Composable
private fun CompactTracks(tracks: List<Track>, currentId: String?, play: Play) {
    val columns = remember(tracks) { tracks.chunked(3) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val spacing = 14.dp
        val columnWidth = (maxWidth - spacing * 2) / 3
        LazyRow(horizontalArrangement = Arrangement.spacedBy(spacing), contentPadding = PaddingValues(bottom = 8.dp)) {
            itemsIndexed(columns) { group, songs ->
                Column(Modifier.width(columnWidth)) {
                    songs.forEachIndexed { i, song ->
                        val index = group * 3 + i
                        SongRow(song, index, song.id == currentId, compact = true) { play(tracks, index) }
                    }
                }
            }
        }
    }
}
