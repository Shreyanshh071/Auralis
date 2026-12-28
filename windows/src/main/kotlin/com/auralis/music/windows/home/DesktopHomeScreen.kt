package com.auralis.music.windows.home

import com.auralis.music.ui.i18n.desktopText

import androidx.compose.ui.text.withStyle


import com.auralis.music.ui.components.clickable
import com.auralis.music.windows.expandingCardClick
import com.auralis.music.ui.components.IconButton
import com.auralis.music.ui.components.FilledIconButton
import com.auralis.music.ui.components.TextButton
import com.auralis.music.ui.components.TrackQueueShortcut
import com.auralis.music.ui.components.secondaryClick

import androidx.compose.ui.layout.layout

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawBehind

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.auralis.music.domain.model.*
import com.auralis.music.ui.viewmodel.HomeUiState
import java.time.LocalTime
import androidx.compose.foundation.lazy.itemsIndexed
import kotlinx.coroutines.flow.collectLatest

/** Windows-only Home: bounded cards, readable titles and responsive desktop columns. */
@Composable
internal fun DesktopHomeScreen(
    state: HomeUiState,
    currentTrackId: String? = null,
    isPlaying: Boolean = false,
    onPlay: (Track, List<Track>) -> Unit,
    onShortcut: (SpeedDialItem) -> Unit,
    onAlbum: (PlaylistResult) -> Unit,
    onMenu: (Track) -> Unit,
    onSearch: () -> Unit,
    onSurprise: () -> Unit,
    onChip: (HomeChip?) -> Unit,
    onAlbumMenu: (PlaylistResult) -> Unit = {},
    onUnpinShortcut: (SpeedDialItem) -> Unit = {},
    shortcutCandidates: List<SpeedDialItem> = emptyList(),
    onPinShortcut: (SpeedDialItem) -> Unit = {},
    playlistCovers: Map<String, Playlist> = emptyMap(),
    onShortcutMenu: (SpeedDialItem) -> Unit = {},
    modifier: Modifier = Modifier,
    findMusic: (@Composable () -> Unit)? = null,
    onRefresh: () -> Unit = {},
    youtubeConnected: Boolean = false,
    newcomer: Boolean = false,
    onConnectYouTube: () -> Unit = {},
    recentsGrid: Boolean = false,
    onToggleRecents: () -> Unit = {},
    loadingMore: Boolean = false,
    canLoadMore: Boolean = false,
    loadMoreFailed: Boolean = false,
    onLoadMore: () -> Unit = {},
    moreSections: List<HomeSection> = emptyList(),
    serviceShelves: List<DesktopHomeShelf>? = null, serviceRecents: List<Track>? = null,
    serviceLoading: Boolean = false, serviceError: String? = null, libraryShelf: List<PlaylistResult> = emptyList(),
    tasteShelf: DesktopHomeShelf? = null,
    /** The listener's most-played songs, shown as Quick picks above Albums & singles. */
    quickPicks: List<Track> = emptyList(),
    /** The listener's most-played artists (Familiar Artists, in place of Quick picks). */
    familiarArtists: List<FamiliarArtist> = emptyList(),
    greetingName: String? = null,
    greetingPalette: com.auralis.music.ui.theme.ArtworkPalette = com.auralis.music.ui.theme.DefaultArtworkPalette,
    onOpenFamiliarArtist: (FamiliarArtist) -> Unit = {},
    familiarActions: FamiliarArtistActions? = null,
    favoriteIds: Set<String> = emptySet(),
    onToggleFavorite: (Track) -> Unit = {},
    onAddToQueue: ((Track) -> Unit)? = null,
    clockArtwork: String? = null
) {
    val content = remember(state, moreSections, tasteShelf) { desktopHomeContent(state, moreSections, tasteShelf) }
    val colors = MaterialTheme.colorScheme
    val scroll = rememberLazyListState()
    val archScroll = rememberLazyListState()
    val archHover = remember { MutableInteractionSource() }
    val overArch by archHover.collectIsHoveredAsState()
    val library = remember(libraryShelf) { libraryShelf.distinctBy { it.id } }
    val loadingScroll = rememberLazyListState()
    // Share the entrance between both login routes. Remember revealed rows so playback,
    // portrait updates and scrolling back to a shelf never restart its animation.
    val revealedSections = remember(newcomer, youtubeConnected) { HomeFeedEntrance(scroll) }
    val scrollHover = remember { MutableInteractionSource() }
    val scrollHovered by scrollHover.collectIsHoveredAsState()
    val scrollbarAlpha by animateFloatAsState(if (scrollHovered) 1f else 0f, tween(160))
    val recents = remember(serviceRecents, content.recents) {
        val raw = serviceRecents ?: content.recents
        com.auralis.music.domain.recommendations.TrackDeduplicator.deduplicateTracks(raw)
    }
    val rawShelves = serviceShelves ?: buildList {
        addAll(content.shelves)
        if (content.picks.isNotEmpty()) add(DesktopHomeShelf("quick-picks", "Quick picks", tracks = content.picks))
    }
    val disliked = com.auralis.music.ui.components.LocalSongRatings.current?.disliked.orEmpty()
    val shelves = remember(rawShelves, disliked) { filterSongRecommendations(rawShelves, disliked) }
    val visiblePicks = remember(quickPicks, disliked) { quickPicks.filterNot { it.id in disliked } }
    // Keep offscreen image decoding out of the first visible frames and cancel
    // speculative loads while a page, overlay or player is moving.
    val prefetchPaused = com.auralis.music.ui.player.LocalTransientVisualsPaused.current
    LaunchedEffect(scroll, shelves, recents, recentsGrid, prefetchPaused) {
        val shelfIndices = shelves.mapIndexed { index, shelf -> shelf.id to index }.toMap()
        snapshotFlow {
            val visible = scroll.layoutInfo.visibleItemsInfo
            val lastShelf = visible.mapNotNull { (it.key as? String)?.let(shelfIndices::get) }.maxOrNull()
            if (prefetchPaused.value || scroll.isScrollInProgress) null
            else (lastShelf?.plus(1) ?: 0) to visible.any { it.key == "recents" }
        }.collectLatest { target ->
            val (next, warmRecents) = target ?: return@collectLatest
            kotlinx.coroutines.delay(850)
            if (warmRecents) {
                val recentCovers = recents.take(16).map { it.thumbnail to it.id }
                if (recentsGrid) prefetchHomeArtwork(recentCovers) else prefetchHomeArtwork(recentCovers, HOME_ROW_PX)
            }
            prefetchHomeArtwork(shelves.subList(next, minOf(next + 2, shelves.size)).flatMap { shelf ->
                shelf.tracks.take(12).map { it.thumbnail to it.id } +
                    shelf.albums.take(10).map { it.thumbnail to null }
            })
        }
    }
    val loadMore by rememberUpdatedState(onLoadMore)
    LaunchedEffect(scroll, loadingMore, canLoadMore, loadMoreFailed) {
        if (canLoadMore && !loadingMore && !loadMoreFailed) snapshotFlow {
            val layout = scroll.layoutInfo
            layout.totalItemsCount > 0 && (layout.visibleItemsInfo.lastOrNull()?.index ?: -1) >= layout.totalItemsCount - 3
        }.collect { nearEnd -> if (nearEnd) loadMore() }
    }
    val idle = currentTrackId == null && colors.background.luminance() < .5f
    BoxWithConstraints(modifier.fillMaxSize().hoverable(scrollHover).then(if (idle) Modifier.background(Color(0xFF202020)) else Modifier)) {
        val recentColumns = when {
            maxWidth >= 1300.dp -> 4
            maxWidth >= 900.dp -> 3
            maxWidth >= 600.dp -> 2
            else -> 1
        }
        val quickPickWidth = maxWidth - 32.dp
        val quickPickColumns = ((quickPickWidth + QuickPickGap) / (360.dp + QuickPickGap)).toInt().coerceIn(1, 3)
        // Fit full columns, including their action buttons, after reserving the gaps.
        val columnWidth = with(androidx.compose.ui.platform.LocalDensity.current) {
            val gaps = RecentColumnGap.roundToPx() * (recentColumns - 1)
            val available = (constraints.maxWidth - 16.dp.roundToPx() * 2 - gaps).coerceAtLeast(0)
            minOf((available / recentColumns).toDp(), 410.dp)
        }
        LazyColumn(Modifier.fillMaxSize().then(com.auralis.music.windows.player.desktopListScroll(scroll) { delta ->
            overArch && (if (delta > 0) archScroll.canScrollForward else archScroll.canScrollBackward)
        }), state = scroll,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)) {
            item("greeting") { HomeGreeting(greetingName, greetingPalette) }
            item("library-clock") {
                LibraryArch(library, playlistCovers, archScroll, archHover, onAlbum, onAlbumMenu, clockArtwork)
            }
            if (newcomer && !youtubeConnected) item("welcome") {
                Surface(color = colors.surfaceContainerHigh, shape = RoundedCornerShape(16.dp)) {
                    Row(Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(desktopText("Make yourself at home"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text(desktopText("Connect YouTube Music for your mixes and favourites, or start playing. Auralis learns what you like as you listen."),
                                color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                        }
                        Button(onClick = onConnectYouTube) { Text(desktopText("Connect YouTube Music")) }
                    }
                }
            }
            if (recents.isNotEmpty()) item("recents") {
                HomeFeedReveal("recents", revealedSections, Modifier.animateItem(fadeInSpec = null), 0) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HomeHeading(desktopText("Recents"), null, trailing = {
                        if (findMusic != null) findMusic() else IconButton(onClick = onSearch) { Icon(Icons.Outlined.Search, desktopText("Find music")) }
                        IconButton(onClick = onToggleRecents) {
                            com.auralis.music.ui.components.MorphingViewModeGlyph(
                                list = recentsGrid,
                                label = if (recentsGrid) "Show recents as a list" else "Show recents as covers",
                                modifier = Modifier.size(18.dp))
                        }
                    })
                    RecentSongs(recents, recentsGrid, columnWidth) { track, itemModifier ->
                        val active = currentTrackId == track.id && isPlaying
                        if (recentsGrid) Box(itemModifier) {
                            ArtworkCard(track.title, track.artist, track.thumbnail, active,
                                { onPlay(track, recents) }, { onMenu(track) }, trackId = track.id)
                        } else CompactSong(track, active, { onPlay(track, recents) }, { onMenu(track) },
                            itemModifier, onAddToQueue = onAddToQueue?.let { add -> { add(track) } })
                    }
                }
                }
            }
            if (familiarArtists.size >= MIN_FAMILIAR_ARTISTS) item("familiar-artists") {
                HomeFeedReveal("familiar-artists", revealedSections, Modifier.animateItem(fadeInSpec = null), 1) {
                FamiliarArtistsRow(familiarArtists, onOpenFamiliarArtist, familiarActions ?: FamiliarArtistActions(
                    { null }, { false }, {}, {}, { false }, {}, {}, { false }, {}, {}))
                }
            } else if (visiblePicks.isNotEmpty()) item("most-played") {
                HomeFeedReveal("most-played", revealedSections, Modifier.animateItem(fadeInSpec = null), 1) {
                QuickPicksGrid(visiblePicks, currentTrackId, isPlaying, favoriteIds, onPlay, onMenu,
                    onToggleFavorite, onAddToQueue, maxColumns = quickPickColumns)
                }
            }
            if (serviceLoading && shelves.isEmpty()) item("loading") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    HomeHeading(desktopText("Albums & singles"), null)
                    LazyRow(state = loadingScroll, modifier = Modifier.mouseDragScroll(loadingScroll), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(10) { Box(Modifier.size(150.dp).clip(RoundedCornerShape(12.dp)).background(colors.surfaceContainerHigh)) }
                    }
                }
            }
            items(shelves, key = { it.id }) { shelf ->
                HomeFeedReveal("shelf:${shelf.id}", revealedSections, Modifier.animateItem(fadeInSpec = null), 2) {
                HomeCarousel(shelf, currentTrackId, isPlaying, onPlay, onAlbum, onMenu, onAlbumMenu, playlistCovers)
                }
            }
            if (serviceError != null || (serviceShelves == null && state.error != null)) item("error") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(serviceError ?: state.error.orEmpty(), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant)
                    TextButton(onClick = onRefresh) { Text(desktopText("Try again")) }
                }
            }
            if (loadingMore || canLoadMore) item("more") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    if (loadingMore) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    else TextButton(onClick = onLoadMore) { Text(desktopText(if (loadMoreFailed) "Try loading more again" else "More music")) }
                }
            }
        }
        VerticalScrollbar(rememberScrollbarAdapter(scroll), Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(6.dp).graphicsLayer { alpha = scrollbarAlpha })
    }
}

