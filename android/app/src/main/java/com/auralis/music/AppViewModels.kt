package com.auralis.music

import androidx.activity.ComponentActivity
import com.auralis.music.ui.viewmodel.AppViewModelProvider
import com.auralis.music.data.datastore.SettingsDataStore
import com.auralis.music.data.local.AuralisDatabase
import com.auralis.music.data.network.InnerTubeClient
import com.auralis.music.data.network.LyricsClient
import com.auralis.music.data.network.SearchSuggestionsClient
import com.auralis.music.data.network.SpotifyPlaylistImporter
import com.auralis.music.data.network.CompleteYouTubePlaylistImporter as YouTubePlaylistImporter
import com.auralis.music.data.repository.*
import com.auralis.music.data.service.AuralisAudioPlayer
import com.auralis.music.domain.auth.GoogleAccountSyncManager

internal fun ComponentActivity.createAppViewModels(audioPlayer: AuralisAudioPlayer): AppViewModelProvider {
    val db = AuralisDatabase.getInstance(applicationContext)
    val settingsDataStore = SettingsDataStore(applicationContext)
    val trackDao = db.trackDao()
    val playlistDao = db.playlistDao()
    val libraryDao = db.libraryDao()
    val historyDao = db.historyDao()
    val playCountDao = db.playCountDao()
    val searchHistoryDao = db.searchHistoryDao()
    val lyricsDao = db.lyricsDao()

    val innerTubeClient = InnerTubeClient()
    val suggestionsClient = SearchSuggestionsClient()
    val lyricsClient = LyricsClient()
    val youtubeImporter = YouTubePlaylistImporter()
    val spotifyImporter = SpotifyPlaylistImporter()

    com.auralis.music.data.network.ArtistPhotoProvider.init(applicationContext, innerTubeClient, libraryDao)

    val libraryRepository = LibraryRepositoryImpl(trackDao, playlistDao, libraryDao)
    val historyRepository = HistoryRepositoryImpl(trackDao, historyDao, playCountDao, db.playbackEventDao())
    val statsRepository = com.auralis.music.data.repository.StatsRepositoryImpl(trackDao, db.playbackEventDao(), historyDao, playCountDao)
    val settingsRepository = SettingsRepositoryImpl(settingsDataStore)
    val searchRepository = com.auralis.music.data.repository.CatalogSearchRepository(SearchRepositoryImpl(innerTubeClient, suggestionsClient, com.auralis.music.data.repository.RoomSearchHistoryStore(searchHistoryDao)))
    com.auralis.music.data.local.ImportedLyricsStore.init(applicationContext)
    com.auralis.music.data.local.LyricsProviderChoices.init(java.io.File(filesDir, "lyrics-provider-choices"))
    val lyricsRepository = LyricsRepositoryImpl(lyricsClient, lyricsDao, db.negativeLyricsDao())
    com.auralis.music.data.download.DownloadMetadataExport.attachLyrics(lyricsRepository)

    val googleAccountSyncManager = GoogleAccountSyncManager(
        context = applicationContext,
        libraryRepository = libraryRepository,
        historyRepository = historyRepository,
        searchRepository = searchRepository
    )
    return AppViewModelProvider(
        activity = this, historyRepository = historyRepository,
        searchRepository = searchRepository, libraryRepository = libraryRepository,
        statsRepository = statsRepository, settingsRepository = settingsRepository,
        lyricsRepository = lyricsRepository, audioPlayer = audioPlayer,
        innerTubeClient = innerTubeClient, googleAccountSyncManager = googleAccountSyncManager,
        youtubeImporter = youtubeImporter, spotifyImporter = spotifyImporter
    )
}
