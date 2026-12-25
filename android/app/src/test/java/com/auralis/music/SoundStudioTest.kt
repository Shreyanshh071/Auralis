package com.auralis.music

import com.auralis.music.studio.*
import com.auralis.music.studio.audio.*
import com.auralis.music.studio.mixer.*
import com.auralis.music.studio.stage.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class SoundStudioTest {
    @Test fun namedPresetsRoundTripWithCustomRoomAndRouting() {
        val room = StageSettings(enabled = true, outputKinds = mapOf("phone" to false))
        val mix = MixerState(enabled = true, buses = listOf(MixBus(0, songIn = true, sends = mapOf(1 to .5f)), MixBus(1)))
        val current = StudioSettings(room = room, mixer = mix, tempo = Tempo(.85f, false))
        val bank = StudioBank(current, mapOf("Small stage" to current), mapOf("Two channels" to mix))
        assertEquals(bank, Json.decodeFromString<StudioBank>(Json.encodeToString(bank)))
        assertFalse(mix.canSend(1, 0))
        assertTrue(mix.canSend(1, MixerNative.Master))
        assertFalse(Output().speakerFor(room))
        assertFalse(room.copy(onSpeakers = StageSpeakers.Off).toParams(true).enabled)
    }

    @Test fun pitchAndRoomSendAreIndependent() {
        assertEquals(2f, Tempo(.85f, true, 12).pitch, 1e-5f)
        assertEquals(.85f, Tempo(.85f, false, 12).pitch, 1e-5f)
        val base = StudioSettings()
        assertFalse(base.effectiveReverb().enabled)
        val orbit = base.copy(orbit = EightDParams(true))
        assertTrue(orbit.effectiveReverb().enabled)
        assertFalse(orbit.copy(orbit = EightDParams(true, reverbLevel = 0f)).effectiveReverb().enabled)
        assertTrue(orbit.copy(orbit = EightDParams(true, reverbLevel = 1f)).effectiveReverb().mix > orbit.effectiveReverb().mix)
    }

    @Test fun replayGainHonorsTrackAlbumPeakAndClearsOnUntaggedMedia() {
        val tags = ReplayGainTags()
        tags.update(listOf("REPLAYGAIN_TRACK_GAIN" to "-6.02 dB", "replaygain_album_gain" to "-12.04 dB"))
        assertEquals(.5f, tags.linear(ReplayGainParams(preampDb = 0f), true), .001f)
        assertEquals(.25f, tags.linear(ReplayGainParams(ReplayGainMode.Album, 0f), true), .001f)
        tags.update(listOf("REPLAYGAIN_TRACK_GAIN" to "+8 dB", "REPLAYGAIN_TRACK_PEAK" to "2.0"))
        assertEquals(.5f, tags.linear(ReplayGainParams(), true), .001f)
        tags.update(emptyList())
        assertFalse(tags.present)
        assertEquals(1f, tags.linear(ReplayGainParams(), true), 0f)
    }

    @Test fun volumeCurveProcessesPcmAndDoesNotMoveTheReadPosition() {
        val pcm = ByteBuffer.allocateDirect(8).order(ByteOrder.nativeOrder())
        pcm.putShort(10000).putShort(-10000).flip()
        val settings = StudioSettings(curve = VolumeCurve(true, 2f, .8f), volume = .5f)
        StudioGain().process(pcm, settings, ReplayGainTags(), TrackLevel())
        assertEquals(0, pcm.position())
        assertEquals(2000, pcm.short.toInt())
        assertEquals(-2000, pcm.short.toInt())
    }
}
