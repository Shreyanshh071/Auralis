package com.auralis.music.ui.screens

import com.auralis.music.ui.player.playerStatusBarInsets
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import com.auralis.music.ui.glass.LocalLiquidGlass
import com.auralis.music.ui.components.rubberBandOverscroll
import com.kyant.backdrop.backdrops.layerBackdrop
import com.auralis.music.R
import com.auralis.music.ui.i18n.str

import android.os.Build
import androidx.activity.compose.BackHandler
import com.auralis.music.ui.glass.frostInset
import com.auralis.music.ui.glass.pageBackgroundGlass
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import com.auralis.music.ui.components.AuralisSwitch
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.BrightnessMedium
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.auralis.music.data.datastore.AppSurfaceStyle
import com.auralis.music.data.datastore.appSurfaceStyle
import com.auralis.music.ui.glass.LiquidGlassContext
import com.auralis.music.ui.glass.glassBarTint
import com.auralis.music.ui.glass.glassContentColor
import com.auralis.music.ui.glass.glassIndicatorTint
import com.auralis.music.ui.glass.liquidGlass
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.auralis.music.domain.model.AppearanceSettings
import com.auralis.music.ui.components.bottomChromePadding
import com.auralis.music.ui.components.tactileBounce
import com.auralis.music.ui.theme.ArtworkPaletteCache
import com.auralis.music.ui.theme.CuratedPalettes
import com.auralis.music.ui.theme.dynamicBackground
import com.auralis.music.ui.theme.dynamicColorSchemeFromSeed
import com.auralis.music.ui.theme.dynamicOnBackground
import com.auralis.music.ui.theme.dynamicPrimary
import com.auralis.music.ui.theme.getPaletteById
import com.auralis.music.ui.theme.isLightColor

/** The preview's colours plus whether they describe a dark theme. */
internal data class ThemePreview(val scheme: ColorScheme, val isDark: Boolean, val isAmoled: Boolean, val isDynamic: Boolean)

