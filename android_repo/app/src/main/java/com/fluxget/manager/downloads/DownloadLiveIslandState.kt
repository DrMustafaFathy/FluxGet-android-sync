package com.fluxget.manager.downloads

import android.content.Context
import android.os.SystemClock
import androidx.preference.PreferenceManager
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal object DownloadLiveIslandState {

    const val ISLAND_NOTIFICATION_ID = 9002
    private const val PREF_LAST_VIEWED_ID = "download_live_island_last_viewed_id"
    const val IDLE_TIMEOUT_MS = 5 * 60 * 1000L

    @Volatile private var lastViewedId: Int? = null
    @Volatile private var lastInteractionElapsedMs: Long = 0L
    @Volatile private var dismissedByUser: Boolean = false
    @Volatile private var loadedFromPrefs: Boolean = false
    @Volatile private var idleCloseJob: Job? = null

    private val recentlyFinishedIds = ConcurrentHashMap.newKeySet<Int>()

    private fun ensureLoaded(context: Context) {
        if (loadedFromPrefs) return
        synchronized(this) {
            if (loadedFromPrefs) return
            val prefs = PreferenceManager.getDefaultSharedPreferences(context)
            val saved = prefs.getInt(PREF_LAST_VIEWED_ID, -1)
            lastViewedId = saved.takeIf { it != -1 }
            loadedFromPrefs = true
        }
    }

    fun isDismissed(): Boolean = dismissedByUser

    fun clearDismissed() {
        dismissedByUser = false
    }

    fun markDismissed(clearFinished: Boolean = true) {
        dismissedByUser = true
        cancelIdleTimer()
        if (clearFinished) recentlyFinishedIds.clear()
    }

    fun markRecentlyFinished(id: Int) {
        recentlyFinishedIds.add(id)
    }

    fun forgetItem(context: Context, id: Int) {
        recentlyFinishedIds.remove(id)
        ensureLoaded(context)
        if (lastViewedId == id) {
            lastViewedId = null
            PreferenceManager.getDefaultSharedPreferences(context).edit()
                .remove(PREF_LAST_VIEWED_ID)
                .apply()
        }
    }

    fun getLastViewedId(context: Context): Int? {
        ensureLoaded(context)
        return lastViewedId
    }

    fun setLastViewedId(context: Context, id: Int) {
        ensureLoaded(context)
        lastViewedId = id
        PreferenceManager.getDefaultSharedPreferences(context).edit()
            .putInt(PREF_LAST_VIEWED_ID, id)
            .apply()
    }

    fun eligibleItems(allItems: List<DownloadItem> = FluxGetDownloadManager.downloadsFlow.value): List<DownloadItem> {
        return allItems
            .filter { item ->
                item.status in DownloadStatus.NOT_FINISHED || item.id in recentlyFinishedIds
            }
            .sortedWith(compareByDescending<DownloadItem> { it.queueOrder }.thenByDescending { it.id })
    }

    fun hasActiveDownloads(allItems: List<DownloadItem> = FluxGetDownloadManager.downloadsFlow.value): Boolean =
        allItems.any { it.status in DownloadStatus.ACTIVELY_WORKING }

    fun resolveSelectedItem(context: Context, items: List<DownloadItem>): Pair<Int, DownloadItem>? {
        if (items.isEmpty()) return null
        val savedId = getLastViewedId(context)
        if (savedId != null) {
            val savedIdx = items.indexOfFirst { it.id == savedId }
            if (savedIdx >= 0) return savedIdx to items[savedIdx]
        }
        val activeIdx = items.indexOfFirst { it.status in DownloadStatus.ACTIVELY_WORKING }
        val chosenIdx = if (activeIdx >= 0) activeIdx else 0
        val chosen = items[chosenIdx]
        setLastViewedId(context, chosen.id)
        return chosenIdx to chosen
    }

    fun stepSelection(context: Context, delta: Int): DownloadItem? {
        val items = eligibleItems()
        if (items.isEmpty()) return null
        val currentIdx = resolveSelectedItem(context, items)?.first ?: 0
        val nextIdx = ((currentIdx + delta) % items.size + items.size) % items.size
        val nextItem = items[nextIdx]
        setLastViewedId(context, nextItem.id)
        recordInteraction(context)
        return nextItem
    }

    fun recordInteraction(context: Context) {
        lastInteractionElapsedMs = SystemClock.elapsedRealtime()
        syncIdleTimer(context)
    }

    fun syncIdleTimer(context: Context, allItems: List<DownloadItem> = FluxGetDownloadManager.downloadsFlow.value) {
        if (dismissedByUser) {
            cancelIdleTimer()
            return
        }
        if (hasActiveDownloads(allItems)) {
            lastInteractionElapsedMs = SystemClock.elapsedRealtime()
            cancelIdleTimer()
            return
        }
        if (eligibleItems(allItems).isEmpty()) {
            cancelIdleTimer()
            return
        }
        if (lastInteractionElapsedMs == 0L) {
            lastInteractionElapsedMs = SystemClock.elapsedRealtime()
        }
        val appContext = context.applicationContext
        cancelIdleTimer()
        idleCloseJob = FluxGetDownloadManager.applicationScope.launch {
            while (true) {
                val now = SystemClock.elapsedRealtime()
                val remaining = IDLE_TIMEOUT_MS - (now - lastInteractionElapsedMs)
                if (remaining > 0L) {
                    delay(remaining)
                }
                val latestItems = FluxGetDownloadManager.downloadsFlow.value
                if (dismissedByUser || hasActiveDownloads(latestItems)) {
                    return@launch
                }
                val latestElapsed = SystemClock.elapsedRealtime() - lastInteractionElapsedMs
                if (latestElapsed >= IDLE_TIMEOUT_MS) {
                    DownloadNotificationHelper.autoDismissIsland(appContext)
                    return@launch
                }
            }
        }
    }

    fun cancelIdleTimer() {
        idleCloseJob?.cancel()
        idleCloseJob = null
    }
}
