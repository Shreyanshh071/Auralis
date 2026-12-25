package com.auralis.music.ui.screens

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import com.auralis.music.ui.components.AuralisAlertDialog
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.auralis.music.studio.*
import com.auralis.music.studio.stage.*
import com.auralis.music.ui.theme.dynamicPrimary
import kotlin.math.*

internal val sourceColors = listOf(0xFFFFB551, 0xFFFF878C, 0xFF68B0FF, 0xFFDD89FC, 0xFF3BD4AC, 0xFFA09AFF).map { Color(it) }

private class RoomProjection(val size: Size, val angle: Float) {
    private val c = cos(angle)
    private val s = sin(angle)
    fun project(x: Float, y: Float, z: Float) = Offset(
        size.width * (.5f + (x * c + z * s) * .31f),
        size.height * (.65f + (x * s - z * c) * .21f - y * .31f)
    )
    fun movement(delta: Offset): Offset {
        val dx = delta.x / (size.width * .31f)
        val dy = delta.y / (size.height * .21f)
        return Offset(dx * c + dy * s, dx * s - dy * c)
    }
}

@Composable
internal fun RoomMap(room: StageSettings, selected: Int = 0, select: ((Int) -> Unit)? = null, change: ((StageSettings) -> Unit)? = null) {
    val accent = MaterialTheme.dynamicPrimary
    val time = rememberInfiniteTransition(label = "Room")
    val phase = time.animateFloat(0f, 2 * PI.toFloat(), infiniteRepeatable(tween(7800, easing = LinearEasing)), label = "Light")
    var angle by rememberSaveable { mutableFloatStateOf(.33f) }
    val latest by rememberUpdatedState(room)
    val id by rememberUpdatedState(selected)
    val edit by rememberUpdatedState(change)
    val interactive = change != null
    val gestures = if (!interactive) Modifier else Modifier.pointerInput(Unit) {
        awaitEachGesture {
            val first = awaitFirstDown(false)
            val projection = RoomProjection(Size(size.width.toFloat(), size.height.toFloat()), angle)
            val r = latest
            val points = r.objects.map { it.id to projection.project(it.x, it.y, it.z) } +
                (-1 to with(r.listener) { projection.project(x, y, z) })
            val hit = points.minByOrNull { (it.second - first.position).getDistance() }
                ?.takeIf { (it.second - first.position).getDistance() < 27.dp.toPx() }?.first
            if (hit != null) select?.invoke(hit)
            var current = r
            do {
                val event = awaitPointerEvent()
                val pressed = event.changes.filter { it.pressed }
                if (pressed.isEmpty()) break
                val delta = event.calculatePan()
                if (delta != Offset.Zero) {
                    val lift = pressed.size > 1
                    if (hit == null && !lift) angle += delta.x * .008f
                    else {
                        val move = if (lift) Offset.Zero else projection.movement(delta)
                        val height = if (lift) -delta.y / size.height * 2f else 0f
                        val target = hit ?: id
                        current = current.copy(presetId = null, objects = current.objects.map {
                            if (it.id != target) it else it.copy(x = (it.x + move.x).coerceIn(-1f, 1f),
                                z = (it.z + move.y).coerceIn(-1f, 1f), y = (it.y + height).coerceIn(0f, 1f))
                        }, listener = with(current.listener) {
                            if (target != -1) this else copy(x = (x + move.x).coerceIn(-1f, 1f),
                                z = (z + move.y).coerceIn(-1f, 1f), y = (y + height).coerceIn(0f, 1f))
                        })
                        edit?.invoke(current)
                    }
                    event.changes.forEach { it.consume() }
                }
            } while (true)
        }
    }
    Canvas(Modifier.fillMaxWidth().height(if (interactive) 258.dp else 152.dp).clip(RoundedCornerShape(19.dp))
        .background(Brush.verticalGradient(listOf(accent.copy(.04f), accent.copy(.15f)))).then(gestures)) {
        val t = phase.value
        val p = RoomProjection(size, angle + if (interactive) 0f else .25f * sin(t))
        for (i in -4..4) {
            val v = i / 4f
            drawLine(accent.copy(.26f), p.project(v, 0f, -1f), p.project(v, 0f, 1f), 1.dp.toPx())
            drawLine(accent.copy(.26f), p.project(-1f, 0f, v), p.project(1f, 0f, v), 1.dp.toPx())
        }
        val ear = with(room.listener) { p.project(x, y, z) }
        val radius = if (interactive) 8.dp.toPx() else 5.dp.toPx()
        room.objects.forEach { o ->
            val pos = p.project(o.x, o.y, o.z)
            val foot = p.project(o.x, 0f, o.z)
            val color = sourceColors[o.source.ordinal].copy(if (o.muted) .25f else 1f)
            drawLine(color.copy(.48f), foot, pos, 2.dp.toPx())
            drawCircle(color.copy(.2f), radius * (1.8f + .4f * sin(t * 2 + o.id)), pos)
            drawCircle(color, radius, pos)
            if (selected == o.id) drawCircle(accent, radius * 1.6f, pos, style = Stroke(2.dp.toPx()))
            if (room.enabled && !o.muted) drawCircle(color, radius * .35f, pos + (ear - pos) * ((t / (2 * PI.toFloat()) + o.id * .17f) % 1f))
        }
        val yaw = room.listener.yaw * PI.toFloat() / 180 + p.angle
        drawCircle(accent, radius * 1.35f, ear, style = Stroke(3.dp.toPx()))
        drawLine(accent, ear, ear + Offset(sin(yaw), -cos(yaw)) * radius * 2.3f, 2.dp.toPx())
        if (selected == -1) drawCircle(accent, radius * 2.5f, ear, style = Stroke(1.dp.toPx()))
    }
}

