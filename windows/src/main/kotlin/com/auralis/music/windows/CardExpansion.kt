package com.auralis.music.windows

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import com.auralis.music.domain.model.Playlist
import com.auralis.music.ui.components.clickable

internal val LocalCardExpansion = staticCompositionLocalOf<CardExpansion?> { null }

internal data class CardAnchor(val origin: Rect, val playlist: Playlist? = null)

internal class CardExpansion {
    private val heroes = mutableStateMapOf<String, Rect>()
    var movingCover by mutableStateOf<String?>(null)
    private var pending: Pair<CardAnchor, Long>? = null
    fun open(origin: Rect, playlist: Playlist? = null) {
        pending = CardAnchor(origin, playlist) to System.nanoTime()
    }
    fun take(): CardAnchor? {
        val request = pending
        pending = null
        return request?.takeIf { System.nanoTime() - it.second < 1_500_000_000L }?.first
    }

    fun heroBounds(id: String) = heroes[id]

    @Composable
    fun heroModifier(id: String): Modifier {
        DisposableEffect(id) { onDispose { heroes.remove(id) } }
        return Modifier.onGloballyPositioned {
            val bounds = it.boundsInRoot()
            // A scrolled-away or partly clipped header should just fade with its list.
            if (bounds.height >= it.size.height - 1 && bounds.width >= it.size.width - 1 && !bounds.isEmpty) {
                heroes[id] = bounds
            } else heroes.remove(id)
        }.drawWithContent { if (movingCover != id) drawContent() }
    }
}

private class CardOrigin {
    var coordinates: androidx.compose.ui.layout.LayoutCoordinates? = null
}

@Composable
internal fun Modifier.expandingCardClick(onClick: () -> Unit): Modifier =
    expandingCardClick(null, onClick)

@Composable
internal fun Modifier.expandingCardClick(playlist: Playlist?, onClick: () -> Unit): Modifier {
    val expansion = LocalCardExpansion.current ?: return clickable(onClick = onClick)
    val origin = remember { CardOrigin() }
    return onGloballyPositioned { origin.coordinates = it }.clickable {
        origin.coordinates?.takeIf { it.isAttached }?.boundsInRoot()
            ?.takeUnless { it.isEmpty }?.let { expansion.open(it, playlist) }
        onClick()
    }
}
