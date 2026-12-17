package com.auralis.music.windows

import androidx.compose.foundation.clickable as foundationClickable
import com.auralis.music.ui.components.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.*

internal val glassDialogTint = Color(0xFF0E0F12).copy(alpha = .46f)

/** Separate animated popup scene keeps the modal and scrim out of the captured page display list. */
@Composable
internal fun GlassDialog(onDismiss: () -> Unit, content: @Composable () -> Unit) =
    GlassDialog(onDismiss = onDismiss, visible = true, onExitComplete = {}, content = content)

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun GlassDialog(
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
        scrimAlpha = .42f,
        enterDurationMs = 170,
        exitDurationMs = 130,
        captureGlass = true
    ) { _, dialogGlass ->
        LiquidPopupSurface(
            Modifier
                .widthIn(max = (width - 48.dp).coerceAtLeast(1.dp))
                .width(488.dp)
                .heightIn(max = (height - 48.dp).coerceAtLeast(1.dp)),
            tint = glassDialogTint,
            blurDp = 10f,
            lensHeightDp = 24f,
            lensAmountDp = 36f,
            lensBand = .48f,
            chromaticAberration = 0f,
            captureBackdrop = visible
        ) {
            CompositionLocalProvider(
                LocalContentColor provides Color.White,
                LocalPopupGlassSource provides dialogGlass
            ) {
                Box(
                    Modifier
                        .foundationClickable(remember { MutableInteractionSource() }, indication = null, onClick = {})
                        .verticalScroll(rememberScrollState())
                ) { content() }
            }
        }
    }
}