/** The colour scheme [settings] produce, for previews (the app theme itself applies them globally). */
@Composable
internal fun rememberThemePreview(settings: AppearanceSettings): ThemePreview {
    val context = LocalContext.current
    val systemInDark = isSystemInDarkTheme()
    val currentPalette = remember(settings.colorPalette) {
        getPaletteById(settings.colorPalette)
    }

    val isDark = when (settings.appTheme) {
        "Light Mode", "Light" -> false
        "Pure AMOLED Black", "AMOLED", "Midnight Velvet Dark", "Dark Mode", "Dark" -> true
        else -> systemInDark
    }
    val isAmoled = settings.appTheme == "Pure AMOLED Black" || settings.appTheme == "AMOLED"

    val isDynamic = settings.colorPalette == "Dynamic" ||
            settings.colorPalette == "Dynamic (Material You)" ||
            (settings.dynamicTheme && CuratedPalettes.none { it.id == settings.colorPalette })

    // Observe shared extracted artwork palette
    val sharedArtworkPalette by ArtworkPaletteCache.currentPalette.collectAsState()
    val hasSongArtwork = sharedArtworkPalette != ArtworkPaletteCache.defaultPalette

    val dynamicSysScheme = remember(context, isDark) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        } else null
    }

    // 1. Determine active seed color from the selected palette or dynamic source
    // The top color of the swatch circle is the primary seed color that dictates the background & UI scheme!
    val activeSeedColor = if (isDynamic) {
        if (hasSongArtwork) {
            sharedArtworkPalette.seedColor.takeIf { it != Color.Unspecified } ?: sharedArtworkPalette.primary
        } else {
            dynamicSysScheme?.primary ?: Color(0xFF6750A4)
        }
    } else {
        if (isDark) currentPalette.primaryDark else currentPalette.primaryLight
    }

    val activeSecondaryColor = if (isDynamic) {
        if (hasSongArtwork) sharedArtworkPalette.secondary else dynamicSysScheme?.secondary
    } else {
        if (isDark) currentPalette.secondaryDark else currentPalette.secondaryLight
    }

    val activeTertiaryColor = if (isDynamic) {
        if (hasSongArtwork) sharedArtworkPalette.tertiary else dynamicSysScheme?.tertiary
    } else {
        if (isDark) currentPalette.tertiaryDark else currentPalette.tertiaryLight
    }

    // Coherent Material 3 scheme dynamically generated from the active palette's top color
    val activePreviewScheme = remember(
        activeSeedColor, activeSecondaryColor, activeTertiaryColor,
        isDark, isAmoled, settings.appTheme, isDynamic, hasSongArtwork, sharedArtworkPalette, currentPalette
    ) {
        if (isDynamic && !hasSongArtwork && dynamicSysScheme != null) {
            if (isAmoled) {
                dynamicSysScheme.copy(
                    background = Color.Black,
                    surface = Color.Black,
                    surfaceVariant = Color(0xFF121214)
                )
            } else if (settings.appTheme == "Midnight Velvet Dark") {
                dynamicSysScheme.copy(
                    background = Color(0xFF0A0A0C),
                    surface = Color(0xFF121215)
                )
            } else {
                dynamicSysScheme
            }
        } else {
            val scheme = dynamicColorSchemeFromSeed(
                seedColor = activeSeedColor,
                isDark = isDark,
                isAmoled = isAmoled,
                appTheme = settings.appTheme,
                secondaryColor = activeSecondaryColor,
                tertiaryColor = activeTertiaryColor,
                isMonochrome = if (isDynamic && hasSongArtwork) sharedArtworkPalette.isMonochrome else false
            )

            if (!isDynamic) {
                if (isDark) {
                    val onPri = if (isLightColor(currentPalette.primaryDark)) Color(0xFF1C2000) else Color.White
                    val onSec = if (isLightColor(currentPalette.secondaryDark)) Color(0xFF1C2000) else Color.White
                    scheme.copy(
                        primary = currentPalette.primaryDark,
                        onPrimary = onPri,
                        secondary = currentPalette.secondaryDark,
                        onSecondary = onSec,
                        tertiary = currentPalette.tertiaryDark,
                        primaryContainer = currentPalette.primaryDark.copy(alpha = 0.28f),
                        onPrimaryContainer = currentPalette.primaryDark,
                        secondaryContainer = currentPalette.secondaryDark.copy(alpha = 0.24f),
                        onSecondaryContainer = currentPalette.secondaryDark
                    )
                } else {
                    scheme.copy(
                        primary = currentPalette.primaryLight,
                        onPrimary = Color.White,
                        secondary = currentPalette.secondaryLight,
                        onSecondary = Color.White,
                        tertiary = currentPalette.tertiaryLight,
                        primaryContainer = currentPalette.primaryLight.copy(alpha = 0.16f),
                        onPrimaryContainer = currentPalette.primaryLight,
                        secondaryContainer = currentPalette.secondaryLight.copy(alpha = 0.14f),
                        onSecondaryContainer = currentPalette.secondaryLight
                    )
                }
            } else {
                scheme
            }
        }
    }

    return ThemePreview(activePreviewScheme, isDark, isAmoled, isDynamic)
}

/**
 * Theme & colours, laid out after Vivi Music's theme page: a live preview card on top, then one
 * grouped list of Theme mode, Colour palette, Pure black, Dynamic theme and Liquid glass.
 */
