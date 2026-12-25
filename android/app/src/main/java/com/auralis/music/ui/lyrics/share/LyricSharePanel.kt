package com.auralis.music.ui.lyrics.share

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.resolveAsTypeface
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.core.graphics.drawable.toBitmap
import androidx.core.content.ContextCompat
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.auralis.music.R
import com.auralis.music.domain.model.LyricLine
import com.auralis.music.domain.model.LyricsAnimationMode
import com.auralis.music.domain.model.Track
import com.auralis.music.ui.components.getHighResArtworkUrl
import com.auralis.music.ui.i18n.str
import com.auralis.music.ui.lyrics.renderers.SpicyBackingText
import com.auralis.music.ui.theme.LocalAppearanceSettings
import com.auralis.music.ui.theme.OutfitFontFamily
import com.auralis.music.ui.theme.PlusJakartaSansFontFamily
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val PanelColor = Color(0xFF1A1416)

/**
 * "Share lyrics" panel, docked to the bottom of the screen while lines are selected.
 *
 * It is a non-focusable popup rather than a modal sheet, so the lyrics above stay live: tapping
 * more lines adds them and the card preview follows. Back, swiping the panel down, or clearing
 * the selection closes it.
 *
 * @param onHeightChanged panel height in px (0 when hidden), so the lyrics list can pad itself
 *   and keep the selected lines scrollable above the panel.
 */
@Composable
internal fun LyricSharePanel(
    visible: Boolean,
    track: Track?,
    lines: List<LyricLine>,
    liveClip: LiveLyricClip?,
    spotifyId: String?,
    onDismiss: () -> Unit,
    onHeightChanged: (Int) -> Unit = {}
) {
    val transition = remember { MutableTransitionState(false) }
    transition.targetState = visible && track != null && lines.isNotEmpty()

    // Keep the last content during the exit animation, after the selection has already cleared.
    var shownTrack by remember { mutableStateOf(track) }
    var shownLines by remember { mutableStateOf(lines) }
    var shownClip by remember { mutableStateOf(liveClip) }
    var shownSpotifyId by remember { mutableStateOf(spotifyId) }
    if (track != null && lines.isNotEmpty()) {
        shownTrack = track
        shownLines = lines
        shownClip = liveClip
        shownSpotifyId = spotifyId
    }

    val latestOnHeightChanged by rememberUpdatedState(onHeightChanged)
    LaunchedEffect(transition.targetState) {
        if (!transition.targetState) latestOnHeightChanged(0)
    }

    val sheetTrack = shownTrack
    if (sheetTrack == null || (!transition.currentState && !transition.targetState)) return

    val view = LocalView.current
    val density = LocalDensity.current
    val screenHeightPx = view.rootView.height
    val screenWidth = with(density) { view.rootView.width.toDp() }
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val positionProvider = remember(screenHeightPx) { ScreenBottomPosition(screenHeightPx) }

    Popup(
        popupPositionProvider = positionProvider,
        properties = PopupProperties(
            focusable = false,
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            clippingEnabled = false
        )
    ) {
        AnimatedVisibility(
            visibleState = transition,
            enter = slideInVertically(tween(320)) { it } + fadeIn(tween(200)),
            exit = slideOutVertically(tween(260)) { it } + fadeOut(tween(220))
        ) {
            SharePanelContent(
                track = sheetTrack,
                lines = shownLines,
                liveClip = shownClip,
                spotifyId = shownSpotifyId,
                bottomInset = navBottom,
                onDismiss = onDismiss,
                modifier = Modifier
                    .width(screenWidth)
                    .onSizeChanged { if (transition.targetState) latestOnHeightChanged(it.height) }
            )
        }
    }
}

private enum class ExportAction { SAVE, SHARE }

