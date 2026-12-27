package com.auralis.music.ui.tv

import android.app.Activity
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import com.auralis.music.ui.player.PlayerBackgroundStyle
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.input.key.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.auralis.music.BuildConfig
import com.auralis.music.data.connect.AuralisConnect
import com.auralis.music.data.datastore.SettingsDataStore
import com.auralis.music.data.service.SongCache
import com.auralis.music.domain.model.AudioQuality
import com.auralis.music.domain.model.PlayerSettings
import com.auralis.music.ui.viewmodel.AuthViewModel
import com.auralis.music.ui.viewmodel.PlayerUiState
import kotlinx.coroutines.*

internal class TvOptions(context: Context) {
    private val prefs = context.getSharedPreferences("tv_display", Context.MODE_PRIVATE)
    var compactRecents by mutableStateOf(prefs.getBoolean("compactRecents", false))
    var started by mutableStateOf(prefs.getBoolean("started", false))
    var lyrics by mutableStateOf(prefs.getBoolean("lyrics", true))
    var size by mutableIntStateOf(prefs.getInt("size", 24))
    var offset by mutableIntStateOf(prefs.getInt("offset", 0))
    var animated by mutableStateOf(prefs.getBoolean("animated", true))
    var reduced by mutableStateOf(prefs.getBoolean("reduced", false))
    var hide by mutableStateOf(prefs.getBoolean("hide", true))
    var canvas by mutableStateOf(prefs.getBoolean("canvas", true))

    var align by mutableStateOf(prefs.getString("align", "Left") ?: "Left")
    var blur by mutableStateOf(prefs.getBoolean("blur", true))
    var spicy by mutableStateOf(prefs.getBoolean("spicy", !prefs.contains("style")))
    private val backgrounds = listOf(PlayerBackgroundStyle.LIQUID, PlayerBackgroundStyle.GLOW_MOTION,
        PlayerBackgroundStyle.LIVE_MESH, PlayerBackgroundStyle.GRADIENT)
    var style by mutableStateOf(backgrounds.firstOrNull { it.name == prefs.getString("style", "") } ?: backgrounds.first())

    fun cycleBackground() {
        when {
            !animated -> { animated = true; spicy = true }
            spicy -> { spicy = false; style = backgrounds.first() }
            style == backgrounds.last() -> animated = false
            else -> style = backgrounds[backgrounds.indexOf(style) + 1]
        }
        save()
    }

    fun adjust(delta: Int) {
        offset = (offset + delta).coerceIn(-5000, 5000)
        save()
    }

    fun save() {
        prefs.edit().putBoolean("compactRecents", compactRecents).putBoolean("started", started).putBoolean("lyrics", lyrics)
            .putInt("size", size).putInt("offset", offset).putBoolean("animated", animated).putBoolean("spicy", spicy)
            .putString("align", align).putBoolean("blur", blur).putString("style", style.name)
            .putBoolean("reduced", reduced).putBoolean("hide", hide).putBoolean("canvas", canvas).apply()
    }
}

@Composable
internal fun TvWelcome(auth: AuthViewModel, options: TvOptions) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)) {
        androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(com.auralis.music.R.drawable.ic_auralis_header_logo),
            null, Modifier.size(65.dp))
        Text("Auralis", color = Color.White, fontSize = 34.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
        Heading("Listen on your TV")
        TvButton("Continue as guest", Modifier.focusRequester(focus)) {
            options.started = true
            options.save()
        }
        SignIn(auth, options)
    }
}

