package com.auralis.music.data.network

/** Resolves the bundled publishable credential for this application. */
object SpicyLyricsAccess {
    private val nativeKey = Regex("sl_pk_[A-Za-z0-9_-]+")
    private val bundledKey: String get() = com.auralis.music.BuildConfig.SPICY_LYRICS_PUBLISHABLE_KEY
    fun resolve(bundled: String = bundledKey): String =
        bundled.trim().takeIf(nativeKey::matches).orEmpty()
}
