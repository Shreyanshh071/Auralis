package com.auralis.music.data.network

import com.auralis.music.domain.model.LyricsProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Spicy leads among equal timing only: another source's word sync beats line-synced Spicy. */
class SpicyTimingTierTest {
    private fun outranks(tier: Int, provider: LyricsProvider, bestTier: Int, bestProvider: LyricsProvider) =
        LyricsClient.outranks(tier, 100.0, bestTier, 100.0, provider = provider, bestProvider = bestProvider)

    @Test fun wordSyncFromAnotherSourceBeatsLineSyncedSpicy() {
        assertTrue(outranks(LyricsClient.TIER_WORD, LyricsProvider.UNISON, LyricsClient.TIER_LINE, LyricsProvider.SPICY_LYRICS))
        assertFalse(outranks(LyricsClient.TIER_LINE, LyricsProvider.SPICY_LYRICS, LyricsClient.TIER_WORD, LyricsProvider.BETTER_LYRICS))
    }

    @Test fun remixVersionsStaySeparateEvenWithNoDuration() {
        val studio = "Example Song"
        val remix = "Example Song (DJ One Remix)"
        val otherRemix = "Example Song (DJ Two Remix)"
        val lyrics = com.auralis.music.domain.model.LyricsData(
            syncType = com.auralis.music.domain.model.SyncType.LINE_SYNC,
            provider = LyricsProvider.SPICY_LYRICS,
            lines = listOf(com.auralis.music.domain.model.LyricLine(2000L, "Example"))
        )
        val engine = com.auralis.music.domain.lyrics.LyricsAlignmentEngine
        assertFalse(engine.isAcceptableMasterMatch(lyrics, 0L, studio, remix))
        assertFalse(engine.isAcceptableMasterMatch(lyrics, 0L, remix, studio))
        assertFalse(engine.isAcceptableMasterMatch(lyrics, 0L, remix, otherRemix))
        assertTrue(engine.isAcceptableMasterMatch(lyrics, 0L, remix, "Example Song - Remix by DJ One"))
    }

    @Test fun aLongGapDoesNotPromoteSpicyLineTimingOverWordTiming() {
        assertFalse(LyricsClient.outranks(
            LyricsClient.TIER_LINE, 100.0, LyricsClient.TIER_WORD, 100.0,
            provider = LyricsProvider.SPICY_LYRICS, bestProvider = LyricsProvider.BETTER_LYRICS,
            bestMaxGapMs = 30_000L
        ))
    }

    @Test fun spicyStillLeadsAtEqualTiming() {
        assertTrue(outranks(LyricsClient.TIER_LINE, LyricsProvider.SPICY_LYRICS, LyricsClient.TIER_LINE, LyricsProvider.LRCLIB))
        assertTrue(outranks(LyricsClient.TIER_WORD, LyricsProvider.SPICY_LYRICS, LyricsClient.TIER_WORD, LyricsProvider.UNISON))
        assertFalse(outranks(LyricsClient.TIER_WORD, LyricsProvider.UNISON, LyricsClient.TIER_WORD, LyricsProvider.SPICY_LYRICS))
    }
}
