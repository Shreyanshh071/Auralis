package com.auralis.music.ui.screens

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import com.auralis.music.ui.components.AuralisAlertDialog
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.auralis.music.studio.*
import com.auralis.music.ui.theme.dynamicPrimary
import kotlin.math.*

internal fun Float.pretty(digits: Int = 1) = "%.${digits}f".format(this)
internal fun Float.db() = "${pretty()} dB"
internal fun Float.percent() = "${(this * 100).roundToInt()}%"

@Composable
internal fun StudioPanel(content: @Composable ColumnScope.() -> Unit) {
    Surface(shape = RoundedCornerShape(26.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
internal fun StudioHint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun StudioTitle(title: String, action: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
        action()
    }
}

@Composable
internal fun StudioSwitch(title: String, on: Boolean, change: (Boolean) -> Unit) {
    StudioTitle(title) {
        com.auralis.music.ui.components.AuralisSwitch(checked = on, onCheckedChange = change, modifier = Modifier.semantics { contentDescription = title })
    }
}

@Composable
internal fun StudioAction(label: String, selected: Boolean = false, click: () -> Unit) {
    val motion = com.auralis.music.ui.theme.LocalInterfaceMotion.current
    val fill by animateColorAsState(
        if (selected) MaterialTheme.dynamicPrimary else MaterialTheme.colorScheme.onSurface.copy(.07f),
        motion.control(), label = "Fill"
    )
    val ink by animateColorAsState(if (selected) (if (fill.luminance() > .42f) Color.Black else Color.White) else MaterialTheme.colorScheme.onSurface, motion.control(), label = "Ink")
    Surface(onClick = click, color = fill, contentColor = ink, shape = RoundedCornerShape(15.dp)) {
        Text(label, Modifier.padding(horizontal = 14.dp, vertical = 11.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun StudioChoices(labels: List<String>, selected: Int, choose: (Int) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        labels.forEachIndexed { i, label -> StudioAction(label, i == selected) { choose(i) } }
    }
}

@Composable
internal fun StudioSlider(
    label: String, value: Float, range: ClosedFloatingPointRange<Float> = 0f..1f,
    display: String = value.percent(), change: (Float) -> Unit
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(display, color = MaterialTheme.dynamicPrimary, style = MaterialTheme.typography.labelLarge)
        }
        Slider(value.coerceIn(range), change, Modifier.fillMaxWidth().semantics { contentDescription = label },
            valueRange = range, colors = SliderDefaults.colors(thumbColor = MaterialTheme.dynamicPrimary, activeTrackColor = MaterialTheme.dynamicPrimary))
    }
}

@Composable
internal fun StudioPresets(studio: SoundStudio, mixes: Boolean = false) {
    val bank by studio.bank.collectAsState()
    var adding by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    val names = if (mixes) bank.mixes.keys else bank.presets.keys
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    StudioPanel {
        StudioTitle(if (mixes) "Mixer presets" else "My presets") {
            StudioAction("+ Save") { name = ""; adding = true }
        }
        if (names.isEmpty()) StudioHint(if (mixes) "Save your channel levels, routing and effects." else "Save the current sound to recall it in one tap.")
        else Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            names.forEach { key ->
                val match = if (mixes) bank.mixes[key] == bank.current.mixer else bank.presets[key] == bank.current
                StudioAction(key, match) {
                    studio.update { if (mixes) copy(mixer = bank.mixes.getValue(key)) else bank.presets.getValue(key) }
                }
                TextButton(onClick = { removing = key }) { Text("Delete") }
            }
        }
    }
    if (adding) AuralisAlertDialog(
        onDismissRequest = { adding = false }, title = { Text("Save preset") },
        text = { OutlinedTextField(name, { name = it.take(40) }, label = { Text("Name") }, singleLine = true) },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = {
                studio.save(name.trim(), mixes)
                adding = false
            }) { Text(if (name.trim() in names) "Replace" else "Save") }
        }, dismissButton = { TextButton(onClick = { adding = false }) { Text("Cancel") } }
    )
    removing?.let { key ->
        AuralisAlertDialog(onDismissRequest = { removing = null }, title = { Text("Delete “$key”?") },
            confirmButton = { TextButton(onClick = { studio.save(key, mixes, true); removing = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } })
    }
}