@Composable
internal fun ThemeAndColorsScreen(
    settings: AppearanceSettings,
    onUpdateSettings: (AppearanceSettings) -> Unit,
    onAppStyleChange: (AppSurfaceStyle) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scrollState = rememberScrollState()

    BackHandler(enabled = true) {
        onBack()
    }

    val preview = rememberThemePreview(settings)
    val isDark = preview.isDark
    val isAmoled = preview.isAmoled
    val isDynamic = preview.isDynamic
    val accent = preview.scheme.primary

    val sharedArtworkPalette by ArtworkPaletteCache.currentPalette.collectAsState()
    val hasSongArtwork = sharedArtworkPalette != ArtworkPaletteCache.defaultPalette
    val dynamicSysScheme = remember(context, isDark) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        } else null
    }

    val backgroundColor = MaterialTheme.dynamicBackground
    val onBackground = MaterialTheme.dynamicOnBackground

    val rootView = androidx.compose.ui.platform.LocalView.current
    // Show taps immediately. Only rebuild the app's glass layers once rapid taps settle.
    var pendingStyle by remember { mutableStateOf<AppSurfaceStyle?>(null) }
    val appStyle = pendingStyle ?: settings.appSurfaceStyle
    val saveStyle by rememberUpdatedState(onAppStyleChange)
    var unsaved by remember { mutableStateOf(false) }
    LaunchedEffect(pendingStyle) {
        val choice = pendingStyle ?: return@LaunchedEffect
        kotlinx.coroutines.delay(180)
        saveStyle(choice)
        unsaved = false
    }
    DisposableEffect(Unit) {
        onDispose { if (unsaved) pendingStyle?.let(saveStyle) }
    }

    val darkModeSelected = settings.appTheme in setOf("Dark Mode", "Midnight Velvet Dark", "Pure AMOLED Black", "AMOLED", "Dark")
    val lightModeSelected = settings.appTheme in setOf("Light Mode", "Light")
    val themeModes = listOf(
        Triple(str(R.string.system), !darkModeSelected && !lightModeSelected, "Follow system"),
        Triple(str(R.string.light), lightModeSelected, "Light Mode"),
        Triple(str(R.string.dark), darkModeSelected, "Dark Mode"),
    )

    StableThemePage(
        background = backgroundColor,
        accent = MaterialTheme.dynamicPrimary,
        modifier = modifier.fillMaxSize().background(backgroundColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .rubberBandOverscroll(scrollState)
                .windowInsetsPadding(playerStatusBarInsets).verticalScroll(scrollState),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            com.auralis.music.ui.glass.PageHeading(
                title = str(R.string.theme_colors),
                onBack = onBack,
                subtitle = str(R.string.customize_player_interface_palette),
                modifier = Modifier.padding(bottom = 16.dp)
            )

            ThemePreviewCard(
                preview = preview,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(292.dp),
                appStyle = appStyle
            )

            AppStylePicker(appStyle, accent, onBackground) {
                pendingStyle = it
                unsaved = true
            }

            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                // Theme mode
                ThemeGroupItem(0, 4, Icons.Rounded.BrightnessMedium, str(R.string.theme_mode), onBackground) {
                    Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        themeModes.forEachIndexed { index, (label, selected, key) ->
                            ConnectedToggle(label, selected, index, themeModes.lastIndex, accent, onBackground, Modifier.weight(1f)) {
                                if (!selected) com.auralis.music.ui.theme.ThemeCrossfade.run(rootView) {
                                    onUpdateSettings(settings.copy(appTheme = key))
                                }
                            }
                        }
                    }
                }

                // Colour palette
                ThemeGroupItem(1, 4, Icons.Rounded.Palette, str(R.string.color_palette), onBackground) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 10.dp).horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val dynamicTop = if (hasSongArtwork) sharedArtworkPalette.primary else (dynamicSysScheme?.primary ?: Color(0xFF6750A4))
                        val dynamicLeft = if (hasSongArtwork) sharedArtworkPalette.secondary else (dynamicSysScheme?.secondary ?: Color(0xFFD0BCFF))
                        val dynamicRight = if (hasSongArtwork) sharedArtworkPalette.tertiary else (dynamicSysScheme?.tertiary ?: Color(0xFFCCC2DC))
                        PaletteTile(str(R.string.dynamic), isDynamic, accent, onBackground, onClick = {
                            onUpdateSettings(settings.copy(colorPalette = "Dynamic", dynamicTheme = true))
                        }) { TripleTonePaletteCircle(dynamicTop, dynamicLeft, dynamicRight, Modifier.size(44.dp)) }
                        CuratedPalettes.forEach { palette ->
                            PaletteTile(com.auralis.music.ui.i18n.UiLabels.of(palette.name), !isDynamic && settings.colorPalette == palette.id,
                                if (isDark) palette.primaryDark else palette.primaryLight, onBackground, onClick = {
                                    onUpdateSettings(settings.copy(colorPalette = palette.id, dynamicTheme = false))
                                }) {
                                TripleTonePaletteCircle(
                                    topColor = if (isDark) palette.primaryDark else palette.primaryLight,
                                    bottomLeftColor = if (isDark) palette.secondaryDark else palette.secondaryLight,
                                    bottomRightColor = if (isDark) palette.tertiaryDark else palette.tertiaryLight,
                                    modifier = Modifier.size(44.dp)
                                )
                            }
                        }
                    }
                }

                // Pure black is a dark-theme variant, so turning it on also picks dark.
                ThemeSwitchItem(2, 4, Icons.Rounded.Contrast, str(R.string.pure_black_mode), str(R.string.pure_black_mode_summary),
                    checked = isAmoled, enabled = true, accent = accent, onBackground = onBackground) { on ->
                    com.auralis.music.ui.theme.ThemeCrossfade.run(rootView) {
                        onUpdateSettings(settings.copy(appTheme = if (on) "Pure AMOLED Black" else "Dark Mode"))
                    }
                }

                // Dynamic theme
                ThemeSwitchItem(3, 4, Icons.Rounded.AutoAwesome, str(R.string.enable_dynamic_theme), str(R.string.enable_dynamic_theme_summary),
                    checked = isDynamic, enabled = true, accent = accent, onBackground = onBackground) { on ->
                    onUpdateSettings(if (on) settings.copy(colorPalette = "Dynamic", dynamicTheme = true)
                        else settings.copy(colorPalette = CuratedPalettes.first().id, dynamicTheme = false))
                }

            }

            Spacer(modifier = Modifier.padding(bottomChromePadding(gap = 24.dp)))
        }
    }
}