@Composable
private fun SharePanelContent(
    track: Track,
    lines: List<LyricLine>,
    liveClip: LiveLyricClip?,
    spotifyId: String?,
    bottomInset: androidx.compose.ui.unit.Dp,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val accent = MaterialTheme.colorScheme.primary
    val onAccent = MaterialTheme.colorScheme.onPrimary
    val lyricAnimation = LyricsAnimationMode.fromDisplayName(LocalAppearanceSettings.current.lyricsAnimation)
    val description = remember(lines) {
        lines.joinToString("\n") { SpicyBackingText.displayText(it.text, it.isBackground) }
    }

    val fontResolver = LocalFontFamilyResolver.current
    val lyricTypeface by remember(fontResolver) { fontResolver.resolveAsTypeface(OutfitFontFamily, FontWeight.SemiBold) }
    val playerFont = MaterialTheme.typography.bodyLarge.fontFamily
    val liveTypeface by remember(fontResolver, playerFont) {
        fontResolver.resolveAsTypeface(playerFont, FontWeight.Bold)
    }
    val titleTypeface by remember(fontResolver) { fontResolver.resolveAsTypeface(OutfitFontFamily, FontWeight.Bold) }
    val bodyTypeface by remember(fontResolver) { fontResolver.resolveAsTypeface(PlusJakartaSansFontFamily, FontWeight.Medium) }

    var artwork by remember(track.id) { mutableStateOf<Bitmap?>(null) }
    var blurredArtwork by remember(track.id) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(track.id, track.thumbnail) {
        withContext(Dispatchers.IO) {
            try {
                val url = getHighResArtworkUrl(track.thumbnail) ?: track.thumbnail
                if (url.isNotBlank()) {
                    val result = context.imageLoader.execute(
                        ImageRequest.Builder(context).data(url).allowHardware(false).build()
                    )
                    if (result is SuccessResult) {
                        val bmp = result.drawable.toBitmap()
                        blurredArtwork = LyricCardRenderer.prepareBackground(bmp)
                        artwork = bmp
                    }
                }
            } catch (_: Exception) {}
        }
    }

    var story by remember(track.id) { mutableStateOf(true) }

    fun render(): Bitmap = LyricCardRenderer.renderCard(
        context = context,
        trackTitle = track.title,
        artistName = track.artist,
        lines = lines,
        artworkBitmap = artwork,
        blurredBackground = blurredArtwork,
        lyricTypeface = lyricTypeface,
        titleTypeface = titleTypeface,
        bodyTypeface = bodyTypeface,
        story = story
    )

    var preview by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(lines, artwork, blurredArtwork, lyricTypeface, titleTypeface, bodyTypeface, story) {
        preview = withContext(Dispatchers.Default) { render() }
    }

    var activeAction by remember { mutableStateOf<ExportAction?>(null) }
    val exporting = activeAction != null
    var useLive by remember(track.id) { mutableStateOf(false) }
    // Keep discovered options when switching back to Photo within the open sheet.
    var openedLive by remember(track.id) { mutableStateOf(false) }
    val backgrounds = if (openedLive && liveClip != null) rememberLiveLyricBackgrounds(track, spotifyId)
        else LiveLyricBackgrounds()
    var failedBackgrounds by remember(track.id) { mutableStateOf(emptySet<String>()) }
    var chosenBackground by remember(track.id) { mutableStateOf<String?>(null) }
    val coverBackground = backgrounds.cover?.takeUnless { it in failedBackgrounds }
    val canvasBackground = backgrounds.canvas?.takeUnless { it in failedBackgrounds }
    val selectedBackground = chosenBackground?.takeIf { it == coverBackground || it == canvasBackground }
    val motionBackground = selectedBackground?.let { LiveLyricMotionBackground(it, it == coverBackground) }
    val measurer = rememberTextMeasurer()
    val lineSpacing = LocalAppearanceSettings.current.lyricsLineSpacing.coerceIn(1.1f, 1.6f)
    fun liveRenderer(clip: LiveLyricClip) = LiveLyricCard(
        clip, track, artwork, blurredArtwork, liveTypeface, titleTypeface, bodyTypeface, lyricAnimation, measurer, playerFont, lineSpacing,
        androidx.core.content.ContextCompat.getDrawable(context, R.drawable.ic_auralis_tour_logo)?.mutate(),
        story = story
    )
    val liveCard = remember(useLive, story, liveClip, track, artwork, blurredArtwork, liveTypeface, titleTypeface, bodyTypeface, lyricAnimation, measurer, playerFont, lineSpacing) {
        liveClip?.takeIf { useLive }?.let { liveRenderer(it) }
    }

    fun launchExport(action: ExportAction, errorMessage: Int, export: suspend () -> Unit) {
        if (activeAction != null) return
        activeAction = action
        scope.launch {
            try {
                export()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("LyricSharePanel", "Could not export lyric card: ${e.javaClass.simpleName}")
                Toast.makeText(context, str(errorMessage), Toast.LENGTH_SHORT).show()
            } finally {
                activeAction = null
            }
        }
    }

    fun exportLive(action: ExportAction) {
        val clip = liveClip ?: return
        launchExport(action, R.string.live_lyrics_export_failed) {
            // A separate renderer owns the video thread's canvas and text layouts.
            val exportCard = liveRenderer(clip)
            var video: java.io.File? = null
            var retainForShare = false
            try {
                val file = LiveLyricVideo.export(context, track, exportCard, motionBackground)
                video = file
                if (action == ExportAction.SHARE) {
                    LiveLyricVideo.share(context, file, track)
                    retainForShare = true
                } else {
                    withContext(Dispatchers.IO) { LiveLyricVideo.saveToGallery(context, file) }
                    Toast.makeText(context, str(R.string.saved_to_gallery), Toast.LENGTH_SHORT).show()
                }
            } finally {
                if (!retainForShare) video?.delete()
            }
        }
    }

    fun exportPhoto(action: ExportAction) {
        launchExport(action, R.string.failed_to_save_image) {
            val card = withContext(Dispatchers.Default) { render() }
            try {
                if (action == ExportAction.SHARE) {
                    withContext(Dispatchers.IO) {
                        LyricCardRenderer.shareImage(context, card, track.title, track.artist)
                    }
                } else {
                    val uri = withContext(Dispatchers.IO) {
                        LyricCardRenderer.saveToGallery(context, card, track.title)
                    }
                    Toast.makeText(
                        context,
                        str(if (uri != null) R.string.saved_to_gallery else R.string.failed_to_save_image),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            } finally {
                card.recycle()
            }
        }
    }

    val storagePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) exportLive(ExportAction.SAVE)
    }
    val exportEnabled = !exporting && (!useLive || liveCard != null)

    val dragOffset = remember { Animatable(0f) }
    val dismissThreshold = with(density) { 96.dp.toPx() }

    Column(
        modifier = modifier
            .graphicsLayer { translationY = dragOffset.value }
            .clip(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp))
            .background(PanelColor)
            // Swallow taps on the panel's empty areas so they never reach the lyrics behind.
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            .draggable(
                orientation = Orientation.Vertical,
                state = rememberDraggableState { delta ->
                    scope.launch { dragOffset.snapTo((dragOffset.value + delta).coerceAtLeast(0f)) }
                },
                onDragStopped = { velocity ->
                    if (dragOffset.value > dismissThreshold || velocity > 1800f) {
                        onDismiss()
                        dragOffset.snapTo(0f)
                    } else {
                        dragOffset.animateTo(0f)
                    }
                }
            )
            .padding(start = 20.dp, end = 20.dp, bottom = bottomInset + 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .padding(top = 12.dp)
                .size(width = 36.dp, height = 4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Color.White.copy(alpha = 0.28f))
        )
        Text(
            text = str(R.string.share_lyrics),
            color = Color.White.copy(alpha = 0.92f),
            fontFamily = OutfitFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 19.sp,
            modifier = Modifier.padding(top = 18.dp, bottom = 18.dp)
        )

        Row(
            modifier = Modifier.fillMaxWidth().selectableGroup().padding(bottom = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
        ) {
            ShareFormatTab(str(R.string.lyrics_share_photo), !useLive, !exporting) { useLive = false }
            ShareFormatTab(str(R.string.lyrics_share_live), useLive, !exporting) {
                useLive = true
                openedLive = true
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(tween(220)),
            contentAlignment = Alignment.Center
        ) {
            val bmp = preview
            if (useLive) {
                if (liveCard != null) {
                    LiveCardPreview(liveCard, description, motionBackground) { failedUrl ->
                        failedBackgrounds = failedBackgrounds + failedUrl
                        if (chosenBackground == failedUrl) chosenBackground = null
                    }
                } else {
                    Text(
                        str(R.string.live_lyrics_needs_timing),
                        color = Color.White.copy(alpha = 0.77f),
                        modifier = Modifier.padding(vertical = 30.dp)
                    )
                }
            } else if (bmp != null) {
                BoxWithConstraints(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    val ratio = bmp.width.toFloat() / bmp.height
                    val maxH = if (story) 244.dp else 280.dp
                    val targetW = minOf(maxWidth, maxH * ratio)
                    val targetH = targetW / ratio
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = description,
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier
                            .size(width = targetW, height = targetH)
                            .clip(RoundedCornerShape(18.dp))
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(Color.White.copy(alpha = 0.06f))
                )
            }
        }

        if (useLive && liveCard != null && (coverBackground != null || canvasBackground != null)) {
            Row(
                Modifier.fillMaxWidth().selectableGroup().padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
            ) {
                ShareFormatTab(str(R.string.live_lyrics_static_cover), selectedBackground == null, !exporting, 10) {
                    chosenBackground = null
                }
                coverBackground?.let { url ->
                    ShareFormatTab(str(R.string.live_lyrics_animated_cover), selectedBackground == url, !exporting, 10) {
                        chosenBackground = url
                    }
                }
                canvasBackground?.let { url ->
                    ShareFormatTab(str(R.string.live_lyrics_canvas), selectedBackground == url, !exporting, 10) {
                        chosenBackground = url
                    }
                }
            }
        }

        if (!useLive || liveCard != null) {
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color.White.copy(alpha = 0.09f))
                    .clickable(enabled = !exporting && (useLive || preview != null)) {
                        story = !story
                    },
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (story) {
                    Icon(
                        imageVector = Icons.Outlined.Image,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(19.dp)
                    )
                } else {
                    Icon(
                        painter = painterResource(R.drawable.ic_instagram),
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    text = str(if (story) R.string.lyrics_share_convert_to_card else R.string.lyrics_share_convert_to_story),
                    color = Color.White,
                    fontFamily = OutfitFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp
                )
            }
        }
        Spacer(Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            PanelButton(
                label = str(R.string.save),
                icon = Icons.Outlined.FileDownload,
                container = Color.White.copy(alpha = 0.09f),
                content = accent,
                busy = activeAction == ExportAction.SAVE,
                enabled = exportEnabled,
                modifier = Modifier.weight(1f),
                onClick = {
                    if (activeAction != null) return@PanelButton
                    if (useLive) {
                        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
                            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
                        ) {
                            storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        } else {
                            exportLive(ExportAction.SAVE)
                        }
                        return@PanelButton
                    }
                    exportPhoto(ExportAction.SAVE)
                }
            )
            PanelButton(
                label = str(R.string.share),
                icon = Icons.Outlined.Share,
                container = accent,
                content = onAccent,
                busy = activeAction == ExportAction.SHARE,
                enabled = exportEnabled,
                modifier = Modifier.weight(1f),
                onClick = {
                    if (useLive) {
                        exportLive(ExportAction.SHARE)
                    } else {
                        exportPhoto(ExportAction.SHARE)
                    }
                }
            )
        }
    }
}

