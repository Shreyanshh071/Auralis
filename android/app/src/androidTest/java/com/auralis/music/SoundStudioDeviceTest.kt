package com.auralis.music

import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.auralis.music.studio.*
import com.auralis.music.studio.audio.*
import com.auralis.music.studio.mixer.*
import com.auralis.music.studio.stage.*
import com.auralis.music.ui.screens.SoundStudioScreen
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sin

@RunWith(AndroidJUnit4::class)
@UnstableApi
class SoundStudioDeviceTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun opensRoomAndMixerAndEditsChannels() {
        val studio = SoundStudio.get(compose.activity)
        val old = studio.bank.value.current
        try {
            compose.runOnUiThread {
                studio.update { StudioSettings() }
                compose.activity.setContent { MaterialTheme { SoundStudioScreen {} } }
            }
            compose.onNodeWithText("Edit room  →").performScrollTo().performClick()
            compose.onNodeWithText("+ Source").performScrollTo().performClick()
            compose.onAllNodesWithText("Vocal").onLast().performClick()
            compose.runOnIdle { assertEquals(7, studio.bank.value.current.room.objects.size) }
            compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
            compose.onNodeWithText("Open mixer  →").performScrollTo().performClick()
            compose.onNodeWithText("+ New channel").performScrollTo().performClick()
            compose.runOnIdle { assertEquals(2, studio.bank.value.current.mixer.buses.size) }
            compose.onAllNodesWithText("Input").onLast().performClick()
            compose.runOnIdle { assertTrue(studio.bank.value.current.mixer.buses.last().songIn) }
        } finally {
            compose.runOnUiThread { studio.update { old } }
        }
    }

    @Test fun effectsRespondAndSpeedPresetsApplyToPlayer() {
        val studio = SoundStudio.get(compose.activity)
        val old = studio.bank.value.current
        try {
            compose.runOnUiThread {
                studio.update { StudioSettings() }
                compose.activity.setContent { MaterialTheme { SoundStudioScreen {} } }
            }
            fun open(index: Int, title: String) {
                compose.onNode(hasScrollToIndexAction()).performScrollToIndex(index)
                compose.onNodeWithContentDescription(title).performClick()
            }
            fun select(label: String) = compose.onNodeWithText(label).performScrollTo().performClick()
            open(4, "Reverb")
            select("Plate")
            compose.runOnIdle { assertEquals("plate", studio.bank.value.current.reverb.presetId) }
            open(5, "8D rotation")
            select("Extreme")
            compose.runOnIdle { assertEquals(.5f, studio.bank.value.current.orbit.rotationSpeedHz, .001f) }
            open(6, "Loudness")
            select("Night mode")
            compose.onNodeWithContentDescription("Audio normalization").performScrollTo().performClick()
            select("Album")
            compose.runOnIdle { assertEquals(ReplayGainMode.Album, studio.bank.value.current.replay.mode) }
            open(7, "Spatial audio")
            select("Speakers")
            compose.runOnIdle { assertEquals(SpatialMode.Speakers, studio.bank.value.current.spatial.mode) }
            open(8, "Dolby Atmos & surround")
            compose.onNode(hasScrollToIndexAction()).performScrollToIndex(9)
            select("Nightcore")
            compose.runOnIdle {
                val player = com.auralis.music.data.service.AuralisAudioPlayer.getInstance(compose.activity)
                assertEquals(1.25f, player.exoPlayer.playbackParameters.speed, .001f)
                assertEquals(1.25f, player.exoPlayer.playbackParameters.pitch, .001f)
            }
            open(10, "Exponential volume")
            select("Steep")
            compose.runOnIdle { assertEquals(3.2f, studio.bank.value.current.curve.exponent, .001f) }
        } finally {
            compose.runOnUiThread { studio.update { old } }
        }
    }

    @Test fun pcmChainBypassesCleanlyAndRunsNativeAndKotlinEffects() {
        val fx = AudioFxService()
        val processor = StudioProcessor(fx)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertTrue(StageNative.loaded)
        assertTrue(StageNative.loadHrtf(context.assets.open("stage_hrtf.bin").use { it.readBytes() }))
        assertTrue(MixerNative.loaded)
        assertTrue(fx.mixer.effects.size >= 13)
        val input = ShortArray(4096) { if (it % 2 == 0) (12000 * sin(it * .05)).toInt().toShort() else 0 }
        fun run(): ShortArray {
            val pcm = ByteBuffer.allocateDirect(input.size * 2).order(ByteOrder.nativeOrder())
            pcm.asShortBuffer().put(input)
            processor.queueInput(pcm)
            assertFalse(pcm.hasRemaining())
            val output = processor.output.order(ByteOrder.nativeOrder()).asShortBuffer()
            assertEquals(input.size, output.remaining())
            return ShortArray(input.size).also { output.get(it) }
        }
        try {
            processor.configure(AudioProcessor.AudioFormat(48000, 2, C.ENCODING_PCM_16BIT))
            processor.flush()
            assertArrayEquals(input, run())
            fx.settings = StudioSettings(spatial = SpatialParams(mono = true))
            repeat(5) { run() }
            val mono = run()
            assertTrue((mono.indices step 2).all { mono[it] == mono[it + 1] })
            fx.settings = StudioSettings()
            fx.stage = StageSettings(enabled = true).toParams(false)
            repeat(5) { run() }
            assertFalse(input.contentEquals(run()))
            fx.stage = StageParams.Off
            processor.flush()
            val effect = fx.mixer.effects.first()
            val bus = MixBus(0, songIn = true, slots = listOf(MixSlot(1, effect.key, effect.defaults)))
            fx.mixer.apply(MixerState(enabled = true, buses = listOf(bus), master = MixBus(MixerNative.Master, mute = true)))
            repeat(12) { run() }
            // The 16-bit output has triangular dither even while the master is muted.
            assertTrue(run().all { it.toInt() in -1..1 })
            fx.mixer.apply(MixerState())
            fx.settings = StudioSettings(orbit = EightDParams(true), loudness = LoudnessParams(true))
            fx.reverb = fx.settings.effectiveReverb()
            repeat(4) { run() }
            assertFalse(input.contentEquals(run()))
            processor.reset()
            fx.settings = StudioSettings(spatial = SpatialParams(surround = true))
            val format = processor.configure(AudioProcessor.AudioFormat(48000, 6, C.ENCODING_PCM_16BIT))
            assertEquals(2, format.channelCount)
        } finally {
            processor.reset()
            fx.mixer.apply(MixerState())
        }
    }
}
