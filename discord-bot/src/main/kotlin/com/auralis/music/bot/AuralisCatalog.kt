package com.auralis.music.bot

import com.auralis.music.data.network.InnerTubeClient
import com.auralis.music.data.network.LyricsClient
import com.auralis.music.data.network.UserSearchRequest
import com.auralis.music.data.network.YouTubePlaylistImporter
import com.auralis.music.desktop.playback.DesktopJioSaavnAudio
import com.auralis.music.desktop.playback.DesktopPlaybackMatch
import com.auralis.music.desktop.playback.DesktopStreamResolver
import com.auralis.music.desktop.playback.LocalStreamRelay
import com.auralis.music.domain.model.LyricsData
import com.auralis.music.domain.model.Track
import com.auralis.music.util.Log
import okhttp3.HttpUrl
import java.io.IOException

/** A playlist or album in a link, and the song the link pointed at, if any. */
data class PlaylistLink(val id: String, val startVideoId: String?)

/** What a request came to: one song, or a playlist's songs. */
data class Selection(
    val tracks: List<Track>,
    val playlistTitle: String? = null,
    val shuffled: Boolean = false,
    val originalLink: String? = null,
    val skipped: Int = 0
)

data class PlaybackStream(val url: String, val source: String)

/** The link's playlist can't be read: private, deleted, or not a playlist at all. */
class PlaylistUnavailableException : Exception()

