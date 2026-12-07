package com.auralis.music.windows.player

import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ImageComposeScene
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

@OptIn(ExperimentalCoroutinesApi::class)
class SongVisualAvailabilityTest {
    @Test fun confirmedCoverIsAvailableWhileCanvasIsStillBeingChecked() = runTest {
        val canvasLookup = CompletableDeferred<Boolean>()
        var canvasLookupStarted = false
        var cover = VisualAvailability.Checking
        var canvas = VisualAvailability.Checking
        val scene = ImageComposeScene(400, 300, coroutineContext = UnconfinedTestDispatcher(testScheduler)) {
            cover = rememberVisualAvailability(active = true, confirmed = true) {
                fail("The cover already playing on stage needs no lookup")
            }
            canvas = rememberVisualAvailability(active = true, confirmed = false) {
                canvasLookupStarted = true
                canvasLookup.await()
            }
        }
        try {
            scene.render(0L).close()
            runCurrent()
            assertTrue(canvasLookupStarted)
            assertEquals(VisualAvailability.Available, cover)
            assertEquals(VisualAvailability.Checking, canvas)

            advanceTimeBy(3_001L)
            Snapshot.sendApplyNotifications()
            runCurrent()
            scene.render(3_001_000_000L).close()
            assertEquals(VisualAvailability.Unconfirmed, canvas)

            canvasLookup.complete(false)
            runCurrent()
            Snapshot.sendApplyNotifications()
            runCurrent()
            scene.render(3_020_000_000L).close()
            assertEquals(VisualAvailability.Missing, canvas)
        } finally { scene.close() }
    }
}
