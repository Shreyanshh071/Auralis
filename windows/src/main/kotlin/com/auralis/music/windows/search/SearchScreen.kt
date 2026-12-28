package com.auralis.music.windows.search

import androidx.compose.foundation.layout.fillMaxHeight

import com.auralis.music.ui.i18n.desktopText
import com.auralis.music.domain.model.Artist

import androidx.compose.ui.draw.clip
import kotlinx.coroutines.launch
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.hoverable
import com.auralis.music.ui.components.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import com.auralis.music.windows.PageHost
import com.auralis.music.windows.PageMotion
import androidx.compose.animation.animateContentSize
import com.auralis.music.ui.theme.LocalReducedMotion
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import com.auralis.music.ui.components.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import com.auralis.music.ui.components.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.auralis.music.ui.search.LocalSearchUi
import com.auralis.music.ui.search.SearchResultsList
import com.auralis.music.ui.search.SearchUiPlatform
import com.auralis.music.ui.search.SearchUiStrings

private val isMac = System.getProperty("os.name").orEmpty().lowercase().contains("mac")

/** Width of the results column: a phone-like list stays readable in a wide window. */
private val ContentMaxWidth = 860.dp

/** Home's anchored search: the same live songs and recent queries as the full search page. */
@Composable
fun FindMusicDropdown(
    state: DesktopSearchState,
    currentTrackId: String?,
    isPlaying: Boolean,
    onPlay: (com.auralis.music.domain.model.Track, List<com.auralis.music.domain.model.Track>) -> Unit,
    onSearch: (String) -> Unit,
    onPlayNext: (com.auralis.music.domain.model.Track) -> Unit,
    onAddToQueue: (com.auralis.music.domain.model.Track) -> Unit,
    onMenuClick: (com.auralis.music.domain.model.Track) -> Unit,
    onTypingChange: (Boolean) -> Unit,
    liquidify: Boolean = false,
    artwork: String? = null,
    compact: Boolean = false,
    /** The slim field centred in the title bar; the results open centred beneath it. */
    bar: Boolean = false,
    focusRequests: Int = 0,
    onOpenArtist: ((Artist) -> Unit)? = null
) {
    var expanded by remember { androidx.compose.runtime.mutableStateOf(false) }
    var mounted by remember { androidx.compose.runtime.mutableStateOf(false) }
    var anchorWidthPx by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(focusRequests) { if (bar && focusRequests > 0) focus.requestFocus() }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val gap = with(density) { (if (bar) com.auralis.music.windows.TITLE_SEARCH_HEIGHT + 6.dp else if (compact) 46.dp else 72.dp).roundToPx() }
    val position = remember(gap, bar) {
        object : androidx.compose.ui.window.PopupPositionProvider {
            override fun calculatePosition(anchorBounds: androidx.compose.ui.unit.IntRect,
                windowSize: androidx.compose.ui.unit.IntSize, layoutDirection: androidx.compose.ui.unit.LayoutDirection,
                popupContentSize: androidx.compose.ui.unit.IntSize): androidx.compose.ui.unit.IntOffset {
                val x = (if (bar) anchorBounds.left else anchorBounds.right - popupContentSize.width)
                    .coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0))
                val y = (anchorBounds.top + gap).coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0))
                return androidx.compose.ui.unit.IntOffset(x, y)
            }
        }
    }
    // Title bar: the bar itself is the text field (no second field inside the dropdown).
    var fieldFocused by remember { androidx.compose.runtime.mutableStateOf(false) }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val choices = state.suggestions.take(3)
    var selected by remember(expanded, state.query, choices) { mutableIntStateOf(-1) }
    val preview = choices.getOrNull(selected)
    val fieldText = preview ?: state.query
    var editor by remember { androidx.compose.runtime.mutableStateOf(TextFieldValue()) }
    val fieldValue = if (editor.text == fieldText) editor else TextFieldValue(fieldText, TextRange(fieldText.length))
    fun edit(value: TextFieldValue) {
        editor = value
        if (value.text == fieldText) return
        selected = -1
        state.onQueryChange(value.text)
        expanded = true
    }
    fun navigate(key: Key): Boolean {
        if (!expanded || choices.isEmpty() || state.query.isBlank()) return false
        selected = when (key) {
            Key.DirectionDown -> if (selected == choices.lastIndex) -1 else selected + 1
            Key.DirectionUp -> if (selected == -1) choices.lastIndex else selected - 1
            else -> return false
        }
        val text = choices.getOrNull(selected) ?: state.query
        editor = TextFieldValue(text, TextRange(text.length))
        return true
    }
    fun dismiss() { selected = -1; expanded = false; onTypingChange(false) }
    fun submit(text: String) {
        if (text.isNotBlank()) { dismiss(); if (bar) focusManager.clearFocus(); onSearch(text) }
    }
    fun open() {
        if (bar && !expanded && state.hasSubmitted) state.onQueryChange(state.query)
        expanded = true
    }
    val hover = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    // A press on the title bar's drag area (handled by Windows, not Compose) closes the dropdown.
    val titleBarPresses = TitleBarPresses.count
    LaunchedEffect(titleBarPresses) {
        if (bar && titleBarPresses > 0 && (expanded || fieldFocused)) { dismiss(); focusManager.clearFocus() }
    }
    val showPopup = if (bar) {
        expanded && anchorWidthPx > 0 && state.query.isNotBlank() &&
            (state.suggestions.isNotEmpty() || state.liveSongs.isNotEmpty() ||
                (onOpenArtist != null && state.liveArtists.isNotEmpty()))
    } else mounted
    Box(if (bar) Modifier.onSizeChanged { anchorWidthPx = it.width } else Modifier) {
        if (bar) {
            val fieldStyle = MaterialTheme.typography.bodyMedium.copy(
                color = Color(0xFFF3EEF6),
                letterSpacing = 0.1.sp
            )
            Row(Modifier.fillMaxSize().clip(RoundedCornerShape(50))
                .background(androidx.compose.ui.graphics.Color.White.copy(alpha = if (hovered || expanded) .12f else .035f))
                .hoverable(hover)
                .clickable(interactionSource = hover, indication = null) { focus.requestFocus(); open() }
                .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.Search, null, Modifier.size(18.dp), tint = androidx.compose.ui.graphics.Color(0xFFBDB7C5))
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.CenterStart) {
                    BasicTextField(
                        value = fieldValue,
                        onValueChange = ::edit,
                        singleLine = true,
                        textStyle = fieldStyle,
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(androidx.compose.ui.graphics.Color(0xFFE8E4EB)),
                        modifier = Modifier.fillMaxSize().focusRequester(focus)
                            .onFocusChanged { f ->
                                fieldFocused = f.isFocused
                                if (f.isFocused) { open(); onTypingChange(true) }
                                // Clicking a result moves focus first; give the click a moment to land.
                                else scope.launch { kotlinx.coroutines.delay(200); if (!fieldFocused) dismiss() }
                            }
                            .onPreviewKeyEvent { event ->
                                if (event.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) false
                                else when (event.key) {
                                    Key.Enter, Key.NumPadEnter -> { submit(fieldText); true }
                                    Key.DirectionUp, Key.DirectionDown -> navigate(event.key)
                                    androidx.compose.ui.input.key.Key.Escape -> { dismiss(); focusManager.clearFocus(); true }
                                    else -> false
                                }
                            },
                        decorationBox = { innerTextField ->
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                                if (state.query.isEmpty()) Text(
                                    text = desktopText("Search"),
                                    style = fieldStyle.copy(color = Color.White.copy(alpha = .72f)),
                                    maxLines = 1
                                )
                                innerTextField()
                            }
                        }
                    )
                }
                if (state.query.isNotEmpty()) Icon(Icons.Default.Close, desktopText("Clear search"), Modifier.size(16.dp)
                    .clickable { state.onQueryChange(""); focus.requestFocus() }, tint = androidx.compose.ui.graphics.Color(0xFFBDB7C5))
            }
        } else
        if (compact) com.auralis.music.ui.components.IconButton(onClick = {
            if (expanded) dismiss() else { mounted = true; expanded = true }
        }) { Icon(Icons.Default.Search, desktopText("Find music"), Modifier.size(20.dp)) }
        else
        com.auralis.music.ui.components.FilledTonalButton(
            onClick = {
                if (expanded) dismiss() else {
                    mounted = true
                    expanded = true
                }
            }, modifier = Modifier.height(64.dp).widthIn(min = 176.dp),
            colors = androidx.compose.material3.ButtonDefaults.filledTonalButtonColors(
                containerColor = androidx.compose.ui.graphics.Color.White.copy(alpha = .10f),
                contentColor = MaterialTheme.colorScheme.onSurface),
            shape = RoundedCornerShape(14.dp), contentPadding = PaddingValues(18.dp, 16.dp)
        ) {
            Icon(Icons.Default.Search, null, Modifier.size(22.dp))
            Spacer(Modifier.width(10.dp))
            Text(desktopText("Find music"), style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp))
        }
        if (showPopup) {
            com.auralis.music.ui.components.DesktopModalEffect(active = !bar || (expanded && fieldFocused))
            androidx.compose.ui.window.Popup(
                popupPositionProvider = position,
                // Title bar: typing stays in the bar, so the dropdown never takes focus.
                // A click outside closes it and leaves the field; a click on the field itself focuses it again.
                // A click on the bar itself isn't "outside": keep the open dropdown instead of
                // closing it and replaying its entrance.
                onDismissRequest = { if (!(bar && hovered)) { dismiss(); if (bar) focusManager.clearFocus() } },
                properties = androidx.compose.ui.window.PopupProperties(focusable = !bar)
            ) {
                val reveal = remember { androidx.compose.animation.core.Animatable(0f) }
                LaunchedEffect(expanded) {
                    if (!bar && expanded) {
                        androidx.compose.runtime.withFrameNanos { }
                        focus.requestFocus()
                        onTypingChange(true)
                    }
                }
                LaunchedEffect(expanded) {
                    if (expanded) {
                        // Start on this popup's clock. The parent
                        // clock can finish the animation while a new popup is being created.
                        reveal.animateTo(1f, androidx.compose.animation.core.tween(if (bar) 140 else 220,
                            easing = androidx.compose.animation.core.FastOutSlowInEasing))
                        if (!bar && state.hasSubmitted) state.onQueryChange(state.query)
                    } else {
                        reveal.animateTo(0f, androidx.compose.animation.core.tween(140,
                            easing = androidx.compose.animation.core.FastOutSlowInEasing))
                        mounted = false
                    }
                }
                // Use the already cached cover for the frosted backdrop. GPU readback of the
                // whole window here stalled the event thread before the first popup frame.
                val popupWidth = if (bar) with(density) { anchorWidthPx.toDp() } else 480.dp
                SearchDropdownSurface(liquidify, artwork, glass = bar, modifier = Modifier.width(popupWidth)
                    .heightIn(max = 460.dp)
                    .then(Modifier.graphicsLayer {
                        // Make the very first painted frame visible, before the frame clock
                        // begins advancing the rest of the fade.
                        alpha = if (expanded) maxOf(if (bar) .25f else .08f, reveal.value) else reveal.value
                        translationY = -(if (bar) 6.dp else 10.dp).toPx() * (1f - reveal.value)
                        scaleY = .97f + .03f * reveal.value
                        scaleX = if (bar) 1f else scaleY
                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(if (bar) .5f else 1f, 0f)
                    })) {
                    Column(Modifier.fillMaxWidth().padding(top = if (bar) 8.dp else 4.dp)) {
                        if (!bar) SearchBar(fieldValue, ::edit, { submit(fieldText) }, { state.onQueryChange("") },
                            ::navigate,
                            ::dismiss, focus, Modifier.fillMaxWidth().padding(12.dp))
                        Box(Modifier.fillMaxWidth()) {
                            SuggestionsOrRecent(state, currentTrackId, isPlaying,
                                onPlay = { track, tracks -> dismiss(); onPlay(track, tracks) },
                                onPlayNext = onPlayNext, onAddToQueue = onAddToQueue,
                                onMenuClick = { dismiss(); onMenuClick(it) }, onSearch = ::submit,
                                fillAvailableHeight = false,
                                selectedSuggestion = preview,
                                onOpenArtist = onOpenArtist?.let { openArtist ->
                                    { artist -> dismiss(); if (bar) focusManager.clearFocus(); openArtist(artist) }
                                })
                        }
                    }
                }
            }
        }
    }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { onTypingChange(false) } }
}

