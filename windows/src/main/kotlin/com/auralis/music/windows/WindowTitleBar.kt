package com.auralis.music.windows

import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween

import androidx.compose.foundation.Image
import com.auralis.music.ui.components.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

data class TitleBarActions(
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val back: () -> Unit = {},
    val forward: () -> Unit = {},
    val refresh: () -> Unit = {},
    val accountLabel: String = "",
    val openAccount: () -> Unit = {},
    val openTogether: () -> Unit = {},
    val openSettings: () -> Unit = {},
    val home: () -> Unit = {},
    val canRefresh: Boolean = true,
    /** Bumped on each Refresh press: the icon turns once, so the press visibly registers. */
    val refreshPulse: Int = 0,
    /** The current page is still reloading after a Refresh: the icon keeps turning. */
    val refreshing: Boolean = false,
    val accountAvatar: String? = null,
    val accountMenu: (@Composable () -> Unit)? = null,
    val openImport: () -> Unit = {},
    val openDiscord: () -> Unit = {},
    val openStats: () -> Unit = {},
    /** The search field centred in the bar; null hides it. */
    val search: (@Composable () -> Unit)? = null,
)

/** The window's title bar height; tall enough to grab and drag to the top edge to maximize. */
val TITLE_BAR_HEIGHT = 56.dp
internal val TITLE_SEARCH_HEIGHT = 40.dp
private val CHROME_PILL_HEIGHT = 36.dp
private val SHORTCUT_PILL_WIDTH = 136.dp
private val ACCOUNT_PILL_WIDTH = 72.dp
private val CAPTION_PILL_WIDTH = 108.dp
private val CAPTION_BUTTON_SIZE = 30.dp
private val RIGHT_PILL_GAP = 10.dp
private val RIGHT_EDGE_PADDING = 12.dp

// Sample only the artwork layer. The main popup source also includes the chrome itself.
@Composable
private fun Modifier.chromeGlass(height: androidx.compose.ui.unit.Dp = CHROME_PILL_HEIGHT) =
    height(height).liquidPopupGlass(
        source = LocalBackgroundGlassSource.current,
        cornerRadius = height / 2,
        tint = Color(0xFF100F14).copy(alpha = .55f),
        blurDp = 8f, lensHeightDp = 9f, lensAmountDp = 11f,
        rimAlpha = .19f, shadowElevation = 5.dp, glassScale = 1f
    )