private class HomeFeedEntrance(val scroll: androidx.compose.foundation.lazy.LazyListState) {
    val revealed = mutableSetOf<String>()
}

/** Render at final size immediately; fade and lift only the pixels, never delay the feed. */
@Composable
private fun HomeFeedReveal(
    id: String,
    session: HomeFeedEntrance,
    modifier: Modifier = Modifier,
    order: Int = 0,
    content: @Composable () -> Unit
) {
    val reduced = com.auralis.music.ui.theme.LocalReducedMotion.current
    val highRefresh = com.auralis.music.ui.theme.LocalAppearanceSettings.current.highRefreshRate
    // Rows arriving under a moving pointer should already be legible on their first frame.
    val entrance = remember(session, id) {
        val visible = reduced || session.scroll.isScrollInProgress || id in session.revealed
        Animatable(if (visible) 1f else 0f)
    }
    LaunchedEffect(session, id) {
        if (session.revealed.add(id) && entrance.value < 1f) {
            com.auralis.music.windows.runDesktopTransition(highRefresh) {
                entrance.animateTo(1f, tween(260, order.coerceIn(0, 3) * 24, FastOutSlowInEasing))
            }
        }
    }
    Box(modifier.fillMaxWidth().graphicsLayer {
        alpha = entrance.value
        translationY = (1f - entrance.value) * 16.dp.toPx()
    }) { content() }
}