/** Frost the actual app beneath search while keeping recommendation rows sharp. */
@Composable
internal fun SearchDropdownSurface(liquidify: Boolean, artwork: String?, modifier: Modifier = Modifier,
    backdrop: androidx.compose.ui.graphics.ImageBitmap? = null,
    backdropOffset: androidx.compose.ui.unit.IntOffset = androidx.compose.ui.unit.IntOffset.Zero,
    /** Title bar: translucent frosted glass (the playing cover blurred under a see-through tint). */
    glass: Boolean = false,
    content: @Composable () -> Unit) {
    val light = MaterialTheme.colorScheme.onSurface.luminance() < .5f
    val reducedMotion = com.auralis.music.ui.theme.LocalReducedMotion.current
    com.auralis.music.windows.LiquidPopupSurface(modifier,
        tint = com.auralis.music.windows.liquidGlassTint(light)) {
        // Animate the measured content inside the glass. Animating outside it made
        // the glass/border jump to their final size and merely clipped them open.
        // A spring also carries velocity when text suggestions and songs arrive apart.
        Box(Modifier.fillMaxWidth().animateContentSize(animationSpec = if (reducedMotion)
            androidx.compose.animation.core.snap() else androidx.compose.animation.core.spring(
                dampingRatio = 1f, stiffness = 650f), alignment = Alignment.TopStart)) {
            content()
        }
    }
}

