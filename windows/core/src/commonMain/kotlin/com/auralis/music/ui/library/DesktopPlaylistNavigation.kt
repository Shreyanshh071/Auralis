package com.auralis.music.ui.library

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier

/** Optional desktop host for the artwork shared with a Home shelf card. */
val LocalDesktopPlaylistCoverModifier = staticCompositionLocalOf<(@Composable (String) -> Modifier)?> { null }

/** Desktop supplies a glass viewport around the playlist body and its search controls. */
typealias PlaylistNavigation = @Composable (
    title: String,
    listState: LazyListState,
    heroIndex: Int,
    showTitle: Boolean,
    onBack: () -> Unit,
    artwork: @Composable () -> Unit,
    content: @Composable () -> Unit
) -> Unit

val LocalDesktopPlaylistNavigation = staticCompositionLocalOf<PlaylistNavigation?> { null }
