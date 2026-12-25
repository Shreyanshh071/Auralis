package com.auralis.music.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal enum class VisualChoice(val label: String) {
    DEFAULT("Use display settings"), SPOTIFY("Use Spotify Canvas"), ALBUM("Use animated cover")
}

@Composable
internal fun TvVisualPicker(visuals: SongVisuals, options: TvOptions, canvas: String?) {
    var focused by remember { mutableStateOf(false) }
    Box {
        Box(Modifier.size(44.dp).clip(CircleShape)
            .background(if (focused) Color.White else Color.Black.copy(.28f))
            .onFocusChanged { focused = it.isFocused }
            .clickable { visuals.menu = true }, contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Movie, "Visual for this song", tint = if (focused) Night else Color.White)
        }
        DropdownMenu(expanded = visuals.menu, onDismissRequest = { visuals.menu = false },
            modifier = Modifier.width(272.dp).background(Night)) {
            val first = remember { FocusRequester() }
            LaunchedEffect(Unit) { first.requestFocus() }
            for (choice in VisualChoice.entries) {
                val status = when (choice) {
                    VisualChoice.DEFAULT -> null
                    VisualChoice.SPOTIFY -> when {
                        !options.canvas -> "Off in Display settings"
                        canvas != null && canvas != visuals.failedCanvas -> null
                        visuals.missingCanvas || canvas != null -> "Unavailable for this song"
                        else -> "Checking…"
                    }
                    VisualChoice.ALBUM -> when {
                        !options.animated -> "Off in Display settings"
                        visuals.album != null -> null
                        !visuals.checkedAlbum -> "Checking…"
                        else -> "Unavailable for this song"
                    }
                }
                val enabled = status == null
                var active by remember { mutableStateOf(false) }
                val tint = if (active) Night else Color.White.copy(if (enabled) 1f else .55f)
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)
                    .clip(RoundedCornerShape(10.dp)).background(if (active) Color.White else Color.Transparent)
                    .then(if (choice == VisualChoice.DEFAULT) Modifier.focusRequester(first) else Modifier)
                    .onFocusChanged { active = it.isFocused }
                    .clickable(enabled = enabled) { visuals.select(choice) }
                    .padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(choice.label, fontSize = 16.sp, color = tint)
                        if (status != null) Text(status, fontSize = 13.sp, color = tint)
                    }
                    if (visuals.selected == choice) Icon(Icons.Rounded.Check, "Selected", tint = tint)
                }
            }
        }
    }
}
