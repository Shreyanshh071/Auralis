package com.auralis.music.windows.settings

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class UpdateReleaseNotesTest {
    @Test fun introductionAndTopicsKeepTheirOwnContent() {
        val sections = releaseSections("""
            Auralis for desktop

            ## What's new
            ### Tray player
            - Play or pause
            - Skip a song

            **Playback**
            * Improved **buffering**
        """.trimIndent())
        assertEquals(listOf(
            ReleaseSection(null, listOf("Auralis for desktop")),
            ReleaseSection("Tray player", listOf("- Play or pause", "- Skip a song")),
            ReleaseSection("Playback", listOf("* Improved **buffering**"))
        ), sections)
    }

    @Test fun plainNotesStayVisibleWithoutAHeading() {
        assertEquals(listOf(ReleaseSection(null, listOf("Small fixes", "+ Faster startup"))),
            releaseSections("Small fixes\n\n+ Faster startup"))
        assertTrue(releaseSections(" \n ").isEmpty())
    }
}
