package com.fluxget.manager.settings.lookandfeel

import com.fluxget.manager.ui.theme.SurfaceIntensity
import com.fluxget.manager.ui.FluxGetSwitch
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.fluxget.manager.R
import com.fluxget.manager.appicon.AppIcon
import com.fluxget.manager.settings.common.RowDivider
import com.fluxget.manager.settings.common.SettingsGroup
import com.fluxget.manager.settings.common.SettingsRow
import com.fluxget.manager.settings.common.SettingsScreenScaffold
import com.fluxget.manager.ui.theme.LocalFluxGetColors
import com.fluxget.manager.ui.theme.isBuiltInAccent
import com.fluxget.manager.ui.theme.accentTitleRes
import androidx.compose.ui.platform.LocalContext
import com.fluxget.manager.customtheme.customAccentLabel
import com.fluxget.manager.customtheme.isCustomAccent
import com.fluxget.manager.tabs.TabBarPlacement

@Composable
fun LookAndFeelScreen(
    state: LookAndFeelUiState,
    onThemeSelected: (String) -> Unit,
    onAccentSelected: (String) -> Unit,
    onCustomThemesClicked: () -> Unit,
    onIntensitySelected: (SurfaceIntensity) -> Unit,
    onWebFollowAppThemeRowClicked: () -> Unit,
    onLanguageSelected: (String) -> Unit,
    onAppIconSelected: (AppIcon) -> Unit,
    onAddressBarPositionSelected: (String) -> Unit,
    onMenuStyleSelected: (String) -> Unit,
    onScrollHideModeSelected: (String) -> Unit,
    onHideStatusBarRowClicked: () -> Unit,
    onHideSystemNavigationRowClicked: () -> Unit,
    onShowHomeButtonRowClicked: () -> Unit,
    onHomeButtonOnRightRowClicked: () -> Unit,
    onStripUrlSchemeRowClicked: () -> Unit,
    onShowTabStripRowClicked: () -> Unit,
    onTabStripPositionSelected: (String) -> Unit,
    onTabGroupsRowClicked: () -> Unit,
    onTabGroupBarPositionSelected: (String) -> Unit,
    onMenuRememberScrollRowClicked: () -> Unit,
    onCustomizeMenuRowClicked: () -> Unit,
    onCustomizeToolbarRowClicked: () -> Unit,
    onExitConfirmationConfirmed: (String) -> Unit,
    onBackCloseTabSelected: (String) -> Unit,
    onBackReturnHomeRowClicked: () -> Unit,
    onPopupAlertStyleSelected: (String) -> Unit
) {
    val colors = LocalFluxGetColors.current
    val intensityEnabled = isBuiltInAccent(state.accent)

    SettingsScreenScaffold(
        overlay = {
            when (state.openDialog) {
                LookAndFeelDialog.THEME -> ThemeSelectorDialog(
                    current = state.theme, onSelect = onThemeSelected, onDismiss = { state.openDialog = null }
                )
                LookAndFeelDialog.ACCENT -> AccentColorDialog(
                    current = state.accent, theme = state.theme, onSelect = onAccentSelected, onDismiss = { state.openDialog = null }
                )
                LookAndFeelDialog.SURFACE_INTENSITY -> SurfaceIntensityDialog(
                    current = state.intensity, theme = state.theme, accent = state.accent, onSelect = onIntensitySelected, onDismiss = { state.openDialog = null }
                )
                LookAndFeelDialog.APP_ICON -> AppIconDialog(
                    current = state.appIcon, onSelect = onAppIconSelected, onDismiss = { state.openDialog = null }
                )
                LookAndFeelDialog.ADDRESS_BAR_POSITION -> AddressBarPositionDialog(
                    current = state.addressBarPosition, theme = state.theme, accent = state.accent, onSelect = onAddressBarPositionSelected, onDismiss = { state.openDialog = null }
                )
                LookAndFeelDialog.MENU_STYLE -> MenuStyleDialog(
                    current = state.menuStyle, addressBarPosition = state.addressBarPosition, theme = state.theme, accent = state.accent,
                    onSelect = onMenuStyleSelected, onDismiss = { state.openDialog = null }
                )
                LookAndFeelDialog.SCROLL_HIDE_MODE -> ScrollHideModeDialog(
                    current = state.scrollHideMode, addressBarPosition = state.addressBarPosition, theme = state.theme, accent = state.accent,
                    onSelect = onScrollHideModeSelected, onDismiss = { state.openDialog = null }
                )
                LookAndFeelDialog.EXIT_CONFIRMATION -> ExitConfirmationDialog(
                    current = state.exitConfirmation, onConfirm = onExitConfirmationConfirmed, onDismiss = { state.openDialog = null }
                )
                LookAndFeelDialog.BACK_CLOSE_TAB -> BackCloseTabDialog(
                    current = state.backCloseTab, onSelect = onBackCloseTabSelected, onDismiss = { state.openDialog = null }
                )
                LookAndFeelDialog.TAB_STRIP_POSITION -> TabBarPositionDialog(
                    title = stringResource(LookAndFeelSettings.TAB_STRIP_POSITION.title),
                    current = state.tabStripPosition, onSelect = onTabStripPositionSelected, onDismiss = { state.openDialog = null }
                )
                LookAndFeelDialog.TAB_GROUP_BAR_POSITION -> TabBarPositionDialog(
                    title = stringResource(LookAndFeelSettings.TAB_GROUP_BAR_POSITION.title),
                    current = state.tabGroupBarPosition, onSelect = onTabGroupBarPositionSelected, onDismiss = { state.openDialog = null }
                )
                LookAndFeelDialog.POPUP_ALERT_STYLE -> PopupAlertStyleDialog(
                    current = state.popupAlertStyle, onSelect = onPopupAlertStyleSelected, onDismiss = { state.openDialog = null }
                )
                LookAndFeelDialog.LANGUAGE -> LanguageSelectorDialog(
                    current = state.language, onSelect = onLanguageSelected, onDismiss = { state.openDialog = null }
                )
                null -> {}
            }
        }
    ) {
        SettingsGroup(LookAndFeelSettings.LANGUAGE) {
            SettingsRow(
                LookAndFeelSettings.APP_LANGUAGE,
                onClick = { state.openDialog = LookAndFeelDialog.LANGUAGE },
                summary = languageSummaryText(state.language)
            )
        }

        SettingsGroup(LookAndFeelSettings.APPEARANCE) {
            SettingsRow(LookAndFeelSettings.THEME, onClick = { state.openDialog = LookAndFeelDialog.THEME })
            RowDivider(colors.divider)
            SettingsRow(
                LookAndFeelSettings.ACCENT,
                onClick = { state.openDialog = LookAndFeelDialog.ACCENT },
                summary = if (isCustomAccent(state.accent)) {
                    customAccentLabel(LocalContext.current, state.accent)
                } else {
                    stringResource(accentTitleRes(state.accent))
                }
            )
            RowDivider(colors.divider)
            SettingsRow(
                LookAndFeelSettings.APP_ICON,
                onClick = { state.openDialog = LookAndFeelDialog.APP_ICON },
                summary = stringResource(state.appIcon.titleRes),
                trailing = { AppIconPreview(state.appIcon, 28.dp) }
            )
        }

        SettingsGroup(LookAndFeelSettings.ADDRESS_BAR) {
            SettingsRow(
                LookAndFeelSettings.ADDRESS_BAR_POSITION,
                onClick = { state.openDialog = LookAndFeelDialog.ADDRESS_BAR_POSITION },
                summary = stringResource(addressBarPositionSummaryRes(state.addressBarPosition))
            )
            RowDivider(colors.divider)
            SettingsRow(
                LookAndFeelSettings.SCROLL_HIDE_MODE,
                onClick = { state.openDialog = LookAndFeelDialog.SCROLL_HIDE_MODE },
                summary = stringResource(nestedScrollSummaryRes(state.scrollHideMode))
            )
            RowDivider(colors.divider)
            SettingsRow(
                LookAndFeelSettings.SHOW_HOME_BUTTON,
                onClick = onShowHomeButtonRowClicked,
                trailing = { FluxGetSwitch(checked = state.showHomeButton) }
            )
        }

        SettingsGroup(LookAndFeelSettings.NAVIGATION) {
            SettingsRow(
                LookAndFeelSettings.EXIT_CONFIRMATION,
                onClick = { state.openDialog = LookAndFeelDialog.EXIT_CONFIRMATION },
                summary = stringResource(exitConfirmationSummaryRes(state.exitConfirmation))
            )
        }
    }
}

