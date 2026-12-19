package com.auralis.music.ui.tv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.*
import androidx.compose.ui.input.key.*
import com.auralis.music.ui.player.PlayerBackground
import com.auralis.music.ui.player.PlayerBackgroundStyle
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
        lifecycleScope.launch(Dispatchers.IO) {
            models.googleAccountSyncManager.startContinuousCloudSync(this)
        }
        val library = SurfaceLibrary(applicationContext)
        val player = models.getPlayerViewModel()
        val auth = models.getAuthViewModel()
        val home = models.getHomeViewModel(requiresArtistPicker = false)
        val options = TvOptions(applicationContext)
        setContent {
            val palette by ArtworkPaletteCache.currentPalette.collectAsState()
            val accent by androidx.compose.animation.animateColorAsState(
                lerp(palette.primary, Color.White, .42f), androidx.compose.animation.core.tween(650), label = "Song tint")
            CompositionLocalProvider(SongAccent provides accent) {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Accent, background = Night, surface = Panel, onSurface = Color.White
            )) {
                TvShell(models, player, auth, home, library, options)
            }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        AuralisConnect.setForeground(true)
    }

    override fun onStop() {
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

internal data class TvCollection(val title: String, val load: suspend () -> List<Track>)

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
    var startQueue by remember { mutableStateOf(false) }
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
        player.playTrack(tracks[index], tracks, index)
        expanded = true
    }
    val palette by ArtworkPaletteCache.currentPalette.collectAsState()
    Box(Modifier.fillMaxSize().background(Night)) {
        if (track != null && !full) {
            PlayerBackground(PlayerBackgroundStyle.BLUR, track.thumbnail, palette, Modifier.fillMaxSize(), isPlaying = false)
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(
            palette.primary.copy(.17f), Night.copy(.52f), Night.copy(.84f)))))
        if (welcome) {
            TvWelcome(auth, options)
            return@Box
        }
        Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.weight(1f)) {
                Column(Modifier.width(157.dp).fillMaxHeight().focusProperties { right = contentFocus }
                    .background(Color.Black.copy(alpha = .32f), RoundedCornerShape(19.dp))
                    .border(1.dp, Frost, RoundedCornerShape(19.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(Modifier.padding(7.dp, 9.dp, 0.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Image(painterResource(R.drawable.ic_auralis_header_logo), null, Modifier.size(28.dp))
                        Spacer(Modifier.width(7.dp))
                        Text("Auralis", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 22.sp)
                    }
                    Page.entries.forEach { item ->
                        if (item == Page.SETTINGS) {
                            HorizontalDivider(Modifier.padding(9.dp), color = Frost)
                            listOf(Triple("Liked songs", Icons.Outlined.FavoriteBorder, SurfaceLibrary.FAVORITES),
                                Triple("History", Icons.Outlined.History, SurfaceLibrary.RECENT),
                                Triple("Downloads", Icons.Outlined.Download, SurfaceLibrary.DOWNLOADS)).forEach { (title, icon, id) ->
                                NavItem(title, icon) {
                                    page = Page.LIBRARY
                                    detail = TvCollection(title) { library.tracks(id) }
                                }
                            }
                            Spacer(Modifier.weight(1f))
                        }
                        NavItem(item.title, item.icon, page == item && detail == null,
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
                            Page.HOME -> TvHome(home, models, { detail = it }, ::play) { page = Page.SEARCH }
                            Page.EXPLORE -> TvExplore(models, { detail = it }, ::play)
                            Page.SEARCH -> TvSearch(models, { detail = it }, ::play)
                            Page.LIBRARY -> TvLibrary(library, { detail = it })
                            Page.SETTINGS -> TvSettings(auth, options, state, player)
                        }
                    }
                }
            }
            if (track != null) NowPlayingBar(player, state) { startQueue = it; expanded = true }
        }
        LaunchedEffect(detail, page) {
            if (detail == null && page != Page.SEARCH) {
                if (page == Page.SETTINGS) contentFocus.requestFocus() else first.requestFocus()
            }
        }
        if (full) TvPlayer(player, state, library, options, startQueue) { expanded = false; startQueue = false }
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
internal fun NavItem(title: String, icon: ImageVector, selected: Boolean = false,
    modifier: Modifier = Modifier, click: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val color = when { focused -> Night; selected -> Accent; else -> Muted }
    Row(modifier.fillMaxWidth().height(38.dp).clip(RoundedCornerShape(11.dp))
        .background(if (focused) Color.White else if (selected) Frost else Color.Transparent)
        .onFocusChanged { focused = it.isFocused }.clickable(onClick = click).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        Icon(icon, null, Modifier.size(19.dp), tint = color)
        Text(title, color = color, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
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
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        control("Shuffle", action = { player.toggleShuffle() }) {
            Icon(Icons.Rounded.Shuffle, null, Modifier.size(iconSize), tint = if (state.isShuffled) Accent else it)
        }
        control("Previous", action = { player.previous() }) {
            if (mini) Icon(Icons.Rounded.SkipPrevious, null, Modifier.size(23.dp), tint = it)
            else ClassicSkipGlyph(false, it, Modifier.size(39.dp, 24.dp))
        }
        control(if (state.isPlaying) "Pause" else "Play", modifier, player::togglePlayPause) {
            MorphingPlayPauseGlyph(state.isPlaying, it, if (mini) Modifier.size(18.dp, 21.dp) else Modifier.size(30.dp, 35.dp))
        }
        control("Next", action = { player.next() }) {
            if (mini) Icon(Icons.Rounded.SkipNext, null, Modifier.size(23.dp), tint = it)
            else ClassicSkipGlyph(true, it, Modifier.size(39.dp, 24.dp))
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
    val size = if (vertical) Modifier.size(26.dp, 114.dp) else Modifier.size(90.dp, 27.dp)
    Box(size.clip(CircleShape).background(Color.Black.copy(.3f))
        .border(if (focused) 2.dp else 0.dp, if (focused) Accent else Color.Transparent, CircleShape)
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
            Modifier.padding(5.dp).size(16.dp), tint = if (fraction > .22f) Night else Color.White)
    }
}

@Composable
private fun NowPlayingBar(player: PlayerViewModel, state: PlayerUiState, expand: (Boolean) -> Unit) {
    val track = state.currentTrack ?: return
    val position = player.playbackPositionMs.collectAsState()
    var focused by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().height(74.dp).clip(RoundedCornerShape(16.dp))
        .background(Brush.horizontalGradient(listOf(Accent.copy(.14f), Frost, Color.Black.copy(.2f))))
        .border(1.dp, Frost, RoundedCornerShape(16.dp)).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clip(RoundedCornerShape(11.dp)).background(if (focused) Frost else Color.Transparent)
            .onFocusChanged { focused = it.isFocused }.clickable { expand(false) }.padding(4.dp),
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
            Progress(position, state.durationMs, player::seekTo)
        }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            VolumeRail(false)
            ActionIcon(Icons.Outlined.Textsms, "Lyrics") { expand(false) }
            ActionIcon(Icons.AutoMirrored.Filled.FormatListBulleted, "Queue") { expand(true) }
            ActionIcon(Icons.Default.Fullscreen, "Full player") { expand(false) }
        }
    }
}
