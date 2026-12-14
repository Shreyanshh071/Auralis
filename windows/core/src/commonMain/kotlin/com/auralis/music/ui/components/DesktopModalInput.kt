package com.auralis.music.ui.components

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Compose owns modal focus. This also lets window previews and native hotkeys yield to it. */
object DesktopModalInput {
    private val layers = MutableStateFlow<List<Any>>(emptyList())
    val top: Any? get() = layers.value.lastOrNull()

    fun open(): Any = Any().also { token -> layers.update { it + token } }

    fun close(token: Any) {
        layers.update { it - token }
    }
}

@Composable
fun DesktopModalEffect(active: Boolean = true) {
    if (active) {
        DisposableEffect(Unit) {
            val token = DesktopModalInput.open()
            onDispose { DesktopModalInput.close(token) }
        }
    }
}

@Composable
fun DesktopAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    shape: Shape = AlertDialogDefaults.shape,
    containerColor: Color = AlertDialogDefaults.containerColor,
    titleContentColor: Color = AlertDialogDefaults.titleContentColor,
    textContentColor: Color = AlertDialogDefaults.textContentColor,
    tonalElevation: Dp = AlertDialogDefaults.TonalElevation
) {
    DesktopModalEffect()
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = confirmButton,
        modifier = modifier,
        dismissButton = dismissButton,
        title = title,
        text = text,
        shape = shape,
        containerColor = containerColor,
        titleContentColor = titleContentColor,
        textContentColor = textContentColor,
        tonalElevation = tonalElevation
    )
}
