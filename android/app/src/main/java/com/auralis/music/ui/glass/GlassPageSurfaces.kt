package com.auralis.music.ui.glass

import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import com.auralis.music.ui.components.tactileBounce
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import com.auralis.music.ui.theme.dynamicPrimary
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.auralis.music.ui.components.rememberPageHeaderGlass
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop

/** Page cards sample only this background layer, never the cards or their scrolling text. */
private val LocalPageCardGlass = staticCompositionLocalOf<LiquidGlassContext?> { null }

/** The page's painted glow, for anything that has to match it (see [PageGlowTopFade]). */
@Stable
internal class PageGlow {
    var enabled = false
    var image by mutableStateOf<ImageBitmap?>(null)
    var pageSize by mutableStateOf(IntSize.Zero)
    /** How far above the page's top the glow starts (it runs up behind the status bar). */
    var topOffsetPx by mutableIntStateOf(0)
    /** The page's colour, for the status-bar strip while it's the page showing. */
    var color by mutableStateOf<Color?>(null)
}

private val LocalPageGlow = staticCompositionLocalOf<PageGlow?> { null }

/**
 * Paints the glow once, at a quarter of the page's size. Full-screen gradients are re-shaded on
 * every scroll frame; a finished image is a single texture draw.
 */
private fun renderPageGlow(pageSize: Size, background: Color, accent: Color): ImageBitmap {
    val width = (pageSize.width / 4f).toInt().coerceAtLeast(1)
    val height = (pageSize.height / 4f).toInt().coerceAtLeast(1)
    val image = ImageBitmap(width, height)
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), Size(width.toFloat(), height.toFloat())) {
        drawRect(background)
        drawRect(Brush.radialGradient(listOf(accent.copy(alpha=.24f),Color.Transparent),
            Offset(size.width*.12f,size.height*.12f),size.width*.95f))
        drawRect(Brush.radialGradient(listOf(accent.copy(alpha=.14f),Color.Transparent),
            Offset(size.width*.95f,size.height*.72f),size.width*1.1f))
    }
    return image
}

@Composable
internal fun pageGlassEnabled(): Boolean = LocalPageCardGlass.current != null

/** Samples only the page's painted background, so in-page glass never samples itself. */
@Composable
internal fun pageBackgroundGlass(): LiquidGlassContext? = LocalPageCardGlass.current

/** Blur for a small button over artwork: heavier averages everything under it into one colour. */
internal val ARTWORK_GLASS_BLUR = 3.dp

/** Record an opaque page beneath the list so gaps and transparent rows cannot leak raw content. */
@Composable
internal fun rememberDetailHeaderBackdrop(background: Color, listState: LazyListState): LayerBackdrop {
    val pageGlow = LocalPageGlow.current
    val record: androidx.compose.ui.graphics.drawscope.ContentDrawScope.() -> Unit = remember(background, listState, pageGlow) {
        {
            // Invalidate the recording even when a lazy list moves an already-recorded item.
            listState.firstVisibleItemIndex
            listState.firstVisibleItemScrollOffset
            drawRect(background)
            // The layer is also drawn as the visible page, so preserve its themed glow.
            pageGlow?.takeIf { it.enabled }?.let { glow ->
                glow.image?.let { image ->
                    drawImage(image, dstSize = glow.pageSize, filterQuality = FilterQuality.Low)
                }
            }
            drawContent()
        }
    }
    return rememberLayerBackdrop(onDraw = record)
}

/** The artwork gets a clear lens; scrolling text needs a deeper blur and readable tint. */
@Composable
internal fun Modifier.detailHeaderGlass(
    glass: LiquidGlassContext,
    shape: CornerBasedShape,
    overArtwork: Boolean = false,
    press: GlassPress? = null
): Modifier = liquidGlass(
    glass, shape,
    tint = if (overArtwork) glassBarTint(glass.isDark) else glassSurfaceTint(glass.isDark),
    press = press,
    blurRadius = if (overArtwork) ARTWORK_GLASS_BLUR else 24.dp,
    vibrant = false
)

