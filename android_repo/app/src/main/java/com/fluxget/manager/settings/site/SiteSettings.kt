package com.fluxget.manager.settings.site

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.DataSaverOff
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Videocam
import com.fluxget.manager.R
import com.fluxget.manager.settings.common.SettingSpec
import com.fluxget.manager.settings.common.SettingsGroupSpec

object SiteSettings {
    val CAMERA = SettingSpec(R.string.site_settings_camera, Icons.Filled.Videocam)
    val MIC = SettingSpec(R.string.site_settings_mic, Icons.Filled.Mic)
    val LOCATION = SettingSpec(R.string.site_settings_location, Icons.Filled.LocationOn)
    val NOTIFICATIONS = SettingSpec(R.string.site_settings_notifications, Icons.Filled.Notifications)
    val CLIPBOARD = SettingSpec(R.string.site_settings_clipboard, Icons.Filled.ContentPaste)
    val OPEN_IN_APP = SettingSpec(R.string.site_settings_open_in_app, Icons.AutoMirrored.Filled.OpenInNew)
    val DESKTOP_MODE = SettingSpec(R.string.site_settings_desktop_mode, Icons.Filled.DesktopWindows)
    val WEB_THEME = SettingSpec(R.string.web_theme, Icons.Filled.Contrast)
    val DATA_SAVER = SettingSpec(R.string.data_saver_title, Icons.Filled.DataSaverOff, R.string.site_settings_data_saver_summary)

    val PERMISSIONS = SettingsGroupSpec(R.string.site_section_permissions, CAMERA, MIC, LOCATION, NOTIFICATIONS, CLIPBOARD)
    val OPEN_IN_APP_SECTION = SettingsGroupSpec(R.string.site_section_open_in_app, OPEN_IN_APP)
    val DESKTOP_MODE_SECTION = SettingsGroupSpec(R.string.site_section_desktop_mode, DESKTOP_MODE)
    val WEB_THEME_SECTION = SettingsGroupSpec(R.string.site_section_web_theme, WEB_THEME)
    val DATA_SAVER_SECTION = SettingsGroupSpec(R.string.site_section_data_saver, DATA_SAVER)

    val groups = listOf(PERMISSIONS, OPEN_IN_APP_SECTION, DESKTOP_MODE_SECTION, WEB_THEME_SECTION, DATA_SAVER_SECTION)
}
