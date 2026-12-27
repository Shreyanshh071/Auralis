package com.auralis.music.ui.tv

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.auralis.music.domain.auth.TvPairing
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

class TvApprovalActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val link = intent.data
        val code = link?.pathSegments?.singleOrNull()
        if (intent.action != Intent.ACTION_VIEW || link?.scheme != "auralis-tv-pair" ||
            link.host != "approve" || code == null || !TvPairing.codePattern.matches(code)
        ) {
            finish()
            return
        }
        val auth = FirebaseAuth.getInstance()
        val account = auth.currentUser?.takeUnless { it.isAnonymous }
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface {
                    Box(Modifier.fillMaxSize().systemBarsPadding().padding(24.dp), contentAlignment = Alignment.Center) {
                        val scope = rememberCoroutineScope()
                        var working by remember { mutableStateOf(false) }
                        var approved by remember { mutableStateOf(false) }
                        var status by remember { mutableStateOf<String?>(null) }
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Text("Sign in to Auralis TV", style = MaterialTheme.typography.headlineSmall)
                            if (approved) {
                                Text("TV approved. You can return to Auralis on your TV.")
                                Button(onClick = { finish() }) { Text("Done") }
                            } else {
                                Text("Check that this code matches the one on your TV.")
                                Text(code.chunked(4).joinToString("-"), style = MaterialTheme.typography.headlineMedium)
                                if (account != null) {
                                    Text("Approve this TV as ${account.email ?: account.displayName ?: "your Auralis account"}.")
                                    Button(enabled = !working, onClick = {
                                        working = true
                                        status = null
                                        scope.launch {
                                            try {
                                                check(auth.currentUser?.uid == account.uid)
                                                val token = account.getIdToken(false).await().token ?: error("No signed-in account")
                                                TvPairing.approve(code, token)
                                                approved = true
                                            } catch (e: CancellationException) {
                                                throw e
                                            } catch (e: Exception) {
                                                status = when ((e as? TvPairing.RequestFailed)?.status) {
                                                    409, 410 -> "This code is no longer available. Get a new code on your TV."
                                                    401 -> "Sign in again or continue in your browser."
                                                    else -> "Could not approve the TV. Try again or continue in your browser."
                                                }
                                            } finally {
                                                working = false
                                            }
                                        }
                                    }) { Text(if (working) "Approving…" else "Approve TV") }
                                }
                                TextButton(enabled = !working, onClick = {
                                    val page = TvPairing.approvalPage.newBuilder().fragment(code).build()
                                    runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(page.toString()))) }
                                        .onFailure { status = "Could not open a browser. Visit ${TvPairing.approvalPage} to sign in." }
                                }) { Text("Continue in browser") }
                                status?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                                TextButton(onClick = { finish() }) { Text("Cancel") }
                            }
                        }
                    }
                }
            }
        }
    }
}
