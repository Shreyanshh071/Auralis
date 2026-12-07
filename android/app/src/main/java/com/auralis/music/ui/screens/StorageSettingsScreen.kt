package com.auralis.music.ui.screens

import com.auralis.music.R
import com.auralis.music.ui.i18n.str

import android.view.HapticFeedbackConstants
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import com.auralis.music.ui.theme.dynamicPrimary
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.auralis.music.data.datastore.StorageDataStore
import com.auralis.music.data.datastore.StorageSettings
import com.auralis.music.data.download.AuralisDownloadManager
import com.auralis.music.util.StorageUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun StorageSettingsScreen(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val dataStore = remember { StorageDataStore(context) }
    val settings by dataStore.settingsFlow.collectAsState(initial = StorageSettings())

    var showClearDownloadsConfirm by remember { mutableStateOf(false) }

    var downloadedBytes by remember { mutableLongStateOf(0L) }
    var songCacheBytes by remember { mutableLongStateOf(0L) }
    var imageCacheBytes by remember { mutableLongStateOf(0L) }
    var motionCacheBytes by remember { mutableLongStateOf(0L) }
    var tempCacheBytes by remember { mutableLongStateOf(0L) }
    var lyricsCacheCount by remember { mutableIntStateOf(0) }

    val refreshStorageMetrics: () -> Unit = {
        scope.launch(Dispatchers.IO) {
            val dBytes = StorageUtils.getDownloadedSongsSizeBytes()
            val sBytes = StorageUtils.getSongCacheSizeBytes(context)
            val iBytes = StorageUtils.getImageCacheSizeBytes(context)
            val mBytes = StorageUtils.getMotionCacheSizeBytes(context)
            val tBytes = StorageUtils.getTempCacheSizeBytes(context)
            val lCount = StorageUtils.getLyricsCacheCount(context)
            withContext(Dispatchers.Main) {
                downloadedBytes = dBytes
                songCacheBytes = sBytes
                imageCacheBytes = iBytes
                motionCacheBytes = mBytes
                tempCacheBytes = tBytes
                lyricsCacheCount = lCount
            }
        }
    }

    LaunchedEffect(Unit) {
        refreshStorageMetrics()
    }

    val primaryColor = MaterialTheme.dynamicPrimary

    // Song cache steps: 512 MB, 1.1 GB, 2.2 GB, 5.5 GB, 11 GB, Unlimited (22 GB)
    val songCacheOptions = remember {
        listOf(
            512 to "512 MB",
            1100 to "1.1 GB",
            2200 to "2.2 GB",
            5500 to "5.5 GB",
            11000 to "11 GB",
            22000 to str(R.string.unlimited)
        )
    }

    // Image cache steps: 128 MB, 256 MB, 537 MB, 1.0 GB, 2.0 GB
    val imageCacheOptions = remember {
        listOf(
            128 to "128 MB",
            256 to "256 MB",
            537 to "537 MB",
            1074 to "1.0 GB",
            2148 to "2.0 GB"
        )
    }

    val currentSongCacheIndex = remember(settings.maxSongCacheSizeMb) {
        val idx = songCacheOptions.indexOfFirst { it.first == settings.maxSongCacheSizeMb }
        if (idx >= 0) idx else 1 // Default 1.1 GB
    }

    val currentImageCacheIndex = remember(settings.maxImageCacheSizeMb) {
        val idx = imageCacheOptions.indexOfFirst { it.first == settings.maxImageCacheSizeMb }
        if (idx >= 0) idx else 2 // Default 537 MB
    }

    val motionCacheOptions = remember {
        listOf(
            128 to "128 MB",
            256 to "256 MB",
            400 to "400 MB",
            750 to "750 MB",
            1024 to "1.0 GB",
            2048 to "2.0 GB"
        )
    }

    val currentMotionCacheIndex = remember(settings.maxMotionCacheSizeMb) {
        val idx = motionCacheOptions.indexOfFirst { it.first == settings.maxMotionCacheSizeMb }
        if (idx >= 0) idx else 2 // Default 400 MB
    }

    SettingsPage(progressiveBlur = true, title = str(R.string.storage), onBack = onDismiss, modifier = modifier) {
        // 1. STORAGE (DOWNLOADS)
        item {
            SettingsGroup(str(R.string.storage)) {
                // Downloaded Songs
                SettingsRow(
                    icon = Icons.Default.Storage,
                    title = str(R.string.downloaded_songs),
                    subtitle = StorageUtils.formatBytes(downloadedBytes),
                    onClick = {
                        refreshStorageMetrics()
                    }
                )

                // Clear all downloads
                SettingsRow(
                    icon = Icons.Default.DeleteOutline,
                    title = str(R.string.clear_all_downloads),
                    subtitle = null,
                    onClick = {
                        showClearDownloadsConfirm = true
                    }
                )
            }
        }

        // 2. SONG CACHE
        item {
            SettingsGroup(str(R.string.song_cache)) {
                // Enable song cache switch
                SettingsSwitchRow(
                    icon = Icons.Default.Autorenew,
                    title = str(R.string.enable_song_cache),
                    subtitle = str(R.string.automatically_cache_songs_for_faster_fut),
                    checked = settings.songCacheEnabled,
                    onCheckedChange = { isChecked ->
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        scope.launch {
                            dataStore.setSongCacheEnabled(isChecked)
                        }
                    }
                )

                // Max song cache size slider
                AnimatedVisibility(visible = settings.songCacheEnabled) {
                    StorageStepSliderCard(
                        icon = Icons.Default.Autorenew,
                        title = str(R.string.max_song_cache_size),
                        options = songCacheOptions,
                        currentStep = currentSongCacheIndex,
                        onStepChange = { newStep ->
                            val sizeMb = songCacheOptions[newStep].first
                            scope.launch(Dispatchers.IO) {
                                dataStore.setMaxSongCacheSizeMb(sizeMb)
                                kotlinx.coroutines.delay(150)
                                refreshStorageMetrics()
                            }
                        },
                        usedBytes = songCacheBytes,
                        maxBytes = songCacheOptions[currentSongCacheIndex].first * 1024L * 1024L
                    )
                }

                // Clear song cache
                SettingsRow(
                    icon = Icons.Default.DeleteSweep,
                    title = str(R.string.clear_song_cache),
                    subtitle = "Includes standard & Lossless (FLAC) streams — larger limits reuse more cached FLAC tracks",
                    onClick = {
                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        scope.launch(Dispatchers.IO) {
                            val freed = StorageUtils.clearSongCache(context)
                            val freedStr = StorageUtils.formatBytes(freed)
                            withContext(Dispatchers.Main) {
                                refreshStorageMetrics()
                                Toast.makeText(context, str(R.string.song_cache_cleared_x_freed, freedStr), Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                )
            }
        }

        // 3. IMAGE CACHE
        item {
            SettingsGroup(str(R.string.image_cache)) {
                // Max image cache size slider
                StorageStepSliderCard(
                    icon = Icons.Default.ImageSearch,
                    title = str(R.string.max_image_cache_size),
                    options = imageCacheOptions,
                    currentStep = currentImageCacheIndex,
                    onStepChange = { newStep ->
                        val sizeMb = imageCacheOptions[newStep].first
                        scope.launch(Dispatchers.IO) {
                            dataStore.setMaxImageCacheSizeMb(sizeMb)
                            StorageUtils.applyImageCacheLimit(context, sizeMb)
                            refreshStorageMetrics()
                        }
                    },
                    usedBytes = imageCacheBytes,
                    maxBytes = imageCacheOptions[currentImageCacheIndex].first * 1024L * 1024L
                )

                // Clear image cache
                SettingsRow(
                    icon = Icons.Default.DeleteSweep,
                    title = str(R.string.clear_image_cache),
                    subtitle = null,
                    onClick = {
                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        scope.launch(Dispatchers.IO) {
                            val freed = StorageUtils.clearImageCache(context)
                            val freedStr = StorageUtils.formatBytes(freed)
                            withContext(Dispatchers.Main) {
                                refreshStorageMetrics()
                                Toast.makeText(context, str(R.string.image_cache_cleared_x_freed, freedStr), Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                )
            }
        }

        // 4. CANVAS & ANIMATED COVERS CACHE
        item {
            SettingsGroup("Canvas & animated covers") {
                StorageStepSliderCard(
                    icon = Icons.Default.SlowMotionVideo,
                    title = "Max motion cache size",
                    options = motionCacheOptions,
                    currentStep = currentMotionCacheIndex,
                    onStepChange = { newStep ->
                        val sizeMb = motionCacheOptions[newStep].first
                        scope.launch(Dispatchers.IO) {
                            dataStore.setMaxMotionCacheSizeMb(sizeMb)
                            StorageUtils.applyMotionCacheLimit(context, sizeMb)
                            refreshStorageMetrics()
                        }
                    },
                    usedBytes = motionCacheBytes,
                    maxBytes = motionCacheOptions[currentMotionCacheIndex].first * 1024L * 1024L
                )
                SettingsRow(
                    icon = Icons.Default.DeleteSweep,
                    title = "Clear Canvas & animated covers",
                    subtitle = "Spotify Canvas loops and Apple/TIDAL motion covers",
                    onClick = {
                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        scope.launch(Dispatchers.IO) {
                            val freed = StorageUtils.clearMotionCache(context)
                            val freedStr = StorageUtils.formatBytes(freed)
                            withContext(Dispatchers.Main) {
                                refreshStorageMetrics()
                                Toast.makeText(context, "Motion cache cleared ($freedStr freed)", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                )
            }
        }

        // 5. LYRICS & TEMPORARY CACHE
        item {
            SettingsGroup("Lyrics & temporary files") {
                SettingsRow(
                    icon = Icons.Default.Lyrics,
                    title = "Clear online lyrics cache",
                    subtitle = if (lyricsCacheCount > 0) {
                        "$lyricsCacheCount cached tracks • Imported lyrics stay safe"
                    } else {
                        "No cached online lyrics • Imported lyrics stay safe"
                    },
                    onClick = {
                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        scope.launch(Dispatchers.IO) {
                            val cleared = StorageUtils.clearLyricsCache(context)
                            withContext(Dispatchers.Main) {
                                refreshStorageMetrics()
                                Toast.makeText(context, "Cleared $cleared cached lyrics entries", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                )
                SettingsRow(
                    icon = Icons.Default.CleaningServices,
                    title = "Clear temporary files",
                    subtitle = "${StorageUtils.formatBytes(tempCacheBytes)} • Updates, shared cards & artwork temps",
                    onClick = {
                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        scope.launch(Dispatchers.IO) {
                            val freed = StorageUtils.clearTempCache(context)
                            val freedStr = StorageUtils.formatBytes(freed)
                            withContext(Dispatchers.Main) {
                                refreshStorageMetrics()
                                Toast.makeText(context, "Temporary files cleared ($freedStr freed)", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                )
            }
        }
    }

    // ── CONFIRMATION DIALOG: CLEAR ALL DOWNLOADS ──
    if (showClearDownloadsConfirm) {
        com.auralis.music.ui.components.AuralisConfirmDialog(
            title = str(R.string.clear_all_downloads_3),
            message = str(R.string.this_will_permanently_delete_all_downloa),
            confirmLabel = str(R.string.clear_all),
            onDismiss = { showClearDownloadsConfirm = false },
            onConfirm = {
                        showClearDownloadsConfirm = false
                        AuralisDownloadManager.clearAllDownloads()
                        refreshStorageMetrics()
                    },
        )
    }
}

@Composable
private fun StorageStepSliderCard(
    icon: ImageVector,
    title: String,
    options: List<Pair<Int, String>>,
    currentStep: Int,
    onStepChange: (Int) -> Unit,
    usedBytes: Long,
    maxBytes: Long
) {
    val density = LocalDensity.current
    val view = LocalView.current
    val iconBg = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
    val primaryColor = MaterialTheme.colorScheme.primary
    val trackBgColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f)

    val stepCount = options.size
    var localStep by remember(currentStep) { mutableIntStateOf(currentStep) }
    var isDragging by remember { mutableStateOf(false) }

    val stepFraction = if (stepCount > 1) localStep.toFloat() / (stepCount - 1).toFloat() else 0f
    val animatedFraction by animateFloatAsState(
        targetValue = stepFraction,
        animationSpec = tween(durationMillis = if (isDragging) 40 else 180),
        label = "stepSliderFraction"
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(14.dp)
    ) {
        // Header Row: Icon + Title + Value Label
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(iconBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = primaryColor,
                    modifier = Modifier.size(22.dp)
                )
            }

            Spacer(modifier = Modifier.width(16.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    fontSize = 15.sp
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = options.getOrNull(localStep)?.second ?: "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // ── STEP SEGMENTED SLIDER CANVAS (BUTTER-SMOOTH) ──
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp)
                .pointerInput(stepCount) {
                    detectTapGestures { offset ->
                        val width = size.width.toFloat()
                        if (width > 0f && stepCount > 1) {
                            val rawFraction = (offset.x / width).coerceIn(0f, 1f)
                            val targetStep = kotlin.math.round(rawFraction * (stepCount - 1)).toInt().coerceIn(0, stepCount - 1)
                            if (targetStep != localStep) {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                localStep = targetStep
                                onStepChange(targetStep)
                            }
                        }
                    }
                }
                .pointerInput(stepCount) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            isDragging = true
                            val width = size.width.toFloat()
                            if (width > 0f && stepCount > 1) {
                                val rawFraction = (offset.x / width).coerceIn(0f, 1f)
                                val targetStep = kotlin.math.round(rawFraction * (stepCount - 1)).toInt().coerceIn(0, stepCount - 1)
                                if (targetStep != localStep) {
                                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                    localStep = targetStep
                                }
                            }
                        },
                        onDragEnd = {
                            isDragging = false
                            onStepChange(localStep)
                        },
                        onDragCancel = {
                            isDragging = false
                            onStepChange(localStep)
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            val width = size.width.toFloat()
                            if (width > 0f && stepCount > 1) {
                                val rawFraction = (change.position.x / width).coerceIn(0f, 1f)
                                val targetStep = kotlin.math.round(rawFraction * (stepCount - 1)).toInt().coerceIn(0, stepCount - 1)
                                if (targetStep != localStep) {
                                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                    localStep = targetStep
                                }
                            }
                        }
                    )
                }
        ) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val w = size.width
                val h = size.height
                val centerY = h / 2f
                val trackHeightPx = with(density) { 16.dp.toPx() }
                val trackRadiusPx = with(density) { 8.dp.toPx() }
                val thumbWidthPx = with(density) { 5.dp.toPx() }
                val thumbHeightPx = with(density) { 26.dp.toPx() }
                val dotRadiusPx = with(density) { 2.2.dp.toPx() }

                // 1. Background Inactive Capsule Track
                drawRoundRect(
                    color = trackBgColor,
                    topLeft = Offset(0f, centerY - trackHeightPx / 2f),
                    size = Size(w, trackHeightPx),
                    cornerRadius = CornerRadius(trackRadiusPx, trackRadiusPx)
                )

                // 2. Active Filled Capsule Track (Left)
                val activeWidth = (w * animatedFraction).coerceIn(0f, w)
                if (activeWidth > 0f) {
                    drawRoundRect(
                        color = primaryColor,
                        topLeft = Offset(0f, centerY - trackHeightPx / 2f),
                        size = Size(activeWidth, trackHeightPx),
                        cornerRadius = CornerRadius(trackRadiusPx, trackRadiusPx)
                    )
                }

                // 3. Discrete Step Dots (●)
                if (stepCount > 1) {
                    for (i in 0 until stepCount) {
                        val dotX = (i.toFloat() / (stepCount - 1).toFloat()) * w
                        val isInsideActive = dotX <= activeWidth
                        drawCircle(
                            color = if (isInsideActive) Color.Black.copy(alpha = 0.65f) else primaryColor.copy(alpha = 0.85f),
                            radius = dotRadiusPx,
                            center = Offset(dotX.coerceIn(dotRadiusPx + 4f, w - dotRadiusPx - 4f), centerY)
                        )
                    }
                }

                // 4. Vertical Divider Thumb Bar
                val thumbX = (activeWidth - thumbWidthPx / 2f).coerceIn(0f, w - thumbWidthPx)
                drawRoundRect(
                    color = primaryColor,
                    topLeft = Offset(thumbX, centerY - thumbHeightPx / 2f),
                    size = Size(thumbWidthPx, thumbHeightPx),
                    cornerRadius = CornerRadius(thumbWidthPx / 2f, thumbWidthPx / 2f)
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // ── THIN REAL USAGE PROGRESS BAR & STATS TEXT ──
        val usageFraction = if (maxBytes > 0L) (usedBytes.toFloat() / maxBytes.toFloat()).coerceIn(0f, 1f) else 0f
        val usedFormatted = StorageUtils.formatBytes(usedBytes)
        val maxFormatted = StorageUtils.formatBytes(maxBytes)

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(usageFraction)
                    .clip(RoundedCornerShape(2.dp))
                    .background(primaryColor.copy(alpha = 0.70f))
            )
        }

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = "$usedFormatted / $maxFormatted",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 11.sp
        )
    }
}
