package com.fluxget.manager.app

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import androidx.appcompat.app.AppCompatDelegate
import androidx.preference.PreferenceManager
import com.fluxget.manager.browser.network.NetworkSwitchMonitor
import com.fluxget.manager.crash.CrashHandler
import com.fluxget.manager.downloads.DownloadNotificationHelper
import com.fluxget.manager.downloads.FluxGetDownloadManager
import com.fluxget.manager.downloads.torrent.TorrentEngine
import com.fluxget.manager.downloads.ytdlp.YtDlpEngine
import com.fluxget.manager.privacy.PrivacyGuard
import com.fluxget.manager.settings.datasaver.DataSaverMode
import com.fluxget.manager.ui.theme.AppearancePrefs
import com.fluxget.manager.ui.theme.SystemDarkState
import com.fluxget.manager.util.LocaleHelper
import com.fluxget.manager.util.get
import com.fluxget.manager.util.loadMeasurementSystemPreference
import com.fluxget.manager.widget.DownloadsWidgetUpdater
import com.fluxget.manager.widget.SearchWidgetUpdater
import java.lang.ref.WeakReference

class FluxGetApplication : Application() {

    private var _currentActivity: WeakReference<Activity>? = null
    val currentActivity: Activity? get() = _currentActivity?.get()
    private var startedActivityCount = 0
    private var aliveActivityCount = 0

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(LocaleHelper.wrapContext(base))
    }

    override fun onCreate() {
        super.onCreate()
        CrashHandler.install(this)
        applyNightMode()
        SystemDarkState.install(this)
        loadMeasurementSystemPreference(this)
        DataSaverMode.register(this)
        NetworkSwitchMonitor.register(this)
        PrivacyGuard.install(this)
        SearchWidgetUpdater.install(this)
        DownloadsWidgetUpdater.install(this)
        FluxGetDownloadManager.init(this)
        YtDlpEngine.initAsync(this)
        TorrentEngine.warmUpAsync(this)
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                aliveActivityCount++
            }
            override fun onActivityStarted(activity: Activity) {
                val wasBackground = startedActivityCount == 0
                startedActivityCount++
                if (wasBackground) {
                    DownloadNotificationHelper.onAppOpened(this@FluxGetApplication)
                }
            }
            override fun onActivityResumed(activity: Activity) {
                _currentActivity = WeakReference(activity)
            }
            override fun onActivityPaused(activity: Activity) {
                if (_currentActivity?.get() === activity) _currentActivity = null
            }
            override fun onActivityStopped(activity: Activity) {
                startedActivityCount = (startedActivityCount - 1).coerceAtLeast(0)
            }
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {
                aliveActivityCount = (aliveActivityCount - 1).coerceAtLeast(0)
                if (_currentActivity?.get() === activity) _currentActivity = null
                if (aliveActivityCount == 0 && activity.isFinishing && !activity.isChangingConfigurations) {
                    DownloadNotificationHelper.onAppClosed(this@FluxGetApplication)
                }
            }
        })
    }

    fun applyNightMode() {
        val prefs = PreferenceManager.getDefaultSharedPreferences(this)
        val theme = prefs[AppearancePrefs.THEME]
        AppCompatDelegate.setDefaultNightMode(
            when (theme) {
                "dark" -> AppCompatDelegate.MODE_NIGHT_YES
                "light" -> AppCompatDelegate.MODE_NIGHT_NO
                else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            }
        )
    }
}
