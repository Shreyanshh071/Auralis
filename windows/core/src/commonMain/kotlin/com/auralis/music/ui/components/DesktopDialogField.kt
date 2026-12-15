package com.auralis.music.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun DesktopDialogField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    icon: ImageVector,
    enabled: Boolean,
    placeholder: String = label,
    centerPlaceholder: Boolean = false,
    textStyle: TextStyle = MaterialTheme.typography.bodyMedium,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    actions: @Composable RowScope.() -> Unit = {}
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(12.dp)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text(label, color = muted, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium)
        BasicTextField(
            value = value, onValueChange = onChange, enabled = enabled, singleLine = true,
            interactionSource = interaction, keyboardOptions = keyboardOptions, keyboardActions = keyboardActions,
            textStyle = textStyle.copy(color = if (enabled) Color.White else muted, fontSize = 15.sp),
            cursorBrush = SolidColor(Color.White),
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label }.clip(shape)
                .background(Color.White.copy(alpha = if (focused) .115f else .07f))
                .border(1.dp, if (focused) Color.White.copy(alpha = .42f) else Color.Transparent, shape),
            decorationBox = { input ->
                Row(Modifier.heightIn(min = 46.dp).padding(start = 14.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(icon, null, Modifier.size(18.dp), tint = if (focused) Color.White else muted)
                    Spacer(Modifier.width(11.dp))
                    Box(Modifier.weight(1f).padding(end = 8.dp), contentAlignment = Alignment.CenterStart) {
                        if (value.isEmpty()) Text(placeholder,
                            modifier = if (centerPlaceholder) Modifier.align(Alignment.Center).offset(x = 3.dp, y = (-2).dp) else Modifier,
                            color = Color.White.copy(alpha = .54f),
                            fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        input()
                    }
                    actions()
                }
            }
        )
    }
}
