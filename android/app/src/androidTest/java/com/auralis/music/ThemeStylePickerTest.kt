package com.auralis.music

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.auralis.music.data.datastore.AppSurfaceStyle
import com.auralis.music.domain.model.AppearanceSettings
import com.auralis.music.ui.i18n.AppLanguage
import com.auralis.music.ui.screens.ThemeAndColorsScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ThemeStylePickerTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun switchesStylesWithoutMovingThePlayerOrPicker() {
        val settings = mutableStateOf(AppearanceSettings(appTheme = "Dark Mode", liquidGlass = false))
        val saved = mutableListOf<AppSurfaceStyle>()
        compose.runOnUiThread {
            AppLanguage.init(compose.activity)
            AppLanguage.attach(compose.activity)
        }
        compose.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                ThemeAndColorsScreen(settings.value, { settings.value = it }, { style ->
                    saved.add(style)
                    settings.value = settings.value.copy(
                        liquidGlass = style != AppSurfaceStyle.SOLID,
                        frostGlass = style == AppSurfaceStyle.FROST,
                        lightGlass = style == AppSurfaceStyle.LIGHT,
                        frostedLiquidGlass = style == AppSurfaceStyle.FROSTED_LIQUID
                    )
                }, {})
            }
        }
        val player = compose.onNodeWithText("Midnight City")
        val playerBounds = player.fetchSemanticsNode().boundsInRoot
        val solid = compose.onNodeWithText(compose.activity.getString(R.string.solid))
        val tileBounds = solid.assertIsSelected().fetchSemanticsNode().boundsInRoot
        val choices = listOf(
            R.string.app_style_glass to AppSurfaceStyle.GLASS,
            R.string.app_style_glass_frosted to AppSurfaceStyle.FROSTED_LIQUID,
            R.string.app_style_frost to AppSurfaceStyle.FROST,
            R.string.app_style_light_glass to AppSurfaceStyle.LIGHT,
            R.string.solid to AppSurfaceStyle.SOLID
        )
        for ((label, style) in choices) {
            val tile = compose.onNode(hasText(compose.activity.getString(label)) and isSelectable())
            tile.performClick().assertIsSelected()
            compose.mainClock.advanceTimeBy(300)
            compose.runOnIdle { assertEquals(style, saved.last()) }
            assertEquals(playerBounds, player.fetchSemanticsNode().boundsInRoot)
            assertEquals(tileBounds, solid.fetchSemanticsNode().boundsInRoot)
        }
        assertEquals(choices.map { it.second }, saved)

        compose.mainClock.autoAdvance = false
        for ((label, _) in choices.take(3)) {
            val tile = compose.onNode(hasText(compose.activity.getString(label)) and isSelectable())
            tile.performClick()
            compose.mainClock.advanceTimeBy(48)
            tile.assertIsSelected()
        }
        compose.mainClock.advanceTimeBy(300)
        compose.mainClock.autoAdvance = true
        compose.runOnIdle {
            assertEquals(choices.map { it.second } + AppSurfaceStyle.FROST, saved)
        }
    }
}
