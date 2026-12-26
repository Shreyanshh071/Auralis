package com.auralis.music.windows.home

import androidx.compose.foundation.*
import com.auralis.music.windows.expandingCardClick
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.auralis.music.domain.model.Playlist
import com.auralis.music.domain.model.PlaylistResult
import com.auralis.music.ui.components.secondaryClick
import com.auralis.music.ui.theme.DefaultArtworkPalette
import com.auralis.music.windows.immersive.rememberNow
import com.auralis.music.windows.player.ArtworkAura
import com.auralis.music.windows.player.AuraPresentation
import com.auralis.music.windows.player.wheelScroll
import java.time.format.DateTimeFormatter
import java.util.Locale

// x is measured across the viewport, independent of the number of library entries.
internal fun archDrop(x: Float): Float {
    val distance = 2f * x - 1f
    return distance * distance
}

@Composable
internal fun LibraryArch(
    library: List<PlaylistResult>, covers: Map<String, Playlist>, scroll: LazyListState,
    hover: MutableInteractionSource, open: (PlaylistResult) -> Unit, menu: (PlaylistResult) -> Unit,
    clockArtwork: String? = null
) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (library.isNotEmpty()) BoxWithConstraints(Modifier.widthIn(max = 1250.dp).fillMaxWidth()) {
            val widthPx = constraints.maxWidth
            val gap = 13.dp
            val slots = ((maxWidth + gap) / 133.dp).toInt().coerceIn(1, 8)
            val density = androidx.compose.ui.platform.LocalDensity.current
            val gapPx = with(density) { gap.roundToPx() }
            val step = (widthPx + gapPx) / slots
            val card = with(density) { (step - gapPx).toDp() }.coerceAtMost(144.dp)
            val height = card + 21.dp
            val rise = minOf(54.dp, maxWidth * .055f)
            val ink = MaterialTheme.colorScheme.onSurface
            LazyRow(
                state = scroll, horizontalArrangement = Arrangement.spacedBy(gap),
                modifier = Modifier.fillMaxWidth().height(height + rise + 2.dp)
                    .then(if (library.size > slots) Modifier.hoverable(hover)
                        .then(wheelScroll(scroll, null, horizontal = true)).mouseDragScroll(scroll, handleWheel = false) else Modifier)
                    .drawBehind {
                        val y = height.toPx() / 2
                        val h = rise.toPx()
                        val path = Path().apply {
                            moveTo(0f, y + h)
                            quadraticTo(size.width / 2, y - h, size.width, y + h)
                        }
                        drawPath(path, ink.copy(alpha = .38f), style = Stroke(1.8.dp.toPx()))
                    }
            ) {
                itemsIndexed(library, key = { _, item -> item.id }) { index, item ->
                    val interaction = remember { MutableInteractionSource() }
                    val hovered by interaction.collectIsHoveredAsState()
                    val playlist = covers[item.id]
                    val expansion = com.auralis.music.windows.LocalCardExpansion.current
                    val shape = RoundedCornerShape(16.dp)
                    Column(Modifier.size(card, height).graphicsLayer {
                        // Read the scroll position in the layer, keeping artwork out of recomposition.
                        val x = (index - scroll.firstVisibleItemIndex) * (size.width + gapPx) +
                            size.width / 2 - scroll.firstVisibleItemScrollOffset
                        translationY = rise.toPx() * archDrop(x / widthPx)
                    }.clip(shape).background(ink.copy(alpha = if (hovered) .14f else .065f))
                        .border(1.dp, ink.copy(alpha = if (hovered) .28f else .13f), shape)
                        .hoverable(interaction).secondaryClick { menu(item) }.expandingCardClick(playlist) { open(item) }
                        .padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(9.dp)).graphicsLayer {
                            alpha = if (playlist != null && expansion?.movingCover == playlist.id) 0f else 1f
                        }) {
                            if (playlist != null) com.auralis.music.ui.library.PlaylistCoverArt(playlist, emptyList(), 9.dp)
                            else HomeArtwork(item.thumbnail, Modifier.fillMaxSize())
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(item.title, if (hovered) Modifier.basicMarquee() else Modifier,
                            color = ink, fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        LibraryClock(clockArtwork)
    }
}

private fun Modifier.idleClockGlow() = drawWithCache {
    fun glow(color: Color, x: Float): Brush = Brush.radialGradient(
        0f to color,
        .45f to color.copy(alpha = color.alpha * .45f),
        1f to color.copy(alpha = 0f),
        center = Offset(size.width * x, size.height * .52f),
        radius = size.height * 1.35f
    )
    val amber = glow(Color(0x54FFAB52), .10f)
    val blue = glow(Color(0x4846BAFF), .50f)
    val violet = glow(Color(0x56B56CFF), .90f)
    onDrawBehind {
        drawRect(amber)
        drawRect(blue)
        drawRect(violet)
    }
}

@Composable
private fun LibraryClock(artwork: String?) {
    Box(Modifier.clip(CircleShape).background(Color(0xEB202022))
        .then(if (artwork == null) Modifier.idleClockGlow() else Modifier)
        .border(1.dp, Color.White.copy(alpha = .19f), CircleShape)) {
        if (artwork != null) {
            ArtworkAura(DefaultArtworkPalette, Modifier.matchParentSize().graphicsLayer { alpha = .68f },
                artwork, AuraPresentation.SHORTCUT)
        }
        LibraryClockLabels()
    }
}

@Composable
private fun LibraryClockLabels() {
    val now by rememberNow()
    val subtle = Color.White.copy(alpha = .68f)
    Row(Modifier.heightIn(min = 50.dp).widthIn(min = 232.dp).width(IntrinsicSize.Max).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        // Baselines are local to the time group. Center that group as a whole in the pill.
        Row(Modifier.weight(1f).padding(horizontal = 5.dp), horizontalArrangement = Arrangement.Center) {
            Text(now.format(DateTimeFormatter.ofPattern("h:mm", Locale.ENGLISH)), Modifier.alignByBaseline(),
                color = Color.White, fontSize = 29.sp, lineHeight = 34.sp, letterSpacing = (-1).sp,
                fontWeight = FontWeight.ExtraBold, maxLines = 1)
            Text(if (now.hour < 12) " AM" else " PM", Modifier.alignByBaseline(),
                color = subtle, fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.Black, maxLines = 1)
        }
        Box(Modifier.size(1.dp, 24.dp).background(Color.White.copy(alpha = .18f)))
        Column(Modifier.weight(1f).padding(horizontal = 5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(now.format(DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH)), color = Color.White,
                fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.ExtraBold)
            Text(now.format(DateTimeFormatter.ofPattern("MMMM d", Locale.ENGLISH)), color = subtle,
                fontSize = 10.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