@Composable
private fun HomeCarousel(shelf: DesktopHomeShelf, currentTrackId: String?, playing: Boolean,
    onPlay: (Track, List<Track>) -> Unit, onAlbum: (PlaylistResult) -> Unit,
    onMenu: (Track) -> Unit, onAlbumMenu: (PlaylistResult) -> Unit, playlistCovers: Map<String, Playlist>) {
    val order = remember(shelf) {
        shelf.order.ifEmpty { shelf.tracks.map { "track:${it.id}" } + shelf.albums.map { "album:${it.id}" } }
    }
    val tracks = remember(shelf.tracks) { shelf.tracks.associateBy { it.id } }
    val albums = remember(shelf.albums) { shelf.albums.associateBy { it.id } }
    val row = rememberLazyListState()
    val page = rememberShelfPage(row)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        HomeHeading(shelf.title, shelf.subtitle, trailing = {
            if (row.canScrollBackward) IconButton(onClick = { page(-1) }) {
                Icon(Icons.Outlined.ChevronLeft, "Previous in ${shelf.title}")
            }
            if (row.canScrollForward) IconButton(onClick = { page(1) }) {
                Icon(Icons.Outlined.ChevronRight, "Next in ${shelf.title}")
            }
        })
        LazyRow(state = row, modifier = Modifier.mouseDragScroll(row), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            itemsIndexed(order, key = { _, key -> key }) { index, key ->
                Box(Modifier.shelfEdge(row, index)) {
                    if (key.startsWith("track:")) tracks[key.removePrefix("track:")]?.let { track ->
                        ArtworkCard(track.title, track.artist, track.thumbnail, currentTrackId == track.id && playing,
                            { onPlay(track, shelf.tracks) }, { onMenu(track) }, trackId = track.id)
                    } else albums[key.removePrefix("album:")]?.let { album ->
                        ArtworkCard(album.title, album.author.orEmpty(), album.thumbnail, false,
                            { onAlbum(album) }, { onAlbumMenu(album) }, opensPage = true, playlistCover = playlistCovers[album.id])
                    }
                }
            }
        }
    }
}
@Composable
private fun HomeHeading(title: String, subtitle: String?, action: String? = null, onAction: () -> Unit = {}, trailing: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge.copy(fontSize = 25.sp, lineHeight = 31.sp),
                fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!subtitle.isNullOrBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (action != null) TextButton(onClick = onAction) { Text(action) }
        trailing()
    }
}

