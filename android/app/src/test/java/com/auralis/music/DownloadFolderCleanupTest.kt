package com.auralis.music

import com.auralis.music.data.download.PlaylistDownloadPaths
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadFolderCleanupTest {
    @Test fun `tagged downloads live under the app files directory`() {
        val filesDir = File("app-data", "files")
        val root = File(filesDir, "tagged_downloads")
        assertEquals(File(root, "playlist_0123456789abcdef"),
            PlaylistDownloadPaths.taggedFolder(filesDir, "playlist_0123456789abcdef"))
        assertEquals(File(root, "Individual Songs"),
            PlaylistDownloadPaths.taggedFolder(filesDir, PlaylistDownloadPaths.INDIVIDUAL_SONGS))
    }

    @Test fun `a file counts as kept under either MediaStore prefix`() {
        val listed = listOf("content://media/external/downloads/11", "content://media/external/downloads/12")
        val kept = listOf("content://media/external_primary/downloads/11")
        assertEquals(listOf("content://media/external/downloads/12"), PlaylistDownloadPaths.staleFiles(listed, kept))
    }

    @Test fun `an older copy of a renumbered song is stale`() {
        val listed = listOf("file:/d/07%20-%20Song.m4a", "file:/d/09%20-%20Song.m4a")
        assertEquals(listOf("file:/d/07%20-%20Song.m4a"), PlaylistDownloadPaths.staleFiles(listed, listOf("file:/d/09%20-%20Song.m4a")))
    }

    @Test fun `every tracked file is left alone`() {
        val listed = listOf("content://media/external/downloads/11")
        assertEquals(emptyList<String>(), PlaylistDownloadPaths.staleFiles(listed, listed))
    }
}
