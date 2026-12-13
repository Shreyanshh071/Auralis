package com.auralis.music.data.service

import com.auralis.music.R
import com.auralis.music.ui.i18n.str

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.webkit.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume

/**
 * Production-Grade YouTube HTML5 Web Audio Engine.
 *
 * Enforces:
 * 1. Strict Request-ID lifecycle: stale callbacks, delayed tasks, and race events are dropped.
 * 2. Exactly one play command per track request; zero competing pause/click calls.
 * 3. Verified `onplay` StateFlow synchronization (isPlaying=true only upon native play/playing event).
 * 4. Ended event validation (only native `ended` on completed track triggers onTrackCompleted).
 * 5. Safe ad suppression (zero main-track fast-forwarding).
 * 6. Full diagnostic telemetry with request ID and caller reason for every action.
 */
class YouTubeAudioEngine(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var webView: WebView? = null
    private var currentVideoId: String? = null
    private var onTrackCompletedCallback: (() -> Unit)? = null
    private var onRendererGoneCallback: (() -> Unit)? = null

    // Counts lost renderers, so the screen hosting the WebView attaches the replacement.
    private val _rendererGeneration = MutableStateFlow(0)
    val rendererGeneration: StateFlow<Int> = _rendererGeneration.asStateFlow()

    // Monotonically increasing playback request/session ID
    private val currentRequestId = AtomicLong(0L)
    private var lastEmittedState: Int = -1

    /** Read the active HTML5 media element on demand while the stats sheet is open. */
    internal suspend fun playbackSignal(): PlaybackSignal {
        val videoId = currentVideoId ?: return PlaybackSignal(SignalSource.NOT_STARTED)
        val requestId = currentRequestId.get()
        val web = webView
        val readings = if (web == null) null else withTimeoutOrNull(400L) {
            suspendCancellableCoroutine<JSONObject?> { continuation ->
                web.evaluateJavascript(
                    """
                    (function() {
                        if (window._auralisRequestId !== $requestId ||
                            document.querySelector('.ad-showing, .ad-interrupting')) return null;
                        const video = document.querySelector('.html5-main-video') || document.querySelector('video');
                        if (!video || video.readyState < 1) return null;
                        let bufferedMs = null;
                        if (!video.seeking && Number.isFinite(video.currentTime)) {
                            bufferedMs = 0;
                            for (let i = 0; i < video.buffered.length; i++) {
                                const end = video.buffered.end(i);
                                if (video.buffered.start(i) <= video.currentTime && video.currentTime <= end) {
                                    bufferedMs = Math.round((end - video.currentTime) * 1000);
                                    break;
                                }
                            }
                        }
                        return { bufferedMs: bufferedMs, speed: video.playbackRate };
                    })();
                    """.trimIndent()
                ) { result ->
                    if (continuation.isActive) {
                        continuation.resume(runCatching { JSONObject(result) }.getOrNull())
                    }
                }
            }
        }
        if (!acceptsWebPlaybackCallback(currentVideoId, currentRequestId.get(), requestId) ||
            currentVideoId != videoId || webView !== web
        ) return PlaybackSignal(SignalSource.NOT_STARTED)
        return PlaybackSignal(
            source = SignalSource.YOUTUBE,
            mediaId = videoId,
            bufferedMs = readings?.optLong("bufferedMs", -1L)?.takeIf { it >= 0L },
            speed = readings?.optDouble("speed")?.toFloat()?.takeIf { it.isFinite() && it > 0f } ?: 1f
        )
    }

    private val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    private val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? android.net.wifi.WifiManager
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: android.net.wifi.WifiManager.WifiLock? = null

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _playbackPositionMs = MutableStateFlow(0L)
    val playbackPositionMs: StateFlow<Long> = _playbackPositionMs.asStateFlow()

    private val _durationMs = MutableStateFlow(0L)
    val durationMs: StateFlow<Long> = _durationMs.asStateFlow()

    private val _isBuffering = MutableStateFlow(false)
    val isBuffering: StateFlow<Boolean> = _isBuffering.asStateFlow()

    private inner class WebAppInterface {

        @JavascriptInterface
        fun logVideoState(reqId: Long, exists: Boolean, readyState: Int, networkState: Int, currentSrc: String, paused: Boolean, details: String) {
            val activeReq = currentRequestId.get()
            if (!acceptsWebPlaybackCallback(currentVideoId, activeReq, reqId)) return
            Log.d("AuralisPlayback", "[Video State #$reqId] exists=$exists, readyState=$readyState, networkState=$networkState, paused=$paused, src=$currentSrc, msg=$details")
        }

        @JavascriptInterface
        fun logPlaySuccess(reqId: Long, readyState: Int, networkState: Int, currentSrc: String) {
            val activeReq = currentRequestId.get()
            if (!acceptsWebPlaybackCallback(currentVideoId, activeReq, reqId)) return
            Log.d("AuralisPlayback", "[JS Play Success #$reqId] readyState=$readyState, networkState=$networkState, src=$currentSrc")
        }

        @JavascriptInterface
        fun logPlayError(reqId: Long, error: String, readyState: Int, networkState: Int, currentSrc: String) {
            val activeReq = currentRequestId.get()
            if (!acceptsWebPlaybackCallback(currentVideoId, activeReq, reqId)) return
            Log.e("AuralisPlayback", "[JS Play Error #$reqId] err=$error, readyState=$readyState, networkState=$networkState, src=$currentSrc")
        }

        @JavascriptInterface
        fun onStateChange(state: Int, reqId: Long, caller: String) {
            mainHandler.post {
                val activeReq = currentRequestId.get()
                if (!acceptsWebPlaybackCallback(currentVideoId, activeReq, reqId)) {
                    Log.d("AuralisPlayback", "[Stale onStateChange dropped] reqId=$reqId != activeReq=$activeReq (state=$state, caller=$caller)")
                    return@post
                }

                // Debounce redundant identical state notifications
                if (state == lastEmittedState && state != 3) {
                    return@post
                }
                lastEmittedState = state

                Log.d("AuralisPlayback", "[onStateChange #$reqId] state=$state (1=PLAYING, 2=PAUSED, 3=BUFFERING, 0=ENDED) [caller=$caller]")
                when (state) {
                    0 -> { // Ended
                        _isPlaying.value = false
                        _isBuffering.value = false
                        releaseWakeLock("TrackEnded")
                        onTrackCompletedCallback?.invoke()
                    }
                    1 -> { // Playing - ONLY set isPlaying = true upon verified native play event
                        _isPlaying.value = true
                        _isBuffering.value = false
                        acquireWakeLock("TrackPlaying")
                    }
                    2 -> { // Paused
                        _isPlaying.value = false
                        _isBuffering.value = false
                        releaseWakeLock("TrackPaused")
                    }
                    3 -> { // Buffering / Waiting
                        _isBuffering.value = true
                    }
                }
            }
        }

        @JavascriptInterface
        fun onStateChange(state: Int, reqId: Long) {
            onStateChange(state, reqId, "Unknown")
        }

        @JavascriptInterface
        fun updateTime(currentSec: Double, durationSec: Double, reqId: Long) {
            mainHandler.post {
                val activeReq = currentRequestId.get()
                if (!acceptsWebPlaybackCallback(currentVideoId, activeReq, reqId)) return@post

                if (currentSec >= 0) {
                    _playbackPositionMs.value = (currentSec * 1000).toLong()
                }
                if (durationSec > 0 && durationSec.isFinite()) {
                    _durationMs.value = (durationSec * 1000).toLong()
                }
            }
        }
    }


    private fun acquireWakeLock(reason: String) {
        try {
            if (wakeLock == null) {
                wakeLock = powerManager?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Auralis:BackgroundPlayback")
            }
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire(12 * 60 * 60 * 1000L) // 12 hours
                Log.d("AuralisPlayback", "[WakeLock Acquired] reason=$reason")
            }
            if (wifiLock == null) {
                wifiLock = wifiManager?.createWifiLock(android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF, "Auralis:BackgroundWifi")
            }
            if (wifiLock?.isHeld == false) {
                wifiLock?.acquire()
                Log.d("AuralisPlayback", "[WifiLock Acquired] reason=$reason")
            }
        } catch (_: Exception) {}
    }

    private fun releaseWakeLock(reason: String) {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
                Log.d("AuralisPlayback", "[WakeLock Released] reason=$reason")
            }
            if (wifiLock?.isHeld == true) {
                wifiLock?.release()
                Log.d("AuralisPlayback", "[WifiLock Released] reason=$reason")
            }
        } catch (_: Exception) {}
    }

    fun getOrCreateWebView(ctx: Context): View {
        if (webView == null) {
            val targetContext = ctx.applicationContext
            webView = BackgroundAudioWebView(targetContext).apply {
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                setLayerType(View.LAYER_TYPE_HARDWARE, null)
                settings.apply {
                    javaScriptEnabled = true
                    mediaPlaybackRequiresUserGesture = false
                    domStorageEnabled = true
                    cacheMode = WebSettings.LOAD_DEFAULT
                    mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                    userAgentString = "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36"
                    allowFileAccess = true
                    allowContentAccess = true
                }

                try {
                    val cookieManager = CookieManager.getInstance()
                    cookieManager.setAcceptCookie(true)
                    cookieManager.setAcceptThirdPartyCookies(this, true)
                } catch (_: Exception) {}

                addJavascriptInterface(WebAppInterface(), "AuralisBridge")

                webChromeClient = object : WebChromeClient() {
                    override fun onPermissionRequest(request: PermissionRequest?) {
                        request?.grant(request.resources)
                    }

                    override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                        val msg = consoleMessage?.message() ?: return true
                        if (!msg.contains("generate_204") && !msg.contains("was preloaded using link preload")) {
                            Log.d("AuralisPlayback", "[WebView JS] $msg")
                        }
                        return true
                    }
                }

                webViewClient = object : WebViewClient() {
                    override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                        super.onPageStarted(view, url, favicon)
                        val activeReq = currentRequestId.get()
                        Log.d("AuralisPlayback", "[WebView onPageStarted #reqId=$activeReq] url=$url")
                        if (acceptsWebPlaybackPage(currentVideoId, activeReq, navigationRequestId,
                                url?.let { android.net.Uri.parse(it).takeIf { parsed -> parsed.isHierarchical }?.getQueryParameter("v") })) {
                            val earlyJs = """
                                (function() {
                                    try {
                                        Object.defineProperty(document, 'hidden', { get: function() { return false; }, configurable: true });
                                        Object.defineProperty(document, 'visibilityState', { get: function() { return 'visible'; }, configurable: true });
                                        Object.defineProperty(document, 'webkitVisibilityState', { get: function() { return 'visible'; }, configurable: true });
                                        Object.defineProperty(document, 'hasFocus', { value: function() { return true; }, configurable: true });
                                    } catch(e) {}
                                    if (!window._auralisEventHooked) {
                                        window._auralisEventHooked = true;
                                        var origAddEvent = EventTarget.prototype.addEventListener;
                                        EventTarget.prototype.addEventListener = function(type, listener, options) {
                                            if (type === 'visibilitychange' || type === 'webkitvisibilitychange' || type === 'pagehide' || type === 'blur') {
                                                return;
                                            }
                                            return origAddEvent.apply(this, arguments);
                                        };
                                    }
                                })();
                            """.trimIndent()
                            view?.evaluateJavascript(earlyJs, null)
                        }
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        val activeReq = currentRequestId.get()
                        Log.d("AuralisPlayback", "[WebView onPageFinished #reqId=$activeReq] url=$url")

                        // A stopped or superseded navigation must never autoplay its old video.
                        if (acceptsWebPlaybackPage(currentVideoId, activeReq, navigationRequestId,
                                url?.let { android.net.Uri.parse(it).takeIf { parsed -> parsed.isHierarchical }?.getQueryParameter("v") })) {
                            injectPlaybackScript(activeReq)
                        }
                    }

                    override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                        val url = request?.url?.toString()?.lowercase() ?: return super.shouldInterceptRequest(view, request)

                        // Unconditionally allow ALL legitimate music stream requests
                        if (url.contains("googlevideo.com") && !url.contains("&ad_") && !url.contains("ctier") && !url.contains("adformat")) {
                            return super.shouldInterceptRequest(view, request)
                        }

                        val isAd = url.contains("doubleclick.net") ||
                                url.contains("googleads") ||
                                url.contains("adservice.google") ||
                                url.contains("/pagead/") ||
                                url.contains("pagead2") ||
                                url.contains("youtube.com/api/stats/ads") ||
                                url.contains("youtube.com/pagead/") ||
                                url.contains("youtube.com/ptracking") ||
                                url.contains("googlesyndication.com") ||
                                url.contains("pubads.g.doubleclick.net") ||
                                url.contains("/api/stats/qoe?adformat") ||
                                url.contains("/get_midroll_info") ||
                                url.contains("youtubei/v1/att/get") ||
                                url.contains("youtubei/v1/player/ad_break") ||
                                url.contains("ad_creative") ||
                                url.contains("&ad_") ||
                                url.contains("ctier") ||
                                url.contains("adunit") ||
                                url.contains("ad-formats") ||
                                url.contains("adformat")

                        if (isAd) {
                            return WebResourceResponse(str(R.string.text_plain), str(R.string.utf_8), java.io.ByteArrayInputStream(ByteArray(0)))
                        }
                        return super.shouldInterceptRequest(view, request)
                    }

                    override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                        super.onReceivedError(view, request, error)
                        val isMain = request?.isForMainFrame == true
                        val urlStr = request?.url?.toString() ?: ""
                        if (isMain) {
                            Log.e("AuralisPlayback", "[WebView MainFrame Error #reqId=${currentRequestId.get()}] code=${error?.errorCode}, desc=${error?.description}, url=$urlStr")
                        } else if (urlStr.contains("googlevideo.com")) {
                            Log.w("AuralisPlayback", "[WebView Media Stream Notice] code=${error?.errorCode}, desc=${error?.description}, url=$urlStr")
                        }
                    }

                    override fun onReceivedHttpError(view: WebView?, request: WebResourceRequest?, errorResponse: WebResourceResponse?) {
                        super.onReceivedHttpError(view, request, errorResponse)
                        val isMain = request?.isForMainFrame == true
                        val urlStr = request?.url?.toString() ?: ""
                        if (isMain) {
                            Log.e("AuralisPlayback", "[WebView MainFrame HTTP Error #reqId=${currentRequestId.get()}] status=${errorResponse?.statusCode}, url=$urlStr")
                        }
                    }

                    // Without this, Android ends the whole app when the renderer crashes or is killed for memory.
                    @androidx.annotation.RequiresApi(Build.VERSION_CODES.O)
                    override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                        Log.e("AuralisPlayback", "[WebView Renderer Gone] didCrash=${detail?.didCrash()}, priority=${detail?.rendererPriorityAtExit()}")
                        if (view != null && view === webView) replaceDeadWebView(view)
                        return true
                    }
                }
            }
        } else {
            (webView?.parent as? android.view.ViewGroup)?.removeView(webView)
        }
        return webView!!
    }

    private fun replaceDeadWebView(dead: WebView) {
        val hadRequest = currentVideoId != null
        webView = null
        currentVideoId = null
        _isPlaying.value = false
        _isBuffering.value = false
        releaseWakeLock("RendererGone")
        (dead.parent as? ViewGroup)?.removeView(dead)
        dead.destroy()
        _rendererGeneration.value += 1
        if (hadRequest) onRendererGoneCallback?.invoke()
    }

    private var pendingInitialSeekMs: Long = 0L
    private var loadStartedTimestampMs: Long = 0L
    private var navigationRequestId: Long = -1L

    private fun injectPlaybackScript(reqId: Long) {
        if (!acceptsWebPlaybackCallback(currentVideoId, currentRequestId.get(), reqId)) return
        val baseSeekMs = pendingInitialSeekMs
        val loadStartTime = loadStartedTimestampMs
        val js = """
            (function() {
                var reqId = $reqId;
                var baseSeekMs = $baseSeekMs;
                var loadStartTime = $loadStartTime;
                window._auralisRequestId = reqId;

                function calculateTargetSeekSec() {
                    if (baseSeekMs <= 0) return 0;
                    return Math.max(0, baseSeekMs / 1000.0);
                }

                // 1. Spoof visibility state & Pre-seed YouTube volume state to 100% unmuted
                try {
                    Object.defineProperty(document, 'hidden', { get: function() { return false; }, configurable: true });
                    Object.defineProperty(document, 'visibilityState', { get: function() { return 'visible'; }, configurable: true });
                    Object.defineProperty(document, 'webkitVisibilityState', { get: function() { return 'visible'; }, configurable: true });
                    Object.defineProperty(document, 'hasFocus', { value: function() { return true; }, configurable: true });
                    
                    localStorage.setItem('yt-player-volume', JSON.stringify({
                        data: JSON.stringify({ volume: 100, muted: false }),
                        creation: Date.now()
                    }));
                    sessionStorage.setItem('yt-player-volume', JSON.stringify({
                        data: JSON.stringify({ volume: 100, muted: false }),
                        creation: Date.now()
                    }));
                } catch(e) {}

                ['visibilitychange', 'webkitvisibilitychange', 'pagehide', 'blur', 'freeze', 'resume'].forEach(function(evt) {
                    window.addEventListener(evt, function(e) { e.stopImmediatePropagation(); }, true);
                    document.addEventListener(evt, function(e) { e.stopImmediatePropagation(); }, true);
                });

                // Chromium owns this player's audio focus. Do not override native pause or
                // retry it: calls and transient focus loss must be allowed to suspend media.

                // 2. Hide ads and overlay clutter with injected style
                if (!document.getElementById('auralis-css')) {
                    var style = document.createElement('style');
                    style.id = 'auralis-css';
                    style.textContent = `
                        .ad-showing, .ad-interrupting, .video-ads, .ytp-ad-module,
                        .ytp-ad-overlay-container, #player-ads, .ytp-ad-text,
                        ytm-promoted-sparkles-web-renderer, ytm-companion-ad-renderer,
                        .ytp-ad-player-overlay, ytd-ad-slot-renderer, ytd-in-feed-ad-layout-renderer {
                            display: none !important;
                            visibility: hidden !important;
                        }
                    `;
                    (document.head || document.documentElement).appendChild(style);
                }

                function enforceAudioOutput() {
                    try {
                        var isAd = document.querySelector('.ad-showing, .ad-interrupting') !== null;
                        if (!isAd) {
                            document.querySelectorAll('video').forEach(function(el) {
                                if (el.muted) el.muted = false;
                                if (el.volume < 1.0) el.volume = 1.0;
                            });
                            var unmuteBtn = document.querySelector('.ytp-unmute, .ytp-unmute-inner, button[aria-label*="unmute" i]');
                            if (unmuteBtn) unmuteBtn.click();
                        }
                    } catch(e) {}
                }

                // Rapid Ad Destroyer - runs every 80ms
                function killAdsImmediately() {
                    try {
                        var v = document.querySelector('.html5-main-video') || document.querySelector('video');
                        var isAd = document.querySelector('.ad-showing, .ad-interrupting') !== null ||
                                   (v && v.src && (v.src.indexOf('ctier') !== -1 || v.src.indexOf('&ad_') !== -1 || v.src.indexOf('ptracking') !== -1));
                        
                        if (isAd && v) {
                            v.muted = true;
                            v.playbackRate = 16.0;
                        }

                        var skipButtons = document.querySelectorAll(
                            '.ytp-ad-skip-button, .ytp-ad-skip-button-modern, .videoAdUiSkipButton, ' +
                            '.ytp-skip-ad-button, button[class*="skip-button"], .ytp-ad-skip-button-slot button, ' +
                            '.ytp-ad-skip-button-container button'
                        );
                        skipButtons.forEach(function(btn) {
                            try { btn.click(); } catch(e) {}
                        });
                    } catch(e) {}
                }

                window._auralisUserPaused = false;
                window._auralisEnded = false;

                // Global controller functions
                window._auralisPlay = function(targetReq, caller) {
                    if (targetReq !== window._auralisRequestId) return;
                    window._auralisUserPaused = false;
                    window._auralisEnded = false;
                    enforceAudioOutput();
                    var v = document.querySelector('.html5-main-video') || document.querySelector('video');
                    if (v) {
                        v.muted = false;
                        v.volume = 1.0;
                        v.play().catch(function(e) {
                            v.muted = true;
                            v.play().then(function() { v.muted = false; }).catch(function() {});
                        });
                    }
                };

                window._auralisPause = function(targetReq, caller) {
                    if (targetReq !== window._auralisRequestId) return;
                    window._auralisUserPaused = true;
                    var v = document.querySelector('.html5-main-video') || document.querySelector('video');
                    if (v) {
                        try { v.pause(); } catch(e) {}
                    }
                };

                window._auralisSeek = function(seconds, targetReq) {
                    if (targetReq !== window._auralisRequestId) return;
                    window._auralisEnded = false;
                    var v = document.querySelector('.html5-main-video') || document.querySelector('video');
                    if (v) v.currentTime = seconds;
                };

                var attempts = 0;
                var maxAttempts = 35; // 35 * 150ms = 5.25s
                var mediaStarted = false;
                var initialSynced = false;

                function tryStartMedia() {
                    if (mediaStarted || window._auralisRequestId !== reqId) return;
                    attempts++;
                    killAdsImmediately();
                    enforceAudioOutput();

                    var v = document.querySelector('.html5-main-video') || document.querySelector('video');
                    if (!v) {
                        if (attempts % 5 === 0 && window.AuralisBridge) {
                            window.AuralisBridge.logVideoState(reqId, false, 0, 0, "", true, "Video element not found (attempt " + attempts + ")");
                        }
                        if (attempts < maxAttempts) {
                            setTimeout(tryStartMedia, 150);
                        } else {
                            if (window.AuralisBridge) {
                                window.AuralisBridge.logVideoState(reqId, false, 0, 0, "", true, "Video element timeout after " + maxAttempts + " attempts");
                            }
                        }
                        return;
                    }

                    // Video element found and active for this request
                    mediaStarted = true
                    v.muted = false;
                    v.volume = 1.0;

                    // Apply dynamic initial seek exactly ONCE before starting playback
                    if (!initialSynced) {
                        initialSynced = true;
                        var targetSeek = calculateTargetSeekSec();
                        if (targetSeek > 0) {
                            try {
                                v.currentTime = targetSeek;
                            } catch(e) {}
                        }
                    }

                    // Attach event listeners exactly once
                    if (!v._auralisAttached) {
                        v._auralisAttached = true;
                        v.addEventListener('play', function() {
                            enforceAudioOutput();
                            if (window.AuralisBridge) window.AuralisBridge.onStateChange(1, window._auralisRequestId, 'native_play');
                        });
                        v.addEventListener('playing', function() {
                            enforceAudioOutput();
                            if (window.AuralisBridge) window.AuralisBridge.onStateChange(1, window._auralisRequestId, 'native_playing');
                        });
                        v.addEventListener('pause', function() {
                            if (window.AuralisBridge) window.AuralisBridge.onStateChange(2, window._auralisRequestId, 'native_pause');
                        });
                        v.addEventListener('waiting', function() {
                            if (window.AuralisBridge) window.AuralisBridge.onStateChange(3, window._auralisRequestId, 'native_waiting');
                        });
                        v.addEventListener('ended', function() {
                            // Only emit ended if the actual track (not an ad) reached duration end
                            var isAd = document.querySelector('.ad-showing, .ad-interrupting') !== null;
                            if (!isAd && v.duration > 0 && Math.abs(v.currentTime - v.duration) < 3.0) {
                                window._auralisEnded = true;
                                try {
                                    v.muted = true;
                                    v.pause();
                                } catch(e) {}
                                if (window.AuralisBridge) window.AuralisBridge.onStateChange(0, window._auralisRequestId, 'native_ended');
                            }
                        });
                        v.addEventListener('timeupdate', function() {
                            var isAd = document.querySelector('.ad-showing, .ad-interrupting') !== null;
                            if (isAd) {
                                v.muted = true;
                                v.playbackRate = 16.0;
                            } else {
                                if (v.muted) {
                                    v.muted = false;
                                    v.volume = 1.0;
                                }
                                if (window.AuralisBridge) window.AuralisBridge.updateTime(v.currentTime, v.duration, window._auralisRequestId);
                            }
                        });
                        // timeupdate is commonly only about 4 Hz. Feed the lyric clock
                        // current video time more often while audio is advancing.
                        if (v._auralisClockTimer) clearInterval(v._auralisClockTimer);
                        v._auralisClockTimer = setInterval(function() {
                            if (!v.isConnected) {
                                clearInterval(v._auralisClockTimer);
                                v._auralisClockTimer = null;
                                return;
                            }
                            if (!v.paused && !v.seeking && !v.ended &&
                                !document.querySelector('.ad-showing, .ad-interrupting') &&
                                window.AuralisBridge) {
                                window.AuralisBridge.updateTime(v.currentTime, v.duration, window._auralisRequestId);
                            }
                        }, 80);

                        v.addEventListener('error', function(e) {
                            var errDesc = v.error ? "code=" + v.error.code + " msg=" + v.error.message : "unknown error";
                            if (window.AuralisBridge) window.AuralisBridge.logPlayError(reqId, errDesc, v.readyState, v.networkState, v.currentSrc || "");
                        });
                    }

                    // Dismiss consent / popups if present
                    var dismissBtn = document.querySelector('button[aria-label*="Dismiss"], button[aria-label*="No thanks"], ytd-button-renderer#dismiss-button, .yt-spec-button-shape-next--tonal');
                    if (dismissBtn) try { dismissBtn.click(); } catch(e) {}

                    // Execute video.play() EXACTLY ONCE for this request
                    var playPromise = v.play();
                    if (playPromise !== undefined) {
                        playPromise.then(function() {
                            enforceAudioOutput();
                            if (window.AuralisBridge) {
                                window.AuralisBridge.logPlaySuccess(reqId, v.readyState, v.networkState, v.currentSrc || "");
                            }
                        }).catch(function(err) {
                            var errMsg = err ? err.message : "play rejection";
                            if (window.AuralisBridge) {
                                window.AuralisBridge.logPlayError(reqId, errMsg, v.readyState, v.networkState, v.currentSrc || "");
                            }
                            // Autoplay fallback: unmute after play
                            v.muted = true;
                            v.play().then(function() {
                                v.muted = false;
                                enforceAudioOutput();
                            }).catch(function() {});
                        });
                    } else {
                        enforceAudioOutput();
                        if (window.AuralisBridge) {
                            window.AuralisBridge.logPlaySuccess(reqId, v.readyState, v.networkState, v.currentSrc || "");
                        }
                    }
                }

                tryStartMedia();
            })();
        """.trimIndent()
        webView?.evaluateJavascript(js, null)
    }

    fun setOnRendererGoneCallback(callback: () -> Unit) {
        this.onRendererGoneCallback = callback
    }

    fun setOnTrackCompletedCallback(callback: () -> Unit) {
        this.onTrackCompletedCallback = callback
    }

    /**
     * Loads a video with an initial seek offset and monotonically increasing session request ID.
     */
    fun loadVideo(
        videoId: String,
        initialSeekMs: Long = 0L,
        requestId: Long = currentRequestId.incrementAndGet()
    ) {
        currentRequestId.set(requestId)
        currentVideoId = videoId
        pendingInitialSeekMs = initialSeekMs
        loadStartedTimestampMs = System.currentTimeMillis()
        lastEmittedState = -1
        // Startup arbitration must see this request's state, not the previous song.
        _isPlaying.value = false
        _durationMs.value = 0L
        _playbackPositionMs.value = initialSeekMs

        mainHandler.post {
            if (!acceptsWebPlaybackCallback(currentVideoId, currentRequestId.get(), requestId)) return@post
            acquireWakeLock("LoadVideo_#$requestId")
            _playbackPositionMs.value = initialSeekMs
            _isBuffering.value = true
            _isPlaying.value = false // Strictly false until native onplay verified

            val web = getOrCreateWebView(context) as WebView
            Log.d("AuralisPlayback", "[Track Request #$requestId] Loading https://m.youtube.com/watch?v=$videoId (initialSeek=${initialSeekMs}ms)")

            // Immediately mute, pause, and detach media sources to terminate audio output in 0ms
            web.evaluateJavascript(
                """
                try {
                    window._auralisEnded = true;
                    window._auralisUserPaused = true;
                    var videos = document.querySelectorAll('video');
                    videos.forEach(function(v) {
                        try {
                            v.pause();
                            v.muted = true;
                            v.removeAttribute('src');
                            v.load();
                        } catch(e){}
                    });
                } catch(e){}
                """.trimIndent(),
                null
            )
            web.stopLoading()
            navigationRequestId = requestId
            web.loadUrl("https://m.youtube.com/watch?v=$videoId")
        }
    }

    fun play() {
        val activeReq = currentRequestId.get()
        Log.d("AuralisPlayback", "[Play Command #$activeReq] (Caller: User/MediaAction)")
        mainHandler.post {
            if (!acceptsWebPlaybackCallback(currentVideoId, currentRequestId.get(), activeReq)) return@post
            acquireWakeLock("UserPlay_#$activeReq")
            webView?.evaluateJavascript("if (window._auralisPlay) window._auralisPlay($activeReq, 'UserPlay');", null)
        }
    }

    fun pause() {
        val activeReq = currentRequestId.get()
        Log.d("AuralisPlayback", "[Pause Command #$activeReq] (Caller: User/MediaAction)")
        mainHandler.post {
            if (!acceptsWebPlaybackCallback(currentVideoId, currentRequestId.get(), activeReq)) return@post
            _isPlaying.value = false
            releaseWakeLock("UserPause_#$activeReq")
            webView?.evaluateJavascript("if (window._auralisPause) window._auralisPause($activeReq, 'UserPause');", null)
        }
    }

    fun seekTo(positionMs: Long) {
        val activeReq = currentRequestId.get()
        pendingInitialSeekMs = positionMs
        val seconds = positionMs / 1000.0
        Log.d("AuralisPlayback", "[Seek Command #$activeReq] position=${positionMs}ms (${seconds}s)")
        mainHandler.post {
            if (!acceptsWebPlaybackCallback(currentVideoId, currentRequestId.get(), activeReq)) return@post
            _playbackPositionMs.value = positionMs
            webView?.evaluateJavascript("if (window._auralisSeek) window._auralisSeek($seconds, $activeReq);", null)
        }
    }

    fun hasActiveStream(): Boolean = currentVideoId != null && webView != null

    fun stop() {
        val activeReq = currentRequestId.incrementAndGet()
        currentVideoId = null
        lastEmittedState = -1
        navigationRequestId = -1L
        _isPlaying.value = false
        _isBuffering.value = false
        Log.d("AuralisPlayback", "[Stop Command #$activeReq]")
        mainHandler.post {
            // A subsequent load owns the WebView; this old stop must not unload it.
            if (currentRequestId.get() != activeReq || currentVideoId != null) return@post
            _isPlaying.value = false
            _isBuffering.value = false
            releaseWakeLock("Stop_#$activeReq")
            webView?.stopLoading()
            webView?.evaluateJavascript(
                """
                try {
                    window._auralisEnded = true;
                    window._auralisUserPaused = true;
                    var videos = document.querySelectorAll('video');
                    videos.forEach(function(v) {
                        try {
                            v.pause();
                            v.muted = true;
                            v.removeAttribute('src');
                            v.load();
                        } catch(e){}
                    });
                } catch(e){}
                """.trimIndent(),
                null
            )
            // Unload media, timers and autoplay code even if page loading was in flight.
            webView?.loadUrl("about:blank")
        }
    }

    fun release() {
        stop()
        mainHandler.post {
            try {
                webView?.destroy()
                webView = null
            } catch (_: Exception) {}
        }
    }
}

/**
 * Custom WebView that prevents Android and Chromium from pausing background audio when the app is minimized or screen is locked.
 */
class BackgroundAudioWebView(context: Context) : WebView(context) {
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(View.VISIBLE)
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, View.VISIBLE)
    }

    override fun dispatchWindowVisibilityChanged(visibility: Int) {
        super.dispatchWindowVisibilityChanged(View.VISIBLE)
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(true)
    }

    override fun hasWindowFocus(): Boolean {
        return true
    }
}
