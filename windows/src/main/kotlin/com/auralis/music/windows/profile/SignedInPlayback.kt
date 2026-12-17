package com.auralis.music.windows.profile

import com.auralis.music.desktop.playback.DesktopSignedInStream
import java.io.File

/**
 * Use the library account for sign-in requirements and optional Premium audio.
 * Ordinary public stream resolution does not need a browser.
 */
internal fun installSignedInPlayback(cacheDir: File) {
    com.zemer.cipher.ZemerCipher.initialize(cacheDir) { YouTubeBrowserSignIn.chromiumExe }
    com.auralis.music.desktop.playback.DesktopStreamResolver.preferPremium = {
        com.auralis.music.windows.settings.DesktopPreferences.store.changes.value.optBoolean("youtubePremiumAudio", false)
    }
    DesktopSignedInStream.account = { YouTubeMusicClient().signedInAccount() }
}
