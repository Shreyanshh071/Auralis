package com.auralis.music.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color

object DesktopDialogColors {
    val backdrop = Color(0xD4111111)
    val selectedTab = Color.White.copy(alpha = .17f)
    val scheme = darkColorScheme(
        primary = Color(0xFFF5F5F5),
        onPrimary = Color(0xFF141414),
        secondary = Color.White,
        onSecondary = Color.Black,
        surface = Color(0xFF191919),
        onSurface = Color.White,
        surfaceVariant = Color(0xFF292929),
        onSurfaceVariant = Color(0xFFBFBFBF),
        outline = Color(0xFF858585)
    )
}
