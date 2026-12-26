package com.auralis.music.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.auralis.music.R
import com.auralis.music.data.network.UpdateChecker
import com.auralis.music.data.network.UpdateInfo
import com.auralis.music.ui.glass.LocalLiquidGlass
import com.auralis.music.ui.glass.glassContentColor
import com.auralis.music.ui.glass.liquidGlassDialog
import com.auralis.music.ui.i18n.str
import com.auralis.music.ui.theme.dynamicPrimary
import com.auralis.music.ui.theme.surfaceEntrance

@Composable
internal fun UpdateOfferDialog(info: UpdateInfo) {
    val context = LocalContext.current
    val phase by UpdateFlow.phase.collectAsState()
    val download = (phase as? UpdatePhase.Downloading)?.takeIf { it.info.latestVersion == info.latestVersion }
    val ready = (phase as? UpdatePhase.ReadyToInstall)?.info?.latestVersion == info.latestVersion
    val glass = LocalLiquidGlass.current
    val page = LocalView.current
    val shape = RoundedCornerShape(32.dp)
    val colors = MaterialTheme.colorScheme
    val ink = glass?.let { glassContentColor(it.isDark) } ?: colors.onSurface
    val accent = MaterialTheme.dynamicPrimary
    val notes = remember(info.releaseNotes) {
        info.releaseNotes?.lines()?.filterNot { it.trimStart().startsWith("Download **") }
            ?.joinToString("\n")?.trim()
    }
    Dialog(onDismissRequest = UpdateChecker::clearOffer, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp), contentAlignment = Alignment.Center) {
            val surface = if (glass != null) Modifier.liquidGlassDialog(glass, shape, page)
                else Modifier.background(colors.surfaceContainerHigh.copy(alpha = .96f))
            Column(
                Modifier.widthIn(max = 440.dp).fillMaxWidth().heightIn(max = maxHeight * .88f)
                    .surfaceEntrance().clip(shape).then(surface)
                    .background(Brush.linearGradient(listOf(accent.copy(alpha = .13f), Color.Transparent)))
                    .border(1.dp, Color.White.copy(alpha = .19f), shape).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    Text(str(if (ready) R.string.update_ready_title else R.string.update_offer_title),
                        color = ink, fontWeight = FontWeight.Bold, fontSize = 22.sp)
                    val size = info.downloadSizeBytes?.let { "  ·  " + formatSize(it) }.orEmpty()
                    Text("Auralis v${info.currentVersion} → v${info.latestVersion}$size",
                        Modifier.padding(top = 5.dp), color = ink.copy(alpha = .76f), fontSize = 13.sp)
                    HorizontalDivider(Modifier.padding(vertical = 16.dp), color = ink.copy(alpha = .13f))
                    Text(str(R.string.update_changes), color = accent, fontSize = 16.sp,
                        fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 10.dp))
                    ReleaseNotes(notes, ink, accent)
                }
                HorizontalDivider(color = ink.copy(alpha = .13f))
                if (download != null) {
                    val fraction = download.fraction
                    val percent = ((fraction ?: 0f) * 100).toInt()
                    val label = when {
                        download.error != null -> download.error
                        download.paused -> str(R.string.update_paused_title)
                        fraction == null -> str(R.string.update_downloading_title)
                        else -> str(R.string.update_downloading_progress, percent)
                    }
                    Text(label, color = ink, fontSize = 14.sp, maxLines = 2)
                    WavyUpdateProgress(fraction, accent, animate = !download.paused)
                } else if (ready && UpdateChecker.needsInstallPermission(context)) {
                    Text(str(R.string.update_permission_hint), color = ink, fontSize = 14.sp)
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextButton(onClick = UpdateChecker::clearOffer) {
                        Text(str(if (download == null) R.string.update_offer_later else R.string.update_hide), color = ink)
                    }
                    Button(
                        onClick = {
                            when {
                                ready -> UpdateFlow.install(context)
                                download?.paused == false -> UpdateFlow.pause()
                                else -> UpdateFlow.download(context, info, installWhenReady = false)
                            }
                        },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) {
                        Text(str(when {
                            ready -> R.string.update_install
                            download?.error != null -> R.string.retry
                            download?.paused == true -> R.string.update_resume
                            download != null -> R.string.pause
                            else -> R.string.download
                        }))
                    }
                }
                if (download == null && !ready) {
                    TextButton(onClick = { UpdateChecker.skipOffer(context, info) }, modifier = Modifier.fillMaxWidth()) {
                        Text(str(R.string.update_ignore_version), color = ink.copy(alpha = .8f), fontSize = 13.sp)
                    }
                }
            }
        }
    }
}
