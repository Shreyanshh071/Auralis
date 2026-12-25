package com.auralis.music.ui.screens

import com.auralis.music.ui.player.playerStatusBarInsets
import com.auralis.music.ui.glass.OptionalGlassPage
import com.auralis.music.ui.glass.OptionalGlassCard
import com.auralis.music.ui.glass.pageGlassSelection
import com.auralis.music.ui.glass.pageGlassActionColor
import com.auralis.music.R
import com.auralis.music.ui.i18n.str

import android.widget.Toast
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import com.auralis.music.ui.components.UnfoldIn
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.auralis.music.domain.model.Artist
import com.auralis.music.domain.model.ArtistStat
import com.auralis.music.domain.model.OptionStats
import com.auralis.music.domain.model.Playlist
import com.auralis.music.domain.model.SongStat
import com.auralis.music.domain.model.Track
import com.auralis.music.ui.components.TrackOptionsMenu
import com.auralis.music.ui.components.tactileBounce
import com.auralis.music.ui.components.rubberBandOverscroll
import com.auralis.music.ui.theme.LocalReducedMotion
import com.auralis.music.ui.glass.LocalLiquidGlass
import com.auralis.music.ui.glass.LiquidGlassContext
import com.auralis.music.ui.glass.liquidGlass
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.auralis.music.ui.components.rememberPageHeaderGlass
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.layout.RowScope
import com.auralis.music.ui.theme.dynamicBackground
import com.auralis.music.ui.theme.dynamicOnBackground
import com.auralis.music.ui.theme.dynamicOnSurface
import com.auralis.music.ui.theme.dynamicPalette
import com.auralis.music.ui.theme.dynamicPrimary
import com.auralis.music.ui.theme.dynamicSurface
import com.auralis.music.ui.viewmodel.StatsViewModel
import java.util.Locale
import androidx.compose.runtime.State
import kotlin.math.roundToInt
import com.auralis.music.ui.components.bottomChromePadding