@Composable
internal fun OptionalGlassPage(background: Color, accent: Color, modifier: Modifier = Modifier,
    /** Keeps the glow on the normal theme too, for pages that would otherwise read as flat. */
    glowWithoutGlass: Boolean = false,
    /** Pages start below the status bar, so this carries their colour and glow up behind it. Off for popups. */
    glowBehindStatusBar: Boolean = true,
    content: @Composable BoxScope.() -> Unit) {
    val backdrop = rememberLayerBackdrop()
    val glass = rememberPageHeaderGlass(backdrop)
    val glassStyleFrame = rememberUpdatedState(glass?.let { it.frost to it.light })
    val pageGlow = remember { PageGlow() }
    pageGlow.enabled = glass != null || glowWithoutGlass
    pageGlow.topOffsetPx = if (glowBehindStatusBar)
        androidx.compose.foundation.layout.WindowInsets.statusBars.getTop(androidx.compose.ui.platform.LocalDensity.current) else 0
    if (glowBehindStatusBar) DisposableEffect(pageGlow) {
        onDispose { StatusBarGlow.release(pageGlow) }
    }
    CompositionLocalProvider(LocalPageCardGlass provides glass, LocalPageGlow provides pageGlow) {
        // Switching the theme rebuilds the page: cards already drawn kept the old look until they
        // next redrew, so the page looked stale until it was scrolled.
        key(glass != null) {
            // Set on draw: a tab kept alive in the background must take the strip back.
            Box(if (glowBehindStatusBar) modifier.drawBehind {
                pageGlow.color = background
                StatusBarGlow.take(pageGlow)
            } else modifier) {
                // The page paints its own colour and glow up behind the status bar (as BitChord's
                // pages do) instead of leaving that strip to StatusBarGlowBand to copy. The band
                // only follows whichever page drew last, so while tabs switched or a page closed
                // it fell back to the app's dark background and the strip went black.
                val behindBar = if (glowBehindStatusBar) Modifier.underStatusBar() else Modifier
                if (glowBehindStatusBar) Box(Modifier.fillMaxSize().then(behindBar).background(background))
                if (pageGlow.enabled) Box(Modifier.fillMaxSize().then(behindBar)
                    .then(if (glass != null && isLiquidGlassSupported()) Modifier.layerBackdrop(backdrop, glassStyleFrame) else Modifier).drawWithCache {
                    val image = renderPageGlow(size, background, accent)
                    val pageSize = IntSize(size.width.toInt(), size.height.toInt())
                    pageGlow.image = image
                    pageGlow.pageSize = pageSize
                    onDrawBehind {
                    drawImage(image, dstSize = pageSize, filterQuality = FilterQuality.Low)
                }
                })
                content()
            }
        }
    }
}

/**
 * The pages open below the status bar, for [StatusBarGlowBand] to continue: the last one drawn
 * owns the strip. Closing a page hands the strip back to the one beneath it. A single owner,
 * cleared on close, left the strip black after going back, until the page beneath next redrew.
 */
internal object StatusBarGlow {
    private val pages = androidx.compose.runtime.mutableStateListOf<PageGlow>()
    val color: Color? get() = pages.lastOrNull()?.color
    val image: ImageBitmap? get() = pages.lastOrNull()?.takeIf { it.enabled }?.image

    /**
     * Called while a page draws, so the list must not be read observed: two open pages each
     * subscribed to it, and every take redrew the other page, which took the strip back, forever.
     */
    fun take(page: PageGlow) = androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation {
        if (pages.lastOrNull() === page) return@withoutReadObservation
        pages.remove(page); pages.add(page)
    }

    fun release(page: PageGlow) { pages.remove(page) }
}

/**
 * [clipToBounds] for a page that paints behind the status bar: it still clips its sides and
 * bottom, but leaves room above it for that strip (a plain clip cut the strip off, so it went black).
 */
