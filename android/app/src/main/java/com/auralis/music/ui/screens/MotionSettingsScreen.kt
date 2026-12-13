package com.auralis.music.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.auralis.music.domain.model.MotionPreferences
import com.auralis.music.domain.model.MotionStyle
import com.auralis.music.ui.theme.*

internal val MotionStyle.label: String
    get() = when (this) {
        MotionStyle.SMOOTH -> "Smooth"
        MotionStyle.EXPRESSIVE -> "Expressive"
        MotionStyle.SNAPPY -> "Snappy"
    }

internal fun speedLabel(speed: Float) = speed.toString().removeSuffix(".0") + "×"

@Composable
internal fun MotionSettingsScreen(
    settings: MotionPreferences,
    onBack: () -> Unit,
    update: (MotionPreferences.() -> MotionPreferences) -> Unit
) {
    val motion = LocalInterfaceMotion.current
    CompositionLocalProvider(LocalSettingsSection provides SettingsSection(Icons.Default.Animation, null)) {
        SettingsPage("Motion & animations", onBack, progressiveBlur = true, predictiveBack = true) {
            item(key = "preview") {
                SettingsGroup("Preview") {
                    MotionPreview()
                }
            }
            item(key = "style") {
                SettingsGroup("Animation style") {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                        StyleSelector(settings.style) { update { copy(style = it) } }
                        Spacer(Modifier.height(18.dp))
                        var speed by remember(settings.speed) { mutableFloatStateOf(settings.speed) }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Animation speed", style = MaterialTheme.typography.titleSmall)
                            Text(speedLabel(speed), color = MaterialTheme.dynamicPrimary)
                        }
                        Slider(
                            value = speed,
                            onValueChange = { speed = kotlin.math.round(it * 4f) / 4f },
                            modifier = Modifier.semantics { contentDescription = "Animation speed" },
                            valueRange = .5f..2f,
                            steps = 5,
                            onValueChangeFinished = {
                                val selectedSpeed = speed
                                update { copy(speed = selectedSpeed) }
                            }
                        )
                        Text("Applies to navigation, controls and player transitions.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            item(key = "effects") {
                SettingsGroup(null) {
                    SettingsSwitchRow(Icons.Default.TouchApp, "Touch animations", "Gently compress items on press",
                        settings.touchFeedback) { update { copy(touchFeedback = it) } }
                    SettingsSwitchRow(Icons.Default.BlurOn, "Element blur", "Soften playlist covers on scroll and backgrounds behind menus",
                        settings.elementBlur) { update { copy(elementBlur = it) } }
                    SettingsSwitchRow(Icons.Default.Accessibility, "Reduce motion", "Skip transitions and touch movement",
                        settings.reduced) { update { copy(reduced = it) } }
                }
            }
            if (motion.reduced && !settings.reduced) {
                item { StudioHint("Animations are limited by system settings or battery saver.") }
            }
        }
    }
}

@Composable
private fun StyleSelector(style: MotionStyle, select: (MotionStyle) -> Unit) {
    val motion = LocalInterfaceMotion.current
    val position = animateFloatAsState(style.ordinal.toFloat(), motion.control(), label = "Motion style")
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    val pill = RoundedCornerShape(16.dp)
    val accent = MaterialTheme.dynamicPrimary
    Box(Modifier.fillMaxWidth().clip(pill).background(accent.copy(alpha = .08f)).padding(3.dp)) {
        Box(Modifier.matchParentSize()) {
            Box(Modifier.fillMaxWidth(1f / MotionStyle.entries.size).fillMaxHeight()
                .graphicsLayer {
                    val direction = if (rtl) -1f else 1f
                    translationX = direction * size.width * position.value
                }.background(accent.copy(alpha = .23f), pill))
        }
        Row(Modifier.fillMaxWidth().selectableGroup().height(IntrinsicSize.Min)) {
            MotionStyle.entries.forEach { option ->
                Box(Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp).clip(pill)
                    .selectable(option == style, role = Role.RadioButton) { select(option) },
                    contentAlignment = Alignment.Center) {
                    Text(option.label, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun MotionPreview() {
    var detail by remember { mutableStateOf(false) }
    val forward = auralisDetailForwardEnter() togetherWith auralisDetailForwardExit()
    val back = auralisDetailBackwardEnter() togetherWith auralisDetailBackwardExit()
    AnimatedContent(
        targetState = detail,
        modifier = Modifier.fillMaxWidth().clickable { detail = !detail },
        transitionSpec = { if (targetState) forward else back },
        label = "Navigation preview"
    ) { opened ->
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            SettingsBadge(if (opened) Icons.AutoMirrored.Filled.ArrowBack else Icons.Default.LibraryMusic)
            Spacer(Modifier.width(14.dp))
            Text(if (opened) "Back to library" else "Open playlist", Modifier.weight(1f))
            if (!opened) Icon(Icons.Default.ChevronRight, null)
        }
    }
}
