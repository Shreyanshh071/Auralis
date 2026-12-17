package com.auralis.music.ui.components

import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.auralis.music.ui.glass.liquidGlassDialog
import com.auralis.music.ui.glass.LocalLiquidGlass
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

// ─────────────────────────────────────────────────────────────────────────────
// Cover-tinted option sheets
// ─────────────────────────────────────────────────────────────────────────────

/** The sheet's floor while its blurred cover is loading. */
internal val CoverSheetFloor = Color(0xFF121212)

/**
 * Keep the selected item's actual artwork behind its option sheet, softly blurred and dimmed.
 */
@Composable
internal fun CoverSheetBackground(artworkUrl: String?) {
    val context = LocalContext.current
    // The same image and size as the song's row, so it's already in memory and shows at once.
    val request = remember(context, artworkUrl) {
        val thumbnail = getOptimizedThumbnailUrl(artworkUrl)
        ImageRequest.Builder(context).data(thumbnail).size(384, 384)
            .placeholderMemoryCacheKey(thumbnail).crossfade(true).build()
    }
    Box(Modifier.fillMaxSize().clipToBounds().background(CoverSheetFloor)) {
        AsyncImage(model = request, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = 1.15f; scaleY = 1.15f }.blur(32.dp))
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .45f)))
    }
}

/** The blurred cover is always darkened for white text, whatever the app theme is. */
@Composable
internal fun CoverSheetTheme(content: @Composable () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    MaterialTheme(
        colorScheme = scheme.copy(
            surface = CoverSheetFloor,
            onSurface = Color.White,
            onSurfaceVariant = Color.White.copy(alpha = 0.7f),
            onBackground = Color.White
        ),
        typography = MaterialTheme.typography,
        shapes = MaterialTheme.shapes,
        content = content
    )
}

// ─────────────────────────────────────────────────────────────────────────────
// Liquid-glass long-press menu
// ─────────────────────────────────────────────────────────────────────────────

/** What a long-pressed item leaves behind for its menu: where it was and what it looked like. */
@Stable
class ContextMenuAnchor internal constructor() {
    internal var coordinates: LayoutCoordinates? = null
    internal var hostView: View? = null
    internal var onClick: (() -> Unit)? = null
    /** Bounds on screen, frozen when the press arms the anchor. */
    var boundsOnScreen by mutableStateOf(Rect.Zero)
        internal set
    var snapshot by mutableStateOf<ImageBitmap?>(null)
        internal set
    internal var capturing by mutableStateOf(false)
    internal var tapLayer: androidx.compose.ui.graphics.layer.GraphicsLayer? = null
}

/**
 * The last item held down long enough to open a menu. The screen's own long-click handler opens
 * the option menu on the same tick; the menu then claims this anchor and, in liquid glass mode,
 * pops up beside the item instead of sliding a sheet up. A stale anchor (held without opening a
 * menu) expires so a later ⋮ tap never inherits it.
 */
internal object ContextMenuAnchors {
    private var armed: ContextMenuAnchor? = null
    private var armedAt = 0L

    fun arm(anchor: ContextMenuAnchor) {
        armed = anchor
        armedAt = SystemClock.uptimeMillis()
    }

    fun take(): ContextMenuAnchor? {
        val anchor = armed?.takeIf { SystemClock.uptimeMillis() - armedAt < ANCHOR_TTL_MS }
        armed = null
        return anchor
    }
}

private const val ANCHOR_TTL_MS = 600L
/** Longest the long-press menu waits for its window to settle before it animates in anyway. */
private const val OPEN_SETTLE_TIMEOUT_MS = 250L

/** Claims the anchor of the long-press that opened this menu, in liquid glass mode only. */
@Composable
internal fun rememberContextMenuAnchor(): ContextMenuAnchor? {
    val glass = LocalLiquidGlass.current
    return remember { if (glass != null) ContextMenuAnchors.take() else null }
}

/**
 * Put on an item whose long-press opens an option menu (before its clickable). In liquid glass
 * mode a long hold records where the item is and snapshots it, so the menu can lift it out of
 * the blurred page. [onClick] is the item's normal tap action, reused by the lifted preview.
 * Outside glass mode it does nothing. The press is only watched, never consumed.
 */
