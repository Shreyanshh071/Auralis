package com.auralis.music.windows

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex

/** Drive the reveal from the same moving edge as the page, including on a mid-flight reversal. */
@Composable
internal fun SidebarCollapseContent(
    collapsed: Boolean,
    expandedWidth: Dp,
    width: SidebarWidth,
    compactWidth: Dp = 64.dp,
    anchorRight: Boolean = false,
    content: @Composable (Boolean) -> Unit
) {
    val span = (expandedWidth - compactWidth).value.coerceAtLeast(1f)
    fun progress() = ((width.edge.value - compactWidth).value / span).coerceIn(0f, 1f)

    // Keep the two layouts at their natural widths. Only compose the extra layout during
    // the part of the reveal where it is visible, and let the layers handle each frame.
    val showCompact by remember(width, compactWidth, expandedWidth) {
        derivedStateOf { progress() < .38f }
    }
    val showExpanded by remember(width, compactWidth) {
        derivedStateOf { width.edge.value > compactWidth }
    }
    Box(Modifier.fillMaxSize().clipToBounds()) {
        for (compact in listOf(false, true)) {
            if (compact != collapsed && !(if (compact) showCompact else showExpanded)) continue
            key(compact) {
                val contentWidth = if (compact) compactWidth else expandedWidth
                Box(Modifier.zIndex(if (compact == collapsed) 1f else 0f)
                    .layout { measurable, constraints ->
                        val pixels = contentWidth.roundToPx().coerceAtLeast(1)
                        val child = measurable.measure(constraints.copy(minWidth = pixels, maxWidth = pixels))
                        layout(constraints.maxWidth, child.height) {
                            child.place(if (anchorRight) constraints.maxWidth - pixels else 0, 0)
                        }
                    }
                    .graphicsLayer {
                        val reveal = (progress() / .38f).coerceIn(0f, 1f)
                        val blend = reveal * reveal * (3f - 2f * reveal)
                        alpha = if (compact) 1f - blend else blend
                        val direction = if (anchorRight) 1f else -1f
                        translationX = direction * 10.dp.toPx() * (1f - alpha)
                    }
                    .fillMaxHeight()) {
                    content(compact)
                }
            }
        }
    }
}
