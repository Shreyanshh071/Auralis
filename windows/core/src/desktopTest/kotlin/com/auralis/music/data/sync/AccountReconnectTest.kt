package com.auralis.music.data.sync

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.*
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import okhttp3.OkHttpClient
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class AccountReconnectTest {
    @Test fun desktopWakesOnRestoredInterfaceButKeepsBackoffOnSameNetwork() = runTest {
        var checks = 0
        assertTrue(waitForNetworkChange(300_000, "wifi") { if (++checks == 1) null else "wifi" })
        assertEquals(4000L, currentTime)
        assertFalse(waitForNetworkChange(5500, "wifi") { "wifi" })
        assertEquals(9500L, currentTime)
    }

    @Test fun offlineSuspendsAttemptsAndRecoveryResumesWithoutWaitingForTimeout() = runBlocking {
        val online = MutableStateFlow(false)
        val attempts = AtomicInteger()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dir = Files.createTempDirectory("account-reconnect")
        val client = LibraryCloudClient("http://localhost", "test", FileLibraryCloudStore(dir.toFile()),
            OkHttpClient(), scope, token = { _, _ -> attempts.incrementAndGet(); null }, online = online)
        try {
            client.listen("uid", "listens") {}
            delay(150)
            assertEquals(0, attempts.get())
            online.value = true
            withTimeout(2000) { while (attempts.get() == 0) delay(10) }
            online.value = false
            delay(100)
            online.value = true
            withTimeout(800) { while (attempts.get() < 2) delay(10) }
            client.stopAll()
            assertEquals(2, attempts.get())
        } finally {
            scope.cancel()
            Files.deleteIfExists(dir)
        }
    }
}