fun Modifier.contextMenuAnchor(onClick: (() -> Unit)? = null): Modifier = composed {
    LocalLiquidGlass.current ?: return@composed this
    val view = LocalView.current
    val layer = rememberGraphicsLayer()
    val scope = rememberCoroutineScope()
    val anchor = remember { ContextMenuAnchor() }
    anchor.hostView = view
    anchor.onClick = onClick
    this
        .onGloballyPositioned { anchor.coordinates = it }
        .drawWithContent {
            // Drawn through a layer only for the frame being captured, so scrolling pays nothing.
            if (anchor.capturing) {
                layer.record { this@drawWithContent.drawContent() }
                drawLayer(layer)
            } else drawContent()
        }
        .pointerInput(anchor) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val released = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                    }
                }
                if (released != null) return@awaitEachGesture
                val coords = anchor.coordinates?.takeIf { it.isAttached } ?: return@awaitEachGesture
                val origin = IntArray(2).also { view.getLocationOnScreen(it) }
                anchor.boundsOnScreen = coords.fullBoundsInWindow().translate(Offset(origin[0].toFloat(), origin[1].toFloat()))
                anchor.snapshot = null
                ContextMenuAnchors.arm(anchor)
                scope.launch {
                    anchor.capturing = true
                    // The next frame records the item into the layer; read it the frame after.
                    withFrameNanos { }
                    withFrameNanos { }
                    anchor.snapshot = runCatching { layer.toImageBitmap() }.getOrNull()
                    anchor.capturing = false
                }
            }
        }
}

/**
 * Put on a control whose tap (not long-press) opens a [GlassContextMenu], such as a sort
 * button. Records where it is; call [ContextMenuAnchor.captureForTap] in its click handler.
 */
fun Modifier.tapMenuAnchor(anchor: ContextMenuAnchor): Modifier = composed {
    val view = LocalView.current
    val layer = rememberGraphicsLayer()
    anchor.hostView = view
    anchor.tapLayer = layer
    this
        .onGloballyPositioned { anchor.coordinates = it }
        .drawWithContent {
            if (anchor.capturing) {
                layer.record { this@drawWithContent.drawContent() }
                drawLayer(layer)
            } else drawContent()
        }
}

/** Freezes the tapped control's bounds now and snapshots it over the next frames. */
fun ContextMenuAnchor.captureForTap(scope: kotlinx.coroutines.CoroutineScope) {
    val coords = coordinates?.takeIf { it.isAttached } ?: return
    val view = hostView ?: return
    val origin = IntArray(2).also { view.getLocationOnScreen(it) }
    boundsOnScreen = coords.fullBoundsInWindow().translate(Offset(origin[0].toFloat(), origin[1].toFloat()))
    snapshot = null
    val layer = tapLayer ?: return
    scope.launch {
        capturing = true
        withFrameNanos { }
        withFrameNanos { }
        snapshot = runCatching { layer.toImageBitmap() }.getOrNull()
        capturing = false
    }
}

/**
 * The item's whole rectangle in the window. boundsInWindow() is cut to what its parents show, so
 * an item half off the screen came out narrow and its full snapshot was squeezed into that.
 */
private fun LayoutCoordinates.fullBoundsInWindow(): Rect {
    val topLeft = positionInWindow()
    return Rect(topLeft, androidx.compose.ui.geometry.Size(size.width.toFloat(), size.height.toFloat()))
}

/** One row of the glass menu. [dismisses] = false when the row opens something else instead. */
data class GlassMenuItem(
    val label: String,
    /** Null leaves the row's icon slot empty (e.g. the unticked options of a picker). */
    val icon: ImageVector?,
    val tint: Color? = null,
    val enabled: Boolean = true,
    val dismisses: Boolean = true,
    val onClick: () -> Unit
)

/**
 * Liquid glass long-press menu: the page blurs and dims, the held item lifts out of it in place,
 * and a small glass menu pops from its edge (below it, or above when there isn't room).
 */
