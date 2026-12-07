package com.auralis.music.ui.screens

import com.auralis.music.ui.i18n.str

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.auralis.music.R
import com.auralis.music.ui.components.ArtworkCard

import com.auralis.music.ui.theme.dynamicOnBackground
import com.auralis.music.ui.theme.dynamicPrimary

private const val GITHUB_REPO_URL = "https://github.com/Shreyanshh071/Auralis"
private const val AURALIS_WEBSITE_URL = "https://auralis-self-nu.vercel.app/"
private const val DEVELOPER_GITHUB_URL = "https://github.com/Shreyanshh071"
private const val DEVELOPER_AVATAR_URL = "https://avatars.githubusercontent.com/u/319473344?v=4&s=200"
private const val BUY_ME_A_CHAI_URL = "https://buymeachai.in/shreyanshh071"
private const val DEVELOPER_DISCORD_URL = "https://discordapp.com/users/1494604092083802263"

private val AboutCardShape = RoundedCornerShape(24.dp)
private val AboutButtonShape = RoundedCornerShape(20.dp)
private val VersionPillShape = RoundedCornerShape(12.dp)

/** GitHub login and, when set, a display-name string; the avatar and link come from the login. */
private data class Contributor(val login: String, val nameRes: Int? = null)

private val CONTRIBUTORS = listOf(
    Contributor("IshaanThakur09", R.string.ishaan_thakur),
    Contributor("sharthak-sev"),
    Contributor("blitzuu"),
)

