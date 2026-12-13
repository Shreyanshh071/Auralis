package com.auralis.music

import androidx.compose.animation.core.TargetBasedAnimation
import androidx.compose.animation.core.VectorConverter
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.auralis.music.data.datastore.AppSurfaceStyle
import com.auralis.music.data.datastore.AppearanceSettingsDataStore
import com.auralis.music.data.datastore.appSurfaceStyle
import com.auralis.music.domain.model.MotionPreferences
import com.auralis.music.domain.model.MotionStyle
import com.auralis.music.ui.theme.InterfaceMotion
import org.junit.Assert.*
import org.junit.Test

class InterfaceMotionTest {
    @Test fun motionIsIndependentOfAllFourSurfaces() {
        for (surface in AppSurfaceStyle.entries) {
            val preferences = mutablePreferencesOf(
                AppearanceSettingsDataStore.LIQUID_GLASS to (surface != AppSurfaceStyle.SOLID),
                AppearanceSettingsDataStore.FROST_GLASS to (surface == AppSurfaceStyle.FROST),
                AppearanceSettingsDataStore.LIGHT_GLASS to (surface == AppSurfaceStyle.LIGHT),
                stringPreferencesKey("motion_style") to "EXPRESSIVE",
                floatPreferencesKey("motion_speed") to 1.5f
            )
            val settings = AppearanceSettingsDataStore.fromPreferences(preferences)
            assertEquals(surface, settings.appSurfaceStyle)
            assertEquals(MotionPreferences(MotionStyle.EXPRESSIVE, 1.5f), settings.motion)
        }
    }

    @Test fun unknownStyleAndInvalidSpeedFallBackToDefaults() {
        val preferences = mutablePreferencesOf(
            stringPreferencesKey("motion_style") to "unknown",
            floatPreferencesKey("motion_speed") to Float.NaN
        )
        assertEquals(MotionPreferences(), AppearanceSettingsDataStore.fromPreferences(preferences).motion)
    }

    @Test fun eachStyleSpeedsUpWithoutOvershootingBoundedProgress() {
        for (style in MotionStyle.entries) {
            var previous = Long.MAX_VALUE
            for (speed in listOf(.5f, 1f, 1.5f, 2f)) {
                val motion = InterfaceMotion(MotionPreferences(style, speed))
                val animation = TargetBasedAnimation(motion.progress, Float.VectorConverter, 0f, 1f)
                assertTrue(animation.durationNanos in 1 until previous)
                previous = animation.durationNanos
                for (ns in 0L..previous step 8_333_333L) {
                    assertTrue(animation.getValueFromNanos(ns) in 0f..1f)
                }
                assertEquals(1f, animation.getValueFromNanos(previous), 0f)
            }
        }
    }

    @Test fun reducedMotionDisablesTravelTouchAndBlur() {
        val motion = InterfaceMotion(MotionPreferences(reduced = true))
        assertFalse(motion.touchEnabled)
        assertFalse(motion.blurEnabled)
        for (spec in listOf(motion.fade, motion.sheet, motion.progress, motion.control(), motion.travel<Float>())) {
            assertEquals(0L, TargetBasedAnimation(spec, Float.VectorConverter, 0f, 1f).durationNanos)
        }
    }
}
