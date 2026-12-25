package com.fluxget.manager.settings.browser
import com.fluxget.manager.browser.BuiltInSearchEngine
import com.fluxget.manager.settings.common.SettingsGroup
import com.fluxget.manager.tabs.InactiveTabsPolicy

import com.fluxget.manager.ui.FluxGetSwitch
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.fluxget.manager.R
import com.fluxget.manager.settings.common.SettingsRow
import com.fluxget.manager.settings.common.SettingsScreenScaffold
import androidx.compose.ui.platform.LocalContext
import androidx.preference.PreferenceManager
import com.fluxget.manager.browser.SameAsNormalMode
import com.fluxget.manager.browser.customSearchEngineFor

@Composable
fun BrowserSettingsScreen(
    state: BrowserSettingsUiState,
    onHomepageRowClicked: () -> Unit,
    onSuggestionsRowClicked: () -> Unit,
    onDeleteInactiveTabsConfirmed: (String) -> Unit,
    onSearchEngineConfirmed: (String) -> Unit,
    onSearchSuggestionsApiConfirmed: (String) -> Unit,
    onIncognitoSearchEngineConfirmed: (String) -> Unit,
    onIncognitoSearchSuggestionsApiConfirmed: (String) -> Unit,
    onJavascriptRowClicked: () -> Unit,
    onBackgroundPlaybackRowClicked: () -> Unit,
    onVideoPlayerRowClicked: () -> Unit,
    onShortcutManagerRowClicked: () -> Unit,
    onWebsiteBlockerRowClicked: () -> Unit,
    onIncognitoSearchHistoryRowClicked: () -> Unit,
    onUserScriptsRowClicked: () -> Unit,
    onRememberBrowsingModeRowClicked: () -> Unit,
    onProfilesRowClicked: () -> Unit,
    onCustomSelectMenusRowClicked: () -> Unit,
    onCustomJsDialogsRowClicked: () -> Unit,
    onCustomHttpAuthRowClicked: () -> Unit,
    onCustomSslWarningsRowClicked: () -> Unit,
    onCustomDateTimePickersRowClicked: () -> Unit,
    onCustomColorPickerRowClicked: () -> Unit,
    onTranslationsRowClicked: () -> Unit,
    onFindInPageRowClicked: () -> Unit,
    onBookmarksRowClicked: () -> Unit
) {
    SettingsScreenScaffold(
        overlay = {
            if (state.deleteInactiveTabsDialogOpen) {
                InactiveTabsDialog(
                    current = state.deleteInactiveTabs,
                    onConfirm = onDeleteInactiveTabsConfirmed,
                    onDismiss = { state.deleteInactiveTabsDialogOpen = false }
                )
            }
            if (state.searchEngineDialogOpen) {
                SearchEngineDialog(
                    current = state.searchEngine,
                    onConfirm = onSearchEngineConfirmed,
                    onDismiss = { state.searchEngineDialogOpen = false }
                )
            }
            if (state.searchSuggestionsApiDialogOpen) {
                SearchSuggestionsApiDialog(
                    current = state.searchSuggestionsApi,
                    onConfirm = onSearchSuggestionsApiConfirmed,
                    onDismiss = { state.searchSuggestionsApiDialogOpen = false }
                )
            }
            if (state.incognitoSearchEngineDialogOpen) {
                SearchEngineDialog(
                    current = state.incognitoSearchEngine,
                    onConfirm = onIncognitoSearchEngineConfirmed,
                    onDismiss = { state.incognitoSearchEngineDialogOpen = false },
                    titleRes = R.string.incognito_search_engine_title,
                    showSameAsNormal = true
                )
            }
            if (state.incognitoSearchSuggestionsApiDialogOpen) {
                SearchSuggestionsApiDialog(
                    current = state.incognitoSearchSuggestionsApi,
                    onConfirm = onIncognitoSearchSuggestionsApiConfirmed,
                    onDismiss = { state.incognitoSearchSuggestionsApiDialogOpen = false },
                    titleRes = R.string.incognito_search_suggestions_api_title,
                    showSameAsNormal = true
                )
            }
        }
    ) {
        SettingsGroup(BrowserSettings.SEARCH) {
            SettingsRow(
                BrowserSettings.SEARCH_ENGINE,
                onClick = { state.searchEngineDialogOpen = true },
                summary = engineSummaryText(state.searchEngine)
            )
            SettingsRow(
                BrowserSettings.SEARCH_SUGGESTIONS_API,
                onClick = { state.searchSuggestionsApiDialogOpen = true },
                summary = if (state.searchSuggestionsApi == "off") stringResource(R.string.suggestions_api_off) else engineSummaryText(state.searchSuggestionsApi)
            )
        }

        SettingsGroup(BrowserSettings.TABS) {
            SettingsRow(
                BrowserSettings.DELETE_INACTIVE_TABS,
                onClick = { state.deleteInactiveTabsDialogOpen = true },
                summary = deleteInactiveTabsSummaryText(state.deleteInactiveTabs)
            )
        }

        SettingsGroup(BrowserSettings.WEB_CONTENT) {
            SettingsRow(
                BrowserSettings.JAVASCRIPT,
                onClick = onJavascriptRowClicked,
                trailing = { FluxGetSwitch(checked = state.javascriptEnabled) }
            )
            SettingsRow(
                BrowserSettings.BACKGROUND_PLAYBACK,
                onClick = onBackgroundPlaybackRowClicked,
                trailing = { FluxGetSwitch(checked = state.backgroundPlayback) }
            )
            SettingsRow(BrowserSettings.VIDEO_PLAYER, onClick = onVideoPlayerRowClicked)
            SettingsRow(BrowserSettings.TRANSLATIONS, onClick = onTranslationsRowClicked)
            SettingsRow(BrowserSettings.FIND_IN_PAGE, onClick = onFindInPageRowClicked)
        }

        SettingsGroup(BrowserSettings.TOOLS) {
            SettingsRow(BrowserSettings.BOOKMARKS, onClick = onBookmarksRowClicked)
        }

        SettingsGroup(BrowserSettings.PROTECTION) {
            SettingsRow(BrowserSettings.WEBSITE_BLOCKER, onClick = onWebsiteBlockerRowClicked)
        }

        SettingsGroup(BrowserSettings.INCOGNITO) {
            SettingsRow(
                BrowserSettings.REMEMBER_BROWSING_MODE,
                onClick = onRememberBrowsingModeRowClicked,
                trailing = { FluxGetSwitch(checked = state.rememberBrowsingMode) }
            )
        }
    }
}

@Composable
private fun engineSummaryText(engine: String): String {
    val context = LocalContext.current
    BuiltInSearchEngine.of(engine)?.let { return stringResource(it.titleRes) }
    return customSearchEngineFor(PreferenceManager.getDefaultSharedPreferences(context), engine)?.name
        ?: stringResource(BuiltInSearchEngine.DEFAULT.titleRes)
}

@Composable
private fun deleteInactiveTabsSummaryText(value: String): String = when (value) {
    InactiveTabsPolicy.AFTER_1_DAY -> stringResource(R.string.delete_inactive_tabs_summary_1_day)
    InactiveTabsPolicy.AFTER_1_WEEK -> stringResource(R.string.delete_inactive_tabs_summary_1_week)
    InactiveTabsPolicy.AFTER_1_MONTH -> stringResource(R.string.delete_inactive_tabs_summary_1_month)
    else -> stringResource(R.string.delete_inactive_tabs_summary_never)
}
