package com.auralis.music.ui.components

import androidx.compose.foundation.indication

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.combinedClickable as foundationCombinedClickable

/**
 * Windows: shows a song, album or playlist options sheet as a menu at the pointer (where the
 * right-click or the ⋮ was) instead of a bottom sheet. Null keeps the phone's bottom sheet.
 */
val LocalOptionsSheetHost = staticCompositionLocalOf<(@Composable (onDismiss: () -> Unit, content: @Composable () -> Unit) -> Unit)?> { null }

/** True inside such a menu: it is glass of its own, so the cover backdrop and drag handle are left out. */
val LocalOptionsSheetInMenu = staticCompositionLocalOf { false }

/** The phone's options bottom sheet, or on Windows the same content as a menu at the pointer. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OptionsModalBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState? = null,
    containerColor: Color,
    contentColor: Color,
    dragHandle: @Composable (() -> Unit)? = null,
    shape: Shape,
    content: @Composable ColumnScope.() -> Unit
) {
    val host = LocalOptionsSheetHost.current
    if (host != null) {
        host(onDismissRequest) {
            CompositionLocalProvider(LocalOptionsSheetInMenu provides true) { Column(content = content) }
        }
        return
    }
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        sheetState = sheetState ?: rememberModalBottomSheetState(skipPartiallyExpanded = false),
        containerColor = containerColor,
        contentColor = contentColor,
        dragHandle = dragHandle,
        shape = shape
    ) {
        DesktopModalEffect()
        content()
    }
}

/**
 * Compose's combinedClickable, plus: a right-click does what a long-press does. On the phone a
 * long-press opens a song's, album's or playlist's options; with a mouse that is the right button.
 */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.combinedClickable(
    interactionSource: MutableInteractionSource?,
    indication: Indication?,
    enabled: Boolean = true,
    onClickLabel: String? = null,
    role: Role? = null,
    onLongClickLabel: String? = null,
    onLongClick: (() -> Unit)? = null,
    onDoubleClick: (() -> Unit)? = null,
    onClick: () -> Unit
): Modifier = composed {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    TrackHover(source, enabled)
    secondaryClick(if (enabled) onLongClick else null)
        .then(if (indication == null) Modifier.indication(source, SpotlightHoverIndication()) else Modifier)
        .foundationCombinedClickable(source, indication, enabled, onClickLabel, role, onLongClickLabel, onLongClick, onDoubleClick, onClick)
}

/** As above, without an interaction source. */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.combinedClickable(
    enabled: Boolean = true,
    onClickLabel: String? = null,
    role: Role? = null,
    onLongClickLabel: String? = null,
    onLongClick: (() -> Unit)? = null,
    onDoubleClick: (() -> Unit)? = null,
    onClick: () -> Unit
): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    TrackHover(source, enabled)
    secondaryClick(if (enabled) onLongClick else null)
        .indication(source, SmoothHoverIndication)
        .foundationCombinedClickable(source, null, enabled, onClickLabel, role, onLongClickLabel, onLongClick, onDoubleClick, onClick)
}

/** Runs [onClick] on a right-click (secondary button press). */
fun Modifier.secondaryClick(onClick: (() -> Unit)?): Modifier = if (onClick == null) this else composed {
    val current by rememberUpdatedState(onClick)
    pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                // Initial pass: seen before the row's own click handling underneath.
                val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) {
                    event.changes.forEach { it.consume() }
                    current()
                }
            }
        }
    }
}

/** Compact desktop rows share one icon column and leave room for translated labels. */
@Composable
internal fun CompactOptionRow(
    icon: ImageVector, title: String, iconTint: Color, titleColor: Color,
    enabled: Boolean = true, detail: String? = null, onClick: () -> Unit
) {
    Row(Modifier.fillMaxWidth().heightIn(min = 36.dp)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        SoftSwapIcon(icon, null, tint = if (enabled) iconTint else iconTint.copy(alpha = .4f), modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = if (enabled) titleColor else titleColor.copy(alpha = .45f),
                fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 18.sp,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!detail.isNullOrBlank()) Text(detail, color = titleColor.copy(alpha = .65f),
                fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
