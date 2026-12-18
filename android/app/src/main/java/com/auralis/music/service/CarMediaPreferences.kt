package com.auralis.music.service

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal object CarMediaPreferences {
    data class Buttons(val shuffle: Boolean = true, val radio: Boolean = true, val lyrics: Boolean = true, val favorite: Boolean = true, val repeat: Boolean = true)
    private val mutable = MutableStateFlow(Buttons())
    val buttons = mutable.asStateFlow()

    fun load(context: Context) {
        val prefs = context.getSharedPreferences("auralis_car_media", Context.MODE_PRIVATE)
        mutable.value = Buttons(prefs.getBoolean("shuffle", true), prefs.getBoolean("radio", true), prefs.getBoolean("lyrics", true), prefs.getBoolean("favorite", true), prefs.getBoolean("repeat", true))
    }

    fun save(context: Context, value: Buttons) {
        context.getSharedPreferences("auralis_car_media", Context.MODE_PRIVATE).edit()
            .putBoolean("shuffle", value.shuffle).putBoolean("radio", value.radio)
            .putBoolean("lyrics", value.lyrics).putBoolean("favorite", value.favorite).putBoolean("repeat", value.repeat).apply()
        mutable.value = value
    }
}