/** The Windows pieces of the shared search UI. Text is English until the app's translations are shared. */
private val DesktopSearchUi = SearchUiPlatform(
    artwork = { url, modifier, cornerRadius, contentDescription -> DesktopArtwork(url, modifier, cornerRadius, contentDescription) },
    nowPlayingIndicator = { _, _, _ -> },
    strings = SearchUiStrings(
        albumBy = { "Album • $it" },
        songBy = { "Song • $it" },
        variousArtists = { "Various Artists" },
        single = { "Single" },
        artist = { "Artist" },
        options = { "Options" }
    )
)

@Composable
fun SearchScreen(
    state: DesktopSearchState,
    currentTrackId: String?,
    isPlaying: Boolean,
    onPlay: ((com.auralis.music.domain.model.Track, List<com.auralis.music.domain.model.Track>) -> Unit)?,
    onUnavailable: (String) -> Unit,
    onOpenArtist: (com.auralis.music.domain.model.Artist) -> Unit = { onUnavailable(if (isMac) "Artist pages on macOS come next" else "Artist pages on Windows come next") },
    onOpenAlbum: (com.auralis.music.domain.model.PlaylistResult) -> Unit = { onUnavailable(if (isMac) "Album pages on macOS come next" else "Album pages on Windows come next") },
    onPlayNext: (com.auralis.music.domain.model.Track) -> Unit = {},
    onAddToQueue: (com.auralis.music.domain.model.Track) -> Unit = {},
    onMenuClick: (com.auralis.music.domain.model.Track) -> Unit = { onUnavailable(if (isMac) "Song options on macOS come next" else "Song options on Windows come next") },
    /** Changes each time Ctrl+F asks for the search field. */
    focusRequests: Int = 0,
    onTypingChange: (Boolean) -> Unit = {}
) {
    // The title bar owns the single search field; results use the whole content panel.
    Column(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
            val results = state.results
            val searchPhase = when {
                state.isSearching && results.isEmpty() -> "loading"
                state.submittedQuery != null && results.isNotEmpty() -> "results"
                state.submittedQuery != null && state.searchFailed -> "error"
                state.submittedQuery != null -> "empty"
                else -> "recent"
            }
            PageHost(
                target = searchPhase,
                motion = { _, _ -> PageMotion.Switch },
                reduced = com.auralis.music.ui.theme.LocalReducedMotion.current,
                modifier = Modifier.fillMaxSize()
            ) { phase ->
                when (phase) {
                    "loading" -> Box(Modifier.fillMaxSize().padding(top = 40.dp), contentAlignment = Alignment.TopCenter) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(36.dp))
                            Text(desktopText("Searching…"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    "results" -> CompositionLocalProvider(LocalSearchUi provides DesktopSearchUi) {
                        SearchResultsList(
                            results = results,
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                            query = state.submittedQuery.orEmpty(),
                            searchFailed = state.searchFailed,
                            onRetry = { state.submittedQuery?.let { state.search(it) } },
                            currentTrackId = currentTrackId,
                            isPlaying = isPlaying,
                            onTrackClick = { track, list ->
                                if (onPlay != null) onPlay(track, list) else onUnavailable("Playback needs VLC (64-bit)")
                            },
                            onPlayNext = onPlayNext,
                            onAddToQueue = onAddToQueue,
                            onMenuClick = onMenuClick,
                            onArtistClick = onOpenArtist,
                            onPlaylistClick = onOpenAlbum
                        )
                    }
                    "error" -> CenteredMessage("Couldn't reach YouTube Music.", action = "Retry") {
                        state.submittedQuery?.let { state.search(it) }
                    }
                    "empty" -> CenteredMessage("No results for “${state.submittedQuery}”")
                    else -> SuggestionsOrRecent(
                        state = state,
                        currentTrackId = currentTrackId,
                        isPlaying = isPlaying,
                        onPlay = { track, list ->
                            if (onPlay != null) onPlay(track, list) else onUnavailable("Playback needs VLC (64-bit)")
                        },
                        onPlayNext = onPlayNext,
                        onAddToQueue = onAddToQueue,
                        onMenuClick = onMenuClick,
                        onOpenArtist = onOpenArtist
                    )
                }
            }
        }
    }
}

