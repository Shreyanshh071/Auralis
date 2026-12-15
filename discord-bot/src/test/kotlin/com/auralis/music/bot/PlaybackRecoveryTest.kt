package com.auralis.music.bot

import com.sedmelluq.discord.lavaplayer.track.AudioTrackEndReason.*
import kotlin.test.Test
import kotlin.test.assertEquals

class PlaybackRecoveryTest {
    @Test fun partialPlaybackIsRetriedOnlyOnce() {
        assertEquals(PlaybackAction.RETRY, playbackAction(FINISHED, broken = true, retry = false))
        assertEquals(PlaybackAction.FAIL, playbackAction(FINISHED, broken = true, retry = true))
        assertEquals(PlaybackAction.ADVANCE, playbackAction(FINISHED, broken = false, retry = true))
    }

    @Test fun decoderFailureDoesNotRequireAnExceptionCallback() {
        assertEquals(PlaybackAction.RETRY, playbackAction(LOAD_FAILED, broken = false, retry = false))
        assertEquals(PlaybackAction.FAIL, playbackAction(LOAD_FAILED, broken = false, retry = true))
    }

    @Test fun manualChangesCancelRecovery() {
        for (reason in listOf(STOPPED, REPLACED, CLEANUP)) {
            assertEquals(PlaybackAction.IGNORE, playbackAction(reason, broken = true, retry = false))
        }
    }
}