private fun nestedScrollSummaryRes(mode: String): Int = when (mode) {
    "off" -> R.string.nested_scroll_off
    "navigation_bar" -> R.string.nested_scroll_nav_bar
    "both" -> R.string.nested_scroll_both
    else -> R.string.nested_scroll_search_bar
}

private fun tabBarPositionSummaryRes(position: String): Int = when (position) {
    TabBarPlacement.TOP -> R.string.address_bar_position_top
    TabBarPlacement.BOTTOM -> R.string.address_bar_position_bottom
    else -> R.string.tab_bar_position_follow
}

private fun addressBarPositionSummaryRes(position: String): Int = when (position) {
    "top" -> R.string.address_bar_position_top
    "bottom" -> R.string.address_bar_position_bottom
    else -> R.string.address_bar_position_split
}

private fun menuStyleSummaryRes(style: String): Int =
    if (style == "bottom_sheet") R.string.menu_style_bottom_sheet else R.string.menu_style_popup

private fun exitConfirmationSummaryRes(value: String): Int = when (value) {
    "off" -> R.string.exit_confirmation_off
    "dialog" -> R.string.exit_confirmation_dialog
    else -> R.string.exit_confirmation_toast
}

private fun backCloseTabSummaryRes(value: String): Int = when (value) {
    "any" -> R.string.back_close_tab_any
    "never" -> R.string.back_close_tab_never
    else -> R.string.back_close_tab_opener
}

private fun popupAlertStyleSummaryRes(value: String): Int =
    if (value == "snackbar") R.string.popup_alert_style_snackbar else R.string.popup_alert_style_dialog

@Composable
fun languageSummaryText(language: String): String {
    val option = languageOptions.firstOrNull { it.tag == language }
    return stringResource(option?.nameRes ?: R.string.language_system)
}