@Composable
private fun ShareFormatTab(label: String, selected: Boolean, enabled: Boolean, padding: Int = 22, onClick: () -> Unit) {
    Text(
        text = label,
        color = Color.White.copy(alpha = if (selected) 1f else .68f),
        fontFamily = OutfitFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        modifier = Modifier
            .clip(RoundedCornerShape(18.dp))
            .background(Color.White.copy(alpha = if (selected) .15f else .06f))
            .selectable(selected, enabled = enabled, role = Role.Tab, onClick = onClick)
            .padding(horizontal = padding.dp, vertical = 8.dp)
    )
}

@Composable
private fun LiveCardPreview(card: LiveLyricCard, description: String, background: LiveLyricMotionBackground?, onError: (String) -> Unit) {
    var backgroundReady by remember(background) { mutableStateOf(false) }
    val elapsed = remember(card, background, backgroundReady) { mutableLongStateOf(0L) }
    LaunchedEffect(card, background, backgroundReady) {
        val startNs = withFrameNanos { it }
        while (true) {
            withFrameNanos { frameNs -> elapsed.longValue = ((frameNs - startNs) / 1_000_000L) % card.clip.durationMs }
        }
    }
    BoxWithConstraints(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
        val ratio = card.width.toFloat() / card.height
        val maxH = if (card.story) 244.dp else 280.dp
        val targetW = minOf(maxWidth, maxH * ratio)
        val targetH = targetW / ratio
        Box(
            Modifier
                .size(width = targetW, height = targetH)
                .clip(RoundedCornerShape(18.dp))
                .semantics { contentDescription = description }
        ) {
            if (background != null) key(background) {
                LiveLyricBackgroundPreview(background, Modifier.matchParentSize(),
                    onReady = { backgroundReady = true }, onError = { onError(background.url) })
            }
            Canvas(Modifier.fillMaxSize()) {
                card.draw(drawContext.canvas.nativeCanvas, elapsed.longValue, size.width, size.height,
                    background = background.takeIf { backgroundReady })
            }
        }
    }
}

@Composable
private fun PanelButton(
    label: String,
    icon: ImageVector,
    container: Color,
    content: Color,
    busy: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Row(
        modifier = modifier
            .height(56.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(container)
            .clickable(enabled = enabled, onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (busy) {
            CircularProgressIndicator(color = content, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
        } else {
            Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(10.dp))
        Text(label, color = content, fontFamily = OutfitFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
    }
}

/** Pins the popup to the bottom edge of the (edge-to-edge) activity window. */
private class ScreenBottomPosition(private val screenHeightPx: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize
    ): IntOffset {
        val height = if (screenHeightPx > 0) screenHeightPx else windowSize.height
        return IntOffset(0, height - popupContentSize.height)
    }
}
