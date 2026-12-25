package com.fluxget.manager.settings.privacy

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Cookie
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhonelinkLock
import com.fluxget.manager.R
import com.fluxget.manager.settings.common.SettingSpec
import com.fluxget.manager.settings.common.SettingsGroupSpec

object PrivacySettings {
    val BLOCK_THIRD_PARTY_COOKIES = SettingSpec(R.string.block_third_party_cookies, Icons.Filled.Cookie, R.string.block_third_party_cookies_summary)
    val HTTPS_ONLY = SettingSpec(R.string.https_only, Icons.Filled.Lock, R.string.https_only_summary)
    val APP_LOCK = SettingSpec(R.string.app_lock_title, Icons.Filled.PhonelinkLock, R.string.app_lock_summary)
    val CLEAR_ON_EXIT = SettingSpec(R.string.clear_on_exit_title, Icons.Filled.DeleteSweep, R.string.clear_on_exit_summary)
    val CLEAR_ON_EXIT_ITEMS = SettingSpec(R.string.clear_on_exit_items_title, Icons.Filled.Checklist)
    val HISTORY = SettingSpec(R.string.history_title, Icons.Filled.History, R.string.history_summary)
    val DELETE_DATA = SettingSpec(R.string.delete_data_title, Icons.Filled.DeleteSweep, R.string.delete_data_settings_summary)

    val PRIVACY = SettingsGroupSpec(R.string.privacy_section_privacy, BLOCK_THIRD_PARTY_COOKIES, HTTPS_ONLY)
    val DEVICE = SettingsGroupSpec(R.string.privacy_section_device, APP_LOCK, CLEAR_ON_EXIT, CLEAR_ON_EXIT_ITEMS)
    val HISTORY_SECTION = SettingsGroupSpec(R.string.privacy_section_history, HISTORY, DELETE_DATA)

    val groups = listOf(PRIVACY, DEVICE, HISTORY_SECTION)
}
