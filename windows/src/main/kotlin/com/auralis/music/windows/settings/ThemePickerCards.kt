package com.auralis.music.windows.settings

import com.auralis.music.ui.i18n.desktopText

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight

import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Composable
private fun ChoiceGrid(names: List<String>, selected: String, onSelect: (String) -> Unit,
    preview: @Composable (String) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth >= 480.dp) 3 else 2
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            names.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { name ->
                        val active = selected == name
                        SettingsHoverSurface(onClick = { onSelect(name) }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (active) .12f else .035f),
                            border = BorderStroke(1.dp,
                                MaterialTheme.colorScheme.onSurface.copy(alpha = if (active) .65f else .07f))) {
                            Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                preview(name)
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(desktopText(name), Modifier.weight(1f).padding(start = 3.dp), style = MaterialTheme.typography.labelLarge)
                                    if (active) Icon(Icons.Rounded.CheckCircle, desktopText("Selected"), tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
internal fun BackgroundCards(selected: String, onSelect: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().settingJumpTarget("Player background").padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(desktopText("Player background"), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        ChoiceGrid(listOf("Dynamic", "Live Mesh", "Glow motion", "Blur", "Gradient", "Follow theme"),
            selected, onSelect) { name -> BackgroundPreview(name) }
    }
}

@Composable
private fun BackgroundPreview(name: String) {
    val theme = MaterialTheme.colorScheme
    val backdrop = when (name) {
        "Dynamic" -> listOf(Color(0xFF273C4A), Color(0xFFA74734), Color(0xFF361C23))
        "Live Mesh" -> listOf(Color(0xFF165556), Color(0xFF18304B), Color(0xFF9D593E))
        "Glow motion" -> listOf(Color(0xFF110E0C), Color(0xFF361912))
        "Blur" -> listOf(Color(0xFF796961), Color(0xFF414654))
        "Gradient" -> listOf(Color(0xFF385A73), Color(0xFF101D28))
        else -> listOf(theme.surface, theme.surfaceContainerHigh)
    }
    val ink = if (name == "Follow theme") theme.onSurface else Color.White
    Canvas(Modifier.fillMaxWidth().height(72.dp).clip(RoundedCornerShape(9.dp))) {
        drawRect(Brush.linearGradient(backdrop))
        val w = size.width
        val h = size.height
        fun glow(x: Float, y: Float, radius: Float, color: Color) {
            drawRect(Brush.radialGradient(listOf(color, color.copy(alpha = 0f)), Offset(w * x, h * y), h * radius))
        }
        when (name) {
            "Dynamic" -> glow(.34f, .05f, 1.2f, Color(0xE6F58A40))
            "Live Mesh" -> {
                glow(.55f, .05f, 1.1f, Color(0xCC398BB0))
                glow(.23f, .95f, .85f, Color(0xCC41A584))
            }
            "Glow motion" -> glow(.36f, .52f, .92f, Color(0xFFFF643E))
            "Blur" -> glow(.38f, .5f, 1.6f, Color(0x99F9BB86))
        }
        val cover = minOf(h * .61f, w * .32f)
        val left = w * .5f - cover * 1.12f
        val top = (h - cover) / 2f
        val start = Offset(left, top)
        drawRoundRect(Brush.linearGradient(listOf(Color(0xFF212128), Color(0xFFE48D62), Color(0xFF46201F)),
            start, start + Offset(cover, cover)), start, Size(cover, cover), CornerRadius(5.dp.toPx()))
        val x = left + cover * 1.18f
        fun line(y: Float, length: Float, alpha: Float, thickness: Float) {
            val origin = Offset(x, top + cover * y)
            drawLine(ink.copy(alpha = alpha), origin, origin + Offset(cover * length, 0f),
                thickness.dp.toPx(), StrokeCap.Round)
        }
        line(.27f, .8f, .92f, 3f)
        line(.46f, .55f, .48f, 2f)
        line(.78f, 1.05f, .28f, 2f)
        line(.78f, .36f, .94f, 2f)
    }
}