@Composable
private fun ShortcutCard(item: SpeedDialItem, currentTrackId: String?, playing: Boolean, click: () -> Unit,
    menu: (() -> Unit)?, unpin: (() -> Unit)?, modifier: Modifier) {
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val active = item.track?.id == currentTrackId && playing
    val colors = MaterialTheme.colorScheme
    val background by animateColorAsState(if (hovered) colors.surfaceContainerHigh else colors.surfaceContainer, tween(150))
    val playAlpha by animateFloatAsState(if (active) 1f else 0f, tween(150))
    Box(modifier) {
      // Right-click opens the song's or album's own options (they include unpinning from Home).
      Box(Modifier.secondaryClick(menu ?: unpin)) {
        Row(Modifier.fillMaxWidth().height(78.dp).clip(RoundedCornerShape(12.dp))
            .drawBehind { drawRect(background) }
            .hoverable(interactions).clickable(onClick = click), verticalAlignment = Alignment.CenterVertically) {
            HomeArtwork(item.image ?: item.track?.thumbnail, Modifier.size(78.dp), item.track?.id)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall,
                    color = if (active) colors.primary else colors.onSurface)
                Text(item.track?.artist ?: when (item.type) {
                    SpeedDialType.ALBUM -> "Album"; SpeedDialType.PLAYLIST -> "Playlist"; SpeedDialType.ARTIST -> "Artist"; else -> "Song"
                }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            Icon(if (active) Icons.Outlined.GraphicEq else Icons.Outlined.PlayArrow,
                if (active) "Playing" else null, tint = colors.primary, modifier = Modifier.padding(end = 12.dp).size(20.dp).graphicsLayer { alpha = playAlpha })
        }
      }
    }
}

