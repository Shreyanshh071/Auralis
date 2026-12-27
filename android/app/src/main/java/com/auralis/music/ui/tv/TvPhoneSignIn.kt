package com.auralis.music.ui.tv

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.auralis.music.domain.auth.TvPairing
import com.auralis.music.ui.viewmodel.AuthViewModel
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.io.IOException
import kotlin.math.floor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

@Composable
internal fun TvPhoneSignIn(auth: AuthViewModel, onSuccess: () -> Unit, onDismiss: () -> Unit) {
    var attempt by remember { mutableIntStateOf(0) }
    var session by remember(attempt) { mutableStateOf<TvPairing.Session?>(null) }
    var expiresAt by remember(attempt) { mutableStateOf(0L) }
    var seconds by remember(attempt) { mutableIntStateOf(0) }
    var error by remember(attempt) { mutableStateOf<String?>(null) }
    var signingIn by remember { mutableStateOf(false) }
    val close = remember { FocusRequester() }

    LaunchedEffect(attempt) {
        var created: TvPairing.Session? = null
        var claimed = false
        try {
            created = TvPairing.start()
            val deadline = SystemClock.elapsedRealtime() + created.expiresIn * 1000L
            expiresAt = deadline
            seconds = created.expiresIn
            session = created
            val token = withTimeoutOrNull(created.expiresIn * 1000L) {
                var nextDelay = created.interval * 1000L
                var credential: String? = null
                while (credential == null) {
                    delay(nextDelay)
                    nextDelay = created.interval * 1000L
                    try {
                        credential = TvPairing.poll(created)
                    } catch (e: TvPairing.RequestFailed) {
                        when (e.status) {
                            429 -> nextDelay = 60_000L
                            in 500..599 -> nextDelay = 8_000L
                            else -> throw e
                        }
                    } catch (_: IOException) {
                        nextDelay = 8_000L
                    }
                }
                credential
            }
            if (token == null) {
                error = "This code expired. Get a new code to try again."
            } else {
                claimed = true
                signingIn = true
                auth.signInWithTvToken(token, onSuccess) {
                    signingIn = false
                    error = "Sign-in could not finish. Get a new code to try again."
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = if (e is TvPairing.RequestFailed && e.status == 410) {
                "This code expired. Get a new code to try again."
            } else {
                "Phone sign-in is unavailable. Try again or sign in directly on your TV."
            }
        } finally {
            if (!claimed && created != null) withContext(NonCancellable) {
                withTimeoutOrNull(1_500) { runCatching { TvPairing.cancel(created) } }
            }
        }
    }
    LaunchedEffect(expiresAt) {
        while (expiresAt > SystemClock.elapsedRealtime()) {
            seconds = ((expiresAt - SystemClock.elapsedRealtime() + 999) / 1000).toInt()
            delay(500)
        }
        seconds = 0
    }

    Dialog(
        onDismissRequest = { if (!signingIn) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) {
        Surface(shape = RoundedCornerShape(18.dp), color = Night) {
            Column(Modifier.width(590.dp).padding(26.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Heading("Sign in with phone")
                val current = session
                when {
                    error != null -> Text(error.orEmpty(), color = Color.White)
                    signingIn -> Text("Signing in…", color = Color.White)
                    current == null -> Text("Getting a pairing code…", color = Color.White)
                    else -> Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        PairingQr(current.scanUrl.toString())
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Scan the QR code or open this address on your phone or computer.", color = Color.White)
                            Text(TvPairing.approvalPage.toString(), color = Accent, fontSize = 15.sp)
                            Text(current.displayCode, color = Color.White, fontSize = 33.sp, fontFamily = FontFamily.Monospace)
                            Text("Expires in ${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}", color = Muted)
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TvButton("Back", Modifier.focusRequester(close), enabled = !signingIn, onClick = onDismiss)
                    if (error != null) TvButton("Get a new code") { attempt++ }
                }
            }
        }
        LaunchedEffect(Unit) { close.requestFocus() }
    }
}

@Composable
private fun PairingQr(url: String) {
    val matrix = remember(url) { QRCodeWriter().encode(url, BarcodeFormat.QR_CODE, 0, 0) }
    Canvas(Modifier.size(174.dp).semantics { contentDescription = "TV sign-in QR code" }) {
        val unit = floor(size.width / matrix.width)
        val inset = floor((size.width - matrix.width * unit) / 2)
        drawRect(Color.White)
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) {
                if (matrix[x, y]) drawRect(Color.Black, Offset(inset + x * unit, inset + y * unit), Size(unit, unit))
            }
        }
    }
}
