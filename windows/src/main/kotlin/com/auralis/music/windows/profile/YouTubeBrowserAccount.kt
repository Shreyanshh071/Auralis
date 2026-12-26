package com.auralis.music.windows.profile

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import com.auralis.music.windows.AnimatedModalPopup
import com.auralis.music.windows.LiquidPopupSurface
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.auralis.music.data.network.YouTubeSession
import com.auralis.music.ui.i18n.desktopText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

internal class YouTubeBrowserAccount(
    val identity: YouTubeIdentity,
    val scope: YouTubeScope,
    private val session: String
) {
    fun connect(rememberSource: () -> Unit) {
        rememberSource()
        YouTubeSession.save(session, scope.visitor.orEmpty(), scope.authUser, identity.name, scope.verificationId.orEmpty())
    }
}

// A signed-out slot or a redirect to the default account does not end a multi-login
// session. Keep reads bounded and preserve browser order even when they finish out of order.
internal suspend fun browserAccounts(
    session: String,
    transport: ((String, JSONObject?, Map<String, String>) -> String)? = null
): List<YouTubeBrowserAccount> = coroutineScope {
    check(YouTubeSession.hasAuthCookies(session)) { "Sign in to YouTube Music in this browser profile first." }
    val permits = Semaphore(3)
    val accounts = (0 until 10).map { index ->
        async {
            permits.withPermit {
                try {
                    withTimeoutOrNull(10_000L) {
                        YouTubeMusicClient(session, index.toString(), preview = true, transport = transport).previewAccount()
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
            }
        }
    }.awaitAll().filterNotNull().distinctBy { account ->
        account.scope.dataSyncId?.takeIf { it.isNotBlank() }?.let { "channel:$it" }
            ?: account.identity.subtitle.takeIf { it.isNotBlank() }?.let { "identity:$it" }
            ?: "slot:${account.scope.authUser}"
    }
    val unique = accounts.distinctBy { account ->
        account.identity.subtitle.trim().lowercase().takeIf { '@' in it } ?: "slot:${account.scope.authUser}"
    }
    check(unique.isNotEmpty()) { "Couldn't verify any YouTube accounts. Check this profile in YouTube Music and try again." }
    unique
}

private class AccountPrompt(val accounts: List<YouTubeBrowserAccount>) {
    val result = CompletableDeferred<YouTubeBrowserAccount?>()
}

@Composable
internal fun rememberYouTubeChooser(): suspend (String) -> YouTubeBrowserAccount? {
    var prompt by remember { mutableStateOf<AccountPrompt?>(null) }
    prompt?.let { request ->
        val cancel = { request.result.complete(null); Unit }
        DisposableEffect(request) { onDispose { request.result.complete(null) } }
        AnimatedModalPopup(onDismiss = cancel, scrimAlpha = .56f, captureGlass = true) { _, _ ->
            val shape = RoundedCornerShape(24.dp)
            LiquidPopupSurface(
                modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth()
                    .clip(shape).background(Color(0xFF17171E)),
                cornerRadius = 24.dp, blurDp = 18f, lensHeightDp = 24f, lensAmountDp = 32f,
                backdropBase = Color(0xFF17171E), tint = Color(0xE51B1A22)
            ) {
                Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = .075f), Color.Transparent)
                )).padding(20.dp)) {
                    Text(desktopText("Choose a YouTube account"), color = Color.White,
                        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(16.dp))
                    Column(Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        request.accounts.forEach { account ->
                            val identity = account.identity
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                                .background(Color.White.copy(alpha = .065f))
                                .clickable { request.result.complete(account) }.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                YouTubeAccountAvatar(identity.avatar, Modifier.size(42.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(identity.name, fontWeight = FontWeight.SemiBold, color = Color.White,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(identity.subtitle.ifBlank { "Account ${account.scope.authUser.toInt() + 1}" },
                                        style = MaterialTheme.typography.bodySmall, color = Color(0xFFCBC9D4))
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    TextButton(onClick = cancel, modifier = Modifier.align(Alignment.End)) {
                        Text(desktopText("Cancel"), color = Color.White)
                    }
                }
            }
        }
    }
    return { session ->
        val request = AccountPrompt(browserAccounts(session))
        prompt = request
        try { request.result.await() } finally { prompt = null }
    }
}