/**
 * "Good morning, Name" at the top of Home, by the time of day with Li Music's hours: night before
 * 5, morning before 12, afternoon before 18, evening after. Picked when Home opens, as Li Music
 * does (a greeting that flips while you look at it is uncanny).
 */
@Composable
internal fun HomeGreeting(name: String?, palette: com.auralis.music.ui.theme.ArtworkPalette) {
    val part = remember {
        when (java.time.LocalTime.now().hour) {
            in 0..4 -> "Good night"; in 5..11 -> "Good morning"; in 12..17 -> "Good afternoon"; else -> "Good evening"
        }
    }
    val targetColour = greetingThemeColour(palette, MaterialTheme.colorScheme.background)
    val colour by animateColorAsState(targetColour, tween(600))
    val partLabel = desktopText(part)
    val text = remember(partLabel, name, colour) { greetingNameText(partLabel, name, colour) }
    Text(text,
        style = MaterialTheme.typography.headlineMedium.copy(fontSize = 32.sp, lineHeight = 38.sp, letterSpacing = (-0.3).sp),
        fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
        // Sits closer to Recents than the 34dp between shelves (padding can't be negative).
        modifier = Modifier.padding(top = 6.dp).layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            layout(placeable.width, (placeable.height - 18.dp.roundToPx()).coerceAtLeast(0)) { placeable.place(0, 0) }
        })
}

