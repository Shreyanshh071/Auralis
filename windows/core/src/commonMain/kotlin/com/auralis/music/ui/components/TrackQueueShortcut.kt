package com.auralis.music.ui.components

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.auralis.music.ui.i18n.Strings
import com.auralis.music.ui.i18n.str

val TrackQueueShortcutWidth = 32.dp

/** Keeps the leading slot in place as the hover action appears. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackQueueShortcut(rowHovered: Boolean, onAddToQueue: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val visible = rowHovered || focused
    val label = str(Strings.add_to_queue)
    val tooltip = rememberTooltipState()
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(label) } },
        state = tooltip,
        enableUserInput = visible
    ) {
        IconButton(
            onClick = {
                if (visible) {
                    tooltip.dismiss()
                    onAddToQueue()
                }
            },
            interactionSource = interaction,
            modifier = Modifier.size(TrackQueueShortcutWidth)
        ) {
            Icon(
                Icons.AutoMirrored.Filled.PlaylistAdd,
                contentDescription = label,
                modifier = Modifier.size(19.dp),
                tint = if (visible) MaterialTheme.colorScheme.onSurfaceVariant else Color.Transparent
            )
        }
    }
}