private fun openExternalUrl(context: android.content.Context, url: String) {
    try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        context.startActivity(intent)
    } catch (_: Exception) {
        Toast.makeText(context, context.getString(R.string.unable_to_open_link), Toast.LENGTH_SHORT).show()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(
    onNavigateToUpdater: () -> Unit = {},
    hasActiveTrack: Boolean = false,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val onBackground = MaterialTheme.dynamicOnBackground
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val primaryColor = MaterialTheme.dynamicPrimary
    val outlineVariant = MaterialTheme.colorScheme.outlineVariant
    val outlineBorder = remember(outlineVariant) {
        BorderStroke(1.dp, outlineVariant.copy(alpha = 0.6f))
    }
    val cardColor = MaterialTheme.colorScheme.onBackground.copy(alpha = .07f)

    SettingsPage(title = str(R.string.about), onBack = onDismiss) {
        // ── 1. APP HERO HEADER ──
        item(key = "about_hero", contentType = "about_hero") {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                // Circular App Logo with Dark Container
                Box(
                    modifier = Modifier
                        .size(118.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF141414))
                        .border(1.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_auralis_logo),
                        contentDescription = str(R.string.auralis_logo),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CircleShape)
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                // App Title
                Text(
                    text = str(R.string.auralis),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = onBackground,
                    fontSize = 28.sp
                )

                Spacer(modifier = Modifier.height(8.dp))

                // Version Tags / Pills
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val currentVersion = remember { com.auralis.music.data.network.UpdateChecker.getCurrentVersion(context) }
                    Surface(
                        shape = VersionPillShape,
                        color = Color.Transparent,
                        border = outlineBorder
                    ) {
                        Text(
                            text = currentVersion,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                            fontSize = 11.sp
                        )
                    }

                    Surface(
                        shape = VersionPillShape,
                        color = Color.Transparent,
                        border = outlineBorder
                    ) {
                        Text(
                            text = "UNIVERSAL",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                            fontSize = 11.sp
                        )
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                // Social Icons Row
                Row(
                    horizontalArrangement = Arrangement.spacedBy(22.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SocialDrawableIconButton(
                        drawableRes = R.drawable.ic_github,
                        contentDescription = str(R.string.github),
                        onClick = { openExternalUrl(context, GITHUB_REPO_URL) }
                    )

                    SocialIconButton(
                        icon = Icons.Default.Language,
                        contentDescription = str(R.string.website),
                        onClick = { openExternalUrl(context, AURALIS_WEBSITE_URL) }
                    )

                    SocialIconButton(
                        icon = Icons.Default.LocalCafe,
                        contentDescription = str(R.string.buy_me_a_chai),
                        onClick = { openExternalUrl(context, BUY_ME_A_CHAI_URL) }
                    )
                }

                Spacer(modifier = Modifier.height(22.dp))

                // Action Buttons Row (Buy Me a Chai & Check for Updates)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = { openExternalUrl(context, BUY_ME_A_CHAI_URL) },
                        shape = AboutButtonShape,
                        border = outlineBorder,
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = onBackground
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.LocalCafe,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = str(R.string.buy_me_a_chai),
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    OutlinedButton(
                        onClick = onNavigateToUpdater,
                        shape = AboutButtonShape,
                        border = outlineBorder,
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = onBackground
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp)
                    ) {
                        Text(
                            text = str(R.string.check_for_updates),
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedButton(
                    onClick = {
                        try {
                            val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                            val clip = android.content.ClipData.newPlainText("Auralis diagnostic report", com.auralis.music.util.CrashDiagnostics.report(context))
                            clipboard.setPrimaryClip(clip)
                            Toast.makeText(context, str(R.string.diagnostic_report_copied), Toast.LENGTH_SHORT).show()
                        } catch (_: Exception) {}
                    },
                    shape = AboutButtonShape,
                    border = outlineBorder,
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = onBackground
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                ) {
                    Text(
                        text = str(R.string.copy_diagnostic_report),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // ── 2. LEAD DEVELOPER SECTION ──
        item(key = "about_lead_developer_header", contentType = "section_header") {
            AboutSectionHeader(title = str(R.string.lead_developer), primaryColor = primaryColor)
        }

        item(key = "about_lead_developer", contentType = "person_card") {
            ProfileCard(
                avatarUrl = DEVELOPER_AVATAR_URL,
                name = str(R.string.shreyansh),
                role = str(R.string.creator_lead_developer),
                cardColor = cardColor,
                primaryColor = primaryColor,
                onBackground = onBackground,
                onSurfaceVariant = onSurfaceVariant
            ) {
                CircularActionDrawableButton(
                    drawableRes = R.drawable.ic_github,
                    border = outlineBorder,
                    onClick = { openExternalUrl(context, DEVELOPER_GITHUB_URL) }
                )

                CircularActionIconButton(
                    icon = Icons.Default.Language,
                    border = outlineBorder,
                    onClick = { openExternalUrl(context, AURALIS_WEBSITE_URL) }
                )

                CircularActionDrawableButton(
                    drawableRes = R.drawable.ic_discord,
                    border = outlineBorder,
                    onClick = {
                        try {
                            val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                            val clip = android.content.ClipData.newPlainText("Discord Username", "shreyanshh12_3")
                            clipboard.setPrimaryClip(clip)
                            Toast.makeText(context, str(R.string.discord_user_shreyanshh12_3_copied_to_cl), Toast.LENGTH_SHORT).show()
                        } catch (_: Exception) {}
                        openExternalUrl(context, DEVELOPER_DISCORD_URL)
                    }
                )
            }
        }

        // ── 3. CONTRIBUTORS SECTION ──
        item(key = "about_contributors_header", contentType = "section_header") {
            AboutSectionHeader(title = str(R.string.contributors), primaryColor = primaryColor)
        }

        items(
            items = CONTRIBUTORS,
            key = { "contributor_${it.login}" },
            contentType = { "person_card" }
        ) { person ->
            val displayName = person.nameRes?.let { str(it) } ?: person.login
            val profileUrl = remember(person.login) { "https://github.com/${person.login}" }
            val avatarUrl = remember(person.login) { "https://github.com/${person.login}.png?size=200" }
            ProfileCard(
                avatarUrl = avatarUrl,
                name = displayName,
                role = str(R.string.contributor),
                cardColor = cardColor,
                primaryColor = primaryColor,
                onBackground = onBackground,
                onSurfaceVariant = onSurfaceVariant
            ) {
                CircularActionDrawableButton(
                    drawableRes = R.drawable.ic_github,
                    border = outlineBorder,
                    onClick = { openExternalUrl(context, profileUrl) }
                )
            }
        }
    }
}

@Composable
private fun AboutSectionHeader(title: String, primaryColor: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = primaryColor,
            fontSize = 15.sp
        )
        Spacer(modifier = Modifier.width(12.dp))
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
        )
    }
}

@Composable
private fun ProfileCard(
    avatarUrl: String,
    name: String,
    role: String,
    cardColor: Color,
    primaryColor: Color,
    onBackground: Color,
    onSurfaceVariant: Color,
    actions: @Composable RowScope.() -> Unit
) {
    com.auralis.music.ui.glass.OptionalGlassCard(
        shape = AboutCardShape,
        color = cardColor,
        border = null,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .border(2.dp, primaryColor.copy(alpha = 0.8f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                ArtworkCard(
                    url = avatarUrl,
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = 36.dp,
                    sizeToConstraints = true
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = name,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = onBackground,
                fontSize = 19.sp
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = role,
                style = MaterialTheme.typography.bodyMedium,
                color = onSurfaceVariant,
                fontSize = 13.sp
            )

            Spacer(modifier = Modifier.height(18.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                content = actions
            )
        }
    }
}

@Composable
private fun SocialIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(38.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = MaterialTheme.dynamicOnBackground.copy(alpha = 0.85f),
            modifier = Modifier.size(24.dp)
        )
    }
}

@Composable
private fun SocialDrawableIconButton(
    drawableRes: Int,
    contentDescription: String,
    onClick: () -> Unit
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(38.dp)
    ) {
        Icon(
            painter = painterResource(id = drawableRes),
            contentDescription = contentDescription,
            tint = MaterialTheme.dynamicOnBackground.copy(alpha = 0.85f),
            modifier = Modifier.size(22.dp)
        )
    }
}

@Composable
private fun CircularActionIconButton(
    icon: ImageVector,
    border: BorderStroke,
    onClick: () -> Unit
) {
    Surface(
        shape = CircleShape,
        color = Color.Transparent,
        border = border,
        modifier = Modifier
            .size(42.dp)
            .clickable(onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.dynamicOnBackground.copy(alpha = 0.85f),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun CircularActionDrawableButton(
    drawableRes: Int,
    border: BorderStroke,
    onClick: () -> Unit
) {
    Surface(
        shape = CircleShape,
        color = Color.Transparent,
        border = border,
        modifier = Modifier
            .size(42.dp)
            .clickable(onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                painter = painterResource(id = drawableRes),
                contentDescription = null,
                tint = MaterialTheme.dynamicOnBackground.copy(alpha = 0.85f),
                modifier = Modifier.size(19.dp)
            )
        }
    }
}
