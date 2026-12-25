package com.fluxget.manager.settings.privacy
import com.fluxget.manager.settings.common.SettingsGroup

import com.fluxget.manager.ui.FluxGetSwitch
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.fluxget.manager.R
import com.fluxget.manager.settings.common.RowDivider
import com.fluxget.manager.settings.common.SettingsRow
import com.fluxget.manager.settings.common.SettingsScreenScaffold
import com.fluxget.manager.ui.theme.LocalFluxGetColors

@Composable
fun PrivacySettingsScreen(
    state: PrivacySettingsUiState,
    onBlockThirdPartyCookiesClick: () -> Unit,
    onCustomUserAgentClick: () -> Unit,
    onHttpsOnlyClick: () -> Unit,
    onDoNotTrackClick: () -> Unit,
    onStripTrackingParamsClick: () -> Unit,
    onGlobalPrivacyControlClick: () -> Unit,
    onWebRtcProtectionClick: () -> Unit,
    onClearOnExitClick: () -> Unit,
    onClearOnExitConfirmed: (history: Boolean, cookies: Boolean, cache: Boolean, tabs: Boolean) -> Unit,
    onAppLockClick: () -> Unit,
    onAppLockTimeoutConfirmed: (Int) -> Unit,
    onScreenshotBlockingClick: () -> Unit,
    onIncognitoKeyboardClick: () -> Unit,
    onClipboardClearConfirmed: (Int) -> Unit,
    onAutofillClick: () -> Unit,
    onAutofillServiceClick: () -> Unit,
    onHistoryClick: () -> Unit,
    onDeleteBrowsingDataClick: () -> Unit
) {
    val colors = LocalFluxGetColors.current
    val historyLabel = stringResource(R.string.clear_on_exit_history)
    val cookiesLabel = stringResource(R.string.clear_on_exit_cookies)
    val cacheLabel = stringResource(R.string.clear_on_exit_cache)
    val tabsLabel = stringResource(R.string.clear_on_exit_tabs)
    val nothingLabel = stringResource(R.string.clear_on_exit_none)

    SettingsScreenScaffold {

        SettingsGroup(PrivacySettings.PRIVACY) {
            SettingsRow(
                PrivacySettings.BLOCK_THIRD_PARTY_COOKIES,
                onClick = onBlockThirdPartyCookiesClick,
                trailing = { FluxGetSwitch(checked = state.blockThirdPartyCookies) }
            )
            RowDivider(colors.divider)
            SettingsRow(
                PrivacySettings.HTTPS_ONLY,
                onClick = onHttpsOnlyClick,
                trailing = { FluxGetSwitch(checked = state.httpsOnly) }
            )
        }

        SettingsGroup(PrivacySettings.DEVICE) {
            SettingsRow(
                PrivacySettings.APP_LOCK,
                onClick = onAppLockClick,
                trailing = { FluxGetSwitch(checked = state.appLock) }
            )
            RowDivider(colors.divider)
            SettingsRow(
                PrivacySettings.CLEAR_ON_EXIT,
                onClick = onClearOnExitClick,
                trailing = { FluxGetSwitch(checked = state.clearOnExit) }
            )
            if (state.clearOnExit) {
                RowDivider(colors.divider)
                SettingsRow(
                    PrivacySettings.CLEAR_ON_EXIT_ITEMS,
                    onClick = { state.clearOnExitDialogOpen = true },
                    summary = listOfNotNull(
                        historyLabel.takeIf { state.clearHistory },
                        cookiesLabel.takeIf { state.clearCookies },
                        cacheLabel.takeIf { state.clearCache },
                        tabsLabel.takeIf { state.clearTabs }
                    ).joinToString(", ").ifEmpty { nothingLabel }
                )
            }
        }

        SettingsGroup(PrivacySettings.HISTORY_SECTION) {
            SettingsRow(PrivacySettings.HISTORY, onClick = onHistoryClick)
            RowDivider(colors.divider)
            SettingsRow(PrivacySettings.DELETE_DATA, onClick = onDeleteBrowsingDataClick)
        }
    }

    if (state.appLockTimeoutDialogOpen) {
        PrivacyChoiceDialog(
            title = stringResource(R.string.app_lock_timeout_title),
            values = AppLockTimeoutValues,
            labelFor = ::appLockTimeoutLabel,
            current = state.appLockTimeout,
            onConfirm = onAppLockTimeoutConfirmed,
            onDismiss = { state.appLockTimeoutDialogOpen = false }
        )
    }
    if (state.clipboardDialogOpen) {
        PrivacyChoiceDialog(
            title = stringResource(R.string.clipboard_clear_title),
            values = ClipboardClearValues,
            labelFor = ::clipboardClearLabel,
            current = state.clipboardClearSeconds,
            onConfirm = onClipboardClearConfirmed,
            onDismiss = { state.clipboardDialogOpen = false }
        )
    }
    if (state.clearOnExitDialogOpen) {
        ClearOnExitDialog(
            history = state.clearHistory,
            cookies = state.clearCookies,
            cache = state.clearCache,
            tabs = state.clearTabs,
            onConfirm = onClearOnExitConfirmed,
            onDismiss = { state.clearOnExitDialogOpen = false }
        )
    }
}
