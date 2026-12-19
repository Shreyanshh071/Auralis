package com.auralis.music.ui.player

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.auralis.music.R
import com.auralis.music.data.service.QualityBadge
import com.auralis.music.data.service.qualityBadge
import com.auralis.music.ui.i18n.str
import com.auralis.music.ui.theme.LocalAppearanceSettings
import com.auralis.music.ui.theme.LocalReducedMotion

@Composable
internal fun PlaybackQualityBadge(color: Color, modifier: Modifier = Modifier) {
    val badge = LocalPlayerSignal.current?.value?.qualityBadge() ?: return
    val animate = !LocalReducedMotion.current && !LocalAppearanceSettings.current.reduceEffects
    val checking = badge == QualityBadge.CHECKING
    val shiny = !checking && badge != QualityBadge.HIGH
    val label = str(when (badge) {
        QualityBadge.CHECKING -> R.string.stats_upgrading
        QualityBadge.LOSSLESS -> R.string.stats_lossless_label
        QualityBadge.HI_RES -> R.string.stats_hi_res_label
        QualityBadge.ATMOS -> R.string.stats_atmos_label
        QualityBadge.HIGH -> R.string.opt_high_quality
    })
    val pulse = if (animate && checking) {
        val opacity = rememberInfiniteTransition(label = "Quality lookup").animateFloat(
            1f, .4f, infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "Lookup opacity"
        )
        Modifier.graphicsLayer { alpha = opacity.value }
    } else Modifier
    Row(
        modifier.then(pulse),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val tint = color.copy(alpha = if (shiny) .7f else .45f)
        if (badge == QualityBadge.HIGH) {
            Icon(Icons.Filled.Headphones, null, Modifier.size(13.dp), tint = tint)
        } else {
            Canvas(Modifier.size(17.dp, 12.dp)) {
                val w = size.width
                val h = size.height
                val waves = Path()
                repeat(3) { i ->
                    val x = w * (.05f + .18f * i)
                    waves.moveTo(x, h * .55f)
                    waves.cubicTo(x + w * .22f, -h, x + w * .24f, h * 1.9f, x + w * .54f, h * .45f)
                }
                drawPath(waves, tint, style = Stroke(1.dp.toPx(), cap = StrokeCap.Round))
            }
        }
        Text(
            label,
            modifier = if (animate && shiny) qualityShine() else Modifier,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            fontSize = (MaterialTheme.typography.labelMedium.fontSize.value + .5f).sp,
            color = if (shiny) color.copy(alpha = 1f) else tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun qualityShine(): Modifier {
    val sweep = rememberInfiniteTransition(label = "Quality shine").animateFloat(
        0f, 1f, infiniteRepeatable(tween(3000, easing = LinearEasing)), label = "Highlight position"
    )
    return Modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val radius = size.width * .6f
            val x = sweep.value * (size.width + 2 * radius) - radius
            val dim = Color.White.copy(alpha = .55f)
            drawRect(
                Brush.horizontalGradient(listOf(dim, Color.White, dim), x - radius, x + radius),
                blendMode = BlendMode.DstIn
            )
        }
}
