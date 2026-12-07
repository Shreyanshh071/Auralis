package com.auralis.music.windows.connect

import com.auralis.music.windows.profile.DesktopAccount
import com.auralis.music.windows.together.FirestoreRest
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ConnectDeviceSyncPreferenceTest {
    @Test
    fun onlyAnExplicitOptInEnablesSyncAcrossLaunches(): Unit = runBlocking {
        val dataDir = createTempDirectory("auralis-connect-preferences").toFile()
        val endpointProperty = "auralis.connectRealtimeUrl"
        val previousEndpoint = System.setProperty(endpointProperty, "ws://localhost")
        try {
            val firestore = FirestoreRest("test", "test") { _, _, _, _ ->
                error("Preference changes on a signed-out device do not need Firebase")
            }
            val account = DesktopAccount(File(dataDir, "session.bin"), this, firestore)
            fun launchConnect() = DesktopConnect(this, account, null, dataDir)
            suspend fun reopenWithSync(enabled: Boolean): DesktopConnect = withTimeout(5_000) {
                var reopened = launchConnect()
                // The preference store writes to disk on a background thread.
                while (reopened.deviceSyncEnabled.value != enabled) {
                    delay(10)
                    reopened = launchConnect()
                }
                reopened
            }

            val connect = launchConnect()
            assertTrue(connect.deviceSyncAvailable)
            assertFalse(connect.deviceSyncEnabled.value)

            connect.setDeviceSyncEnabled(true)
            val reopened = reopenWithSync(true)
            reopened.setDeviceSyncEnabled(false)
            reopenWithSync(false)
        } finally {
            if (previousEndpoint == null) System.clearProperty(endpointProperty)
            else System.setProperty(endpointProperty, previousEndpoint)
            dataDir.deleteRecursively()
        }
    }
}
