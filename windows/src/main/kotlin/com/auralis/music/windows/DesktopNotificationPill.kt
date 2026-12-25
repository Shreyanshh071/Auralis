package com.auralis.music.windows

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Check
import com.auralis.music.ui.components.ActionSuccessGreen
import com.auralis.music.ui.components.successPulse
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal class SuccessSnackbar(
    override val message: String,
    val color: Color = ActionSuccessGreen
) : SnackbarVisuals {
    override val actionLabel: String? = null
    override val withDismissAction = false
    override val duration = SnackbarDuration.Short
}

/** The phone's compact, dismissible pill treatment instead of a page-wide banner. */
@Composable
internal fun DesktopNotificationPillHost(
    state: SnackbarHostState,
    modifier: Modifier = Modifier,
    underlay: PopupGlassSource? = null
) {
    SnackbarHost(state, modifier) { data ->
        DesktopNotificationPill(data.visuals.message, data.visuals.actionLabel, data::performAction, data::dismiss,
            success = data.visuals as? SuccessSnackbar, underlay = underlay)
    }
}

@Composable
internal fun DesktopNotificationPill(
    message: String,
    actionLabel: String? = null,
    onAction: () -> Unit = {},
    onDismiss: () -> Unit = {},
    success: SuccessSnackbar? = null,
    underlay: PopupGlassSource? = null
) {
    Row(
        Modifier.widthIn(max = 420.dp).successPulse(success, success?.color ?: ActionSuccessGreen)
            .notificationPillGlass(underlay = underlay)
            .clickable(onClick = onDismiss)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(if (success != null) Icons.Rounded.Check else Icons.Rounded.Info, null, Modifier.size(16.dp),
            tint = success?.color ?: MaterialTheme.colorScheme.primary)
        Text(message, Modifier.weight(1f, fill = false), color = MaterialTheme.colorScheme.onSurface,
            fontSize = 12.5.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold)
        if (actionLabel != null) TextButton(onClick = onAction) { Text(actionLabel) }
    }
}

@Composable
internal fun Modifier.notificationPillGlass(
    source: PopupGlassSource? = LocalPopupGlassSource.current,
    underlay: PopupGlassSource? = null
): Modifier {
    val light = MaterialTheme.colorScheme.surface.luminance() > .5f
    val tint = liquidGlassTint(light).copy(alpha = if (light) .54f else .44f)
    return liquidPopupGlass(
        tint = tint,
        cornerRadius = 24.dp,
        blurDp = 5f,
        lensHeightDp = 8f,
        lensAmountDp = 11f,
        shadowElevation = 6.dp,
        rimAlpha = .35f,
        source = source,
        underlay = underlay,
        fallbackTintAlpha = tint.alpha
    )
}
