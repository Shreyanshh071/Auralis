package com.auralis.music.ui.tv

import android.os.Bundle
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.draw.alpha
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.auralis.music.ui.glass.isLiquidGlassSupported
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.clipToBounds
import com.auralis.music.data.sync.StatsCloudSync
import kotlinx.coroutines.flow.Flow
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.roundToInt
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.semantics.*
import androidx.compose.ui.input.key.*
import com.auralis.music.ui.player.SeamlessArtworkBlurLayer
import androidx.compose.material.icons.outlined.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import coil.compose.AsyncImage
import com.auralis.music.R
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.util.UnstableApi
import com.auralis.music.createAppViewModels
import com.auralis.music.data.connect.AuralisConnect
import com.auralis.music.data.service.AuralisAudioPlayer
import com.auralis.music.data.service.ListeningTimeTracker
import com.auralis.music.domain.model.Track
import com.auralis.music.service.SurfaceLibrary
import com.auralis.music.ui.theme.ArtworkPaletteCache
import com.auralis.music.ui.viewmodel.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@UnstableApi
class TvActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val models = createAppViewModels(AuralisAudioPlayer.getInstance(applicationContext))
        ListeningTimeTracker.start(applicationContext)
        StatsCloudSync.init(applicationContext, models.statsRepository)
        lifecycleScope.launch(Dispatchers.IO) {
            StatsCloudSync.start(this)
            models.googleAccountSyncManager.startContinuousCloudSync(this)
        }
        val library = SurfaceLibrary(applicationContext)
        val player = models.getPlayerViewModel()
        val auth = models.getAuthViewModel()
        val home = models.getHomeViewModel(requiresArtistPicker = false)
        val options = TvOptions(applicationContext)
        setContent {
            val palette by ArtworkPaletteCache.currentPalette.collectAsState()
            // Preserve the artwork hue while keeping selected text readable on dark covers.
            val accent by androidx.compose.animation.animateColorAsState(
                Color.White.copy(alpha = .69f).compositeOver(palette.primary),
                androidx.compose.animation.core.tween(650),
                label = "Song tint"
            )
            CompositionLocalProvider(SongAccent provides accent) {
                MaterialTheme(colorScheme = darkColorScheme(
                    primary = accent, background = Night, surface = Panel, onSurface = Color.White
                )) {
                    TvShell(models, player, auth, home, library, options)
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        com.auralis.music.data.AppVisibility.set(true)
        AuralisConnect.setForeground(true)
    }

    override fun onStop() {
        com.auralis.music.data.AppVisibility.set(false)
        AuralisConnect.setForeground(false)
        super.onStop()
    }
}

internal val Night = Color(0xFF0E1014)
internal val Panel = Color(0xFF202329)
private val SongAccent = staticCompositionLocalOf { Color(0xFFDAE6EF) }
internal val Accent: Color @Composable get() = SongAccent.current
internal val Muted = Color(0xFFB6BBC4)
internal val Frost = Color.White.copy(alpha = .08f)

private enum class Page(val title: String, val icon: ImageVector) {
    HOME("Home", Icons.Outlined.Home),
    EXPLORE("Explore", Icons.Outlined.Explore),
    SEARCH("Search", Icons.Outlined.Search),
    LIBRARY("Library", Icons.Outlined.LibraryMusic),
    SETTINGS("Settings", Icons.Outlined.Settings)
}

internal data class TvRelease(val cover: String?, val subtitle: String?, val id: String)

internal data class TvCollection(
    val title: String,
    val songs: Flow<List<Track>>,
    val release: TvRelease? = null,
    val downloads: Boolean = false
) {
    constructor(title: String, load: suspend () -> List<Track>) :
        this(title, kotlinx.coroutines.flow.flow { emit(load()) })
}

@Composable
private fun TvShell(
    models: AppViewModelProvider, player: PlayerViewModel, auth: AuthViewModel,
    home: HomeViewModel, library: SurfaceLibrary, options: TvOptions
) {
    val context = LocalContext.current
    val state by player.uiState.collectAsState()
    val account by auth.uiState.collectAsState()
    var page by rememberSaveable { mutableStateOf(Page.HOME) }
    var detail by remember { mutableStateOf<TvCollection?>(null) }
    var startPanel by rememberSaveable { mutableStateOf(PlayerPanel.DEFAULT) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    val track = state.currentTrack
    val first = remember { FocusRequester() }
    val contentFocus = remember { FocusRequester() }
    LaunchedEffect(track?.id) { ArtworkPaletteCache.updateForTrack(context, track) }
    val welcome = !options.started && account.profile.uid.isBlank()
    val full = expanded && track != null
    BackHandler(full || detail != null || page != Page.HOME) {
        when {
            full -> expanded = false
            detail != null -> detail = null
            else -> page = Page.HOME
        }
    }
    fun play(tracks: List<Track>, index: Int) {
        startPanel = PlayerPanel.DEFAULT
        player.playTrack(tracks[index], tracks, index)
        expanded = true
    }
    val palette by ArtworkPaletteCache.currentPalette.collectAsState()
    val shellBackdrop = rememberLayerBackdrop()
    val frostSupported = isLiquidGlassSupported() && !options.reduced
    Box(Modifier.fillMaxSize().background(Night)) {
        Box(Modifier.matchParentSize().then(
            if (frostSupported) Modifier.layerBackdrop(shellBackdrop) else Modifier
        )) {
            if (track != null && !full) {
                Box(Modifier.matchParentSize().background(Brush.linearGradient(
                    listOf(palette.primary, palette.secondary, palette.tertiary)
                )))
                // Match the desktop's 48 dp blur at a 1280 dp window width.
                val screen = androidx.compose.ui.platform.LocalConfiguration.current
                val longSide = maxOf(screen.screenWidthDp, screen.screenHeightDp)
                if (!track.thumbnail.isNullOrBlank()) {
                    SeamlessArtworkBlurLayer(
                        artworkUrl = track.thumbnail,
                        isMiniPlayer = false,
                        blurRadius = (longSide * 48f / (1280f * 1.10f)).dp,
                        scale = 1.10f,
                        targetAlpha = 1f,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Box(Modifier.matchParentSize().background(Color.Black.copy(.32f)))
            } else {
                Box(Modifier.matchParentSize().background(Night))
            }
        }
        if (welcome) {
            TvWelcome(auth, options)
            return@Box
        }
        Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.weight(1f)) {
                var expandedNav by remember { mutableStateOf(true) }
                val railWidth by animateDpAsState(if (expandedNav) 176.dp else 62.dp,
                    tween(if (options.reduced) 0 else 260), label = "Navigation width")
                val railShape = RoundedCornerShape(12.dp)
                val glassTint = Brush.verticalGradient(listOf(
                    Color(0xFF17171C).copy(.32f), Color(0xFF101115).copy(.48f)
                ))
                val glass = if (frostSupported) Modifier.drawBackdrop(
                    backdrop = shellBackdrop,
                    shape = { railShape },
                    effects = { blur(32.dp.toPx() * .4f) },
                    highlight = null,
                    shadow = null,
                    backdropScale = .4f
                ) else Modifier
                Column(Modifier.width(railWidth).fillMaxHeight()
                    .onFocusChanged { expandedNav = it.hasFocus }.focusGroup().focusProperties { right = contentFocus }
                    .clip(railShape).then(glass).background(glassTint)
                    .border(.8.dp, Brush.verticalGradient(listOf(
                        Color.White.copy(.13f), Color.White.copy(.04f), Color.White.copy(.08f)
                    )), railShape).padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    val labelAlpha by animateFloatAsState(
                        if (expandedNav) 1f else 0f, tween(if (options.reduced) 0 else 180),
                        label = "Navigation labels"
                    )
                    Row(Modifier.fillMaxWidth().height(39.dp).clipToBounds(),
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.width(46.dp), contentAlignment = Alignment.Center) {
                            Image(painterResource(R.drawable.ic_auralis_header_logo), "Auralis", Modifier.size(30.dp))
                        }
                        Text("Auralis", Modifier.wrapContentWidth(Alignment.Start, unbounded = true).alpha(labelAlpha),
                            color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 21.sp, maxLines = 1)
                    }
                    Page.entries.forEach { item ->
                        if (item == Page.SETTINGS) {
                            HorizontalDivider(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), color = Color.White.copy(.10f))
                            listOf(Triple("Liked songs", Icons.Outlined.FavoriteBorder, SurfaceLibrary.FAVORITES),
                                Triple("History", Icons.Outlined.History, SurfaceLibrary.RECENT)).forEach { (title, icon, id) ->
                                RailItem(title, icon, detail?.title == title, labelAlpha) {
                                    page = Page.LIBRARY
                                    detail = TvCollection(title, library.observeTracks(id))
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            HorizontalDivider(Modifier.padding(horizontal = 12.dp, vertical = 5.dp), color = Color.White.copy(.10f))
                        }
                        RailItem(item.title,
                            if (item == Page.HOME && page == item && detail == null) Icons.Filled.Home else item.icon,
                            page == item && detail == null, labelAlpha,
                            if (page == item) Modifier.focusRequester(first) else Modifier) {
                            detail = null
                            page = item
                        }
                    }
                }
                Spacer(Modifier.width(20.dp))
                Box(Modifier.weight(1f).focusRequester(contentFocus).padding(top = 6.dp, end = 6.dp)) {
                    val pages = rememberSaveableStateHolder()
                    val collection = detail
                    if (collection != null) {
                        TvDetail(collection, player, { detail = null }, ::play)
                    } else pages.SaveableStateProvider(page.name) {
                        when (page) {
                            Page.HOME -> TvHome(home, models, library, options, track?.id, { detail = it }, ::play) { page = Page.SEARCH }
                            Page.EXPLORE -> TvExplore(models, { detail = it }, ::play)
                            Page.SEARCH -> TvSearch(models, { detail = it }, ::play)
                            Page.LIBRARY -> TvLibrary(library, { detail = it })
                            Page.SETTINGS -> TvSettings(auth, options, state, player)
                        }
                    }
                }
            }
            if (track != null) NowPlayingBar(player, state) { startPanel = it; expanded = true }
        }
        LaunchedEffect(detail, page) {
            if (detail == null && page != Page.SEARCH) {
                if (page == Page.SETTINGS) contentFocus.requestFocus() else first.requestFocus()
            }
        }
        if (full) TvPlayer(player, state, options, startPanel) { expanded = false }
    }
}

@Composable
internal fun TvButton(
    label: String, modifier: Modifier = Modifier, icon: ImageVector? = null,
    selected: Boolean = false, enabled: Boolean = true, onClick: () -> Unit
) {
    var focus by remember { mutableStateOf(false) }
    Button(onClick, modifier.onFocusChanged { focus = it.isFocused }, enabled = enabled,
        shape = RoundedCornerShape(24.dp), contentPadding = PaddingValues(12.dp, 8.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = when { focus -> Color.White; selected -> Accent.copy(alpha = .27f); else -> Frost },
            contentColor = if (focus) Night else Color.White
        )) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(19.dp))
            Spacer(Modifier.width(7.dp))
        }
        Text(label, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun Heading(title: String) {
    Text(title, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 27.sp,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun RailItem(
    title: String,
    icon: ImageVector,
    selected: Boolean,
    labelAlpha: Float,
    modifier: Modifier = Modifier,
    click: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val itemShape = RoundedCornerShape(7.dp)
    val fill by animateFloatAsState(
        when { focused -> .26f; selected -> .16f; else -> 0f },
        label = "Navigation highlight"
    )
    Row(modifier.fillMaxWidth().height(36.dp).clip(itemShape)
        .background(Color.White.copy(fill))
        .border(if (focused) 1.5.dp else 0.dp,
            if (focused) Color.White.copy(.76f) else Color.Transparent, itemShape)
        .onFocusChanged { focused = it.isFocused }
        .semantics { contentDescription = title }
        .clickable(onClick = click),
        verticalAlignment = Alignment.CenterVertically) {
        val tint = Color.White.copy(if (focused || selected) 1f else .72f)
        Box(Modifier.width(46.dp), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(22.dp), tint = tint)
        }
        Text(title, Modifier.wrapContentWidth(Alignment.Start, unbounded = true).alpha(labelAlpha),
            color = tint, fontSize = 14.sp,
            fontWeight = if (selected || focused) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1)
    }
}

@Composable
internal fun NavItem(title: String, icon: ImageVector, selected: Boolean = false,
    modifier: Modifier = Modifier, expanded: Boolean = true, click: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val color = when { focused -> Night; selected -> Accent; else -> Muted }
    Row(modifier.fillMaxWidth().height(38.dp).clip(RoundedCornerShape(11.dp))
        .background(if (focused) Color.White else if (selected) Frost else Color.Transparent)
        .onFocusChanged { focused = it.isFocused }.clickable(onClick = click).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        Icon(icon, if (expanded) null else title, Modifier.size(19.dp), tint = color)
        if (expanded) Text(title, color = color, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
internal fun ActionIcon(icon: ImageVector, label: String, modifier: Modifier = Modifier,
    active: Boolean = false, major: Boolean = false, click: () -> Unit) {
    var focus by remember { mutableStateOf(false) }
    Box(modifier.size(if (major) 48.dp else 40.dp).clip(CircleShape)
        .background(when { focus -> Color.White; major -> Accent; active -> Frost; else -> Color.Transparent })
        .onFocusChanged { focus = it.isFocused }.clickable(onClick = click), contentAlignment = Alignment.Center) {
        Icon(icon, label, Modifier.size(if (major) 31.dp else 22.dp),
            tint = when { focus || major -> Night; active -> Accent; else -> Color.White })
    }
}

@Composable
internal fun Transport(player: PlayerViewModel, state: PlayerUiState, modifier: Modifier = Modifier, mini: Boolean = false) {
    @Composable
    fun control(name: String, mod: Modifier = Modifier, action: () -> Unit, glyph: @Composable (Color) -> Unit) {
        var focus by remember { mutableStateOf(false) }
        Box(mod.size(if (mini) 35.dp else 49.dp).clip(CircleShape)
            .background(if (focus) Color.White.copy(.24f) else Color.Transparent)
            .onFocusChanged { focus = it.isFocused }.semantics { contentDescription = name }
            .clickable(onClick = action), contentAlignment = Alignment.Center) { glyph(Color.White) }
    }
    val iconSize = if (mini) 18.dp else 24.dp
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (mini) 5.dp else 11.dp)) {
        control("Shuffle", action = { player.toggleShuffle() }) {
            Icon(Icons.Rounded.Shuffle, null, Modifier.size(iconSize), tint = if (state.isShuffled) Accent else it)
        }
        control("Previous", action = { player.previous() }) {
            if (mini) Icon(Icons.Rounded.SkipPrevious, null, Modifier.size(23.dp), tint = it)
            else ClassicSkipGlyph(false, it, Modifier.size(31.dp, 19.dp))
        }
        control(if (state.isPlaying) "Pause" else "Play", modifier, player::togglePlayPause) {
            MorphingPlayPauseGlyph(state.isPlaying, it, if (mini) Modifier.size(18.dp, 21.dp) else Modifier.size(25.dp, 29.dp))
        }
        control("Next", action = { player.next() }) {
            if (mini) Icon(Icons.Rounded.SkipNext, null, Modifier.size(23.dp), tint = it)
            else ClassicSkipGlyph(true, it, Modifier.size(31.dp, 19.dp))
        }
        control("Repeat", action = { player.toggleRepeat() }) {
            Icon(if (state.repeatMode.name == "ONE") Icons.Rounded.RepeatOne else Icons.Rounded.Repeat, null,
                Modifier.size(iconSize), tint = if (state.repeatMode.name == "OFF") it else Accent)
        }
    }
}

@Composable
internal fun VolumeRail(vertical: Boolean) {
    val context = LocalContext.current
    val audio = remember { context.getSystemService(android.media.AudioManager::class.java) }
    val stream = android.media.AudioManager.STREAM_MUSIC
    val max = audio.getStreamMaxVolume(stream).coerceAtLeast(1)
    var level by remember { mutableIntStateOf(audio.getStreamVolume(stream)) }
    var restore by remember { mutableIntStateOf(level.coerceAtLeast(1)) }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(audio) {
        while (true) {
            level = audio.getStreamVolume(stream)
            kotlinx.coroutines.delay(500)
        }
    }
    fun adjust(value: Int) {
        if (!audio.isVolumeFixed) {
            audio.setStreamVolume(stream, value.coerceIn(0, max), 0)
            level = audio.getStreamVolume(stream)
        }
    }
    val fraction = level.toFloat() / max
    val iconOverFill = fraction > (if (vertical) .13f else .16f)
    val thickness by animateDpAsState(if (focused) 24.dp else 20.dp, label = "Volume width")
    val railSize = if (vertical) Modifier.width(thickness).fillMaxHeight(.34f) else Modifier.size(90.dp, 27.dp)
    val dragVolume = Modifier.pointerInput(vertical, max) {
        detectDragGestures { event, _ ->
            event.consume()
            val progress = if (vertical) 1f - event.position.y / size.height else event.position.x / size.width
            adjust((progress * max).roundToInt())
        }
    }
    Box(railSize.then(dragVolume).clip(CircleShape).background(Color.Black.copy(.22f))
        .border(1.dp, if (focused) Color.White else Color.White.copy(.24f), CircleShape)
        .onFocusChanged { focused = it.isFocused }
        .onPreviewKeyEvent {
            if (it.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            val delta = when (it.key) {
                Key.DirectionUp -> 1
                Key.DirectionDown -> -1
                else -> return@onPreviewKeyEvent false
            }
            adjust(level + delta)
            true
        }.semantics { contentDescription = "Volume $level of $max. Up or down to adjust, OK to mute." }
        .clickable { if (level > 0) { restore = level; adjust(0) } else adjust(restore) },
        contentAlignment = if (vertical) Alignment.BottomCenter else Alignment.CenterStart) {
        if (fraction > 0) Box((if (vertical) Modifier.fillMaxWidth().fillMaxHeight(fraction)
            else Modifier.fillMaxHeight().fillMaxWidth(fraction)).background(Color.White.copy(.8f)))
        Icon(if (level > 0) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff, null,
            Modifier.padding(3.dp, 6.dp).size(14.dp), tint = if (iconOverFill) Night else Color.White)
    }
}

@Composable
private fun NowPlayingBar(player: PlayerViewModel, state: PlayerUiState, expand: (PlayerPanel) -> Unit) {
    val track = state.currentTrack ?: return
    val position = player.playbackPositionMs.collectAsState()
    var focused by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().height(74.dp).clip(RoundedCornerShape(16.dp))
        .background(Brush.horizontalGradient(listOf(Accent.copy(.14f), Frost, Color.Black.copy(.2f))))
        .border(1.dp, Frost, RoundedCornerShape(16.dp)).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clip(RoundedCornerShape(11.dp)).background(if (focused) Frost else Color.Transparent)
            .onFocusChanged { focused = it.isFocused }.clickable { expand(PlayerPanel.DEFAULT) }.padding(4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
            AsyncImage(track.thumbnail, null, Modifier.size(53.dp).clip(RoundedCornerShape(9.dp)), contentScale = ContentScale.Crop)
            Column(Modifier.weight(1f)) {
                Text(track.title, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(track.artist, color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        ActionIcon(if (state.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
            "Like", active = state.isFavorite) { player.toggleFavorite() }
        Column(Modifier.weight(1.44f), horizontalAlignment = Alignment.CenterHorizontally) {
            Transport(player, state, mini = true)
            Progress(position, state.durationMs, player::seekTo, mini = true)
        }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            VolumeRail(false)
            ActionIcon(Icons.Outlined.Textsms, "Lyrics") { expand(PlayerPanel.LYRICS) }
            ActionIcon(Icons.AutoMirrored.Filled.FormatListBulleted, "Queue") { expand(PlayerPanel.QUEUE) }
            ActionIcon(Icons.Default.Fullscreen, "Full player") { expand(PlayerPanel.DEFAULT) }
        }
    }
}
