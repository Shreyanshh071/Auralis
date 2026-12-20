package com.auralis.music.service

import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.room.withTransaction
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaConstants
import com.auralis.music.data.download.AuralisDownloadManager
import com.auralis.music.data.local.AuralisDatabase
import com.auralis.music.data.local.mapper.toDomain
import com.auralis.music.data.network.InnerTubeClient
import com.auralis.music.data.network.SearchSuggestionsClient
import com.auralis.music.data.repository.CatalogSearchRepository
import com.auralis.music.data.repository.RoomSearchHistoryStore
import com.auralis.music.data.repository.SearchRepositoryImpl
import com.auralis.music.domain.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeoutOrNull

@OptIn(UnstableApi::class)
internal class SurfaceLibrary(context: Context) {
    private val app = context.applicationContext
    private val db = AuralisDatabase.getInstance(app)
    private val catalog by lazy { InnerTubeClient() }
    private val search by lazy {
        CatalogSearchRepository(SearchRepositoryImpl(
            catalog, SearchSuggestionsClient(), RoomSearchHistoryStore(db.searchHistoryDao())
        ))
    }

    suspend fun tracks(section: String): List<Track> = when (section) {
        QUICK_PICKS -> quickPicks()
        TOP_PLAYED -> db.playCountDao().getTopPlayedTracksFlow().first().map { it.track.toDomain() }
        DOWNLOADS -> {
            try {
                withTimeoutOrNull(2_000) { AuralisDownloadManager.awaitInitialized(app) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // A failed download index must not prevent online search.
            }
            AuralisDownloadManager.downloadedTracks.value
        }
        FAVORITES -> db.trackDao().getFavoriteTracksFlow().first().map { it.toDomain() }
        RECENT -> db.historyDao().getHistoryWithTracks().map { it.track.toDomain() }.distinctBy { it.id }.take(100)
        else -> when {
            section.startsWith(RECENT_SEARCH_PREFIX) -> carSearch(Uri.decode(section.removePrefix(RECENT_SEARCH_PREFIX)))
            section.startsWith(PLAYLIST_PREFIX) -> db.playlistDao().getOrderedTracksForPlaylist(section.removePrefix(PLAYLIST_PREFIX)).map { it.toDomain() }
            section.startsWith(ARTIST_PREFIX) -> libraryTracks().filter { it.artist.equals(Uri.decode(section.removePrefix(ARTIST_PREFIX)), true) }
            section.startsWith(ALBUM_PREFIX) -> libraryTracks().filter { albumKey(it) == Uri.decode(section.removePrefix(ALBUM_PREFIX)) }
            else -> emptyList()
        }
    }

    private suspend fun libraryTracks() = db.trackDao().getAllTracks().map { it.toDomain() }
    private fun albumKey(track: Track) = track.album.orEmpty() + "\u0000" + track.artist
    data class Collection(val id: String, val name: String, val artwork: String?)

    suspend fun collections(artists: Boolean): List<Collection> = libraryTracks()
        .filter { if (artists) it.artist.isNotBlank() else !it.album.isNullOrBlank() }
        .groupBy { if (artists) it.artist else albumKey(it) }
        .map { (key, tracks) ->
            val track = tracks.first()
            Collection((if (artists) ARTIST_PREFIX else ALBUM_PREFIX) + Uri.encode(key),
                if (artists) track.artist else track.album.orEmpty(), track.thumbnail)
        }.sortedBy { it.name.lowercase() }

    suspend fun radio(seed: Track): List<Track> {
        val matched = com.auralis.music.data.network.AudioStreamResolver.getMatchedVideoId(seed.id) ?: seed.id
        return (listOf(seed) + catalog.getRadioTracks(matched, seed.artist, seed.title)).distinctBy { it.id }
    }

    suspend fun quickPicks(): List<Track> {
        val recent = tracks(RECENT)
        val top = tracks(TOP_PLAYED)
        val seeds = com.auralis.music.domain.recommendations.SimilarSeedPlanner.rankArtistSeeds(recent, top)
        if (seeds.isEmpty()) return com.auralis.music.domain.recommendations.NewUserSeedProvider.fetchSeedQuickPicks(search)
        val picks = kotlinx.coroutines.coroutineScope {
            seeds.map { artist -> async { withTimeoutOrNull(2500) { search.searchSongs("$artist songs") }.orEmpty().take(7) } }.map { it.await() }
        }
        return (picks.flatten() + recent + top).distinctBy { it.id }.take(28)
    }

    suspend fun voiceSearch(query: String, extras: Bundle?): List<Track> {
        val playlist = extras?.getString(android.provider.MediaStore.EXTRA_MEDIA_PLAYLIST)
        val album = extras?.getString(android.provider.MediaStore.EXTRA_MEDIA_ALBUM)
        val artist = extras?.getString(android.provider.MediaStore.EXTRA_MEDIA_ARTIST)
        if (!playlist.isNullOrBlank()) playlists().firstOrNull { it.title.equals(playlist, true) }?.let { return tracks(PLAYLIST_PREFIX + it.id) }
        if (!album.isNullOrBlank()) libraryTracks().filter { it.album.equals(album, true) && (artist.isNullOrBlank() || it.artist.equals(artist, true)) }.takeIf { it.isNotEmpty() }?.let { return it }
        if (!artist.isNullOrBlank() && extras?.getString(android.provider.MediaStore.EXTRA_MEDIA_TITLE).isNullOrBlank()) {
            libraryTracks().filter { it.artist.equals(artist, true) }.takeIf { it.isNotEmpty() }?.let { return it }
        }
        val remote = withTimeoutOrNull(6500) {
            when {
                !playlist.isNullOrBlank() -> search.searchPlaylists(playlist).firstOrNull()?.let { search.getAlbumTracks(it) }
                !album.isNullOrBlank() -> search.searchAlbums(listOfNotNull(album, artist).joinToString(" "))
                    .firstOrNull()?.let { search.getAlbumTracks(it) }
                !artist.isNullOrBlank() && extras?.getString(android.provider.MediaStore.EXTRA_MEDIA_TITLE).isNullOrBlank() ->
                    search.searchArtists(artist).firstOrNull()?.let { search.getArtistPage(it)?.topSongs }
                else -> null
            }
        }
        return remote?.takeIf { it.isNotEmpty() } ?: carSearch(query)
    }

    suspend fun recentSearches() = search.getRecentSearchQueries().first().take(20)
    suspend fun recordSearch(query: String) { if (query.isNotBlank()) search.recordSearchQuery(query.trim()) }

    suspend fun quickAdd(id: String, track: Track): Boolean = db.withTransaction {
        if (playlists().none { it.id == id }) return@withTransaction false
        com.auralis.music.data.repository.LibraryRepositoryImpl(
            db.trackDao(), db.playlistDao(), db.libraryDao()
        ).addTrackToPlaylist(id, track)
    }

    fun observePlaylists() = db.playlistDao().getAllPlaylistsFlow()
    suspend fun playlists() = observePlaylists().first()

    fun observeTracks(section: String) = when {
        section == RECENT -> db.historyDao().getHistoryWithTracksFlow()
            .map { rows -> rows.distinctBy { it.track.id }.map { it.track.toDomain() } }
        section.startsWith(PLAYLIST_PREFIX) -> db.playlistDao()
            .getOrderedTracksForPlaylistFlow(section.removePrefix(PLAYLIST_PREFIX))
            .map { rows -> rows.map { it.toDomain() } }
        else -> flow { emit(tracks(section)) }
    }
    suspend fun find(query: String): List<Track> = if (query.isBlank()) emptyList() else search.searchSongs(query.trim())
    suspend fun carSearch(query: String): List<Track> {
        if (query.isBlank()) return tracks(RECENT).ifEmpty { tracks(DOWNLOADS) }
        val local = matchingDownloads(tracks(DOWNLOADS), query)
        val online = try {
            withTimeoutOrNull(6_000) { find(query) }.orEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
        return (local + online).distinctBy { it.id }
    }

    suspend fun track(id: String): Track? = AuralisDownloadManager.downloadedTracks.value.firstOrNull { it.id == id } ?: db.trackDao().getTrackById(id)?.toDomain()

    companion object {
        const val RECENT_SEARCHES = "auralis_recent_searches"
        const val RECENT_SEARCH_PREFIX = "auralis_recent_search:"
        const val PIN_PREFIX = "auralis_pin:"
        const val QUICK_PICKS = "auralis_quick_picks"
        const val ARTISTS = "auralis_artists"
        const val ALBUMS = "auralis_albums"
        const val ARTIST_PREFIX = "auralis_artist:"
        const val ALBUM_PREFIX = "auralis_album:"
        const val SHUFFLE_PREFIX = "auralis_shuffle:"
        const val ROOT = "auralis_root"
        const val TOP_PLAYED = "auralis_top_played"
        const val LIBRARY = "auralis_library"
        const val DOWNLOADS = "auralis_downloads"
        const val FAVORITES = "auralis_favorites"
        const val RECENT = "auralis_recent"
        const val PLAYLISTS = "auralis_playlists"
        const val PLAYLIST_PREFIX = "auralis_playlist:"
        const val TRACK_PREFIX = "auralis_track:"

        fun folder(
            id: String,
            title: String,
            artwork: Uri? = null,
            playableGrid: Boolean = false,
            browsableGrid: Boolean = false,
            browsableList: Boolean = false
        ): MediaItem {
            val extras = Bundle().apply {
                if (playableGrid) putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE, MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM)
                if (browsableGrid || browsableList) {
                    putInt(
                        MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE,
                        if (browsableGrid) MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
                        else MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
                    )
                }
            }
            return MediaItem.Builder()
                .setMediaId(id)
                .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setIsBrowsable(true)
                    .setIsPlayable(false).setExtras(extras)
                    .setArtworkUri(artwork)
                    .build())
                .build()
        }

        fun item(track: Track, section: String, artwork: Uri?) = MediaItem.Builder().setMediaId(TRACK_PREFIX + Uri.encode(section) + "/" + track.id)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(track.title).setArtist(track.artist)
                .setAlbumTitle(track.album).setIsBrowsable(false).setIsPlayable(true)
                .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                .setDurationMs(track.duration.takeIf { it > 0 }?.times(1000L))
                .setArtworkUri(artwork).build()).build()
    }
}