// Keep the editor independent of the glass page's style-keyed content and header layout.
@Composable
private fun StableThemePage(
    background: Color, accent: Color, modifier: Modifier,
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit
) {
    CompositionLocalProvider(LocalLiquidGlass provides null) {
        com.auralis.music.ui.glass.OptionalGlassPage(background, accent, modifier,
            glowWithoutGlass = true, content = content)
    }
}

@Composable
private fun AppStylePicker(
    selected: AppSurfaceStyle,
    accent: Color,
    ink: Color,
    onSelect: (AppSurfaceStyle) -> Unit
) {
    val rows = listOf(
        listOf(AppSurfaceStyle.SOLID to R.string.solid, AppSurfaceStyle.FROST to R.string.app_style_frost,
            AppSurfaceStyle.LIGHT to R.string.app_style_light_glass),
        listOf(AppSurfaceStyle.GLASS to R.string.app_style_glass,
            AppSurfaceStyle.FROSTED_LIQUID to R.string.app_style_glass_frosted)
    )
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 18.dp).selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Rounded.BlurOn, null, tint = ink, modifier = Modifier.size(22.dp))
            Text(str(R.string.app_style), style = MaterialTheme.typography.titleMedium, color = ink)
        }
        rows.forEach { row ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (style, label) ->
                    val active = selected == style
                    val shape = RoundedCornerShape(18.dp)
                    Column(
                        Modifier.weight(1f).fillMaxHeight().clip(shape)
                            .background(if (active) accent.copy(alpha = .16f) else ink.copy(alpha = .065f))
                            .border(1.dp, if (active) accent else ink.copy(alpha = .08f), shape)
                            .selectable(active, role = Role.RadioButton) { if (!active) onSelect(style) }
                            .padding(horizontal = 4.dp, vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)
                    ) {
                        Box(Modifier.fillMaxWidth().height(24.dp), contentAlignment = Alignment.Center) {
                            StyleSample(style, accent, ink)
                            if (active) Icon(Icons.Rounded.Check, null,
                                tint = if (isLightColor(accent)) Color.Black else Color.White,
                                modifier = Modifier.align(Alignment.TopEnd).padding(end = 5.dp)
                                    .size(16.dp).background(accent, CircleShape).padding(2.dp))
                        }
                        Text(str(label), color = ink, style = MaterialTheme.typography.labelLarge,
                            textAlign = TextAlign.Center, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        if (!com.auralis.music.ui.glass.isLiquidGlassSupported()) {
            Text(str(R.string.glass_dock_and_mini_player_live_blur_nee),
                style = MaterialTheme.typography.bodySmall, color = ink.copy(alpha = .7f))
        }
    }
}

// Small material samples avoid running five live blur pipelines in the selector.
@Composable
private fun StyleSample(style: AppSurfaceStyle, accent: Color, ink: Color) {
    val opacity = when (style) {
        AppSurfaceStyle.SOLID -> 1f
        AppSurfaceStyle.FROST -> .55f
        AppSurfaceStyle.LIGHT -> .10f
        AppSurfaceStyle.GLASS -> .18f
        AppSurfaceStyle.FROSTED_LIQUID -> .4f
    }
    val rim = when (style) {
        AppSurfaceStyle.GLASS, AppSurfaceStyle.FROSTED_LIQUID -> .9f
        AppSurfaceStyle.LIGHT -> .45f
        else -> .08f
    }
    Box(Modifier.size(44.dp, 24.dp)) {
        Box(Modifier.size(20.dp).background(accent, CircleShape))
        Box(Modifier.align(Alignment.BottomEnd).size(36.dp, 16.dp)
            .background(Brush.linearGradient(listOf(ink.copy(alpha = opacity), accent.copy(alpha = opacity))), CircleShape)
            .border(1.dp, ink.copy(alpha = rim), CircleShape))
    }
}

/**
 * Live mockup of the app in the chosen theme and glass style: artwork swatches above a
 * floating mini player and dock pill so changes to Theme, Palette, and Glass show immediately.
 */
@Composable
internal fun ThemePreviewCard(
    preview: ThemePreview,
    modifier: Modifier = Modifier,
    appStyle: AppSurfaceStyle = AppSurfaceStyle.SOLID
) {
    val scheme = preview.scheme
    val spec = androidx.compose.animation.core.tween<Color>(320)
    val surface by animateColorAsState(if (preview.isAmoled) Color.Black else scheme.surface, spec, label = "preview surface")
    val outline by animateColorAsState(if (preview.isDark) Color.White.copy(alpha = .14f) else Color.Black.copy(alpha = .12f), spec, label = "preview outline")
    val primary by animateColorAsState(scheme.primary, spec, label = "preview primary")
    val secondary by animateColorAsState(scheme.secondary, spec, label = "preview secondary")
    val tertiary by animateColorAsState(scheme.tertiary, spec, label = "preview tertiary")
    val container by animateColorAsState(scheme.primaryContainer.compositeOver(surface), spec, label = "preview container")
    val shape = RoundedCornerShape(26.dp)
    val previewBackdrop = com.kyant.backdrop.backdrops.rememberLayerBackdrop()
    val collapseState = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val glassContext = remember(previewBackdrop, preview.isDark, appStyle) {
        if (appStyle == AppSurfaceStyle.SOLID) null
        else LiquidGlassContext(
            backdrop = previewBackdrop,
            isDark = preview.isDark,
            collapse = collapseState,
            frost = appStyle == AppSurfaceStyle.FROST,
            light = appStyle == AppSurfaceStyle.LIGHT,
            frostedLiquid = appStyle == AppSurfaceStyle.FROSTED_LIQUID
        )
    }

    Box(
        modifier = modifier
            .clip(shape)
            .border(1.dp, outline, shape)
    ) {
        // Only the gradient sits behind the glass. Artwork and controls occupy separate rows.
        Box(Modifier.matchParentSize().layerBackdrop(previewBackdrop).background(
            Brush.linearGradient(listOf(
                primary.copy(alpha = if (preview.isDark) .25f else .16f).compositeOver(surface),
                surface,
                tertiary.copy(alpha = if (preview.isDark) .21f else .16f).compositeOver(surface)
            ))
        ))
        Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(14.dp))) {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (this@BoxWithConstraints.maxHeight >= 115.dp) {
                        Text(str(R.string.home), color = scheme.onSurface, fontSize = 14.sp,
                            lineHeight = 18.sp, maxLines = 1, fontWeight = FontWeight.Bold)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            listOf(primary, secondary, tertiary, container).forEach { swatch ->
                                Box(Modifier.size(36.dp).clip(CircleShape).background(swatch))
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(primary, secondary, tertiary).forEach { tone ->
                            Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(14.dp))
                                .background(Brush.linearGradient(listOf(tone, tone.copy(alpha = .38f)))))
                        }
                    }
                }
            }
            val barShape = RoundedCornerShape(22.dp)
            val dockShape = RoundedCornerShape(24.dp)
            val textInk = glassContentColor(preview.isDark)
            val solidBarBg = if (preview.isAmoled) Color(0xFF141416) else scheme.surfaceContainerHigh

            // Mini player pill
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .then(
                        if (glassContext != null) {
                            Modifier.liquidGlass(glassContext, barShape, tint = glassBarTint(preview.isDark))
                        } else {
                            Modifier.clip(barShape).background(solidBarBg).border(1.dp, outline, barShape)
                        }
                    )
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(Modifier.size(30.dp).clip(RoundedCornerShape(8.dp)).background(primary))
                Column(Modifier.weight(1f)) {
                    Text("Midnight City", color = textInk, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("M83", color = textInk.copy(alpha = 0.65f), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Icon(Icons.Rounded.Pause, null, tint = textInk, modifier = Modifier.size(18.dp))
                Icon(Icons.Rounded.SkipNext, null, tint = textInk, modifier = Modifier.size(18.dp))
            }

            // Bottom dock + search circle
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .then(
                            if (glassContext != null) {
                                Modifier.liquidGlass(glassContext, dockShape, tint = glassBarTint(preview.isDark))
                            } else {
                                Modifier.clip(dockShape).background(solidBarBg).border(1.dp, outline, dockShape)
                            }
                        )
                        .padding(horizontal = 6.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val activePillBg = if (glassContext != null) glassIndicatorTint(preview.isDark) else primary.copy(alpha = 0.18f)
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(activePillBg)
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Home, null, tint = textInk, modifier = Modifier.size(17.dp))
                    }
                    Icon(Icons.Rounded.AutoAwesome, null, tint = textInk.copy(alpha = 0.65f), modifier = Modifier.size(17.dp))
                    Icon(Icons.Rounded.LibraryMusic, null, tint = textInk.copy(alpha = 0.65f), modifier = Modifier.size(17.dp))
                }

                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .then(
                            if (glassContext != null) {
                                Modifier.liquidGlass(glassContext, CircleShape, tint = glassBarTint(preview.isDark))
                            } else {
                                Modifier.clip(CircleShape).background(solidBarBg).border(1.dp, outline, CircleShape)
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Search, null, tint = textInk, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun ThemeRowSurface(index: Int, count: Int, onBackground: Color, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(groupShape(index, count)).background(onBackground.copy(alpha = .07f))) {
        content()
    }
}

private fun groupShape(index: Int, count: Int): RoundedCornerShape {
    val top = if (index == 0) 24.dp else 6.dp
    val bottom = if (index == count - 1) 24.dp else 6.dp
    return RoundedCornerShape(top, top, bottom, bottom)
}

/** One row of the grouped list: leading icon, title, then [content] underneath. */
@Composable
private fun ThemeGroupItem(index: Int, count: Int, icon: ImageVector, title: String, onBackground: Color,
    content: @Composable () -> Unit) {
    ThemeRowSurface(index, count, onBackground) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp)) {
            Icon(icon, null, tint = onBackground, modifier = Modifier.padding(top = 2.dp).size(24.dp))
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = onBackground, fontSize = 17.sp)
                content()
            }
        }
    }
}

