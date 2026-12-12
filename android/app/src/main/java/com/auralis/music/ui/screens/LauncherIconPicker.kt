package com.auralis.music.ui.screens

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.auralis.music.MainActivity
import com.auralis.music.R
import com.auralis.music.ui.components.AuralisOptionSheet
import com.auralis.music.ui.i18n.str
import com.auralis.music.ui.theme.dynamicPrimary

internal enum class LauncherIcon(
    private val alias: String,
    @StringRes val label: Int,
    @DrawableRes val preview: Int
) {
    CLASSIC("LauncherClassic", R.string.app_icon_classic, R.mipmap.app_icon_classic),
    WINTER("LauncherWinter", R.string.app_icon_winter, R.drawable.ic_auralis_logo),
    GLASS("LauncherGlass", R.string.app_icon_glass, R.mipmap.app_icon_glass),
    KAWAII("LauncherKawaii", R.string.app_icon_kawaii, R.mipmap.app_icon_kawaii),
    COMIC("LauncherComic", R.string.app_icon_comic, R.mipmap.app_icon_comic),
    FESTIVE("LauncherFestive", R.string.app_icon_festive, R.mipmap.app_icon_festive),
    CLOUDY("LauncherCloudy", R.string.app_icon_cloudy, R.mipmap.app_icon_cloudy),
    AURORA("LauncherAurora", R.string.app_icon_aurora, R.mipmap.app_icon_aurora),
    FROST("LauncherFrost", R.string.app_icon_frost, R.mipmap.app_icon_frost);

    // The component class uses the manifest namespace even in builds with an application ID suffix.
    private fun component(context: Context) =
        ComponentName(context.packageName, "${MainActivity::class.java.`package`!!.name}.$alias")

    fun enable(context: Context) {
        val packages = context.packageManager
        val flags = PackageManager.DONT_KILL_APP
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packages.setComponentEnabledSettings(entries.map { icon ->
                val state = if (icon == this) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                PackageManager.ComponentEnabledSetting(icon.component(context), state, flags)
            })
        } else {
            // Enable the new entry before disabling any others so the app stays launchable.
            packages.setComponentEnabledSetting(component(context), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, flags)
            entries.filter { it != this }.forEach { icon ->
                packages.setComponentEnabledSetting(icon.component(context), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, flags)
            }
        }
    }

    companion object {
        fun current(context: Context): LauncherIcon = entries.firstOrNull { icon ->
            context.packageManager.getComponentEnabledSetting(icon.component(context)) ==
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } ?: WINTER
    }
}

@Composable
internal fun LauncherIconPicker(
    selected: LauncherIcon,
    onSelect: (LauncherIcon) -> Unit,
    onDismiss: () -> Unit
) {
    AuralisOptionSheet(
        onDismiss = onDismiss,
        title = { Text(str(R.string.appearance_app_icon), style = MaterialTheme.typography.titleLarge) }
    ) { _ ->
        val accent = MaterialTheme.dynamicPrimary
        val tileShape = RoundedCornerShape(18.dp)
        val iconShape = RoundedCornerShape(15.dp)
        Column(
            modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LauncherIcon.entries.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { icon ->
                        val isSelected = icon == selected
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(tileShape)
                                .background(if (isSelected) accent.copy(alpha = 0.16f) else Color.Transparent)
                                .selectable(isSelected, role = Role.RadioButton, onClick = { onSelect(icon) })
                                .padding(horizontal = 4.dp, vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Box {
                                Image(
                                    painter = painterResource(icon.preview),
                                    contentDescription = null,
                                    modifier = Modifier.size(62.dp).clip(iconShape)
                                )
                                if (isSelected) {
                                    Box(
                                        modifier = Modifier.size(62.dp).border(2.dp, accent, iconShape)
                                    )
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.align(Alignment.BottomEnd).size(20.dp)
                                            .background(accent, CircleShape).padding(3.dp)
                                    )
                                }
                            }
                            Text(
                                text = str(icon.label),
                                style = MaterialTheme.typography.labelMedium,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}