/** Compact desktop chrome. Report frame hit regions in physical client pixels to Windows. */
@Composable
fun WindowTitleBar(
    actions: TitleBarActions, title: String, icon: Painter?, maximized: Boolean,
    minimize: () -> Unit, maximize: () -> Unit, close: () -> Unit,
    captionBounds: (Rect) -> Unit = {}, maximizeBounds: (Rect) -> Unit = {},
    captionHover: CaptionHover = CaptionHover(), searchBounds: (Rect) -> Unit = {}, brandBounds: (Rect) -> Unit = {}, systemDecorated: Boolean = false,
    minimizeBounds: (Rect) -> Unit = {}, closeBounds: (Rect) -> Unit = {},
    trailingBounds: (Rect) -> Unit = {},
    dragArea: @Composable (Modifier, @Composable () -> Unit) -> Unit = { modifier, content -> Box(modifier) { content() } }
) {
    DisposableEffect(Unit) {
        onDispose {
            brandBounds(Rect.Zero)
            captionBounds(Rect.Zero)
            minimizeBounds(Rect.Zero)
            maximizeBounds(Rect.Zero)
            closeBounds(Rect.Zero)
            trailingBounds(Rect.Zero)
            searchBounds(Rect.Zero)
        }
    }
    // Where the left controls end and the right ones start, so the centred search never covers them.
    val isMac = remember { System.getProperty("os.name").orEmpty().lowercase().contains("mac") }
    var leftEnd by remember { mutableStateOf(0f) }
    var rightStart by remember { mutableStateOf(Float.MAX_VALUE) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxWidth().height(TITLE_BAR_HEIGHT)) {
        // Keep search usable alongside the native traffic lights at the 600dp Mac minimum.
        val buttonWidth = if (maxWidth < 660.dp) 30 else 34
        val barWidth = with(density) { maxWidth.toPx() }
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            dragArea(Modifier.fillMaxHeight().onGloballyPositioned { brandBounds(it.boundsInWindow()) }) {
                Box(Modifier.fillMaxHeight().padding(start = if (isMac) 78.dp else 10.dp, end = 8.dp),
                    contentAlignment = Alignment.Center) {
                    Box(Modifier.width(36.dp).chromeGlass(), contentAlignment = Alignment.Center) {
                        Image(painterResource("app-icon/tile_48.png"), title, Modifier.size(28.dp))
                    }
                }
            }
            Row(Modifier.onGloballyPositioned { leftEnd = it.boundsInParent().right }.chromeGlass()) {
                ChromeButton(Icons.Outlined.ChevronLeft, "Back", actions.back, actions.canGoBack, Modifier.width(buttonWidth.dp))
                ChromeButton(Icons.Outlined.ChevronRight, "Forward", actions.forward, actions.canGoForward, Modifier.width(buttonWidth.dp))
                val refreshSpin = remember { androidx.compose.animation.core.Animatable(0f) }
                val stillRefreshing by rememberUpdatedState(actions.refreshing)
                LaunchedEffect(actions.refreshPulse, actions.refreshing) {
                    if (actions.refreshPulse == 0 && !actions.refreshing) return@LaunchedEffect
                    do {
                        refreshSpin.animateTo(refreshSpin.value + 360f,
                            tween(700, easing = androidx.compose.animation.core.FastOutSlowInEasing))
                    } while (stillRefreshing)
                    refreshSpin.snapTo(refreshSpin.value % 360f)
                }
                ChromeButton(Icons.Outlined.Refresh, "Refresh", actions.refresh, enabled = actions.canRefresh, modifier = Modifier.width(buttonWidth.dp),
                    iconRotation = { refreshSpin.value })
            }
            dragArea(Modifier.weight(1f).fillMaxHeight().onGloballyPositioned { captionBounds(it.boundsInWindow()) }) {
                Box(Modifier.fillMaxSize())
            }
            val showCaptionButtons = !isMac && !systemDecorated
            Row(
                Modifier.onGloballyPositioned { rightStart = it.boundsInParent().left }
                    .padding(end = if (showCaptionButtons) RIGHT_EDGE_PADDING else 0.dp),
                horizontalArrangement = Arrangement.spacedBy(RIGHT_PILL_GAP),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(Modifier.width(SHORTCUT_PILL_WIDTH).chromeGlass()) {
                    ChromeButton(Icons.Outlined.BarChart, "Stats", actions.openStats, modifier = Modifier.weight(1f))
                    ChromeButton(com.auralis.music.ui.components.LocalBrandImages.current.discord(),
                        "Discord", actions.openDiscord, modifier = Modifier.weight(1f))
                    ChromeButton(Icons.Outlined.Groups, "Listen Together", actions.openTogether, modifier = Modifier.weight(1f))
                    ChromeButton(Icons.Outlined.Link, "Import playlists", actions.openImport, modifier = Modifier.weight(1f))
                }
                Row(Modifier.width(ACCOUNT_PILL_WIDTH).chromeGlass()) {
                    Box(Modifier.weight(1f)) {
                        val interactions = remember { MutableInteractionSource() }
                        Box(Modifier.fillMaxSize()
                            .chromeButtonHighlight(interactions)
                            .semantics { contentDescription = actions.accountLabel }
                            .clickable(interactionSource = interactions, indication = null, onClick = actions.openAccount),
                            contentAlignment = Alignment.Center) {
                            com.auralis.music.windows.profile.YouTubeAccountAvatar(actions.accountAvatar, Modifier.size(26.dp))
                        }
                        if (actions.accountMenu != null) {
                            Box(Modifier.matchParentSize()) { actions.accountMenu.invoke() }
                        }
                    }
                    ChromeButton(Icons.Outlined.Settings, "Settings", actions.openSettings, modifier = Modifier.weight(1f))
                }
                if (showCaptionButtons) {
                    Row(Modifier.width(CAPTION_PILL_WIDTH).chromeGlass()) {
                        CaptionButton(CaptionGlyph.Minimize, minimize, captionHover, 8,
                            Modifier.weight(1f), minimizeBounds)
                        CaptionButton(if (maximized) CaptionGlyph.Restore else CaptionGlyph.Maximize, maximize, captionHover, 9,
                            Modifier.weight(1f), maximizeBounds)
                        CaptionButton(CaptionGlyph.Close, close, captionHover, 20,
                            Modifier.weight(1f), closeBounds)
                    }
                }
            }
            if (!showCaptionButtons) {
                dragArea(Modifier.width(RIGHT_EDGE_PADDING).fillMaxHeight()
                    .onGloballyPositioned { trailingBounds(it.boundsInWindow()) }) {
                    Box(Modifier.fillMaxSize())
                }
            }
        }
        // Use the smaller clearance from the window midpoint to keep both sides clear.
        val desired = minOf(maxWidth * 0.46f, 620.dp).coerceAtLeast(320.dp)
        val searchWidth = minOf(desired, with(density) {
            (2f * minOf(barWidth / 2f - leftEnd, rightStart - barWidth / 2f) - 24.dp.toPx()).toDp()
        })
        if (actions.search != null && searchWidth > 0.dp) {
            DisposableEffect(Unit) { onDispose { searchBounds(Rect.Zero) } }
            Box(Modifier.align(Alignment.Center).width(searchWidth).chromeGlass(TITLE_SEARCH_HEIGHT)
                .pointerInput(Unit) {}
                .onGloballyPositioned { searchBounds(it.boundsInWindow()) }) { actions.search.invoke() }
        }
    }
}

