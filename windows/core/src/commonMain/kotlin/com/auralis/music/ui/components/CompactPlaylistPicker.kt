package com.auralis.music.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.auralis.music.domain.model.Playlist
import com.auralis.music.ui.i18n.Strings
import com.auralis.music.ui.i18n.str
import com.auralis.music.ui.library.PlaylistCoverArt

val CompactPlaylistPickerWidth = 362.dp

@Composable
fun CompactPlaylistPicker(
    playlists: List<Playlist>,
    onCreate: () -> Unit,
    onAdd: (Playlist) -> Unit,
    isAdded: (Playlist) -> Boolean = { false },
    onBack: (() -> Unit)? = null,
    enabled: Boolean = true
) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().height(36.dp)) {
        if (onBack != null) IconButton(onClick = onBack, modifier = Modifier.align(Alignment.CenterStart).size(36.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, str(Strings.back), Modifier.size(17.dp))
        }
        Text(str(Strings.save_to_playlist), Modifier.align(Alignment.Center).padding(horizontal = 38.dp),
            fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        IconButton(onClick = onCreate, enabled = enabled, modifier = Modifier.align(Alignment.CenterEnd).size(36.dp)) {
            Icon(Icons.Default.Add, str(Strings.new_playlist), Modifier.size(17.dp))
        }
    }

    if (playlists.isEmpty()) {
        Text(str(Strings.no_custom_playlists_yet), Modifier.fillMaxWidth().padding(12.dp),
            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    } else {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 450.dp), contentPadding = PaddingValues(top = 4.dp)) {
            items(playlists, key = { it.id }) { playlist ->
                val alreadyAdded = isAdded(playlist)
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = enabled && !alreadyAdded, role = Role.Button, onClick = { onAdd(playlist) })
                        .heightIn(min = 50.dp).padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(40.dp).clip(RoundedCornerShape(6.dp))) {
                        PlaylistCoverArt(playlist, emptyList(), 6.dp)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(playlist.title, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(str(Strings.x_songs, playlist.tracks.size), fontSize = 12.sp, lineHeight = 15.sp,
                            color = colors.onSurface.copy(alpha = .66f))
                    }
                    Icon(
                        if (alreadyAdded) Icons.Default.Check else Icons.Default.Add,
                        if (alreadyAdded) str(Strings.already_in_playlist) else str(Strings.add),
                        Modifier.size(16.dp),
                        tint = colors.onSurface.copy(alpha = if (alreadyAdded) .95f else .58f)
                    )
                }
            }
        }
    }
}
