package com.auralis.music.windows.settings

import com.auralis.music.windows.player.desktopListScroll

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable as foundationClickable
import com.auralis.music.ui.components.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.graphics.luminance
import com.auralis.music.windows.LiquidPopupSurface
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.auralis.music.ui.components.reportTypingFocus
import com.auralis.music.ui.i18n.desktopText
import com.auralis.music.windows.AnimatedModalPopup

/** A settings sheet with its own focus and animated backdrop. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun SettingsPickerSheet(
    title: String,
    onDismiss: () -> Unit,
    sheetWidth: Dp = 420.dp,
    maxSheetHeight: Dp = 560.dp,
    visible: Boolean = true,
    onExitComplete: () -> Unit = {},
    trailing: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit
) {
    SettingsGlassPopup(onDismiss, visible, onExitComplete, sheetWidth, maxSheetHeight) {
        Column(
            Modifier.foundationClickable(remember { MutableInteractionSource() }, indication = null, onClick = {})
                .padding(start = 14.dp, end = 14.dp, top = 20.dp, bottom = 14.dp)
        ) {
            Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                trailing()
            }
            Spacer(Modifier.height(14.dp))
            content()
        }
    }
}

/** Keep the sheet in a separate scene so the lens only samples the Settings window. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun SettingsGlassPopup(
    onDismiss: () -> Unit,
    visible: Boolean,
    onExitComplete: () -> Unit,
    sheetWidth: Dp,
    maxSheetHeight: Dp = Dp.Infinity,
    content: @Composable () -> Unit
) {
    val size = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current
    val width = with(density) { size.width.toDp() }
    val height = with(density) { size.height.toDp() }
    AnimatedModalPopup(
        onDismiss = onDismiss,
        visible = visible,
        onExitComplete = onExitComplete,
        scrimAlpha = .42f,
        enterDurationMs = 170,
        exitDurationMs = 130,
        captureGlass = true
    ) { _, sheetGlass ->
        val colors = MaterialTheme.colorScheme
        LiquidPopupSurface(
            Modifier.widthIn(max = (width - 48.dp).coerceAtLeast(1.dp)).width(sheetWidth)
                .heightIn(max = minOf(maxSheetHeight, (height - 48.dp).coerceAtLeast(1.dp))),
            tint = if (colors.surface.luminance() < .5f) com.auralis.music.windows.glassDialogTint
                else colors.surface.copy(alpha = .62f),
            blurDp = 12f,
            captureBackdrop = visible
        ) {
            CompositionLocalProvider(
                LocalContentColor provides colors.onSurface,
                com.auralis.music.windows.LocalPopupGlassSource provides sheetGlass,
                content = content
            )
        }
    }
}

/** A settings choice in a [SettingsPickerSheet]. The selected row has a fill and checkmark. */
@Composable
internal fun GlassPickerDialog(
    title: String,
    options: List<Pair<String, String>>,
    selectedKey: String,
    searchable: Boolean = false,
    visible: Boolean = true,
    onExitComplete: () -> Unit = {},
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit
) {
    var filter by remember { mutableStateOf("") }
    val languageRevision = com.auralis.music.ui.i18n.StringLookup.revision.intValue
    val shown = remember(filter, options, languageRevision) {
        if (filter.isBlank()) options
        else options.filter { (key, label) ->
            label.contains(filter, true) || key.contains(filter, true) || desktopText(label).contains(filter, true)
        }
    }
    SettingsPickerSheet(title, onDismiss, visible = visible, onExitComplete = onExitComplete) {
        if (searchable) {
            GlassSearchField(filter) { filter = it }
            Spacer(Modifier.height(10.dp))
        }
        val listState = rememberLazyListState(
            initialFirstVisibleItemIndex = options.indexOfFirst { it.first == selectedKey }.coerceAtLeast(0).let { maxOf(0, it - 2) })
        LazyColumn(Modifier.then(desktopListScroll(listState)).weight(1f, fill = false), state = listState, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            items(shown, key = { it.first }) { (key, label) ->
                GlassOptionRow(label, key == selectedKey) { onSelect(key); onDismiss() }
            }
        }
        if (shown.isEmpty()) {
            Text(desktopText("No matches"), Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onSurface.copy(alpha = .6f), fontSize = 13.sp)
        }
    }
}

@Composable
private fun GlassSearchField(value: String, onValue: (String) -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Box {
        if (com.auralis.music.ui.glass.Vitro.enabled) {
            com.auralis.music.windows.TitleGlass(Modifier.matchParentSize(), 21.dp, false)
        }
        Row(
            Modifier.fillMaxWidth().height(42.dp).clip(RoundedCornerShape(21.dp)).background(MaterialTheme.colorScheme.onSurface.copy(alpha = .08f))
                .border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = .10f), RoundedCornerShape(21.dp)).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Outlined.Search, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurface.copy(alpha = .6f))
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f)) {
                if (value.isEmpty()) Text(desktopText("Search"), color = MaterialTheme.colorScheme.onSurface.copy(alpha = .5f), fontSize = 14.sp)
                BasicTextField(value, onValue, Modifier.fillMaxWidth().focusRequester(focus).reportTypingFocus(), singleLine = true,
                    textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp), cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface))
            }
        }
    }
}

@Composable
private fun GlassOptionRow(label: String, selected: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(shape)
            .then(
                when {
                    selected -> Modifier.background(MaterialTheme.colorScheme.onSurface.copy(alpha = .12f), shape)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .45f), shape)
                    hovered -> Modifier.background(MaterialTheme.colorScheme.onSurface.copy(alpha = .06f), shape)
                    else -> Modifier
                }
            )
            .hoverable(interaction)
            .clickable(interaction, indication = null, onClick = onClick)
            .pointerHoverIcon(PointerIcon.Hand)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (selected) 1f else .86f), fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (selected) Icon(Icons.Outlined.Check, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurface)
    }
}