/** The phone's minimal search row: icon, borderless field with "Search Auralis", clear button. */
@Composable
private fun SearchBar(
    query: TextFieldValue,
    onQueryChange: (TextFieldValue) -> Unit,
    onSearch: () -> Unit,
    onClear: () -> Unit,
    navigate: (Key) -> Boolean,
    onDismiss: () -> Unit,
    focusRequester: FocusRequester,
    modifier: Modifier = Modifier
) {
    Surface(modifier = modifier, shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)) {
        Row(modifier = Modifier.padding(horizontal = 12.dp).height(52.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f))
            Spacer(Modifier.width(12.dp))
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (query.text.isEmpty()) {
                    Text(
                        text = desktopText("Search Auralis"),
                        style = TextStyle(color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.50f), fontSize = 16.sp)
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    textStyle = TextStyle(color = MaterialTheme.colorScheme.onBackground, fontSize = 16.sp, fontWeight = FontWeight.Normal),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        // Enter searches, Escape closes the dropdown.
                        .onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (event.key) {
                                Key.Enter, Key.NumPadEnter -> { onSearch(); true }
                                Key.DirectionUp, Key.DirectionDown -> navigate(event.key)
                                Key.Escape -> { onDismiss(); true }
                                else -> false
                            }
                        }
                )
            }
            if (query.text.isNotEmpty()) {
                IconButton(onClick = onClear, modifier = Modifier.size(40.dp)) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = desktopText("Clear search"),
                        tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.8f),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