@Composable
fun GlassContextMenu(
    anchor: ContextMenuAnchor,
    items: List<GlassMenuItem>,
    onDismiss: () -> Unit
) {
    val glass = LocalLiquidGlass.current
    val isDark = glass?.isDark ?: true
    val pageView = LocalView.current.rootView
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val progress = remember { Animatable(0f) }
    var closing by remember { mutableStateOf(false) }
    val motion = com.auralis.music.ui.theme.LocalInterfaceMotion.current
    val blurSupported = motion.blurEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    // Where the dialog's full-screen root sits on screen, and its size. The dialog window's first
    // layout is at the default dialog size, before it stretches to full screen; animating then
    // placed the menu against the wrong window, so it flashed elsewhere and jumped into place.
    var rootOnScreen by remember { mutableStateOf<Offset?>(null) }
    var rootSize by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }

    fun close(after: () -> Unit = {}) {
        if (closing) return
        closing = true
        scope.launch {
            progress.animateTo(0f, motion.control())
            after()
            onDismiss()
        }
    }

    LaunchedEffect(Unit) {
        // Start only once the window has settled at full size (same place two frames running)
        // and the held item's snapshot exists, so the first animated frame is already in place.
        // Capped, so a slow device still opens the menu.
        val deadline = SystemClock.uptimeMillis() + OPEN_SETTLE_TIMEOUT_MS
        var last: Offset? = null
        while (SystemClock.uptimeMillis() < deadline) {
            withFrameNanos { }
            val now = rootOnScreen
            val fullSize = rootSize.height >= pageView.height - 1 && rootSize.width >= pageView.width - 1
            if (now != null && now == last && fullSize && anchor.snapshot != null) break
            last = now
        }
        if (!closing) {
            progress.animateTo(1f, motion.travel(.001f))
        }
    }

    // Blur the page itself (the activity window) behind the menu's window.
    if (blurSupported) {
        val maxBlurPx = with(density) { 26.dp.toPx() }
        LaunchedEffect(pageView) {
            // Only recreate the window effect when the visible radius changes.
            snapshotFlow { (progress.value.coerceIn(0f, 1f) * 16).toInt() }.collect { step ->
                val radius = maxBlurPx * step / 16f
                pageView.setRenderEffect(
                    if (radius < 0.5f) null
                    else RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP)
                )
            }
        }
        DisposableEffect(pageView) {
            onDispose { pageView.setRenderEffect(null) }
        }
    }

    Dialog(
        onDismissRequest = { close() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        val dialogView = LocalView.current
        DisposableEffect(dialogView) {
            (dialogView.parent as? DialogWindowProvider)?.window?.let { window ->
                window.setDimAmount(0f)
                window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                window.setWindowAnimations(0)
                window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    window.attributes = window.attributes.apply {
                        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    }
                }
            }
            onDispose { }
        }

        // Where the menu grows from: the side touching the lifted item. Set during layout.
        var menuOrigin by remember { mutableStateOf(TransformOrigin(0f, 0f)) }
        // How far the lifted item travels from its spot so it and the menu fit fully on screen
        // (an item cut by the screen edge slides in). Set during layout, applied with the lift.
        var cardShift by remember { mutableStateOf(Offset.Zero) }
        // Animation is read only in layer/draw lambdas, so opening never recomposes the menu.
        val p = { progress.value.coerceIn(0f, 1.2f) }
        val scrimAlpha = if (blurSupported) 0.32f else 0.6f

        Box(
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned { coords ->
                    val origin = IntArray(2).also { dialogView.getLocationOnScreen(it) }
                    rootOnScreen = coords.positionInWindow() + Offset(origin[0].toFloat(), origin[1].toFloat())
                    rootSize = coords.size
                }
                .drawBehind { drawRect(Color.Black.copy(alpha = scrimAlpha * p().coerceIn(0f, 1f))) }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { close() }
        ) {
            val root = rootOnScreen ?: return@Box
            val itemRect = anchor.boundsOnScreen.translate(-root)
            val marginPx = with(density) { 12.dp.toPx() }
            val gapPx = with(density) { 10.dp.toPx() }
            val cardPadPx = with(density) { 6.dp.toPx() }
            val systemBars = WindowInsets.systemBars
            val topInsetPx = systemBars.getTop(density).toFloat()
            val bottomInsetPx = systemBars.getBottom(density).toFloat()
            val menuShape = RoundedCornerShape(22.dp)
            val liftedCardShape = RoundedCornerShape(22.dp)
            val snapshotCornerPx = with(density) { 16.dp.toPx() }

            Layout(
                modifier = Modifier.fillMaxSize(),
                content = {
                    // The lifted item: its own snapshot on a soft glass card.
                    Box(
                        modifier = Modifier
                            .graphicsLayer {
                                val lift = 1f + 0.035f * p()
                                scaleX = lift
                                scaleY = lift
                                val travel = p().coerceIn(0f, 1f)
                                translationX = cardShift.x * travel
                                translationY = cardShift.y * travel
                            }
                            .clip(liftedCardShape)
                            .drawBehind {
                                val a = p().coerceIn(0f, 1f)
                                drawRect(if (isDark) Color(0xFF1C1C1E).copy(alpha = 0.55f * a) else Color.White.copy(alpha = 0.6f * a))
                            }
                            // A thin rim, faded in with the lift, so the card reads as one rounded piece.
                            .drawWithContent {
                                drawContent()
                                val a = p().coerceIn(0f, 1f)
                                val rim = liftedCardShape.createOutline(size, layoutDirection, this)
                                drawOutline(
                                    rim,
                                    (if (isDark) Color.White else Color.Black).copy(alpha = 0.10f * a),
                                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx())
                                )
                            }
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { close(after = { anchor.onClick?.invoke() }) }
                    ) {
                        val shot = anchor.snapshot
                        Canvas(Modifier.fillMaxSize()) {
                            if (shot != null) {
                                // The snapshot is the item's raw rectangle (square corners, any
                                // backing it draws); round it to match the card around it.
                                val inner = androidx.compose.ui.graphics.Path().apply {
                                    addRoundRect(
                                        androidx.compose.ui.geometry.RoundRect(
                                            left = cardPadPx,
                                            top = cardPadPx,
                                            right = cardPadPx + itemRect.width,
                                            bottom = cardPadPx + itemRect.height,
                                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(snapshotCornerPx, snapshotCornerPx)
                                        )
                                    )
                                }
                                clipPath(inner) {
                                drawImage(
                                    image = shot,
                                    dstOffset = androidx.compose.ui.unit.IntOffset(cardPadPx.roundToInt(), cardPadPx.roundToInt()),
                                    dstSize = androidx.compose.ui.unit.IntSize(
                                        itemRect.width.roundToInt().coerceAtLeast(1),
                                        itemRect.height.roundToInt().coerceAtLeast(1)
                                    )
                                )
                                }
                            }
                        }
                    }
                    // The menu itself.
                    Column(
                        modifier = Modifier
                            .width(236.dp)
                            .graphicsLayer {
                                val s = 0.82f + 0.18f * p()
                                scaleX = s
                                scaleY = s
                                alpha = p().coerceIn(0f, 1f)
                                transformOrigin = menuOrigin
                            }
                            .then(if (glass != null) {
                                Modifier.liquidGlassDialog(glass, menuShape, pageView)
                            } else Modifier.clip(menuShape).background(
                                if (isDark) Color(0xFF1E1E21).copy(alpha = .95f)
                                else Color(0xFFF7F7F9).copy(alpha = .96f)
                            ))
                            .heightIn(max = 460.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(vertical = 6.dp),
                        verticalArrangement = Arrangement.Top
                    ) {
                        val textColor = if (isDark) Color.White else Color(0xFF111111)
                        items.forEach { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .alpha(if (item.enabled) 1f else 0.45f)
                                    .clickable(enabled = item.enabled && !closing) {
                                        if (item.dismisses) close(after = item.onClick) else item.onClick()
                                    }
                                    .padding(horizontal = 18.dp, vertical = 12.dp),
                                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                            ) {
                                Text(
                                    text = item.label,
                                    color = item.tint ?: textColor,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                val icon = item.icon
                                if (icon != null) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = null,
                                        tint = item.tint ?: textColor,
                                        modifier = Modifier.padding(start = 12.dp).size(20.dp)
                                    )
                                } else {
                                    Spacer(Modifier.padding(start = 12.dp).size(20.dp))
                                }
                            }
                        }
                    }
                }
            ) { measurables, constraints ->
                val cardW = (itemRect.width + cardPadPx * 2).roundToInt().coerceAtLeast(1)
                val cardH = (itemRect.height + cardPadPx * 2).roundToInt().coerceAtLeast(1)
                val card = measurables[0].measure(Constraints.fixed(cardW, cardH))
                val screenW = constraints.maxWidth.toFloat()
                val screenH = constraints.maxHeight.toFloat()
                val edge = marginPx * 3
                val topSafe = maxOf(edge, topInsetPx + marginPx)
                val bottomSafe = maxOf(edge, bottomInsetPx + marginPx)
                // A card cut by any screen edge (side, status bar, or bottom) slides just far
                // enough into the safe frame to be fully visible.
                val homeX = itemRect.left - cardPadPx
                val homeY = itemRect.top - cardPadPx
                val cardX = if (cardW + marginPx * 2 <= screenW) homeX.coerceIn(marginPx, screenW - cardW - marginPx) else homeX
                val maxCardY = (screenH - cardH - bottomSafe).coerceAtLeast(topSafe)
                val cardY = if (cardH + topSafe + bottomSafe <= screenH) homeY.coerceIn(topSafe, maxCardY) else homeY
                val below = screenH - (cardY + cardH + gapPx) - bottomSafe
                val above = cardY - gapPx - topSafe
                val placeBelow = below >= above
                val room = (if (placeBelow) below else above).roundToInt().coerceAtLeast(0)
                val menu = measurables[1].measure(
                    constraints.copy(minWidth = 0, minHeight = 0, maxHeight = room.coerceAtLeast(1))
                )
                cardShift = Offset(cardX - homeX, cardY - homeY)
                val cardLeft = cardX + cardPadPx
                val menuX = cardLeft.coerceIn(marginPx, (screenW - menu.width - marginPx).coerceAtLeast(marginPx))
                val menuY = if (placeBelow) cardY + cardH + gapPx else cardY - gapPx - menu.height
                menuOrigin = TransformOrigin(
                    pivotFractionX = ((cardLeft + itemRect.width / 2f - menuX) / menu.width.coerceAtLeast(1)).coerceIn(0f, 1f),
                    pivotFractionY = if (placeBelow) 0f else 1f
                )
                layout(constraints.maxWidth, constraints.maxHeight) {
                    // Placed at its spot; the lift slides it to (cardX, cardY) and back on close.
                    card.place(homeX.roundToInt(), homeY.roundToInt())
                    menu.place(menuX.roundToInt(), menuY.roundToInt())
                }
            }
        }
    }
}