@Composable
internal fun Modifier.clipToBoundsBelowStatusBar(): Modifier {
    val inset = androidx.compose.foundation.layout.WindowInsets.statusBars.getTop(androidx.compose.ui.platform.LocalDensity.current).toFloat()
    return drawWithContent {
        clipRect(left = 0f, top = -inset, right = size.width, bottom = size.height) { this@drawWithContent.drawContent() }
    }
}

/**
 * Lets a page whose picture should reach the top of the screen run behind the status bar: it's
 * taller by the bar and starts above its slot, so whatever is laid out below stays where it was.
 */
@Composable
internal fun Modifier.underStatusBar(): Modifier {
    val inset = com.auralis.music.ui.player.playerStatusBarInsets.getTop(androidx.compose.ui.platform.LocalDensity.current)
    return layout { measurable, constraints ->
        val height = constraints.maxHeight + inset
        val placeable = measurable.measure(constraints.copy(minHeight = height, maxHeight = height))
        layout(placeable.width, constraints.maxHeight) { placeable.place(0, -inset) }
    }
}

/** The strip behind the status bar: the page's colour and the top edge of its glow, so there's no seam. */
@Composable
internal fun StatusBarGlowBand(modifier: Modifier = Modifier) {
    Box(modifier.drawBehind {
        StatusBarGlow.color?.let { drawRect(it) }
        val image = StatusBarGlow.image ?: return@drawBehind
        drawImage(
            image,
            srcSize = IntSize(image.width, 1),
            dstSize = IntSize(size.width.toInt() + 1, size.height.toInt() + 1),
            filterQuality = FilterQuality.Low
        )
    })
}

/**
 * The round button floating over a page: liquid glass over [backdrop], which must record the list
 * only so the button stays out of it, and a solid circle on the normal theme.
 */
@Composable
internal fun FloatingPageButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    backdrop: com.kyant.backdrop.Backdrop,
    modifier: Modifier = Modifier,
    /** Over a picture: keeps it recognisable through the button instead of a flat colour. */
    overArtwork: Boolean = false,
    detailHeader: Boolean = false,
    onClick: () -> Unit
) {
    val glass = com.auralis.music.ui.components.rememberPageHeaderGlass(backdrop)
    val press = rememberGlassPress()
    val body = if (glass != null) {
        modifier.size(46.dp)
            .then(if (detailHeader) Modifier.detailHeaderGlass(glass, CircleShape, overArtwork, press)
                else Modifier.liquidGlass(glass, CircleShape, tint = glassBarTint(glass.isDark), press = press,
                    blurRadius = if (overArtwork) ARTWORK_GLASS_BLUR else 14.dp, vibrant = !overArtwork))
            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClick)
    } else {
        modifier.size(46.dp)
            .shadow(6.dp, CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape)
            .tactileBounce(scaleDown = 0.88f) { onClick() }
    }
    Box(body, contentAlignment = Alignment.Center) {
        Icon(icon, description, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(20.dp))
    }
}

/**
 * A page's top: the round back button in the same spot on every page, any actions across from it,
 * then the title large beneath. [backdrop] records what scrolls behind the buttons, if anything.
 */
@Composable
internal fun PageHeading(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    backdrop: com.kyant.backdrop.Backdrop = com.kyant.backdrop.backdrops.rememberLayerBackdrop(),
    subtitle: String? = null,
    actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {}
) {
    androidx.compose.foundation.layout.Column(modifier.fillMaxWidth()) {
        androidx.compose.foundation.layout.Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)
        ) {
            if (onBack != null) FloatingPageButton(
                androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack,
                com.auralis.music.ui.i18n.str(com.auralis.music.R.string.back),
                backdrop,
                onClick = onBack
            )
            androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
            actions()
        }
        androidx.compose.material3.Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold,
            color = MaterialTheme.colorScheme.onBackground,
            fontSize = androidx.compose.ui.unit.TextUnit(30f, androidx.compose.ui.unit.TextUnitType.Sp),
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 12.dp)
        )
        if (subtitle != null) androidx.compose.material3.Text(
            text = subtitle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = androidx.compose.ui.unit.TextUnit(13f, androidx.compose.ui.unit.TextUnitType.Sp),
            modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 2.dp)
        )
    }
}