/** What the bot asks of Auralis: the same search, stream lookup, radio and lyrics the apps use. */
class AuralisCatalog internal constructor(
    private val innerTube: InnerTubeClient,
    private val musicLinks: MusicLinkClient?
) {
    constructor(musicLinkApiKey: String? = null) : this(
        InnerTubeClient(), musicLinkApiKey?.takeIf(String::isNotBlank)?.let { MusicLinkClient(it) }
    )

    private val lyricsClient by lazy { LyricsClient() }
    private val playlists by lazy { YouTubePlaylistImporter() }

    /**
     * YouTube Music's Songs results, as the apps search, or null when it couldn't be reached.
     * Without the filter its top results can be music videos. A song only out as a video still plays.
     */
    suspend fun search(query: String): List<Track>? {
        val songs = UserSearchRequest.run { innerTube.search(query, InnerTubeClient.FILTER_SONGS) }
        if (songs.requestFailed) return null
        if (songs.songs.isNotEmpty()) return songs.songs.preferSongs()
        val general = UserSearchRequest.run { innerTube.search(query) }
        return general.songs.preferSongs().takeUnless { general.requestFailed }
    }

    private fun List<Track>.preferSongs(): List<Track> = filterNot { it.isMusicVideo }.ifEmpty { this }

    suspend fun randomMix(): Selection? {
        val (_, sections) = innerTube.getHome()
        val songs = sections.flatMap { it.items }
            .filterNot { it.isMusicVideo }
            .distinctBy { it.id }
            .shuffled()
            .take(10)
        return songs.takeIf { it.isNotEmpty() }?.let { Selection(it, playlistTitle = "Random mix") }
    }

    /**
     * What `auplay` text means: a playlist link, a song link, or a search. Null when a search found
     * nothing; throws when YouTube Music is unreachable or a playlist link can't be read.
     */
    suspend fun select(text: String): Selection? {
        val target = withoutShuffle(text).trim().removeSurrounding("<", ">")
        MusicLinks.external(target)?.let { return selectExternal(it, asksToShuffle(text)) }
        val link = playlistLink(target)
        if (link != null) {
            playlist(link, shuffled = asksToShuffle(text))?.let { return it }
            return fromLink(target)?.let { Selection(listOf(it)) } ?: throw PlaylistUnavailableException()
        }
        fromLink(target)?.let { return Selection(listOf(it)) }
        if (MusicLinks.isYouTubeLink(target)) throw IOException("YouTube Music couldn't load the linked track")
        if (target.startsWith("https://", true) || target.startsWith("http://", true) || target.startsWith("spotify:", true)) {
            throw MusicLinkException("Couldn't open that music link. Try a public track or album link, or search by song and artist.")
        }
        val songs = search(target) ?: throw IOException("YouTube Music couldn't be reached")
        return songs.firstOrNull()?.let { Selection(listOf(it)) }
    }

    private suspend fun selectExternal(link: HttpUrl, shuffle: Boolean): Selection {
        if (MusicLinks.isPlaylist(link)) {
            throw MusicLinkException("This playlist can't be imported. Try a track or album link, or a YouTube Music playlist.")
        }
        val lookup = musicLinks ?: throw MusicLinkException("Music-app links need a MusicLink API key on this bot. You can still search by song and artist.")
        val match = lookup.resolve(link) ?: throw MusicLinkException("Couldn't identify the music in that link. Try the full track link or search by song and artist.")
        val original = link.toString()
        if (match.type == "album") {
            val album = match.youtubeLinks.firstNotNullOfOrNull(MusicLinks::youtubeAlbumId)
                ?.let { playlist(PlaylistLink(it, null), shuffle) }
                ?: throw MusicLinkException("Couldn't find a matching album I can queue.")
            return album.copy(originalLink = original, skipped = (match.trackCount - album.tracks.size).coerceAtLeast(0))
        }
        val recording = match.recording()?.takeIf { match.type == "track" }
            ?: throw MusicLinkException("This link doesn't identify a song or album I can queue.")
        val ids = match.youtubeLinks.mapNotNull(MusicLinks::youtubeVideoId).distinct()
        val linked = if (ids.isEmpty()) null else matchRecording(recording, innerTube.getQueue(ids))
        val track = linked ?: run {
            val results = search("${recording.title} ${recording.artist}")
                ?: throw MusicLinkException("Couldn't reach YouTube Music to check this recording. Try again in a moment.")
            matchRecording(recording, results)
        }
            ?: throw MusicLinkException("Couldn't find a reliable match for this recording. Try another share link.")
        return Selection(listOf(track), originalLink = original)
    }

    /** The song behind a YouTube or YouTube Music link, or null when [text] isn't one. */
    suspend fun fromLink(text: String): Track? {
        val id = VIDEO_LINK.find(text)?.groupValues?.get(1) ?: return null
        return innerTube.getQueue(listOf(id)).firstOrNull()
    }

    /** A playlist's songs from its linked song onwards, wrapping round, or all of them [shuffled]. */
    suspend fun playlist(link: PlaylistLink, shuffled: Boolean = false): Selection? {
        val playlist = playlists.importPlaylistById(link.id) ?: return null
        val start = playlist.tracks.indexOfFirst { it.id == link.startVideoId }.coerceAtLeast(0)
        val ordered = if (shuffled) playlist.tracks.shuffled() else playlist.tracks.drop(start) + playlist.tracks.take(start)
        return Selection(ordered, playlist.title, shuffled)
    }

    /** The top YouTube Music playlist for [name]; null when nothing readable matches. */
    suspend fun findPlaylist(name: String): Selection? {
        val results = UserSearchRequest.run { innerTube.search(name, InnerTubeClient.FILTER_PLAYLISTS) }
        if (results.requestFailed) throw IOException("YouTube Music couldn't be reached")
        return results.playlists.firstOrNull()?.let { playlist(PlaylistLink(it.id, null)) }
    }

    suspend fun radio(seed: Track): List<Track> = innerTube.getRadioTracks(seed.id, seed.artist, seed.title).preferSongs()

    suspend fun lyrics(track: Track): LyricsData? = lyricsClient.getLyrics(
        title = track.title, artist = track.artist, durationSec = track.duration.takeIf { it > 0 }, videoId = track.id)

    /**
     * A loopback URL for the song's audio, trying another upload of the recording when this one
     * can't be played. The relay is what keeps YouTube serving a whole song, as it does for libVLC.
     */
    suspend fun stream(track: Track, failedSource: String? = null): PlaybackStream? {
        // A successful probe doesn't guarantee that later byte ranges will play.
        if (failedSource != null) {
            DesktopStreamResolver.invalidate(track.id)
            if (failedSource == "YouTube") {
                jioSaavn(track)?.let { return PlaybackStream(LocalStreamRelay.register(it), "JioSaavn") }
            }
        }
        val direct = DesktopStreamResolver.resolveResult(track.id)
        val (id, url) = direct.url?.let { track.id to it }
            // Another upload only helps a restricted or missing video, not a refused network.
            ?: (if (direct is com.auralis.music.desktop.playback.ResolutionResult.Failed && direct.failure.category.alternateMayHelp)
                DesktopPlaybackMatch.alternative(track, track.id) { DesktopStreamResolver.resolve(it) } else null)
            // YouTube refusing this IP ("confirm you're not a bot") blocks every upload alike;
            // the same recording from JioSaavn still plays, as the desktop app falls back.
            ?: return (if (failedSource == null) jioSaavn(track) else null)?.let { PlaybackStream(LocalStreamRelay.register(it), "JioSaavn") }
                ?: combinedStream(track, direct)?.let { PlaybackStream(LocalStreamRelay.register(it), "YouTube") }
        val relay = LocalStreamRelay.register(url, refresh = { DesktopStreamResolver.refreshBlocking(id, it.failedUrl, it.failure) })
        return PlaybackStream(relay, "YouTube")
    }

    /**
     * Some uploads (kids' songs like "Jinga Lala Hu") come only as a 360p video with AAC sound.
     * Lavaplayer plays that sound track, so it beats skipping the song.
     */
    private suspend fun combinedStream(track: Track, direct: com.auralis.music.desktop.playback.ResolutionResult): String? {
        val failure = (direct as? com.auralis.music.desktop.playback.ResolutionResult.Failed)?.failure ?: return null
        if (failure.detail != NO_AUDIO_STREAMS) return null
        return DesktopStreamResolver.resolveMuxedAudio(track.id)?.also { Log.i(TAG, "Playing ${track.id} from its combined stream") }
    }

    private suspend fun jioSaavn(track: Track): String? = try {
        // Playlist imports give every song the playlist's name as its album. The real album lets
        // the matcher accept the album cut when only YouTube credits the feature (Flashing Lights).
        val album = runCatching { innerTube.getQueue(listOf(track.id)).firstOrNull()?.album }
            .getOrNull()?.takeIf(String::isNotBlank)
        DesktopJioSaavnAudio.find320(album?.let { track.copy(album = it) } ?: track)
            ?.also { Log.i(TAG, "Playing ${track.id} from JioSaavn") }
    } catch (error: kotlinx.coroutines.CancellationException) {
        throw error
    } catch (error: Exception) {
        Log.w(TAG, "JioSaavn lookup failed for ${track.id}: ${error.javaClass.simpleName}")
        null
    }

    companion object {
        private const val TAG = "AuralisCatalog"
        private const val NO_AUDIO_STREAMS = "no audio streams"
        private val VIDEO_LINK = Regex("""(?:youtube\.com/(?:watch\?(?:.*&)?v=|shorts/|embed/)|youtu\.be/)([A-Za-z0-9_-]{11})""")
        private val YOUTUBE_LINK = Regex("""(?:https?://)?(?:[\w-]+\.)?(?:youtube\.com|youtu\.be)/\S+""", RegexOption.IGNORE_CASE)

        /** `shuffle <anything>`. The word alone isn't a request, so a song called Shuffle still plays. */
        fun asksToShuffle(text: String): Boolean = text.trimStart().startsWith("shuffle ", ignoreCase = true)

        /** The request itself: a single song after `shuffle` plays like any other. */
        fun withoutShuffle(text: String): String =
            if (asksToShuffle(text)) text.trimStart().drop("shuffle".length).trim() else text

        /**
         * The playlist in a YouTube link, or null. Only a real link is handed to the importer,
         * which reads any text starting with PL, FL or LM as an ID ("FLOWERS" would be a playlist).
         * Mixes (RD...) are generated per listener, so those links stay plain song links; curated
         * YouTube Music lists (RDCLAK...) are real playlists.
         */
        fun playlistLink(text: String): PlaylistLink? {
            val url = YOUTUBE_LINK.find(text)?.value ?: return null
            val id = YouTubePlaylistImporter.extractPlaylistId(url) ?: return null
            if (id.startsWith("RD") && !id.startsWith("RDCLAK")) return null
            return PlaylistLink(id, VIDEO_LINK.find(url)?.groupValues?.get(1))
        }
    }
}
