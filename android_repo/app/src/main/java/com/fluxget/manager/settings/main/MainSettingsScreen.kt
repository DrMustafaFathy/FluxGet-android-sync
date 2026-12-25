package com.fluxget.manager.settings.main

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fluxget.manager.R
import com.fluxget.manager.settings.SettingsDestination
import com.fluxget.manager.settings.common.RowDivider
import com.fluxget.manager.settings.common.SettingsRow
import com.fluxget.manager.settings.common.SettingsScreenScaffold
import com.fluxget.manager.settings.common.SettingsSection
import com.fluxget.manager.ui.theme.LocalFluxGetColors

@Composable
fun MainSettingsScreen(
    versionName: String,
    selected: SettingsDestination?,
    onSearchClick: () -> Unit,
    onDestinationClick: (SettingsDestination) -> Unit
) {
    val essentialDestinations = listOf(
        SettingsDestination.DOWNLOADS,
        SettingsDestination.LOOK_AND_FEEL,
        SettingsDestination.BROWSER,
        SettingsDestination.PRIVACY,
        SettingsDestination.ABOUT
    )

    SettingsScreenScaffold {
        SettingsSearchPill(onClick = onSearchClick)
        MainSettingsGroup(
            destinations = essentialDestinations,
            versionName = versionName,
            selected = selected,
            onDestinationClick = onDestinationClick
        )
    }
}

@Composable
private fun MainSettingsGroup(
    destinations: List<SettingsDestination>,
    versionName: String,
    selected: SettingsDestination?,
    onDestinationClick: (SettingsDestination) -> Unit
) {
    val colors = LocalFluxGetColors.current
    SettingsSection(colors.cardBackground) {
        destinations.forEachIndexed { index, destination ->
            if (index > 0) RowDivider(colors.divider)
            SettingsRow(
                icon = destination.icon,
                title = stringResource(destination.title),
                summary = destination.summary?.let { summaryRes ->
                    if (destination.summaryShowsVersion) stringResource(summaryRes, versionName) else stringResource(summaryRes)
                }.orEmpty(),
                colors = colors,
                selected = destination == selected,
                onClick = { onDestinationClick(destination) }
            )
        }
    }
}

@Composable
private fun SettingsSearchPill(onClick: () -> Unit) {
    val colors = LocalFluxGetColors.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 20.dp)
            .height(56.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(colors.cardBackground)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp)
    ) {
        Icon(
            Icons.Filled.Search,
            contentDescription = null,
            tint = colors.iconTint,
            modifier = Modifier.size(22.dp)
        )
        Text(
            stringResource(R.string.settings_search),
            color = colors.secondaryText,
            fontSize = 16.sp,
            modifier = Modifier.padding(start = 16.dp)
        )
    }
}
