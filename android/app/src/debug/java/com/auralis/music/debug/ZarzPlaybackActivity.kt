package com.auralis.music.debug

import android.app.AlertDialog
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

@OptIn(UnstableApi::class)
class ZarzPlaybackActivity : ComponentActivity() {
    private val client = ZarzPlaybackClient()
    private lateinit var player: ExoPlayer
    private lateinit var controls: LinearLayout
    private lateinit var status: TextView
    private var verification: AlertDialog? = null
    private var manifest: File? = null
    private var request: Job? = null
    private var codec: Format? = null
    private var sourceLabel: String? = null
    private var playbackError: String? = null
    private val openAudio = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && uri.scheme == "content") {
            resetPlayback()
            startPlayback("Local file", MediaItem.fromUri(uri))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val inset = (24 * resources.displayMetrics.density).toInt()
            setPadding(inset, inset * 2, inset, inset)
        }
        setContentView(ScrollView(this).apply { addView(controls) })
        controls.addView(TextView(this).apply {
            text = "Zarz FLAC playback test"
            textSize = 22f
        })
        val trackId = EditText(this).apply {
            hint = "Tidal or Qobuz numeric track ID"
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        controls.addView(trackId)
        button("Verify with Zarz") {
            resetPlayback()
            runRequest("Requesting browser verification…") {
                val url = client.beginVerification()
                if (url == null) {
                    showStatus("Session ready.")
                } else {
                    showVerification(url)
                }
            }
        }
        button("Play Tidal") { play(ZarzPlaybackClient.Provider.TIDAL, trackId.text.toString()) }
        button("Play Qobuz") { play(ZarzPlaybackClient.Provider.QOBUZ, trackId.text.toString()) }
        button("Check a local audio file") { openAudio.launch(arrayOf("audio/*")) }
        button("Pause / resume") {
            if (sourceLabel != null) {
                if (player.playWhenReady) player.pause() else player.play()
            }
        }
        button("Seek to 45 seconds") {
            if (player.isCurrentMediaItemSeekable && player.duration > 45_000) {
                player.seekTo(45_000)
                player.play()
                updatePlaybackStatus()
            }
        }
        button("Play last 15 seconds") {
            if (player.isCurrentMediaItemSeekable && player.duration > 15_000) {
                player.seekTo(player.duration - 15_000)
                player.play()
            }
        }
        button("Stop") {
            resetPlayback()
            showStatus("Stopped.")
        }
        status = TextView(this).apply { setTextIsSelectable(true) }
        controls.addView(status)
        showStatus("Verify, then enter a track ID for the provider you want to test.")

        player = ExoPlayer.Builder(this).build().apply {
            addListener(object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) {
                    updatePlaybackStatus()
                }

                override fun onPlayerError(error: PlaybackException) {
                    playbackError = error.errorCodeName
                    updatePlaybackStatus()
                }
            })
            addAnalyticsListener(object : AnalyticsListener {
                override fun onAudioInputFormatChanged(
                    eventTime: AnalyticsListener.EventTime,
                    format: Format,
                    decoderReuseEvaluation: DecoderReuseEvaluation?,
                ) {
                    codec = format
                    updatePlaybackStatus()
                }
            })
        }
        lifecycleScope.launch {
            while (true) {
                delay(1000)
                if (player.isPlaying) updatePlaybackStatus()
            }
        }
    }

    private fun resetPlayback() {
        request?.cancel()
        sourceLabel = null
        player.stop()
        player.clearMediaItems()
        deleteManifest()
        codec = null
        playbackError = null
    }

    private fun startPlayback(label: String, item: MediaItem) {
        sourceLabel = label
        player.setMediaItem(item)
        player.prepare()
        player.play()
    }

    private fun play(source: ZarzPlaybackClient.Provider, trackId: String) {
        resetPlayback()
        if (!trackId.matches(Regex("[0-9]{1,15}"))) {
            showStatus("Enter a numeric track ID.")
            return
        }
        runRequest("Resolving ${source.name} track…") {
            val stream = client.resolve(source, trackId)
            val item = if (stream.dashManifest != null) {
                val file = File.createTempFile("zarz-", ".mpd", cacheDir)
                manifest = file
                file.writeText(stream.dashManifest)
                MediaItem.fromUri(Uri.fromFile(file))
            } else {
                MediaItem.fromUri(checkNotNull(stream.url))
            }
            startPlayback("${source.name} #$trackId", item)
        }
    }

    private fun showVerification(url: String) {
        verification?.dismiss()
        val web = WebView(this)
        val dialog = AlertDialog.Builder(this)
            .setTitle("Verify with Zarz")
            .setView(web)
            .setNegativeButton("Cancel", null)
            .create()
        verification = dialog
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.allowFileAccess = false
        web.settings.allowContentAccess = false
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            WebViewCompat.addWebMessageListener(web, "MornyeGrant", setOf("https://api.zarz.moe")) {
                _, message, _, isMainFrame, _ ->
                if (isMainFrame && verification === dialog) {
                    val value = message.data.orEmpty()
                    val grant = if (value.startsWith("gr_")) value else grantFrom(Uri.parse(value))
                    if (!grant.isNullOrBlank()) finishVerification(dialog, grant)
                }
            }
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                if (!request.isForMainFrame) return uri.scheme != "https"
                if (uri.scheme == "mornye" && uri.host == "session-grant") {
                    val grant = grantFrom(uri)
                    if (!grant.isNullOrBlank()) finishVerification(dialog, grant)
                    return true
                }
                return uri.scheme != "https" || uri.host != "api.zarz.moe"
            }
        }
        dialog.setOnDismissListener {
            verification = null
            web.destroy()
            showStatus("Verification closed.")
        }
        dialog.show()
        web.loadUrl(url)
    }

    private fun grantFrom(uri: Uri): String? =
        uri.takeIf { it.scheme == "mornye" && it.host == "session-grant" }?.getQueryParameter("grant")

    private fun finishVerification(dialog: AlertDialog, grant: String) {
        if (verification !== dialog) return
        dialog.dismiss()
        runRequest("Exchanging the verification grant…") {
            client.exchange(grant)
            showStatus("Session ready.")
        }
    }

    private fun updatePlaybackStatus() {
        val source = sourceLabel ?: return
        val duration = player.duration.takeUnless { it == C.TIME_UNSET }?.let { "${it / 1000}s" } ?: "unknown"
        val state = when {
            playbackError != null -> playbackError
            player.isPlaying -> "Playing"
            player.playbackState == Player.STATE_ENDED -> "Ended"
            player.playbackState == Player.STATE_READY -> "Ready"
            else -> "Buffering"
        }
        val format = codec?.let {
            listOfNotNull(
                when (it.sampleMimeType) {
                    MimeTypes.AUDIO_FLAC -> "FLAC input (audio/flac)"
                    null -> "Unknown codec"
                    else -> "Input: ${it.sampleMimeType} (not FLAC)"
                },
                if (it.sampleRate > 0) "${it.sampleRate} Hz" else null,
                if (it.channelCount > 0) "${it.channelCount} channels" else null,
            ).joinToString(" · ")
        } ?: "Waiting for decoder input"
        showStatus("$source · $state\n$format\nDuration $duration · Position ${player.currentPosition / 1000}s")
    }

    private fun button(label: String, action: () -> Unit) {
        controls.addView(Button(this).apply {
            text = label
            setOnClickListener { action() }
        })
    }

    private fun runRequest(message: String, action: suspend () -> Unit) {
        request?.cancel()
        showStatus(message)
        request = lifecycleScope.launch {
            try {
                action()
            } catch (error: CancellationException) {
                throw error
            } catch (error: IllegalStateException) {
                showStatus(error.message ?: "Zarz rejected the request.")
            } catch (_: Exception) {
                showStatus("Could not read the verification or playback response.")
            }
        }
    }

    private fun showStatus(message: String) {
        status.text = message
    }

    private fun deleteManifest() {
        manifest?.delete()
        manifest = null
    }

    override fun onStop() {
        player.pause()
        super.onStop()
    }

    override fun onDestroy() {
        verification?.dismiss()
        request?.cancel()
        player.release()
        deleteManifest()
        super.onDestroy()
    }
}
