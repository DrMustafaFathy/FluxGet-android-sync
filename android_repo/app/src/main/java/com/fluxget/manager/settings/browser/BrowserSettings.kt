package com.fluxget.manager.settings.browser

import com.fluxget.manager.browser.BuiltInSearchEngine
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ManageSearch
import androidx.compose.material.icons.filled.AutoDelete
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.FindInPage
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material.icons.filled.Translate
import com.fluxget.manager.R
import com.fluxget.manager.settings.common.SettingSpec
import com.fluxget.manager.settings.common.SettingsGroupSpec

object BrowserSettings {
    val SEARCH_ENGINE = SettingSpec(R.string.search_engine, Icons.Filled.Search, keywords = BuiltInSearchEngine.entries.map { it.titleRes } + R.string.engine_custom)
    val SEARCH_SUGGESTIONS_API = SettingSpec(R.string.search_suggestions_api, Icons.AutoMirrored.Filled.ManageSearch)
    val DELETE_INACTIVE_TABS = SettingSpec(R.string.delete_inactive_tabs_title, Icons.Filled.AutoDelete, keywords = listOf(R.string.delete_inactive_tabs_summary_never, R.string.delete_inactive_tabs_summary_1_day, R.string.delete_inactive_tabs_summary_1_week, R.string.delete_inactive_tabs_summary_1_month))
    val JAVASCRIPT = SettingSpec(R.string.javascript_enabled, Icons.Filled.DesktopWindows, R.string.javascript_enabled_summary)
    val BACKGROUND_PLAYBACK = SettingSpec(R.string.background_playback_title, Icons.Filled.Headphones, R.string.background_playback_summary)
    val VIDEO_PLAYER = SettingSpec(R.string.video_player_title, Icons.Filled.SmartDisplay, R.string.video_player_summary)
    val TRANSLATIONS = SettingSpec(R.string.translation_settings_title, Icons.Filled.Translate, R.string.translation_settings_summary)
    val FIND_IN_PAGE = SettingSpec(R.string.find_settings_title, Icons.Filled.FindInPage, R.string.find_settings_summary)
    val BOOKMARKS = SettingSpec(R.string.bookmarks_title, Icons.Filled.Bookmark, R.string.bookmarks_settings_summary)
    val WEBSITE_BLOCKER = SettingSpec(R.string.website_blocker_title, Icons.Filled.Shield, R.string.website_blocker_settings_summary)
    val REMEMBER_BROWSING_MODE = SettingSpec(R.string.remember_browsing_mode_title, Icons.Filled.Restore, R.string.remember_browsing_mode_summary)

    val SEARCH = SettingsGroupSpec(R.string.pref_category_search, SEARCH_ENGINE, SEARCH_SUGGESTIONS_API)
    val TABS = SettingsGroupSpec(R.string.pref_category_tabs, DELETE_INACTIVE_TABS)
    val WEB_CONTENT = SettingsGroupSpec(R.string.pref_category_web_content, JAVASCRIPT, BACKGROUND_PLAYBACK, VIDEO_PLAYER, TRANSLATIONS, FIND_IN_PAGE)
    val TOOLS = SettingsGroupSpec(R.string.pref_category_tools, BOOKMARKS)
    val PROTECTION = SettingsGroupSpec(R.string.pref_category_protection, WEBSITE_BLOCKER)
    val INCOGNITO = SettingsGroupSpec(R.string.pref_category_incognito, REMEMBER_BROWSING_MODE)

    val groups = listOf(SEARCH, TABS, WEB_CONTENT, TOOLS, PROTECTION, INCOGNITO)
}