@Composable
internal fun StudioRoom(studio: SoundStudio, room: StageSettings, back: () -> Unit) {
    var selected by rememberSaveable { mutableIntStateOf(0) }
    var adding by rememberSaveable { mutableStateOf(false) }
    val device by studio.output.collectAsState()
    fun setRoom(r: StageSettings) = studio.update { copy(room = r) }
    fun change(f: StageSettings.() -> StageSettings) = studio.update { copy(room = room.f().copy(presetId = null)) }
    fun source(f: StageObject.() -> StageObject) = change { copy(objects = objects.map { if (it.id == selected) it.f() else it }) }
    fun listener(f: StageListener.() -> StageListener) = change { copy(listener = listener.f()) }
    SettingsPage("3D room", back) {
        item {
            StudioPanel {
                StudioSwitch("3D room", room.enabled) { setRoom(room.copy(enabled = it)) }
                RoomMap(room, selected, { selected = it }, ::setRoom)
                StudioHint("Drag a source to move it. Slide two fingers to lift it, or drag the floor to turn the view.")
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StudioAction("+ Source") { adding = true }
                    StudioAction("Reset layout") { setRoom(StagePresets.apply(room, StagePresets.Default)); selected = 0 }
                }
            }
        }
        item {
            StudioPanel {
                val o = room.objects.find { it.id == selected }
                val box = room.box
                val l = room.listener
                StudioChoices(room.objects.map { obj ->
                    val same = room.objects.filter { it.source == obj.source }
                    obj.source.name + if (same.size == 1) "" else " ${same.indexOf(obj) + 1}"
                } + "Listener", if (o == null) room.objects.size else room.objects.indexOf(o)) {
                    selected = room.objects.getOrNull(it)?.id ?: -1
                }
                val x = o?.x ?: l.x
                val y = o?.y ?: l.y
                val z = o?.z ?: l.z
                StudioSlider("Left to right", x, -1f..1f, if (abs(x) < .01f) "Middle" else "${(abs(x) * box.width / 2).pretty()} m ${if (x < 0) "left" else "right"}") {
                    if (o == null) listener { copy(x = it) } else source { copy(x = it) }
                }
                StudioSlider("Height", y, display = "${(y * box.height).pretty()} m") {
                    if (o == null) listener { copy(y = it) } else source { copy(y = it) }
                }
                StudioSlider("Back to front", z, -1f..1f, "${(abs(z) * box.depth / 2).pretty()} m ${if (z < 0) "back" else "front"}") {
                    if (o == null) listener { copy(z = it) } else source { copy(z = it) }
                }
                if (o == null) {
                    StudioSlider("Facing", l.yaw, -180f..180f, "${l.yaw.toInt()}°") { listener { copy(yaw = it) } }
                } else {
                    StudioSlider("Level", o.levelDb, -24f..6f, o.levelDb.db()) { source { copy(levelDb = round(it * 2) / 2) } }
                    if (o.source == StageSource.Ambience) StudioSlider("Width", o.width) { source { copy(width = it) } }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StudioAction("Mute", o.muted) { source { copy(muted = !muted) } }
                        StudioAction("Solo", o.solo) { source { copy(solo = !solo) } }
                        if (room.objects.size > 1) StudioAction("Remove") {
                            change { copy(objects = objects.filterNot { it.id == selected }) }
                            selected = room.objects.first { it.id != selected }.id
                        }
                    }
                }
            }
        }
        item {
            StudioPanel {
                StudioTitle("Room acoustics")
                val list = StagePresets.All
                StudioChoices(list.map { it.name }, list.indexOfFirst { it.id == room.presetId }) {
                    setRoom(StagePresets.apply(room, list[it]))
                    selected = 0
                }
                StudioChoices(StageWalls.entries.map { it.name }, room.walls.ordinal) { change { copy(walls = StageWalls.entries[it]) } }
                StudioSlider("Size", room.roomSize, display = "${room.box.width.pretty()} × ${room.box.depth.pretty()} m") { change { copy(roomSize = it) } }
                StudioSlider("Room sound", room.roomAmount) { change { copy(roomAmount = it) } }
                StudioSlider("Output level", room.levelDb, -12f..6f, room.levelDb.db()) { change { copy(levelDb = round(it * 2) / 2) } }
            }
        }
        item {
            StudioPanel {
                StudioTitle(device.title)
                StudioHint("Choose how to treat this output. Auralis remembers your choice for this device.")
                StudioChoices(listOf("Headphones", "Speaker"), if (device.speakerFor(room)) 1 else 0) {
                    setRoom(room.copy(outputKinds = room.outputKinds + (device.key to (it == 1))))
                }
                StudioHint("On speakers")
                StudioChoices(listOf("Off", "Plain stereo", "Keep 3D"), room.onSpeakers.ordinal) {
                    setRoom(room.copy(onSpeakers = StageSpeakers.entries[it]))
                }
                StudioHint("Headphone rendering uses MIT Media Lab KEMAR measurements by Bill Gardner and Keith Martin.")
            }
        }
    }
    if (adding) AuralisAlertDialog(onDismissRequest = { adding = false }, title = { Text("Add source") },
        text = {
            Column {
                StageSource.entries.forEach { kind ->
                    TextButton(enabled = room.objects.count { it.source == kind } < StageNative.Copies, onClick = {
                        val id = room.objects.maxOf { it.id } + 1
                        change { copy(objects = objects + StageObject(id, kind, 0f, .5f, 0f)) }
                        selected = id
                        adding = false
                    }) { Text(kind.name) }
                }
            }
        }, confirmButton = { TextButton(onClick = { adding = false }) { Text("Close") } })
}