/** Before a search is submitted: the phone's suggestions while typing, recent searches when empty. */
@Composable
private fun SuggestionsOrRecent(
    state: DesktopSearchState,
    currentTrackId: String?,
    isPlaying: Boolean,
    onPlay: (com.auralis.music.domain.model.Track, List<com.auralis.music.domain.model.Track>) -> Unit,
    onPlayNext: (com.auralis.music.domain.model.Track) -> Unit,
    onAddToQueue: (com.auralis.music.domain.model.Track) -> Unit,
    onMenuClick: (com.auralis.music.domain.model.Track) -> Unit,
    onSearch: (String) -> Unit = { state.search(it) },
    selectedSuggestion: String? = null,
    fillAvailableHeight: Boolean = true,
    onOpenArtist: ((Artist) -> Unit)? = null
) {
    val recent by state.recentQueries.collectAsState(initial = emptyList())
    if (state.query.isBlank() && recent.isEmpty()) {
        if (fillAvailableHeight) CenteredMessage("Search for songs, albums and artists")
        else Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 28.dp), contentAlignment = Alignment.Center) {
            Text(desktopText("Search for songs, albums and artists"), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 15.sp)
        }
        return
    }
    CompositionLocalProvider(LocalSearchUi provides DesktopSearchUi) {
        if (onOpenArtist != null) state.liveArtists.forEach { artist ->
            if (artist.thumbnail.isNullOrBlank()) {
                LaunchedEffect(artist.name, state.liveSongs.isNotEmpty()) { state.resolvePortrait(artist) }
            }
        }
        com.auralis.music.ui.search.SearchSuggestionsList(
            query = state.query,
            suggestions = state.suggestions,
            selectedSuggestion = selectedSuggestion,
            liveSongs = state.liveSongs,
            liveArtists = state.liveArtists,
            artistPortrait = { artist, modifier ->
                com.auralis.music.windows.home.FamiliarArtistPhoto(artist.thumbnail.orEmpty(), artist.name, modifier)
            },
            onOpenArtist = onOpenArtist,
            recentQueries = recent,
            fillAvailableHeight = fillAvailableHeight,
            currentTrackId = currentTrackId,
            isPlaying = isPlaying,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            onSearch = onSearch,
            onInsert = state::onQueryChange,
            onRemoveRecent = state::removeRecent,
            onTrackClick = onPlay,
            onPlayNext = onPlayNext,
            onAddToQueue = onAddToQueue,
            onMenuClick = onMenuClick
        )
    }
}

@Composable
private fun CenteredMessage(text: String, action: String? = null, onAction: () -> Unit = {}) {
    Column(modifier = Modifier.fillMaxSize().padding(top = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 15.sp)
        if (action != null) TextButton(onClick = onAction) { Text(action) }
    }
}
