package com.auralis.music.windows.profile

import com.auralis.music.ui.i18n.desktopText

import com.auralis.music.ui.components.IconButton
import com.auralis.music.ui.components.TextButton
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import com.auralis.music.ui.components.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.PopupPositionProvider
import coil3.compose.AsyncImage
import com.auralis.music.domain.model.PlaylistResult
import com.auralis.music.windows.search.TitleBarPresses
import kotlin.math.roundToInt

@Composable
internal fun YouTubeAccountAvatar(url: String?, modifier: Modifier = Modifier.size(28.dp)) {
    Box(modifier.clip(CircleShape), contentAlignment = Alignment.Center) {
        Icon(Icons.Outlined.AccountCircle, desktopText("Account"), Modifier.fillMaxSize())
        if (!url.isNullOrBlank()) AsyncImage(url, "YouTube account photo", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

/** Anchor to the bottom of the account button, including Windows display scaling. */
internal class AccountMenuPositionProvider(private val gap: Int, private val margin: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize,
        layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val end = if (layoutDirection == LayoutDirection.Ltr) anchorBounds.right - popupContentSize.width else anchorBounds.left
        return IntOffset(end.coerceIn(margin, (windowSize.width - popupContentSize.width - margin).coerceAtLeast(margin)),
            anchorBounds.bottom + gap)
    }
}

private val AccountMenuOverlayPosition = object : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize,
        layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset = IntOffset.Zero
}

@Composable
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
internal fun YouTubeAccountMenu(state: YouTubeLibraryState, onSelect: (String) -> Unit,
    onRemove: (String) -> Unit, onAdd: () -> Unit, onSettings: () -> Unit, onRefresh: () -> Unit, onDismiss: () -> Unit, expanded: Boolean = true) {
    var manage by remember { mutableStateOf(false) }
    val visibility = remember { MutableTransitionState(false) }
    visibility.targetState = expanded
    LaunchedEffect(expanded) { if (expanded) manage = false }
    if (!visibility.currentState && !visibility.targetState) return
    com.auralis.music.windows.MacWindowChrome.ModalOverlayEffect(blockShortcuts = expanded)
    val density = androidx.compose.ui.platform.LocalDensity.current
    val window = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize
    val gap = with(density) { 8.dp.roundToPx() }
    val position = remember(gap) { AccountMenuPositionProvider(gap, gap) }
    val availableHeight = with(density) { window.height.toDp() } - com.auralis.music.windows.TITLE_BAR_HEIGHT - 16.dp
    val availableWidth = with(density) { window.width.toDp() } - 16.dp
    var anchor by remember { mutableStateOf(Rect.Zero) }
    val currentDismiss by rememberUpdatedState(onDismiss)
    if (expanded) {
        LaunchedEffect(Unit) {
            // Native caption clicks can bypass the popup's Compose input layer.
            val openingPressCount = TitleBarPresses.count
            snapshotFlow { TitleBarPresses.count }.collect { count ->
                if (count != openingPressCount) currentDismiss()
            }
        }
    }
    Box(Modifier.fillMaxSize().onGloballyPositioned { anchor = it.boundsInWindow() }) {
        if (anchor.isEmpty) return@Box
        Popup(
            popupPositionProvider = AccountMenuOverlayPosition,
            onDismissRequest = { if (expanded) onDismiss() },
            properties = PopupProperties(focusable = expanded)
        ) {
            Box(Modifier.fillMaxSize()) {
                if (expanded) {
                    Box(Modifier.matchParentSize().pointerInput(Unit) {
                        detectTapGestures { currentDismiss() }
                    })
                }
                Layout(
                    modifier = Modifier.fillMaxSize(),
                    content = {
                        AnimatedVisibility(
                            visibleState = visibility,
                            enter = fadeIn(tween(180)) +
                                scaleIn(tween(240, easing = CubicBezierEasing(.16f, 1f, .3f, 1f)),
                                    initialScale = .94f, transformOrigin = TransformOrigin(1f, 0f)) +
                                slideInVertically(tween(240, easing = CubicBezierEasing(.16f, 1f, .3f, 1f))) { gap },
                            exit = fadeOut(tween(130)) +
                                scaleOut(tween(150), targetScale = .97f, transformOrigin = TransformOrigin(1f, 0f)) +
                                slideOutVertically(tween(150)) { gap }
                        ) {
                            Box(Modifier.pointerInput(Unit) { detectTapGestures {} }) {
                                SignInGlassSurface {
                                    Column(Modifier.width(availableWidth.coerceIn(1.dp, 380.dp))
                                        .heightIn(max = availableHeight.coerceIn(1.dp, 600.dp))
                                        .verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
                                        Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text(desktopText(if (manage) "Manage accounts" else "Switch account"), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                                            IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, desktopText("Close")) }
                                        }
                                        state.accounts.forEach { item ->
                                            Row(Modifier.fillMaxWidth().clickable { onSelect(item.id) }.padding(horizontal = 20.dp, vertical = 12.dp),
                                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                                YouTubeAccountAvatar(item.identity.avatar, Modifier.size(40.dp))
                                                Column(Modifier.weight(1f)) {
                                                    Text(item.identity.name, fontWeight = FontWeight.SemiBold)
                                                    Text(item.identity.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                }
                                                if (manage) IconButton(onClick = { onRemove(item.id) }) { Icon(Icons.Outlined.DeleteOutline, "Remove ${item.identity.name}") }
                                                else if (item.id == state.activeId) Icon(Icons.Outlined.Check, desktopText("Selected account"))
                                            }
                                        }
                                        if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                                        state.error?.let {
                                            Text(it, modifier = Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            TextButton(onClick = onRefresh, modifier = Modifier.padding(horizontal = 12.dp)) { Text(desktopText("Try again")) }
                                        }
                                        AccountMenuAction("Add account", Icons.Outlined.Add, onAdd)
                                        AccountMenuAction(if (manage) "Back to accounts" else "Manage accounts", Icons.Outlined.ManageAccounts) { manage = !manage }
                                        AccountMenuAction("Settings", Icons.Outlined.Settings, onSettings)
                                    }
                                }
                            }
                        }
                    }
                ) { measurables, constraints ->
                    val panel = measurables.singleOrNull()?.measure(constraints.copy(minWidth = 0, minHeight = 0))
                    val size = IntSize(constraints.maxWidth, constraints.maxHeight)
                    layout(size.width, size.height) {
                        if (panel != null) {
                            val anchorBounds = IntRect(anchor.left.roundToInt(), anchor.top.roundToInt(),
                                anchor.right.roundToInt(), anchor.bottom.roundToInt())
                            val offset = position.calculatePosition(anchorBounds, size, layoutDirection,
                                IntSize(panel.width, panel.height))
                            panel.place(offset.x, offset.y)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AccountMenuAction(label: String, icon: ImageVector, onClick: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    Row(Modifier.fillMaxWidth().height(52.dp)
        .background(if (hovered) Color.White.copy(alpha = .10f) else Color.Transparent)
        .clickable(interactionSource = interactions, indication = null, onClick = onClick).padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurface)
        Text(desktopText(label), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface)
    }
}