@Composable
private fun ThemeSwitchItem(index: Int, count: Int, icon: ImageVector, title: String, summary: String,
    checked: Boolean, enabled: Boolean, accent: Color, onBackground: Color, onChange: (Boolean) -> Unit) {
    ThemeRowSurface(index, count, onBackground) {
        Row(
            Modifier.fillMaxWidth().toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
                .graphicsLayer { alpha = if (enabled) 1f else .45f }
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, null, tint = onBackground, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = onBackground, fontSize = 17.sp)
                Text(summary, style = MaterialTheme.typography.bodySmall, color = onBackground.copy(alpha = .6f))
            }
            Spacer(Modifier.width(12.dp))
            AuralisSwitch(
                checked = checked,
                enabled = enabled,
                onCheckedChange = null,
                accent = accent,
                foreground = onBackground
            )
        }
    }
}

/** Connected segmented button: the chosen one becomes a full pill, the rest keep tight joins. */
@Composable
private fun ConnectedToggle(label: String, selected: Boolean, index: Int, last: Int, accent: Color, onBackground: Color,
    modifier: Modifier = Modifier, onClick: () -> Unit) {
    val outer by animateDpAsState(if (selected) 24.dp else 20.dp, label = "toggle outer")
    val inner by animateDpAsState(if (selected) 24.dp else 6.dp, label = "toggle inner")
    val start = if (index == 0) outer else inner
    val end = if (index == last) outer else inner
    val shape = RoundedCornerShape(start, end, end, start)
    val fill by animateColorAsState(if (selected) accent else onBackground.copy(alpha = .08f), label = "toggle fill")
    Box(
        modifier.height(48.dp).frostInset(shape, fill, selected).tactileBounce()
            .clickable(remember { MutableInteractionSource() }, null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected && pageBackgroundGlass()?.frost != true) {
                if (isLightColor(accent)) Color(0xFF2A211C) else Color.White
            } else onBackground)
    }
}