@Composable
private fun SignIn(auth: AuthViewModel, options: TvOptions) {
    val activity = LocalContext.current as Activity
    val account by auth.uiState.collectAsState()
    var phoneSignIn by remember { mutableStateOf(false) }
    val phoneButton = remember { FocusRequester() }
    var emailForm by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    fun complete() {
        options.started = true
        options.save()
        password = ""
    }
    if (emailForm) {
        BackHandler { emailForm = false; password = "" }
        val user = remember { FocusRequester() }
        val secret = remember { FocusRequester() }
        val submit = remember { FocusRequester() }
        val ready = email.isNotBlank() && password.isNotEmpty() && !account.isSyncing
        fun login() {
            if (ready) auth.signInWithEmail(email.trim(), password, ::complete)
        }
        LaunchedEffect(Unit) { user.requestFocus() }
        OutlinedTextField(email, { email = it }, Modifier.focusRequester(user).onPreviewKeyEvent {
            if (it.type == KeyEventType.KeyDown && it.key == Key.DirectionDown) {
                secret.requestFocus()
                true
            } else false
        }, label = { Text("Email") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
            keyboardActions = KeyboardActions(onNext = { secret.requestFocus() }))
        OutlinedTextField(password, { password = it }, Modifier.focusRequester(secret).onPreviewKeyEvent {
            when {
                it.type != KeyEventType.KeyDown -> false
                it.key == Key.DirectionUp -> { user.requestFocus(); true }
                it.key == Key.DirectionDown && ready -> { submit.requestFocus(); true }
                else -> false
            }
        }, label = { Text("Password") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { login() }),
            visualTransformation = PasswordVisualTransformation())
        TvButton("Sign in", Modifier.focusRequester(submit), enabled = ready, onClick = ::login)
    } else {
        TvButton("Sign in with phone", Modifier.focusRequester(phoneButton), enabled = !account.isSyncing) {
            phoneSignIn = true
        }
        TvButton("Sign in with Google", enabled = !account.isSyncing) { auth.signInWithGoogle(activity, ::complete) }
        TvButton("Sign in with email") { emailForm = true }
    }
    if (phoneSignIn) {
        TvPhoneSignIn(auth, onSuccess = {
            phoneSignIn = false
            complete()
        }, onDismiss = {
            phoneSignIn = false
            phoneButton.requestFocus()
        })
    }
    account.syncMessage?.let { Text(it, color = Muted, maxLines = 2) }
}

private enum class Section(val label: String) {
    ACCOUNT("Account & sync"), PLAYBACK("Playback"), LYRICS("Player & lyrics"),
    DISPLAY("Display"), DEVICES("Devices"), ABOUT("About & storage")
}

private fun Boolean.status() = if (this) "On" else "Off"

@Composable
internal fun TvSettings(auth: AuthViewModel, options: TvOptions, player: PlayerUiState,
    vm: com.auralis.music.ui.viewmodel.PlayerViewModel) {
    var sources by remember { mutableStateOf(false) }
    if (sources) LyricsSources(vm, player) { sources = false }
    var section by remember { mutableStateOf<Section?>(null) }
    val focus = remember { FocusRequester() }
    var lastSection by remember { mutableStateOf<Section?>(null) }
    val account by auth.uiState.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { SettingsDataStore(context.applicationContext) }
    val settings by store.settingsFlow.collectAsState(PlayerSettings())
    BackHandler(section != null) { section = null }
    LaunchedEffect(section) { if (section != null) focus.requestFocus() }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Heading(section?.label ?: "Settings")
        if (section != null) TvButton("All settings", Modifier.focusRequester(focus)) { section = null }
        LazyColumn(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            fun row(label: String, action: () -> Unit) {
                item {
                    NavItem(label, when (section) {
                        Section.ACCOUNT -> Icons.Default.Person
                        Section.PLAYBACK -> Icons.Default.Tune
                        Section.LYRICS -> Icons.Default.Mic
                        else -> Icons.Default.Settings
                    }, modifier = Modifier.background(Frost, RoundedCornerShape(11.dp)), click = action)
                }
            }
            fun option(label: String, action: () -> Unit) {
                row(label) { action(); options.save() }
            }
            when (section) {
                null -> items(Section.entries) { entry ->
                    val modifier = if (entry == lastSection) {
                        LaunchedEffect(Unit) {
                            focus.requestFocus()
                            lastSection = null
                        }
                        Modifier.focusRequester(focus)
                    } else Modifier
                    NavItem(entry.label, when (entry) {
                        Section.ACCOUNT -> Icons.Default.AccountCircle
                        Section.PLAYBACK -> Icons.Default.PlayCircle
                        Section.LYRICS -> Icons.Default.Mic
                        Section.DISPLAY -> Icons.Default.Tv
                        Section.DEVICES -> Icons.Default.Devices
                        Section.ABOUT -> Icons.Default.Info
                    }, modifier = modifier.background(Frost, RoundedCornerShape(11.dp))) {
                        lastSection = entry
                        section = entry
                    }
                }
                Section.ACCOUNT -> {
                    if (account.profile.uid.isBlank()) {
                        item { Column { SignIn(auth, options) } }
                    } else {
                        item { Text(account.profile.email, color = Color.White) }
                        row("Sync library now") { auth.syncLibraryNow() }
                        row("Automatic sync · ${account.profile.autoSyncOnWifi.status()}") {
                            auth.toggleAutoSync(!account.profile.autoSyncOnWifi)
                        }
                        row("Sign out") { auth.disconnectAccount() }
                        account.syncMessage?.let { item { Text(it, color = Muted) } }
                    }
                }
                Section.PLAYBACK -> {
                    row("Quality · ${settings.audioQuality.displayName}") {
                        val choices = AudioQuality.entries
                        scope.launch { store.setAudioQuality(choices[(settings.audioQuality.ordinal + 1) % choices.size]) }
                    }
                    row("Autoplay · ${settings.autoLoadMore.status()}") {
                        scope.launch { store.setAutoLoadMore(!settings.autoLoadMore) }
                    }
                    row("Restore queue · ${settings.persistentQueue.status()}") {
                        scope.launch { store.setPersistentQueue(!settings.persistentQueue) }
                    }
                    row("Crossfade · ${settings.crossfadeEnabled.status()}") {
                        scope.launch { store.setCrossfadeEnabled(!settings.crossfadeEnabled) }
                    }
                    if (settings.crossfadeEnabled) row("Crossfade duration · ${settings.crossfadeSeconds.toInt()} s") {
                        scope.launch { store.setCrossfadeSeconds((settings.crossfadeSeconds.toInt() % 12 + 1).toFloat()) }
                    }
                }
                Section.LYRICS -> {
                    if (player.currentTrack != null) row("Lyrics provider for current song") { sources = true }
                    option("Alignment · ${options.align}") {
                        options.align = when (options.align) { "Centre" -> "Left"; "Left" -> "Right"; else -> "Centre" }
                    }
                    option("Progressive blur · ${options.blur.status()}") { options.blur = !options.blur }
                    option("Open player with · " + if (options.lyrics) "Spicy lyrics" else "Artwork") {
                        options.lyrics = !options.lyrics
                    }
                    option("Lyrics size · ${options.size} sp") {
                        options.size = if (options.size >= 32) 18 else options.size + 2
                    }
                    item { Text("Lyrics timing   ${options.offset} ms", color = Color.White) }
                    option("Earlier by 100 ms") { options.offset = (options.offset + 100).coerceAtMost(5000) }
                    option("Later by 100 ms") { options.offset = (options.offset - 100).coerceAtLeast(-5000) }
                    option("Reset timing") { options.offset = 0 }
                }
                Section.DISPLAY -> {
                    option("Background · " + when { !options.animated -> "Blur"; options.spicy -> "Spicy Lyrics"; else -> options.style.displayName }) { options.cycleBackground() }
                    option("Spotify Canvas · ${options.canvas.status()}") { options.canvas = !options.canvas }
                    option("Animated artwork · ${options.animated.status()}") { options.animated = !options.animated }
                    option("Reduce motion · ${options.reduced.status()}") { options.reduced = !options.reduced }
                    option("Auto-hide player controls · ${options.hide.status()}") { options.hide = !options.hide }
                }
                Section.DEVICES -> item { Devices(account.profile.uid.isNotBlank()) }
                Section.ABOUT -> item { Storage(player) }
            }
        }
    }
}

