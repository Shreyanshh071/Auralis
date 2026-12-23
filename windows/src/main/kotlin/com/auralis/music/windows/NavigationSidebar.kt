package com.auralis.music.windows

import com.auralis.music.windows.player.desktopVerticalScroll

import com.auralis.music.ui.i18n.desktopText

import com.auralis.music.ui.components.IconButton
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import com.auralis.music.ui.components.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import com.auralis.music.windows.player.FrostCorner
import com.auralis.music.windows.player.winterDockFrost
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

internal enum class SidebarPage(private val englishLabel: String, val icon: ImageVector) {
    HOME("Home", Icons.Outlined.Home), LIBRARY("Library", Icons.Outlined.LibraryMusic),
    HISTORY("History", Icons.Outlined.History), DOWNLOADS("Downloads", Icons.Outlined.Download), NEW_PLAYLIST("New playlist", Icons.Outlined.Add);

    val label: String get() = desktopText(englishLabel)
}

@Composable
internal fun NavigationSidebar(selected: SidebarPage?, collapsed: Boolean, onToggle: () -> Unit, onSelect: (SidebarPage) -> Unit,
    shortcutScrollState: androidx.compose.foundation.ScrollState = rememberScrollState(), shortcuts: @Composable () -> Unit = {},
    modifier: Modifier = Modifier, contentBottomInset: androidx.compose.ui.unit.Dp = 0.dp) {
    val colours = MaterialTheme.colorScheme
    val isDark = colours.surface.luminance() < 0.5f
    // The tint fills the whole panel (it wraps the Up Next card); only the content stops above the card.
    Column(modifier.fillMaxSize().background(colours.surface)
        .winterDockFrost(isDark = isDark, corner = FrostCorner.TOP_LEFT, strength = 0.85f, cornerRadius = 12.dp)
        .padding(start = 8.dp, end = 8.dp, top = 12.dp, bottom = 12.dp + contentBottomInset)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (collapsed) Arrangement.Center else Arrangement.Start) {
            if (!collapsed) {
                AuralisThemedWordmark(
                    text = desktopText("Auralis"),
                    modifier = Modifier.weight(1f).padding(start = 12.dp)
                )
            }
            IconButton(onClick = onToggle, modifier = Modifier.size(40.dp)) {
                Icon(if (collapsed) Icons.Outlined.ChevronRight else Icons.Outlined.ChevronLeft,
                    if (collapsed) "Expand navigation" else "Collapse navigation")
            }
        }
        Spacer(Modifier.height(12.dp))
        SidebarPage.entries.forEach { page ->
            if (page == SidebarPage.HISTORY) HorizontalDivider(Modifier.padding(vertical = 8.dp), color = colours.outlineVariant.copy(alpha = .4f))
            NavigationSidebarItem(
                page = page,
                isSelected = selected == page,
                collapsed = collapsed,
                onClick = { onSelect(page) }
            )
            Spacer(Modifier.height(4.dp))
        }
        Spacer(Modifier.height(8.dp))
        Box(Modifier.weight(1f).fillMaxWidth().desktopVerticalScroll(shortcutScrollState)) { shortcuts() }
    }
}

@Composable
private fun NavigationSidebarItem(
    page: SidebarPage,
    isSelected: Boolean,
    collapsed: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colours = MaterialTheme.colorScheme
    val interaction = remember(page) { MutableInteractionSource() }
    val isHovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(10.dp)

    val bgColor by animateColorAsState(
        targetValue = when {
            isSelected -> colours.onSurface.copy(alpha = 0.12f)
            isHovered -> colours.onSurface.copy(alpha = 0.07f)
            else -> Color.Transparent
        },
        animationSpec = tween(150),
        label = "navItemBg"
    )

    val contentColor by animateColorAsState(
        targetValue = when {
            isSelected -> colours.onSurface
            isHovered -> colours.onSurface
            else -> colours.onSurfaceVariant
        },
        animationSpec = tween(150),
        label = "navItemContent"
    )
    val accentHeight by animateDpAsState(
        targetValue = if (isSelected) 16.dp else 0.dp,
        animationSpec = tween(220, easing = DesktopDecelerateEasing),
        label = "navItemIndicator"
    )
    val accentAlpha by animateFloatAsState(
        targetValue = if (isSelected) 1f else 0f,
        animationSpec = tween(160),
        label = "navItemIndicatorAlpha"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(40.dp)
            .clip(shape)
            .background(bgColor)
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            Modifier
                .padding(start = if (collapsed) 4.dp else 10.dp)
                .width(3.dp)
                .height(accentHeight)
                .graphicsLayer { alpha = accentAlpha }
                .clip(RoundedCornerShape(50))
                .background(colours.primary)
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = if (collapsed) 0.dp else 23.dp,
                end = if (collapsed) 0.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (collapsed) Arrangement.Center else Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = page.icon,
                contentDescription = page.label,
                modifier = Modifier.size(20.dp),
                tint = contentColor
            )
            if (!collapsed) {
                Text(
                    text = page.label,
                    color = contentColor,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