@Composable
private fun StatsFilterPill(
    selected: Boolean,
    glass: LiquidGlassContext?,
    accentColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    content: @Composable RowScope.() -> Unit
) {
    val containerColor = if (selected) accentColor else MaterialTheme.colorScheme.surfaceContainerHigh
    val contentColor = if (glass != null) {
        MaterialTheme.colorScheme.onSurface
    } else {
        if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    }

    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val reducedMotion = LocalReducedMotion.current
    val pressFill = androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = if (reducedMotion) androidx.compose.animation.core.snap()
        else androidx.compose.animation.core.tween(
            durationMillis = if (pressed) 450 else 220,
            easing = androidx.compose.animation.core.FastOutSlowInEasing
        ),
        label = "statsPillPressFill"
    )

    val pillModifier = if (glass != null) {
        val glassModifier = if (selected) {
            Modifier.liquidGlass(glass, CircleShape, tint = com.auralis.music.ui.glass.glassIndicatorTint(glass.isDark))
        } else {
            Modifier.liquidGlass(glass, CircleShape, tint = com.auralis.music.ui.glass.glassBarTint(glass.isDark))
        }
        glassModifier.drawWithContent {
            drawContent()
            if (pressFill.value > 0f) drawOutline(
                CircleShape.createOutline(size, layoutDirection, this),
                contentColor.copy(alpha = 0.12f * pressFill.value)
            )
        }
    } else Modifier.clip(CircleShape)

    Surface(
        modifier = modifier
            .then(pillModifier)
            .clickable(
                interactionSource = interactionSource,
                indication = if (glass != null) null else LocalIndication.current,
                role = Role.Button,
                onClick = onClick
            ),
        shape = CircleShape,
        color = if (glass != null) Color.Transparent else containerColor,
        border = if (glass != null || selected) null else androidx.compose.foundation.BorderStroke(
            1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            content = content
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsScreen(
    viewModel: StatsViewModel,
    onDismiss: () -> Unit,
    onPlayTrack: (Track, List<Track>) -> Unit,
    onArtistClick: (Artist) -> Unit,
    userPlaylists: List<Playlist> = emptyList(),
    favoriteTracks: List<Track> = emptyList(),
    onFavoriteToggle: (Track) -> Unit = {},
    onPlayNext: (Track) -> Unit = {},
    onAddToQueue: (Track) -> Unit = {},
    onAddToPlaylist: (String, Track) -> Unit = { _, _ -> },
    onCreatePlaylistAndAdd: (String, Track) -> Unit = { _, _ -> },
    hasActiveMiniPlayer: Boolean = false,
    isTrackPinned: ((String) -> Boolean)? = null,
    onPinTrackToSpeedDial: ((Track) -> Unit)? = null,
    onOpenWrapped: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val selectedOption by viewModel.selectedOption.collectAsState()
    val selectedChipIndex by viewModel.selectedChipIndex.collectAsState()
    val firstEventTs by viewModel.firstEventTimestamp.collectAsState()
    val statsContent by viewModel.statsContent.collectAsState()
    val content = statsContent
    val overview = content?.overview
    val topSongs = content?.songs.orEmpty()
    val artistPhotos by viewModel.topArtists.collectAsState()
    val topArtists = content?.artists.orEmpty().map { artist ->
        val photo = artistPhotos.firstOrNull { it.name == artist.name }?.thumbnailUrl
        if (photo != null) artist.copy(thumbnailUrl = photo) else artist
    }
    val topSong = topSongs.firstOrNull()
    val topArtist = topArtists.firstOrNull()

    var showOptionDropdown by remember { mutableStateOf(false) }
    var showStatsMenu by remember { mutableStateOf(false) }
    var showClearConfirmation by remember { mutableStateOf(false) }
    var isClearingStats by remember { mutableStateOf(false) }
    var selectedTrackForMenu by remember { mutableStateOf<Track?>(null) }
    // When the screen opened: cards unfold in only during the first moments, never on scroll.
    val openedAtMs = remember { android.os.SystemClock.uptimeMillis() }
    // Once the list has been scrolled, rows arriving on screen no longer unfold.
    val statsListState = androidx.compose.foundation.lazy.rememberLazyListState()
    var statsScrolled by remember { mutableStateOf(false) }
    LaunchedEffect(statsListState) {
        androidx.compose.runtime.snapshotFlow { statsListState.isScrollInProgress }
            .collect { if (it) statsScrolled = true }
    }
    val statsUnfoldOpen: () -> Boolean = { !statsScrolled }

    val isDark = MaterialTheme.dynamicSurface.luminance() < 0.5f
    val themePrimary = MaterialTheme.dynamicPrimary
    val themeBackground = MaterialTheme.dynamicBackground
    val surfaceCardColor = MaterialTheme.colorScheme.surfaceContainer
    val surfaceHighColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val surfaceHighestColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val cardBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (isDark) 0.35f else 0.45f)
    val textPrimary = MaterialTheme.dynamicOnSurface
    val textSecondary = MaterialTheme.colorScheme.onSurfaceVariant

    // No fill of its own: an opaque capture hid the page glow under the list, leaving it
    // visible only as a band behind the filter pills.
    val contentBackdrop = rememberLayerBackdrop()
    val statsGlass = rememberPageHeaderGlass(contentBackdrop)

    val dateChips = remember(selectedOption, firstEventTs) {
        viewModel.generateDateChips(firstEventTs)
    }

    OptionalGlassPage(background = themeBackground, accent = themePrimary,
        modifier = modifier
            .fillMaxSize()
            .background(themeBackground)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            com.auralis.music.ui.glass.PageHeading(
                title = str(R.string.stats),
                onBack = onDismiss,
                backdrop = contentBackdrop,
                modifier = Modifier.windowInsetsPadding(playerStatusBarInsets)
            ) {
                com.auralis.music.ui.glass.FloatingPageButton(
                    Icons.Rounded.AutoAwesome, str(R.string.your_wrapped), contentBackdrop, onClick = onOpenWrapped
                )
                Box {
                    com.auralis.music.ui.glass.FloatingPageButton(
                        Icons.Default.MoreVert, str(R.string.stats_options), contentBackdrop, onClick = { showStatsMenu = true }
                    )
                    com.auralis.music.ui.components.AuralisDropdownMenu(
                        expanded = showStatsMenu,
                        onDismissRequest = { showStatsMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(str(R.string.clear_listening_stats)) },
                            leadingIcon = {
                                Icon(Icons.Default.DeleteOutline, contentDescription = null)
                            },
                            onClick = {
                                showStatsMenu = false
                                showClearConfirmation = true
                            }
                        )
                    }
                }
            }

            // Period Filter Chips Row; the pills scroll off the screen edge, not short of it
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Dropdown Chip
                Box {
                    StatsFilterPill(
                        selected = false,
                        glass = statsGlass,
                        accentColor = themePrimary,
                        onClick = { showOptionDropdown = true }
                    ) {
                        val optionLabel = when (selectedOption) {
                            OptionStats.CONTINUOUS -> str(R.string.continuous)
                            OptionStats.WEEKS -> str(R.string.weeks)
                            OptionStats.MONTHS -> str(R.string.months)
                            OptionStats.YEARS -> str(R.string.years)
                        }
                        Text(
                            text = optionLabel,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.5.sp
                            ),
                            color = textPrimary
                        )
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowDown,
                            contentDescription = null,
                            tint = textPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    com.auralis.music.ui.components.AuralisDropdownMenu(
                        expanded = showOptionDropdown,
                        onDismissRequest = { showOptionDropdown = false },
                        modifier = Modifier.widthIn(min = 152.dp),
                        offset = DpOffset(0.dp, 6.dp)
                    ) {
                        OptionStats.entries.forEach { opt ->
                            val isSelected = opt == selectedOption
                            DropdownMenuItem(
                                modifier = Modifier.semantics { selected = isSelected },
                                text = {
                                    val name = when (opt) {
                                        OptionStats.CONTINUOUS -> str(R.string.continuous)
                                        OptionStats.WEEKS -> str(R.string.weeks)
                                        OptionStats.MONTHS -> str(R.string.months)
                                        OptionStats.YEARS -> str(R.string.years)
                                    }
                                    Text(
                                        text = name,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                    )
                                },
                                trailingIcon = {
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    } else {
                                        Spacer(Modifier.size(18.dp))
                                    }
                                },
                                onClick = {
                                    viewModel.selectOption(opt)
                                    showOptionDropdown = false
                                }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                // Scrollable row of period pills
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(end = 16.dp)
                ) {
                    items(dateChips, key = { "${selectedOption.name}_${it.first}" }) { (idx, label) ->
                        val isSelected = idx == selectedChipIndex
                        StatsFilterPill(
                            selected = isSelected,
                            glass = statsGlass,
                            accentColor = themePrimary,
                            onClick = { viewModel.selectChip(idx) }
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    fontSize = 13.5.sp
                                ),
                                color = if (statsGlass != null) textPrimary else (if (isSelected) MaterialTheme.colorScheme.onPrimary else textSecondary)
                            )
                        }
                    }
                }
            }

            // Main Stats Content
            com.auralis.music.ui.components.AuralisRefreshBox(
                refresh = { viewModel.refresh() },
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (statsGlass != null) Modifier.layerBackdrop(contentBackdrop) else Modifier)
            ) {
                LazyColumn(
                    state = statsListState,
                    modifier = Modifier.fillMaxSize().rubberBandOverscroll(statsListState),
                    contentPadding = bottomChromePadding(start = 16.dp, end = 16.dp, top = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(22.dp)
                ) {
                    if (overview == null) {
                        item(key = "stats_loading") {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(color = themePrimary)
                            }
                        }
                        return@LazyColumn
                    }
                    // Section: Your Highlights (if any top artist or song)
                    if (topArtist != null || topSong != null) {
                        item(key = "your_highlights") {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                UnfoldIn(0, openedAtMs, statsUnfoldOpen) { Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        tint = themePrimary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = str(R.string.your_highlights),
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 18.sp
                                        ),
                                        color = themePrimary
                                    )
                                } }

                                // Card 1: Top Artist
                                topArtist?.let { artist -> UnfoldIn(1, openedAtMs, statsUnfoldOpen) {
                                    OptionalGlassCard(
                                        shape = RoundedCornerShape(22.dp),
                                        color = surfaceCardColor,
                                        border = androidx.compose.foundation.BorderStroke(1.dp, cardBorderColor),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(14.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(64.dp)
                                                    .clip(CircleShape)
                                                    .background(surfaceHighestColor),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                if (!artist.thumbnailUrl.isNullOrBlank() && !artist.thumbnailUrl!!.contains("i.ytimg.com/vi/")) {
                                                    AsyncImage(
                                                        model = ImageRequest.Builder(context)
                                                            .data(artist.thumbnailUrl)
                                                            .crossfade(true)
                                                            .build(),
                                                        contentDescription = artist.name,
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier.fillMaxSize()
                                                    )
                                                } else {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Person,
                                                        contentDescription = artist.name,
                                                        tint = textSecondary,
                                                        modifier = Modifier.size(34.dp)
                                                    )
                                                }
                                            }

                                            Spacer(modifier = Modifier.width(14.dp))

                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = str(R.string.top_artist),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = textSecondary,
                                                    fontSize = 12.5.sp
                                                )
                                                Spacer(modifier = Modifier.height(2.dp))
                                                Text(
                                                    text = artist.name,
                                                    style = MaterialTheme.typography.titleMedium.copy(
                                                        fontWeight = FontWeight.Bold,
                                                        fontSize = 16.5.sp
                                                    ),
                                                    color = textPrimary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Spacer(modifier = Modifier.height(2.dp))
                                                Text(
                                                    text = str(R.string.x_songs_played_x, artist.songsPlayedCount, makeDurationString(artist.timeListenedMs)),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = textSecondary,
                                                    fontSize = 12.sp,
                                                    maxLines = 1
                                                )
                                            }

                                            Spacer(modifier = Modifier.width(10.dp))

                                            // Star Action Button
                                            Box(
                                                modifier = Modifier
                                                    .size(42.dp)
                                                    .clip(CircleShape)
                                                    .background(surfaceHighestColor)
                                                    .clickable(
                                                        interactionSource = remember { MutableInteractionSource() },
                                                        indication = null,
                                                        onClick = { onArtistClick(Artist(id = "", name = artist.name, thumbnail = artist.thumbnailUrl)) }
                                                    ),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Star,
                                                    contentDescription = str(R.string.view_artist_2),
                                                    tint = themePrimary,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                        }
                                    }
                                } }

                                // Card 2: Top Song
                                topSong?.let { song -> UnfoldIn(2, openedAtMs, statsUnfoldOpen) {
                                    OptionalGlassCard(
                                        shape = RoundedCornerShape(22.dp),
                                        color = surfaceCardColor,
                                        border = androidx.compose.foundation.BorderStroke(1.dp, cardBorderColor),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(14.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            AsyncImage(
                                                model = ImageRequest.Builder(context)
                                                    .data(song.track.thumbnail)
                                                    .crossfade(true)
                                                    .build(),
                                                contentDescription = song.track.title,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier
                                                    .size(64.dp)
                                                    .clip(RoundedCornerShape(16.dp))
                                                    .background(surfaceHighestColor)
                                            )

                                            Spacer(modifier = Modifier.width(14.dp))

                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = str(R.string.top_song),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = textSecondary,
                                                    fontSize = 12.5.sp
                                                )
                                                Spacer(modifier = Modifier.height(2.dp))
                                                Text(
                                                    text = song.track.title,
                                                    style = MaterialTheme.typography.titleMedium.copy(
                                                        fontWeight = FontWeight.Bold,
                                                        fontSize = 16.5.sp
                                                    ),
                                                    color = textPrimary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Spacer(modifier = Modifier.height(2.dp))
                                                Text(
                                                    text = str(R.string.x_plays_x, song.playCount, makeDurationString(song.timeListenedMs)),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = textSecondary,
                                                    fontSize = 12.sp,
                                                    maxLines = 1
                                                )
                                            }

                                            Spacer(modifier = Modifier.width(10.dp))

                                            // Play Action Button
                                            Box(
                                                modifier = Modifier
                                                    .size(42.dp)
                                                    .pageGlassSelection(CircleShape, true, themePrimary, themePrimary)
                                                    .clickable(
                                                        interactionSource = remember { MutableInteractionSource() },
                                                        indication = null,
                                                        onClick = { onPlayTrack(song.track, listOf(song.track)) }
                                                    ),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.PlayArrow,
                                                    contentDescription = str(R.string.play_song),
                                                    tint = pageGlassActionColor(MaterialTheme.colorScheme.onPrimary),
                                                    modifier = Modifier.size(24.dp)
                                                )
                                            }
                                        }
                                    }
                                } }
                            }
                        }
                    }

                    // Section: Listening Overview
                    item(key = "listening_overview") {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            UnfoldIn(3, openedAtMs, statsUnfoldOpen) { Text(
                                text = str(R.string.listening_overview),
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 18.sp
                                ),
                                color = themePrimary
                            ) }

                            // Hero Card: Total Time Listened
                            UnfoldIn(4, openedAtMs, statsUnfoldOpen) {
                            OptionalGlassCard(
                                shape = RoundedCornerShape(24.dp),
                                color = surfaceCardColor,
                                border = androidx.compose.foundation.BorderStroke(1.dp, cardBorderColor),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                if (com.auralis.music.ui.glass.pageGlassEnabled()) {
                                    Column(Modifier.fillMaxWidth().padding(24.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {
                                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                                            Text(str(R.string.total_time_listened),color=textSecondary,modifier=Modifier.weight(1f))
                                            Icon(Icons.Rounded.Headphones,null,tint=themePrimary,modifier=Modifier.size(28.dp))
                                        }
                                        val shownTime by animatedStat(overview.totalPlayTimeMs.toFloat())
                                        Text(makeDurationString(shownTime.toLong()),color=textPrimary,
                                            fontSize=48.sp,fontWeight=FontWeight.Bold,letterSpacing=(-2).sp)
                                    }
                                } else {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 22.dp, vertical = 20.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    // The Auralis mark, turning slowly and steadily (one turn per 12s).
                                    // Rotation is read in the draw phase, so the spin never recomposes.
                                    val logoSpin = androidx.compose.animation.core.rememberInfiniteTransition(label = "statsLogoSpin")
                                    val logoRotation = logoSpin.animateFloat(
                                        initialValue = 0f,
                                        targetValue = 360f,
                                        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                                            animation = androidx.compose.animation.core.tween(
                                                durationMillis = 12_000,
                                                easing = androidx.compose.animation.core.LinearEasing
                                            )
                                        ),
                                        label = "statsLogoRotation"
                                    )
                                    // A well so the mark reads cleanly against the card: darker than the
                                    // card in dark theme, lighter than it in light theme (a dark well on
                                    // a light card read as a plain grey blob, not a well).
                                    val isDarkTheme = MaterialTheme.dynamicPalette.isDark
                                    val logoWellColor = if (isDarkTheme) Color.Black.copy(alpha = 0.38f) else Color.White.copy(alpha = 0.55f)
                                    Box(
                                        modifier = Modifier
                                            .size(100.dp)
                                            .clip(CircleShape)
                                            .background(logoWellColor),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        androidx.compose.foundation.Image(
                                            painter = androidx.compose.ui.res.painterResource(com.auralis.music.R.drawable.ic_auralis_header_logo),
                                            contentDescription = str(R.string.auralis),
                                            colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(textPrimary),
                                            modifier = Modifier
                                                .size(60.dp)
                                                .graphicsLayer {
                                                    // The mark's visual centre (alpha centroid of the three
                                                    // lobes) sits 7.3% below the PNG's centre. Spinning about
                                                    // the PNG centre made it wobble off-centre, so rotate
                                                    // about the centroid and lift it into the circle's middle.
                                                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, LOGO_VISUAL_CENTER_Y)
                                                    translationY = -(LOGO_VISUAL_CENTER_Y - 0.5f) * size.height
                                                    rotationZ = logoRotation.value
                                                }
                                        )
                                    }

                                    Spacer(modifier = Modifier.width(22.dp))

                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = str(R.string.total_time_listened),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = textSecondary,
                                            fontSize = 13.5.sp
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        val shownTime by animatedStat(overview.totalPlayTimeMs.toFloat())
                                        Text(
                                            text = makeDurationString(shownTime.toLong()),
                                            style = MaterialTheme.typography.headlineLarge.copy(
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 36.sp,
                                                letterSpacing = (-1).sp
                                            ),
                                            color = textPrimary
                                        )
                                    }
                                }
                                }
                            }
                            }

                            // Row of 3 mini metric cards
                            UnfoldIn(5, openedAtMs, statsUnfoldOpen) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                // Card 1: Songs
                                MetricMiniCard(
                                    icon = Icons.Rounded.MusicNote,
                                    count = overview.songsCount,
                                    label = str(R.string.songs),
                                    isDark = isDark,
                                    cardBg = surfaceCardColor,
                                    borderColor = cardBorderColor,
                                    textPrimary = textPrimary,
                                    textSecondary = textSecondary,
                                    iconTint = themePrimary,
                                    iconBg = surfaceHighestColor,
                                    modifier = Modifier.weight(1f)
                                )

                                // Card 2: Artists
                                MetricMiniCard(
                                    icon = Icons.Rounded.Headphones,
                                    count = overview.artistsCount,
                                    label = str(R.string.artists),
                                    isDark = isDark,
                                    cardBg = surfaceCardColor,
                                    borderColor = cardBorderColor,
                                    textPrimary = textPrimary,
                                    textSecondary = textSecondary,
                                    iconTint = themePrimary,
                                    iconBg = surfaceHighestColor,
                                    modifier = Modifier.weight(1f)
                                )

                                // Card 3: Albums
                                MetricMiniCard(
                                    icon = Icons.Rounded.Album,
                                    count = overview.albumsCount,
                                    label = str(R.string.albums),
                                    isDark = isDark,
                                    cardBg = surfaceCardColor,
                                    borderColor = cardBorderColor,
                                    textPrimary = textPrimary,
                                    textSecondary = textSecondary,
                                    iconTint = themePrimary,
                                    iconBg = surfaceHighestColor,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            }
                        }
                    }

                    // Section: Top Songs
                    if (topSongs.isNotEmpty()) {
                        item(key = "top_songs_header") { UnfoldIn(6, openedAtMs, statsUnfoldOpen) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = str(R.string.top_songs),
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 18.sp
                                    ),
                                    color = themePrimary,
                                    modifier = Modifier.weight(1f)
                                )
                                // In the header, not floating: a floating button always sat on some row's menu.
                                val shuffleContent = com.auralis.music.ui.glass.pageGlassActionColor(MaterialTheme.colorScheme.onPrimary)
                                val shuffleControl = com.auralis.music.ui.player.LocalShuffleControl.current
                                Row(
                                    modifier = Modifier
                                        .pageGlassSelection(CircleShape, true, themePrimary, themePrimary)
                                        .tactileBounce(0.92f) {
                                            // Shuffle play: turns the device-wide shuffle on.
                                            val songs = topSongs.map { it.track }
                                            if (shuffleControl != null) shuffleControl.shufflePlay(songs, onPlayTrack)
                                            else songs.shuffled().firstOrNull()?.let { onPlayTrack(it, songs) }
                                        }
                                        .padding(horizontal = 16.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Shuffle,
                                        contentDescription = null,
                                        tint = shuffleContent,
                                        modifier = Modifier.size(17.dp)
                                    )
                                    Text(
                                        text = str(R.string.shuffle),
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.5.sp
                                        ),
                                        color = shuffleContent
                                    )
                                }
                            }
                        } }

                        itemsIndexed(topSongs, key = { _, s -> "song_${s.track.id}" }) { index, songStat -> Box(Modifier.animateItem()) { UnfoldIn(7 + index.coerceAtMost(6), openedAtMs, statsUnfoldOpen) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable {
                                        onPlayTrack(songStat.track, topSongs.map { it.track })
                                    }
                                    .padding(vertical = 8.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AsyncImage(
                                    model = ImageRequest.Builder(context)
                                        .data(songStat.track.thumbnail)
                                        .crossfade(true)
                                        .build(),
                                    contentDescription = songStat.track.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(52.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(surfaceHighestColor)
                                )

                                Spacer(modifier = Modifier.width(14.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = "${index + 1}. ",
                                            style = MaterialTheme.typography.titleMedium.copy(
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 15.sp
                                            ),
                                            color = themePrimary
                                        )
                                        Text(
                                            text = songStat.track.title,
                                            style = MaterialTheme.typography.titleMedium.copy(
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 15.sp
                                            ),
                                            color = textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(3.dp))
                                    val timesLabel = if (songStat.playCount == 1) str(R.string.t_1_time) else str(R.string.x_times, songStat.playCount)
                                    Text(
                                        text = "$timesLabel • ${makeDurationString(songStat.timeListenedMs)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = textSecondary,
                                        fontSize = 12.sp
                                    )
                                }

                                IconButton(
                                    onClick = { selectedTrackForMenu = songStat.track },
                                    modifier = Modifier.tactileBounce(0.88f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.MoreVert,
                                        contentDescription = str(R.string.options),
                                        tint = textSecondary
                                    )
                                }
                            }
                        } } }
                    }

                    // Section: Top Artists
                    if (topArtists.isNotEmpty()) {
                        item(key = "top_artists_header") { UnfoldIn(14, openedAtMs, statsUnfoldOpen) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = str(R.string.top_artists),
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 18.sp
                                ),
                                color = themePrimary
                            )
                        } }

                        itemsIndexed(topArtists, key = { _, a -> "artist_${a.name}" }) { _, artistStat -> Box(Modifier.animateItem()) { UnfoldIn(15, openedAtMs, statsUnfoldOpen) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable {
                                        onArtistClick(Artist(id = "", name = artistStat.name, thumbnail = artistStat.thumbnailUrl))
                                    }
                                    .padding(vertical = 8.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(CircleShape)
                                        .background(surfaceHighestColor),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (!artistStat.thumbnailUrl.isNullOrBlank() && !artistStat.thumbnailUrl!!.contains("i.ytimg.com/vi/")) {
                                        AsyncImage(
                                            model = ImageRequest.Builder(context)
                                                .data(artistStat.thumbnailUrl)
                                                .crossfade(true)
                                                .build(),
                                            contentDescription = artistStat.name,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.Person,
                                            contentDescription = artistStat.name,
                                            tint = textSecondary,
                                            modifier = Modifier.size(30.dp)
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.width(14.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = artistStat.name,
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 15.sp
                                        ),
                                        color = textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(3.dp))
                                    val timesLabel = if (artistStat.songsPlayedCount == 1) str(R.string.t_1_song) else str(R.string.x_songs, artistStat.songsPlayedCount)
                                    Text(
                                        text = "$timesLabel • ${makeDurationString(artistStat.timeListenedMs)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = textSecondary,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        } } }
                    }

                    // Empty state if no stats at all
                    if (overview.totalPlayTimeMs <= 0 && topSongs.isEmpty() && topArtists.isEmpty()) {
                        item(key = "empty_stats") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 40.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Headphones,
                                    contentDescription = null,
                                    tint = themePrimary.copy(alpha = 0.60f),
                                    modifier = Modifier.size(64.dp)
                                )
                                Spacer(modifier = Modifier.height(14.dp))
                                Text(
                                    text = str(R.string.no_listening_stats_yet),
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = textPrimary
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = str(R.string.play_your_favorite_music_and_your_listen),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = textSecondary
                                )
                            }
                        }
                    }
                }
            }
        }

        // Track Options Bottom Menu
        selectedTrackForMenu?.let { trk ->
            val isFav = favoriteTracks.any { it.id == trk.id }
            TrackOptionsMenu(
                track = trk,
                isFavorite = isFav,
                userPlaylists = userPlaylists,
                onToggleFavorite = { onFavoriteToggle(trk) },
                onPlayNext = {
                    onPlayNext(trk)
                    selectedTrackForMenu = null
                },
                onAddToQueue = {
                    onAddToQueue(trk)
                    selectedTrackForMenu = null
                },
                onGoToArtist = { artistName ->
                    onArtistClick(Artist(id = "", name = artistName))
                    selectedTrackForMenu = null
                },
                onAddToPlaylist = { playlist ->
                    onAddToPlaylist(playlist.id, trk)
                    selectedTrackForMenu = null
                },
                onCreatePlaylistAndAdd = { title ->
                    onCreatePlaylistAndAdd(title, trk)
                    selectedTrackForMenu = null
                },
                isPinned = isTrackPinned?.invoke(trk.id) == true,
                onPinToSpeedDial = { onPinTrackToSpeedDial?.invoke(trk) },
                onDismiss = { selectedTrackForMenu = null }
            )
        }

        if (showClearConfirmation) {
            // With account sync, clearing every device is an explicit opt-in here, never the default.
            val accountWideAvailable by com.auralis.music.data.sync.StatsCloudSync.accountWideClearAvailable.collectAsState()
            var clearAllDevices by remember { mutableStateOf(false) }
            var clearError by remember { mutableStateOf(false) }
            com.auralis.music.ui.components.AuralisConfirmDialog(
                title = str(R.string.clear_listening_stats_2),
                message = str(R.string.this_clears_your_listening_history_play),
                confirmLabel = str(R.string.clear),
                onDismiss = { if (!isClearingStats) showClearConfirmation = false },
                enabled = !isClearingStats,
                content = if (!accountWideAvailable) null else ({
                    androidx.compose.foundation.layout.Column {
                        androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            androidx.compose.material3.Checkbox(checked = clearAllDevices, onCheckedChange = { clearAllDevices = it }, enabled = !isClearingStats)
                            androidx.compose.material3.Text(str(R.string.clear_stats_all_devices), style = androidx.compose.material3.MaterialTheme.typography.bodyLarge)
                        }
                        androidx.compose.material3.Text(
                            if (clearAllDevices) str(R.string.clear_stats_all_devices_detail) else str(R.string.clear_stats_this_device_only_note),
                            style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                            color = if (clearAllDevices) androidx.compose.material3.MaterialTheme.colorScheme.error
                                else androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant)
                        if (clearError) androidx.compose.material3.Text(
                            str(R.string.could_not_clear_listening_stats),
                            color = androidx.compose.material3.MaterialTheme.colorScheme.error)
                    }
                }),
                onConfirm = {
                            isClearingStats = true
                            clearError = false
                            viewModel.clearListeningStats(allDevices = accountWideAvailable && clearAllDevices) { succeeded ->
                                isClearingStats = false
                                if (succeeded) showClearConfirmation = false
                                else clearError = true
                                Toast.makeText(
                                    context,
                                    if (succeeded) str(R.string.listening_stats_cleared) else str(R.string.could_not_clear_listening_stats),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        },
            )
        }
    }
}