private val QuickPickGap = 20.dp

/** Distribute ranked songs down the columns, giving any extra rows to the first columns. */
@Composable
private fun QuickPicksGrid(tracks: List<Track>, currentTrackId: String?, isPlaying: Boolean, favoriteIds: Set<String>,
    onPlay: (Track, List<Track>) -> Unit, onMenu: (Track) -> Unit, onToggleFavorite: (Track) -> Unit,
    onAddToQueue: ((Track) -> Unit)?, maxColumns: Int) {
    val colors = MaterialTheme.colorScheme
    val count = tracks.size.coerceAtMost(12)
    val columns = when {
        count < 4 -> 1
        count <= 8 -> minOf(2, maxColumns)
        else -> maxColumns
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HomeHeading(desktopText("Quick picks"), null, trailing = {
            TextButton(onClick = { tracks.firstOrNull()?.let { onPlay(it, tracks) } }) {
                Icon(Icons.Outlined.PlayArrow, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text(desktopText("Play all"))
            }
        })
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(QuickPickGap)) {
            val rows = count / columns
            val extra = count % columns
            repeat(columns) { column ->
                val start = column * rows + minOf(column, extra)
                val end = start + rows + if (column < extra) 1 else 0
                Column(Modifier.weight(1f)) {
                    for (index in start until end) {
                        val track = tracks[index]
                        val active = track.id == currentTrackId && isPlaying
                        val liked = track.id in favoriteIds
                        val hover = remember(track.id) { MutableInteractionSource() }
                        val hovered by hover.collectIsHoveredAsState()
                        Box(Modifier.secondaryClick { onMenu(track) }) {
                            Row(Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(10.dp))
                                .hoverable(hover, enabled = onAddToQueue != null)
                                .clickable { onPlay(track, tracks) }.padding(horizontal = 6.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text("${index + 1}", Modifier.width(18.dp), style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant)
                                HomeArtwork(track.thumbnail, Modifier.size(42.dp).clip(RoundedCornerShape(6.dp)), track.id, sizePx = HOME_ROW_PX)
                                Column(Modifier.weight(1f)) {
                                    Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall,
                                        color = if (active) colors.primary else colors.onSurface)
                                    Text(track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant)
                                }
                                IconButton(onClick = { onToggleFavorite(track) }, modifier = Modifier.size(30.dp)) {
                                    com.auralis.music.ui.components.SoftSwapIcon(if (liked) Icons.Default.Favorite else Icons.Outlined.FavoriteBorder,
                                        if (liked) "Remove from liked songs" else "Add to liked songs", Modifier.size(18.dp),
                                        tint = if (liked) colors.primary else colors.onSurfaceVariant)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (onAddToQueue != null) TrackQueueShortcut(hovered) { onAddToQueue(track) }
                                    IconButton(onClick = { onMenu(track) }, modifier = Modifier.size(30.dp)) {
                                        Icon(Icons.Outlined.MoreHoriz, desktopText("Song options"), Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private const val RecentRows = 4
private val RecentRowHeight = 56.dp
private val RecentColumnGap = 12.dp
private val RecentPlacement = tween<androidx.compose.ui.unit.IntOffset>(340, easing = FastOutSlowInEasing)

@OptIn(ExperimentalFoundationApi::class)
private val RecentBringIntoView = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        // Partly visible tracks are clickable in place. Keyboard focus can still reveal hidden tracks.
        if (offset < containerSize && offset + size > 0f) return 0f
        return super.calculateScrollDistance(offset, size, containerSize)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun RecentSongs(
    tracks: List<Track>,
    covers: Boolean,
    columnWidth: androidx.compose.ui.unit.Dp,
    content: @Composable (Track, Modifier) -> Unit
) {
    if (tracks.isEmpty()) return
    val motion = !com.auralis.music.ui.theme.LocalReducedMotion.current
    val row = rememberLazyListState()
    val grid = rememberLazyGridState()
    val ids = remember(tracks) { tracks.map { it.id } }
    val previous = remember { PreviousRecentOrder(ids) }
    SideEffect {
        if (previous.ids != ids) {
            // Keep the visible column and pixel offset when the data order changes.
            // Otherwise Compose follows the old first song's key to its new column.
            if (covers && !row.isScrollInProgress) {
                row.requestScrollToItem(row.firstVisibleItemIndex, row.firstVisibleItemScrollOffset)
            } else if (!covers && !grid.isScrollInProgress) {
                grid.requestScrollToItem(grid.firstVisibleItemIndex, grid.firstVisibleItemScrollOffset)
            }
            previous.ids = ids
        }
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides RecentBringIntoView) {
        if (covers) {
            LazyRow(state = row, modifier = Modifier.mouseDragScroll(row), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                itemsIndexed(tracks, key = { _, track -> track.id }) { index, track ->
                    content(track, if (motion) Modifier.animateItem(placementSpec = RecentPlacement).shelfEdge(row, index) else Modifier)
                }
            }
        } else {
            val rows = minOf(RecentRows, tracks.size)
            LazyHorizontalGrid(rows = GridCells.Fixed(rows), state = grid,
                modifier = Modifier.height(RecentRowHeight * rows).mouseDragScroll(grid),
                horizontalArrangement = Arrangement.spacedBy(RecentColumnGap)) {
                items(tracks, key = { it.id }) { track ->
                    val item = Modifier.width(columnWidth)
                    content(track, if (motion) item.animateItem(placementSpec = RecentPlacement) else item)
                }
            }
        }
    }
}

private class PreviousRecentOrder(var ids: List<String>)

@Composable
internal fun CompactSong(track: Track, active: Boolean, click: () -> Unit, menu: () -> Unit, modifier: Modifier,
    onAddToQueue: (() -> Unit)? = null) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    Box(modifier) {
      Box(Modifier.secondaryClick(menu)) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .clickable(interactionSource = hover, indication = null, onClick = click).padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            HomeArtwork(track.thumbnail, Modifier.size(48.dp).clip(RoundedCornerShape(7.dp)), track.id, sizePx = HOME_ROW_PX)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium,
                    color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                Text(track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (onAddToQueue != null) TrackQueueShortcut(hovered, onAddToQueue)
            IconButton(onClick = menu, modifier = Modifier.size(28.dp)) { Icon(Icons.Outlined.MoreHoriz, desktopText("Song options"), Modifier.size(18.dp)) }
        }
      }
    }
}

@Composable
private fun ArtworkCard(title: String, subtitle: String, image: String?, active: Boolean, click: () -> Unit, menu: (() -> Unit)?, opensPage: Boolean = false, playlistCover: Playlist? = null, trackId: String? = null) {
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    Box(Modifier.secondaryClick(menu)) {
        Column(Modifier.width(150.dp).clip(RoundedCornerShape(12.dp)).hoverable(interactions)
            .then(if (opensPage) Modifier.expandingCardClick(click) else Modifier.clickable(onClick = click))) {
            Box(Modifier.size(150.dp).clip(RoundedCornerShape(12.dp))) {
                if (playlistCover != null) com.auralis.music.ui.library.PlaylistCoverArt(playlistCover, emptyList(), 12.dp)
                else HomeArtwork(image, Modifier.fillMaxSize(), trackId)
                // No hover play/open button (the card itself is the click target); only the song
                // that's playing keeps a small "playing" badge.
                androidx.compose.animation.AnimatedVisibility(visible = active, enter = fadeIn(tween(150)), exit = fadeOut(tween(150)),
                    modifier = Modifier.align(Alignment.BottomEnd)) {
                  FilledIconButton(onClick = click, modifier = Modifier.padding(9.dp).size(36.dp)) {
                    Icon(Icons.Outlined.GraphicEq, desktopText("Playing"))
                }
                }
            }
            Text(title, Modifier.padding(top = 10.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium, color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            Text(subtitle, Modifier.padding(top = 4.dp, bottom = 4.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