@Composable
private fun Devices(signedIn: Boolean) {
    val enabled by AuralisConnect.deviceSyncEnabled.collectAsState()
    val connect by AuralisConnect.ui.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!signedIn) {
            Text("Sign in with the same Auralis account on your TV and phone to control playback.", color = Muted)
            return@Column
        }
        TvButton("Auralis Connect · ${enabled.status()}", enabled = AuralisConnect.deviceSyncAvailable) {
            AuralisConnect.setDeviceSyncEnabled(!enabled)
        }
        if (enabled) {
            TvButton("Refresh devices") { AuralisConnect.refresh() }
            connect.devices.forEach { row ->
                TvButton(row.label + if (row.isOutput) " · Playing here" else "", enabled = row.selectable) {
                    AuralisConnect.transferTo(row.device.id)
                }
            }
            connect.error?.let { Text(it, color = Muted) }
        }
    }
}

@androidx.media3.common.util.UnstableApi
@Composable
private fun Storage(player: PlayerUiState) {
    val context = LocalContext.current
    var clear by remember { mutableStateOf(false) }
    var bytes by remember { mutableLongStateOf(-1) }
    LaunchedEffect(clear) {
        bytes = withContext(Dispatchers.IO) {
            if (clear) SongCache.clear(context)
            SongCache.sizeBytes(context)
        }
        clear = false
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Auralis ${BuildConfig.VERSION_NAME}", color = Color.White)
        Text("Queue · ${player.queue.size} songs   /   " + when {
            player.isBuffering -> "Buffering"
            player.isPlaying -> "Playing"
            else -> "Idle"
        }, color = Muted)
        player.errorMessage?.let { Text(it, color = Muted) }
        if (bytes >= 0) TvButton("Clear streaming cache · ${bytes / 1048576} MB", enabled = bytes > 0 && !clear) {
            clear = true
        }
    }
}