/** A figure that counts its way to a new period's value. */
@Composable
private fun animatedStat(target: Float): State<Float> = androidx.compose.animation.core.animateFloatAsState(
    targetValue = target,
    animationSpec = if (LocalReducedMotion.current) androidx.compose.animation.core.snap()
        else androidx.compose.animation.core.tween(
            durationMillis = 650,
            easing = androidx.compose.animation.core.FastOutSlowInEasing
        ),
    label = "statsValue"
)

@Composable
private fun MetricMiniCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    count: Int,
    label: String,
    isDark: Boolean,
    cardBg: Color,
    borderColor: Color,
    textPrimary: Color,
    textSecondary: Color,
    iconTint: Color = textPrimary,
    iconBg: Color = cardBg,
    modifier: Modifier = Modifier
) {
    val shownCount by animatedStat(count.toFloat())
    if (com.auralis.music.ui.glass.pageGlassEnabled()) {
        OptionalGlassCard(RoundedCornerShape(26.dp),cardBg,null,modifier.height(128.dp)) {
            Column(Modifier.fillMaxSize().padding(14.dp),verticalArrangement=Arrangement.SpaceBetween) {
                Icon(icon,null,tint=iconTint,modifier=Modifier.size(23.dp))
                Column {
                    Text(shownCount.roundToInt().toString(),fontSize=28.sp,fontWeight=FontWeight.Bold,color=textPrimary,letterSpacing=(-1).sp)
                    Text(label,color=textSecondary,fontSize=12.sp)
                }
            }
        }
        return
    }
    OptionalGlassCard(
        shape = RoundedCornerShape(18.dp),
        color = cardBg,
        border = androidx.compose.foundation.BorderStroke(1.dp, borderColor),
        modifier = modifier.height(78.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(iconBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(18.dp)
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            Column {
                Text(
                    text = shownCount.roundToInt().toString(),
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp
                    ),
                    color = textPrimary
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = textSecondary,
                    fontSize = 11.5.sp
                )
            }
        }
    }
}

fun makeDurationString(millis: Long): String {
    if (millis <= 0) return "0:00"
    val totalSec = millis / 1000
    val hours = totalSec / 3600
    val minutes = (totalSec % 3600) / 60
    val seconds = totalSec % 60
    return if (hours > 0) {
        String.format(Locale.getDefault(), "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.getDefault(), "%d:%02d", minutes, seconds)
    }
}

/** Vertical position of the Auralis mark's visual centre within ic_auralis_header_logo (measured). */
private const val LOGO_VISUAL_CENTER_Y = 0.573f
