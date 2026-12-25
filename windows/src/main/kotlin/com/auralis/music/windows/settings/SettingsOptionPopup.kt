package com.auralis.music.windows.settings

import androidx.compose.foundation.clickable as foundationClickable
import com.auralis.music.ui.components.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.*

/** Choices belong above the settings popup, with their own input focus and Escape handling. */
@Composable
internal fun SettingsOptionPopup(onDismiss: () -> Unit, content: @Composable () -> Unit) =
    SettingsOptionPopup(onDismiss = onDismiss, visible = true, onExitComplete = {}, content = content)

@Composable
internal fun SettingsOptionPopup(
    onDismiss: () -> Unit,
    visible: Boolean,
    onExitComplete: () -> Unit,
    content: @Composable () -> Unit
) {
    SettingsGlassPopup(onDismiss, visible, onExitComplete, 488.dp) {
        Column(Modifier.foundationClickable(remember { MutableInteractionSource() }, indication = null, onClick = {})) {
            content()
        }
    }
}