/** Rounded-square palette tile with the three-tone circle and a check over the chosen one. */
@Composable
private fun PaletteTile(title: String, selected: Boolean, activeColor: Color, onBackground: Color,
    onClick: () -> Unit, content: @Composable () -> Unit) {
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.06f else 1.0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "paletteScale"
    )
    Box(
        modifier = Modifier
            .size(68.dp)
            .scale(scale)
            .frostInset(RoundedCornerShape(16.dp), onBackground.copy(alpha = if (selected) .14f else .05f), selected)
            .clickable(remember { MutableInteractionSource() }, null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        content()
        androidx.compose.animation.AnimatedVisibility(
            visible = selected,
            enter = fadeIn() + scaleIn(initialScale = .4f),
            exit = fadeOut() + scaleOut(targetScale = .4f)
        ) {
            Box(
                Modifier.size(24.dp).clip(CircleShape).background(activeColor),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Check, str(R.string.x_selected, title),
                    tint = if (isLightColor(activeColor)) Color(0xFF1B1D22) else Color.White, modifier = Modifier.size(14.dp))
            }
        }
    }
}

/**
 * Triple-Tone Palette Circle:
 * - Top half (180° sweep from 180° to 360°): Primary shade
 * - Bottom-left quadrant (90° sweep from 90° to 180°): Secondary shade
 * - Bottom-right quadrant (90° sweep from 0° to 90°): Tertiary shade
 */
@Composable
private fun TripleTonePaletteCircle(
    topColor: Color,
    bottomLeftColor: Color,
    bottomRightColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.clip(CircleShape)) {
        // Top half
        drawArc(
            color = topColor,
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = true
        )

        // Bottom-left quadrant
        drawArc(
            color = bottomLeftColor,
            startAngle = 90f,
            sweepAngle = 90f,
            useCenter = true
        )

        // Bottom-right quadrant
        drawArc(
            color = bottomRightColor,
            startAngle = 0f,
            sweepAngle = 90f,
            useCenter = true
        )
    }
}