private enum class CaptionGlyph { Minimize, Maximize, Restore, Close }

/** The caption buttons also receive hover and press state from Windows' native hit testing. */
@Composable
private fun CaptionButton(glyph: CaptionGlyph, click: () -> Unit, native: CaptionHover, hitCode: Int,
    modifier: Modifier, reportBounds: (Rect) -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val nativeHovered = native.button == hitCode
    Box(modifier.fillMaxHeight(), contentAlignment = Alignment.Center) {
        Box(Modifier.size(CAPTION_BUTTON_SIZE)
            .onGloballyPositioned { reportBounds(it.boundsInWindow()) }
            .clip(CircleShape)
            .chromeButtonHighlight(interactions, nativeHovered = nativeHovered,
                nativePressed = nativeHovered && native.pressed, close = glyph == CaptionGlyph.Close,
                fillBounds = true)
            .clickable(interactionSource = interactions, indication = null, onClick = click)
            .drawBehind { drawCaptionGlyph(glyph, Color(0xFFE8E4EB)) })
    }
}

@Composable
private fun Modifier.chromeButtonHighlight(
    interactions: MutableInteractionSource,
    enabled: Boolean = true,
    nativeHovered: Boolean = false,
    nativePressed: Boolean = false,
    close: Boolean = false,
    fillBounds: Boolean = false
): Modifier {
    val hovered by interactions.collectIsHoveredAsState()
    val pressed by interactions.collectIsPressedAsState()
    val active = enabled && (hovered || nativeHovered)
    val down = nativePressed || (hovered && pressed)
    val highlight = if (close) Color(0xFFC42B1C) else Color.White
    val fill by animateColorAsState(
        targetValue = highlight.copy(alpha = when {
            !active -> 0f
            close -> if (down) .78f else .95f
            down -> .14f
            else -> .22f
        }),
        animationSpec = tween(if (active) 75 else 150)
    )
    return hoverable(interactions, enabled = enabled).drawBehind {
        val diameter = if (fillBounds) size.minDimension
            else minOf(30.dp.toPx(), (size.minDimension - 4.dp.toPx()).coerceAtLeast(0f))
        if (fill.alpha > 0f && (!fillBounds || active)) drawCircle(fill, radius = diameter / 2f)
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCaptionGlyph(glyph: CaptionGlyph, ink: Color) {
    val stroke = kotlin.math.round(density).coerceAtLeast(1f)
    // Odd stroke widths sit on pixel centres, even ones on pixel edges: crisp either way.
    val half = if (stroke.toInt() % 2 == 1) 0.5f else 0f
    val unit = kotlin.math.round(10.dp.toPx() / 2f) // half the 10dp glyph box, whole pixels
    val cx = kotlin.math.floor(size.width / 2f) + half
    val cy = kotlin.math.floor(size.height / 2f) + half
    val l = cx - unit; val t = cy - unit; val r = cx + unit; val b = cy + unit
    val style = androidx.compose.ui.graphics.drawscope.Stroke(stroke)
    val radius = androidx.compose.ui.geometry.CornerRadius(kotlin.math.round(1.dp.toPx()))
    fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
        drawLine(ink, androidx.compose.ui.geometry.Offset(x1, y1), androidx.compose.ui.geometry.Offset(x2, y2), stroke)
    when (glyph) {
        CaptionGlyph.Minimize -> line(l, cy, r, cy)
        CaptionGlyph.Maximize -> drawRoundRect(ink, androidx.compose.ui.geometry.Offset(l, t),
            androidx.compose.ui.geometry.Size(r - l, b - t), radius, style)
        CaptionGlyph.Restore -> {
            val step = kotlin.math.round(2.dp.toPx())
            drawRoundRect(ink, androidx.compose.ui.geometry.Offset(l, t + step),
                androidx.compose.ui.geometry.Size(r - l - step, b - t - step), radius, style)
            line(l + step, t, r, t)
            line(r, t, r, b - step)
        }
        CaptionGlyph.Close -> {
            line(l, t, r, b)
            line(r, t, l, b)
        }
    }
}

@Composable
private fun ChromeButton(icon: ImageVector, label: String, click: () -> Unit, enabled: Boolean = true,
    modifier: Modifier, iconRotation: (() -> Float)? = null) =
    ChromeButton(rememberVectorPainter(icon), label, click, enabled, modifier, iconRotation)

@Composable
private fun ChromeButton(icon: Painter, label: String, click: () -> Unit, enabled: Boolean = true,
    modifier: Modifier, iconRotation: (() -> Float)? = null) {
    val interactions = remember { MutableInteractionSource() }
    Box(modifier.fillMaxHeight().chromeButtonHighlight(interactions, enabled = enabled)
        .clickable(interactionSource = interactions, indication = null, enabled = enabled, onClick = click),
        contentAlignment = Alignment.Center) {
        Icon(icon, label, Modifier.size(18.dp)
            .then(if (iconRotation != null) Modifier.graphicsLayer { rotationZ = iconRotation() } else Modifier),
            tint = Color.White.copy(alpha = if (enabled) .88f else .34f))
    }
}

// Reading the popup source here would record the title bar into its own backdrop.
@Composable
internal fun TitleGlass(modifier: Modifier, radius: androidx.compose.ui.unit.Dp, active: Boolean) {
    val background = LocalBackgroundGlassSource.current
    androidx.compose.runtime.CompositionLocalProvider(LocalPopupGlassSource provides background) {
        LiquidPopupSurface(modifier, cornerRadius = radius, shadowElevation = 0.dp,
            backdropBase = Color(0xFF201F22), glassScale = 1f,
            tint = Color(0xFF101014).copy(alpha = if (active) .34f else .55f)) {}
    }
}

@Composable
internal fun TitleGlassPanel(content: @Composable () -> Unit) {
    androidx.compose.runtime.CompositionLocalProvider(
        LocalPopupGlassSource provides LocalBackgroundGlassSource.current,
        androidx.compose.material3.LocalContentColor provides Color.White
    ) {
        LiquidPopupSurface(cornerRadius = 28.dp, tint = Color(0xFF141318).copy(alpha = .6f), content = content)
    }
}
