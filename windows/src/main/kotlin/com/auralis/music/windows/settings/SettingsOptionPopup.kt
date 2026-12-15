package com.auralis.music.windows.settings

import com.auralis.music.ui.components.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.*
import com.auralis.music.windows.AnimatedModalPopup

/** Choices belong above the settings popup, with their own input focus and Escape handling. */
@Composable
internal fun SettingsOptionPopup(onDismiss: () -> Unit, content: @Composable () -> Unit) =
    SettingsOptionPopup(onDismiss = onDismiss, visible = true, onExitComplete = {}, content = content)

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun SettingsOptionPopup(
    onDismiss: () -> Unit,
    visible: Boolean,
    onExitComplete: () -> Unit,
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
        scrimAlpha = .5f,
        enterDurationMs = 150,
        exitDurationMs = 120,
        minScale = .96f,
        translationDp = 0.dp
    ) { _, _ ->
        Surface(
            Modifier
                .widthIn(max = (width - 48.dp).coerceAtLeast(1.dp))
                .width(488.dp)
                .heightIn(max = (height - 48.dp).coerceAtLeast(1.dp))
                .clickable(remember { MutableInteractionSource() }, indication = null, onClick = {}),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 24.dp
        ) {
            Column { content() }
        }
    }
}