/** Lets a list fade out under a pinned bar, in the page's own colours, glow included. */
@Composable
internal fun PageGlowTopFade(height: Dp, background: Color, modifier: Modifier = Modifier) {
    val glow = LocalPageGlow.current?.takeIf { it.enabled }
    val base = modifier.fillMaxWidth().height(height)
    if (glow == null) {
        Box(base.background(Brush.verticalGradient(
            0f to background, .64f to background.copy(alpha = .88f), 1f to Color.Transparent)))
    } else {
        Box(base.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
            glow.image?.let {
                drawImage(it, dstOffset = androidx.compose.ui.unit.IntOffset(0, -glow.topOffsetPx),
                    dstSize = glow.pageSize, filterQuality = FilterQuality.Low)
            }
            drawRect(
                Brush.verticalGradient(0f to Color.Black, .64f to Color.Black.copy(alpha = .88f), 1f to Color.Transparent),
                blendMode = BlendMode.DstIn
            )
        })
    }
}

@Composable
internal fun Modifier.pageCardSurface(shape: CornerBasedShape, color: Color, border: Color): Modifier {
    val glass=LocalPageCardGlass.current
    return if (glass == null) clip(shape).background(color).border(1.dp,border,shape)
    else liquidGlass(glass,shape,tint=glassSurfaceTint(glass.isDark).copy(alpha=if(glass.isDark) .30f else .48f),
        blurRadius=20.dp,lensDepth=8.dp,rimLens=true)
}

/** Insets share the outer card's frost finish without capturing a second backdrop. */
@Composable
internal fun Modifier.frostInset(shape: CornerBasedShape, fallback: Color, selected: Boolean = false): Modifier {
    val frost = LocalPageCardGlass.current?.takeIf { it.frost }
    val surface = clip(shape)
    if (frost == null) return surface.background(fallback)
    return surface.frostFinish(shape, MaterialTheme.dynamicPrimary, frost.isDark, selected, inset = true)
}

/** Keeps the existing Material surface byte-for-byte in the off branch. */
@Composable
internal fun OptionalGlassCard(shape: CornerBasedShape, color: Color, border: BorderStroke?,
    modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val glass=LocalPageCardGlass.current
    Surface(shape=shape, color=if(glass == null) color else Color.Transparent,
        border=if(glass == null) border else null,
        modifier=if(glass == null) modifier else modifier.liquidGlass(glass,shape,
            tint=glassSurfaceTint(glass.isDark).copy(alpha=if(glass.isDark) .30f else .48f),
            blurRadius=20.dp,lensDepth=8.dp,rimLens=true),content=content)
}

@Composable
internal fun Modifier.pageGlassSelection(shape: CornerBasedShape, selected: Boolean, fallback: Color,
    accent: Color, enabled: Boolean = true): Modifier {
    val glass=LocalPageCardGlass.current
    return if(glass == null || !selected) clip(shape).background(fallback)
    else liquidGlass(glass,shape,tint=accent.copy(alpha=if(glass.isDark) .24f else .18f),
        press=if(enabled) rememberGlassPress() else null,pressedScale=1.025f,lensDepth=12.dp)
}

@Composable
internal fun pageGlassActionColor(fallback: Color = Color.Black): Color = LocalPageCardGlass.current?.let { glassContentColor(it.isDark) } ?: fallback

@Composable
internal fun pageGlassButtonFill(fallback: Color): Color = if(LocalPageCardGlass.current == null) fallback else Color.Transparent
