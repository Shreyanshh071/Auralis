package com.auralis.music.service

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.AudioAttributes
import androidx.media3.common.DeviceInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Metadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup

/** Keeps engine callbacks intact while the service supplies the public queue timeline. */
@OptIn(UnstableApi::class)
@Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
internal class SessionPlayerListener(
    private val delegate: Player.Listener,
    private val engineTimeline: () -> Timeline?
) : Player.Listener {
    override fun onTimelineChanged(timeline: Timeline, reason: Int) {
        engineTimeline()?.let { delegate.onTimelineChanged(it, reason) }
    }

    override fun onEvents(player: Player, events: Player.Events) = delegate.onEvents(player, events)
    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = delegate.onMediaItemTransition(mediaItem, reason)
    override fun onTracksChanged(value: Tracks) = delegate.onTracksChanged(value)
    override fun onMediaMetadataChanged(value: MediaMetadata) = delegate.onMediaMetadataChanged(value)
    override fun onPlaylistMetadataChanged(value: MediaMetadata) = delegate.onPlaylistMetadataChanged(value)
    override fun onIsLoadingChanged(value: Boolean) = delegate.onIsLoadingChanged(value)
    override fun onLoadingChanged(value: Boolean) = delegate.onLoadingChanged(value)
    override fun onAvailableCommandsChanged(value: Player.Commands) = delegate.onAvailableCommandsChanged(value)
    override fun onTrackSelectionParametersChanged(value: TrackSelectionParameters) = delegate.onTrackSelectionParametersChanged(value)
    override fun onPlayerStateChanged(playWhenReady: Boolean, playbackState: Int) = delegate.onPlayerStateChanged(playWhenReady, playbackState)
    override fun onPlaybackStateChanged(value: Int) = delegate.onPlaybackStateChanged(value)
    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = delegate.onPlayWhenReadyChanged(playWhenReady, reason)
    override fun onPlaybackSuppressionReasonChanged(value: Int) = delegate.onPlaybackSuppressionReasonChanged(value)
    override fun onIsPlayingChanged(value: Boolean) = delegate.onIsPlayingChanged(value)
    override fun onRepeatModeChanged(value: Int) = delegate.onRepeatModeChanged(value)
    override fun onShuffleModeEnabledChanged(value: Boolean) = delegate.onShuffleModeEnabledChanged(value)
    override fun onPlayerError(error: PlaybackException) = delegate.onPlayerError(error)
    override fun onPlayerErrorChanged(error: PlaybackException?) = delegate.onPlayerErrorChanged(error)
    override fun onPositionDiscontinuity(reason: Int) = delegate.onPositionDiscontinuity(reason)
    override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) = delegate.onPositionDiscontinuity(oldPosition, newPosition, reason)
    override fun onPlaybackParametersChanged(value: PlaybackParameters) = delegate.onPlaybackParametersChanged(value)
    override fun onSeekBackIncrementChanged(value: Long) = delegate.onSeekBackIncrementChanged(value)
    override fun onSeekForwardIncrementChanged(value: Long) = delegate.onSeekForwardIncrementChanged(value)
    override fun onMaxSeekToPreviousPositionChanged(value: Long) = delegate.onMaxSeekToPreviousPositionChanged(value)
    override fun onAudioSessionIdChanged(value: Int) = delegate.onAudioSessionIdChanged(value)
    override fun onAudioAttributesChanged(value: AudioAttributes) = delegate.onAudioAttributesChanged(value)
    override fun onVolumeChanged(value: Float) = delegate.onVolumeChanged(value)
    override fun onSkipSilenceEnabledChanged(value: Boolean) = delegate.onSkipSilenceEnabledChanged(value)
    override fun onDeviceInfoChanged(value: DeviceInfo) = delegate.onDeviceInfoChanged(value)
    override fun onDeviceVolumeChanged(volume: Int, muted: Boolean) = delegate.onDeviceVolumeChanged(volume, muted)
    override fun onVideoSizeChanged(value: VideoSize) = delegate.onVideoSizeChanged(value)
    override fun onSurfaceSizeChanged(width: Int, height: Int) = delegate.onSurfaceSizeChanged(width, height)
    override fun onRenderedFirstFrame() = delegate.onRenderedFirstFrame()
    override fun onCues(value: List<Cue>) = delegate.onCues(value)
    override fun onCues(value: CueGroup) = delegate.onCues(value)
    override fun onMetadata(value: Metadata) = delegate.onMetadata(value)
}
