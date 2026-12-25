package com.fluxget.manager.downloads

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.Icon
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.preference.PreferenceManager
import com.fluxget.manager.R
import com.fluxget.manager.settings.downloads.DownloadSettingsKeys
import com.fluxget.manager.util.formatFileSize
import com.fluxget.manager.util.get
import com.fluxget.manager.util.ignoreErrors
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal object DownloadNotificationHelper {

    const val DOWNLOAD_GROUP_KEY = "com.fluxget.manager.downloads.GROUP"
    private const val COMPLETE_TAG = "com.fluxget.manager.downloads.COMPLETE"
    private const val ACTION_OPEN_DOWNLOAD = "com.fluxget.manager.downloads.OPEN"
    private const val EXTRA_REQUEST_PROMOTED_ONGOING = "android.requestPromotedOngoing"
    private const val PROGRESS_NOTIFY_INTERVAL_MS = 1000L
    private const val GLOBAL_WINDOW_MS = 1000L
    private const val GLOBAL_PROGRESS_POSTS_PER_WINDOW = 4
    private const val REPOST_DELAY_MS = 1500L
    private const val LIVE_TITLE_MAX_CHARS = 24
    private const val REQ_CODE_ISLAND_PREV = 90201
    private const val REQ_CODE_ISLAND_NEXT = 90202
    private const val REQ_CODE_ISLAND_DISMISS = 90203
    private const val REQ_CODE_ISLAND_OPEN = 90204

    private val LIVE_ACTIVE_FILL_COLOR = Color.WHITE
    private val LIVE_PAUSED_FILL_COLOR = Color.rgb(0xC2, 0xCB, 0xD4)
    private val LIVE_TRACK_COLOR = Color.argb(0x48, 0xFF, 0xFF, 0xFF)

    private val lastProgressPostAt = ConcurrentHashMap<Int, Long>()
    private val dismissedProgressIds = ConcurrentHashMap.newKeySet<Int>()
    private val recentPosts = ArrayDeque<Long>()

    private fun recordPost(enforceLimit: Boolean): Boolean = synchronized(recentPosts) {
        val now = SystemClock.elapsedRealtime()
        while (recentPosts.isNotEmpty() && now - recentPosts.first() >= GLOBAL_WINDOW_MS) recentPosts.removeFirst()
        val withinBudget = recentPosts.size < GLOBAL_PROGRESS_POSTS_PER_WINDOW
        if (withinBudget || !enforceLimit) recentPosts.addLast(now)
        withinBudget
    }

    private fun takeGlobalSlot(force: Boolean): Boolean = recordPost(enforceLimit = !force)

    private fun stateKey(item: DownloadItem): String = "${item.status}|${item.wait}"

    private fun isStillWorking(id: Int): Boolean {
        val status = FluxGetDownloadManager.downloadsFlow.value.firstOrNull { it.id == id }?.status ?: return false
        return status in DownloadStatus.ACTIVELY_WORKING
    }

    private fun shouldPostProgress(id: Int): Boolean {
        if (DownloadLiveIslandState.isDismissed()) return false
        if (id in dismissedProgressIds) return false
        val now = SystemClock.elapsedRealtime()
        val last = lastProgressPostAt[id]
        if (last != null && now - last < PROGRESS_NOTIFY_INTERVAL_MS) return false
        if (!isStillWorking(id)) return false
        if (!takeGlobalSlot(force = false)) return false
        lastProgressPostAt[id] = now
        return true
    }

    fun dismissProgressNotification(context: Context, id: Int) {
        dismissedProgressIds.add(id)
        lastProgressPostAt.remove(id)
        context.getSystemService(NotificationManager::class.java).cancel(id)
        // Also collapse the unified island if the user dismissed the active notification.
        dismissIsland(context)
    }

    fun dismissIsland(context: Context) {
        DownloadLiveIslandState.markDismissed(clearFinished = true)
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.cancel(DownloadLiveIslandState.ISLAND_NOTIFICATION_ID)
    }

    fun autoDismissIsland(context: Context) {
        if (DownloadLiveIslandState.hasActiveDownloads()) return
        DownloadLiveIslandState.markDismissed(clearFinished = true)
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.cancel(DownloadLiveIslandState.ISLAND_NOTIFICATION_ID)
    }

    fun recordIslandInteraction(context: Context) {
        DownloadLiveIslandState.recordInteraction(context)
    }

    fun stepIsland(context: Context, delta: Int) {
        DownloadLiveIslandState.clearDismissed()
        val next = DownloadLiveIslandState.stepSelection(context, delta)
        if (next != null) {
            postUnifiedIsland(context, overrideItem = next, force = true)
        } else {
            dismissIsland(context)
        }
    }

    fun onAppClosed(context: Context) {
        // Auto-lock the dynamic island when the app is fully closed and no active downloads remain.
        if (!DownloadLiveIslandState.hasActiveDownloads()) {
            autoDismissIsland(context)
        }
    }

    fun onAppOpened(context: Context) {
        val items = DownloadLiveIslandState.eligibleItems()
        if (items.isEmpty()) return
        if (DownloadLiveIslandState.hasActiveDownloads(items) || DownloadLiveIslandState.getLastViewedId(context) != null) {
            if (!DownloadLiveIslandState.isDismissed()) {
                DownloadLiveIslandState.recordInteraction(context)
                postUnifiedIsland(context, overrideItem = null, force = true)
            }
        }
    }

    fun onItemRemoved(context: Context, id: Int) {
        dismissedProgressIds.remove(id)
        lastProgressPostAt.remove(id)
        DownloadLiveIslandState.forgetItem(context, id)
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.cancel(id)
        val remaining = DownloadLiveIslandState.eligibleItems().filterNot { it.id == id }
        if (remaining.isEmpty()) {
            nm.cancel(DownloadLiveIslandState.ISLAND_NOTIFICATION_ID)
            DownloadLiveIslandState.cancelIdleTimer()
        } else if (!DownloadLiveIslandState.isDismissed()) {
            postUnifiedIsland(context, overrideItem = null, force = true)
        }
    }

    fun clearDismissed(id: Int) {
        dismissedProgressIds.remove(id)
        DownloadLiveIslandState.clearDismissed()
    }

    fun showProgressNotificationThrottled(context: Context, item: DownloadItem) {
        if (shouldPostProgress(item.id)) postProgressNotification(context, item)
    }

    fun showCopyingTempNotificationThrottled(context: Context, item: DownloadItem) {
        if (shouldPostProgress(item.id)) postCopyingTempNotification(context, item)
    }

    fun cancelCompleteNotification(context: Context, id: Int) {
        context.getSystemService(NotificationManager::class.java).cancel(COMPLETE_TAG, id)
    }

    fun createNotificationChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        val progressChannel = NotificationChannel(
            FluxGetDownloadManager.CHANNEL_ID,
            context.getString(R.string.download_notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.download_notification_channel_desc)
            setSound(null, null)
        }
        nm.createNotificationChannel(progressChannel)
        val eventChannel = NotificationChannel(
            FluxGetDownloadManager.EVENT_CHANNEL_ID,
            context.getString(R.string.download_event_notification_channel_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.download_event_notification_channel_desc)
        }
        nm.createNotificationChannel(eventChannel)
    }

    fun buildSummaryNotification(context: Context, activeCount: Int): Notification {
        val downloadsPi = downloadsListPendingIntent(context)
        val text = if (activeCount > 0)
            context.resources.getQuantityString(R.plurals.download_notification_group_summary, activeCount, activeCount)
        else
            context.getString(R.string.download_foreground_notification_text)
        return NotificationCompat.Builder(context, FluxGetDownloadManager.CHANNEL_ID)
            .setContentTitle(context.getString(R.string.download_foreground_notification_title))
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_notification_24)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(downloadsPi)
            .setGroup(DOWNLOAD_GROUP_KEY)
            .setGroupSummary(true)
            .build()
    }

    fun showQueuedNotification(context: Context, item: DownloadItem) {
        if (FluxGetDownloadManager.isRemoved(item.id) || item.id in dismissedProgressIds) return
        DownloadLiveIslandState.clearDismissed()
        DownloadLiveIslandState.recordInteraction(context)
        takeGlobalSlot(force = true)
        postUnifiedIsland(context, overrideItem = item, force = true)
    }

    fun showProgressNotification(context: Context, item: DownloadItem) {
        if (FluxGetDownloadManager.isRemoved(item.id) || item.id in dismissedProgressIds) return
        DownloadLiveIslandState.clearDismissed()
        takeGlobalSlot(force = true)
        postProgressNotification(context, item)
    }

    private fun postProgressNotification(context: Context, item: DownloadItem) {
        if (FluxGetDownloadManager.isRemoved(item.id) || item.id in dismissedProgressIds) return
        if (DownloadLiveIslandState.isDismissed()) return
        lastProgressPostAt[item.id] = SystemClock.elapsedRealtime()
        postUnifiedIsland(context, overrideItem = item, force = false)
    }

    fun showAllocationNotification(context: Context, item: DownloadItem) {
        if (FluxGetDownloadManager.isRemoved(item.id) || item.id in dismissedProgressIds) return
        DownloadLiveIslandState.clearDismissed()
        takeGlobalSlot(force = true)
        postUnifiedIsland(context, overrideItem = item, force = true)
    }

    fun showCopyingTempNotification(context: Context, item: DownloadItem) {
        if (FluxGetDownloadManager.isRemoved(item.id) || item.id in dismissedProgressIds) return
        DownloadLiveIslandState.clearDismissed()
        takeGlobalSlot(force = true)
        postCopyingTempNotification(context, item)
    }

    private fun postCopyingTempNotification(context: Context, item: DownloadItem) {
        if (FluxGetDownloadManager.isRemoved(item.id) || item.id in dismissedProgressIds) return
        if (DownloadLiveIslandState.isDismissed()) return
        lastProgressPostAt[item.id] = SystemClock.elapsedRealtime()
        postUnifiedIsland(context, overrideItem = item, force = false)
    }

    fun showDeletingTempNotification(context: Context, item: DownloadItem) {
        if (FluxGetDownloadManager.isRemoved(item.id) || item.id in dismissedProgressIds) return
        DownloadLiveIslandState.clearDismissed()
        takeGlobalSlot(force = true)
        postUnifiedIsland(context, overrideItem = item, force = true)
    }

    fun showStoppedNotification(context: Context, item: DownloadItem) {
        if (FluxGetDownloadManager.isRemoved(item.id)) return
        when {
            item.status == DownloadStatus.QUEUED -> showQueuedNotification(context, item)
            item.status != DownloadStatus.PAUSED -> Unit
            else -> {
                val nm = context.getSystemService(NotificationManager::class.java)
                nm.cancel(item.id)
                if (!DownloadLiveIslandState.isDismissed()) {
                    postUnifiedIsland(context, overrideItem = item, force = true)
                    DownloadLiveIslandState.syncIdleTimer(context, mergedItemList(item))
                }
            }
        }
    }

    fun showCompleteNotification(context: Context, item: DownloadItem) {
        dismissedProgressIds.remove(item.id)
        lastProgressPostAt.remove(item.id)
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.cancel(item.id)

        // Keep item briefly visible on the unified island if it was active/selected there.
        if (!DownloadLiveIslandState.isDismissed()) {
            DownloadLiveIslandState.markRecentlyFinished(item.id)
            postUnifiedIsland(context, overrideItem = item, force = true)
            DownloadLiveIslandState.syncIdleTimer(context, mergedItemList(item))
        }

        if (item.file == null && item.contentUri == null) return
        if (!isPushEnabled(context)) return

        val openPi = openDownloadPendingIntent(context, item.id)
        val downloadsPi = downloadsListPendingIntent(context)
        val appearance = appearance(context)

        val builder = NotificationCompat.Builder(
            context,
            if (appearance.notifQuietComplete) FluxGetDownloadManager.CHANNEL_ID else FluxGetDownloadManager.EVENT_CHANNEL_ID
        )
            .setSmallIcon(R.drawable.ic_notification_24)
            .setLargeIcon(DownloadIslandArtwork.whiteBadgeBitmap(context))
            .setContentTitle(item.filename)
            .setContentText(context.getString(R.string.download_notification_complete))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(false)
            .setOngoing(false)
            .setOnlyAlertOnce(true)
            .setContentIntent(downloadsPi)
        if (appearance.notifActions) {
            builder.addAction(0, context.getString(R.string.action_open), openPi)
        }
        takeGlobalSlot(force = true)
        nm.notify(COMPLETE_TAG, item.id, builder.build())
    }

    fun showFailedNotification(context: Context, item: DownloadItem) {
        dismissedProgressIds.remove(item.id)
        lastProgressPostAt.remove(item.id)
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.cancel(item.id)

        if (!DownloadLiveIslandState.isDismissed()) {
            DownloadLiveIslandState.markRecentlyFinished(item.id)
            postUnifiedIsland(context, overrideItem = item, force = true)
            DownloadLiveIslandState.syncIdleTimer(context, mergedItemList(item))
        }

        if (!isPushEnabled(context)) return
        val downloadsPi = downloadsListPendingIntent(context)
        NotificationCompat.Builder(context, FluxGetDownloadManager.EVENT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_24)
            .setLargeIcon(DownloadIslandArtwork.whiteBadgeBitmap(context))
            .setContentTitle(item.filename)
            .setContentText(context.getString(R.string.download_notification_failed))
            .setGroup(DOWNLOAD_GROUP_KEY)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(downloadsPi)
            .build()
            .let {
                takeGlobalSlot(force = true)
                nm.notify(COMPLETE_TAG, item.id, it)
            }
    }

    fun showRetryingNotification(context: Context, item: DownloadItem) {
        lastProgressPostAt.remove(item.id)
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.cancel(item.id)
        if (!DownloadLiveIslandState.isDismissed()) {
            postUnifiedIsland(context, overrideItem = item, force = true)
        }
    }

    @ChecksSdkIntAtLeast(api = Build.VERSION_CODES.BAKLAVA)
    fun supportsLiveUpdates(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA

    @ChecksSdkIntAtLeast(api = Build.VERSION_CODES.BAKLAVA)
    fun canPostLiveUpdates(context: Context): Boolean =
        supportsLiveUpdates() &&
            runCatching { context.getSystemService(NotificationManager::class.java).canPostPromotedNotifications() }.getOrDefault(false)

    private fun mergedItemList(overrideItem: DownloadItem?): List<DownloadItem> {
        val base = FluxGetDownloadManager.downloadsFlow.value
        if (overrideItem == null || FluxGetDownloadManager.isRemoved(overrideItem.id)) return base
        val index = base.indexOfFirst { it.id == overrideItem.id }
        return if (index >= 0) {
            base.toMutableList().apply { set(index, overrideItem) }
        } else {
            listOf(overrideItem) + base
        }
    }

    private fun postUnifiedIsland(context: Context, overrideItem: DownloadItem?, force: Boolean) {
        if (DownloadLiveIslandState.isDismissed()) return
        val nm = context.getSystemService(NotificationManager::class.java)
        val allItems = mergedItemList(overrideItem)
        val eligible = DownloadLiveIslandState.eligibleItems(allItems)
        if (eligible.isEmpty()) {
            nm.cancel(DownloadLiveIslandState.ISLAND_NOTIFICATION_ID)
            DownloadLiveIslandState.cancelIdleTimer()
            return
        }

        val (selectedIdx, selected) = DownloadLiveIslandState.resolveSelectedItem(context, eligible) ?: return
        // Ensure no stray duplicate per-item progress notifications stay visible in the shade.
        if (overrideItem != null) {
            nm.cancel(overrideItem.id)
        }

        val appearance = appearance(context)
        val model = buildDisplayModel(context, selected, appearance, selectedIdx, eligible.size)
        val isActive = DownloadLiveIslandState.hasActiveDownloads(allItems)
        val ongoing = isActive

        // Sync idle auto-dismiss countdown whenever there is no active download.
        DownloadLiveIslandState.syncIdleTimer(context, allItems)

        if (appearance.notifLiveUpdate && canPostLiveUpdates(context)) {
            val posted = runCatching {
                postPromotedLiveIslandNotification(
                    context = context,
                    nm = nm,
                    item = selected,
                    model = model,
                    appearance = appearance,
                    totalCount = eligible.size,
                    ongoing = ongoing
                )
            }.isSuccess
            if (posted) return
        }

        val notification = buildSpotifyShadeNotification(
            context = context,
            item = selected,
            model = model,
            appearance = appearance,
            totalCount = eligible.size,
            ongoing = ongoing
        )

        if (force) {
            val calm = takeGlobalSlot(force = true)
            nm.notify(DownloadLiveIslandState.ISLAND_NOTIFICATION_ID, notification)
            if (!calm) {
                val expected = stateKey(selected)
                FluxGetDownloadManager.applicationScope.launch {
                    delay(REPOST_DELAY_MS)
                    if (DownloadLiveIslandState.isDismissed()) return@launch
                    val latestList = DownloadLiveIslandState.eligibleItems()
                    val latest = latestList.firstOrNull { it.id == selected.id } ?: return@launch
                    if (stateKey(latest) == expected) {
                        val (idx, item) = DownloadLiveIslandState.resolveSelectedItem(context, latestList) ?: return@launch
                        val refreshed = buildDisplayModel(context, item, appearance(context), idx, latestList.size)
                        val rebuilt = buildSpotifyShadeNotification(
                            context, item, refreshed, appearance(context), latestList.size,
                            DownloadLiveIslandState.hasActiveDownloads()
                        )
                        takeGlobalSlot(force = true)
                        nm.notify(DownloadLiveIslandState.ISLAND_NOTIFICATION_ID, rebuilt)
                    }
                }
            }
        } else {
            nm.notify(DownloadLiveIslandState.ISLAND_NOTIFICATION_ID, notification)
        }
    }

    private data class IslandDisplayModel(
        val title: String,
        val subtitle: String,
        val liveSubtitle: String,
        val leftLabel: String,
        val rightLabel: String,
        val progress: Int,
        val indeterminate: Boolean,
        val paused: Boolean,
        val completed: Boolean,
        val failed: Boolean,
        val index: Int,
        val total: Int,
        val primaryIconRes: Int,
        val primaryDesc: String,
        val primaryIntent: PendingIntent,
        val primaryEnabled: Boolean,
        val shortChipText: String?
    )

    private fun buildDisplayModel(
        context: Context,
        item: DownloadItem,
        appearance: DownloadAppearance,
        index: Int,
        total: Int
    ): IslandDisplayModel {
        val statusText: String
        val metaText: String?
        val indeterminate: Boolean
        val progress: Int
        val paused: Boolean
        val completed = item.status == DownloadStatus.COMPLETE
        val failed = item.status == DownloadStatus.FAILED
        val leftLabel: String
        val rightLabel: String

        when (item.status) {
            DownloadStatus.QUEUED -> {
                statusText = context.getString(R.string.download_status_queued)
                metaText = if (item.totalBytes > 0) formatFileSize(item.totalBytes) else null
                indeterminate = false
                progress = item.progressPercent.coerceAtLeast(0)
                paused = true
                leftLabel = formatFileSize(item.bytesDownloaded)
                rightLabel = if (item.totalBytes > 0) formatFileSize(item.totalBytes) else "—"
            }
            DownloadStatus.CONNECTING -> {
                statusText = context.getString(R.string.download_status_connecting)
                metaText = if (item.totalBytes > 0) formatFileSize(item.totalBytes) else null
                indeterminate = true
                progress = 0
                paused = false
                leftLabel = formatFileSize(item.bytesDownloaded)
                rightLabel = if (item.totalBytes > 0) formatFileSize(item.totalBytes) else "—"
            }
            DownloadStatus.RETRYING -> {
                statusText = if (item.retryDelaySec > 0)
                    context.getString(R.string.download_status_retrying_in, item.retryDelaySec)
                else
                    context.getString(R.string.download_status_retrying)
                metaText = buildPausedProgressText(context, item)
                indeterminate = true
                progress = item.progressPercent.coerceAtLeast(0)
                paused = false
                leftLabel = formatFileSize(item.bytesDownloaded)
                rightLabel = if (item.totalBytes > 0) formatFileSize(item.totalBytes) else "—"
            }
            DownloadStatus.ALLOCATING -> {
                val pct = item.allocationProgress.coerceIn(0, 100)
                statusText = context.getString(R.string.download_status_allocating, pct)
                metaText = if (item.totalBytes > 0) formatFileSize(item.totalBytes) else null
                indeterminate = pct == 0
                progress = pct
                paused = false
                leftLabel = "$pct%"
                rightLabel = if (item.totalBytes > 0) formatFileSize(item.totalBytes) else "100%"
            }
            DownloadStatus.DECRYPTING -> {
                val segTotal = item.segmentsTotal.coerceAtLeast(1)
                progress = (item.segmentsCompleted * 100 / segTotal).coerceIn(0, 100)
                statusText = context.getString(R.string.download_status_decrypting)
                metaText = context.getString(R.string.download_status_segment_progress, item.segmentsCompleted, item.segmentsTotal)
                indeterminate = false
                paused = false
                leftLabel = "$progress%"
                rightLabel = "${item.segmentsCompleted}/${item.segmentsTotal}"
            }
            DownloadStatus.MUXING -> {
                val muxFraction = muxProgressFraction(item)
                progress = ((muxFraction ?: 0f) * 100).toInt().coerceIn(0, 100)
                statusText = muxStatusLabel(context, item)
                metaText = null
                indeterminate = muxFraction == null
                paused = false
                leftLabel = if (indeterminate) "—" else "$progress%"
                rightLabel = "100%"
            }
            DownloadStatus.CONVERTING -> {
                val pct = item.muxProgress.coerceIn(0, 100)
                progress = pct
                statusText = context.getString(R.string.download_status_converting, pct)
                metaText = null
                indeterminate = pct <= 0
                paused = false
                leftLabel = "$pct%"
                rightLabel = "100%"
            }
            DownloadStatus.COPYING_TEMP -> {
                val pct = item.copyProgress.coerceIn(0, 100)
                progress = pct
                statusText = context.getString(R.string.download_copying_temp_notification, pct)
                metaText = null
                indeterminate = pct == 0
                paused = false
                leftLabel = "$pct%"
                rightLabel = "100%"
            }
            DownloadStatus.DELETING_TEMP -> {
                progress = 100
                statusText = context.getString(R.string.download_deleting_temp_notification)
                metaText = null
                indeterminate = true
                paused = false
                leftLabel = "—"
                rightLabel = "—"
            }
            DownloadStatus.PAUSED -> {
                val label = when (item.wait) {
                    DownloadWait.NETWORK -> context.getString(R.string.download_notification_waiting_network)
                    DownloadWait.UNMETERED -> context.getString(R.string.download_notification_waiting_unmetered)
                    DownloadWait.SCHEDULE -> context.getString(R.string.download_notification_waiting_schedule)
                    DownloadWait.CUSTOM_SCHEDULE -> context.getString(
                        R.string.download_notification_waiting_custom_schedule,
                        formatScheduledDateTime(context, item.scheduledStartAtMillis)
                    )
                    DownloadWait.NONE, DownloadWait.SYSTEM -> context.getString(R.string.download_notification_paused)
                }
                val pct = item.progressPercent
                val elapsedSec = item.activeElapsedMs / 1000L
                statusText = if (pct >= 0) "$label  \u2022  $pct%" else label
                metaText = if (elapsedSec >= 1L && item.wait != DownloadWait.CUSTOM_SCHEDULE) formatElapsed(elapsedSec) else null
                indeterminate = false
                progress = pct.coerceAtLeast(0)
                paused = true
                leftLabel = formatFileSize(item.bytesDownloaded)
                rightLabel = if (item.totalBytes > 0) formatFileSize(item.totalBytes) else "—"
            }
            DownloadStatus.COMPLETE -> {
                progress = 100
                statusText = context.getString(R.string.download_notification_complete)
                metaText = if (item.bytesDownloaded > 0) formatFileSize(item.bytesDownloaded) else null
                indeterminate = false
                paused = false
                leftLabel = if (item.bytesDownloaded > 0) formatFileSize(item.bytesDownloaded) else "100%"
                rightLabel = "100%"
            }
            DownloadStatus.FAILED -> {
                progress = item.progressPercent.coerceAtLeast(0)
                statusText = context.getString(R.string.download_notification_failed)
                metaText = item.errorMessage?.takeIf { it.isNotBlank() }
                indeterminate = false
                paused = true
                leftLabel = formatFileSize(item.bytesDownloaded)
                rightLabel = if (item.totalBytes > 0) formatFileSize(item.totalBytes) else "—"
            }
            else -> {
                val pct = item.progressPercent
                val speedEtaText = if (appearance.notifSpeed) buildSpeedEtaText(context, item) else null
                val segmentText = if (item.segmentsTotal > 0)
                    context.getString(R.string.download_status_segment_progress, item.segmentsCompleted, item.segmentsTotal)
                else null
                val stageText = streamStageLabel(context, item)
                val combined = listOfNotNull(
                    if (pct >= 0) "$pct%" else null,
                    stageText,
                    segmentText,
                    speedEtaText
                )
                statusText = if (combined.isEmpty()) formatFileSize(item.bytesDownloaded) else combined.joinToString("  \u2022  ")
                metaText = null
                indeterminate = pct < 0
                progress = pct.coerceAtLeast(0)
                paused = false
                leftLabel = formatFileSize(item.bytesDownloaded)
                rightLabel = if (item.totalBytes > 0) {
                    formatFileSize(item.totalBytes)
                } else {
                    DownloadEta.secondsLeft(item)?.let { formatEta(context, it) } ?: "—"
                }
            }
        }

        val subtitle = listOfNotNull(statusText, metaText).joinToString("  \u2022  ")
        val liveSubtitle = when {
            item.status in DownloadStatus.TRANSFER_PHASE && item.totalBytes > 0 ->
                "${formatFileSize(item.bytesDownloaded)} / ${formatFileSize(item.totalBytes)}  \u2022  $subtitle"
            item.status == DownloadStatus.PAUSED && item.totalBytes > 0 ->
                "$subtitle  \u2022  ${formatFileSize(item.bytesDownloaded)} / ${formatFileSize(item.totalBytes)}"
            else -> subtitle
        }

        val (primaryIconRes, primaryDesc, primaryIntent, primaryEnabled) = when {
            completed -> Quad(
                R.drawable.ic_island_open_black,
                context.getString(R.string.action_open),
                openDownloadPendingIntent(context, item.id),
                true
            )
            failed -> Quad(
                R.drawable.ic_island_open_black,
                context.getString(R.string.action_open),
                downloadsListPendingIntent(context),
                true
            )
            item.status == DownloadStatus.PAUSED && (item.wait == DownloadWait.NONE || item.wait == DownloadWait.SYSTEM) -> Quad(
                R.drawable.ic_island_play_black,
                context.getString(R.string.download_island_toggle_resume),
                resumePendingIntent(context, item.id),
                true
            )
            item.status == DownloadStatus.PAUSED || item.status == DownloadStatus.QUEUED -> Quad(
                R.drawable.ic_island_pause_black,
                context.getString(R.string.download_island_toggle_pause),
                pausePendingIntent(context, item.id),
                true
            )
            item.status in DownloadStatus.ACTIVELY_WORKING && item.resumable -> Quad(
                R.drawable.ic_island_pause_black,
                context.getString(R.string.download_island_toggle_pause),
                pausePendingIntent(context, item.id),
                true
            )
            else -> Quad(
                R.drawable.ic_island_pause_black,
                context.getString(R.string.download_island_toggle_pause),
                downloadsListPendingIntent(context),
                false
            )
        }

        val shortChipText = when {
            completed -> "100%"
            !indeterminate && (item.status in DownloadStatus.TRANSFER_PHASE || item.status == DownloadStatus.PAUSED || item.status in DownloadStatus.PROCESSING_PHASE) ->
                "$progress%"
            else -> null
        }

        return IslandDisplayModel(
            title = item.filename,
            subtitle = subtitle,
            liveSubtitle = liveSubtitle,
            leftLabel = leftLabel,
            rightLabel = rightLabel,
            progress = progress,
            indeterminate = indeterminate,
            paused = paused,
            completed = completed,
            failed = failed,
            index = index,
            total = total,
            primaryIconRes = primaryIconRes,
            primaryDesc = primaryDesc,
            primaryIntent = primaryIntent,
            primaryEnabled = primaryEnabled,
            shortChipText = shortChipText
        )
    }

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

    private fun buildSpotifyShadeNotification(
        context: Context,
        item: DownloadItem,
        model: IslandDisplayModel,
        appearance: DownloadAppearance,
        totalCount: Int,
        ongoing: Boolean
    ): Notification {
        val phase = ((SystemClock.elapsedRealtime() % 2400L) / 2400f)
        val expandedBar = DownloadIslandArtwork.renderSpotifyProgressBar(
            progress = model.progress,
            indeterminate = model.indeterminate,
            paused = model.paused,
            completed = model.completed,
            compact = false,
            phase = phase
        )
        val compactBar = DownloadIslandArtwork.renderSpotifyProgressBar(
            progress = model.progress,
            indeterminate = model.indeterminate,
            paused = model.paused,
            completed = model.completed,
            compact = true,
            phase = phase
        )

        val cachedThumb: Bitmap? = null // LRU ImageBitmap conversion avoided synchronously on main path.
        val fileIconRes = DownloadIslandArtwork.fileIconRes(item.filename)
        val statusBadgeRes = DownloadIslandArtwork.statusBadgeRes(item.status)
        val contentIntent = if (model.completed) openDownloadPendingIntent(context, item.id) else downloadsListPendingIntent(context)
        val prevIntent = islandPrevPendingIntent(context)
        val nextIntent = islandNextPendingIntent(context)
        val dismissIntent = islandDismissPendingIntent(context)

        val expanded = RemoteViews(context.packageName, R.layout.notification_download_island).apply {
            setOnClickPendingIntent(R.id.island_root, contentIntent)
            setTextViewText(R.id.island_title, model.title)
            setTextViewText(R.id.island_subtitle, model.subtitle)
            setImageViewResource(R.id.island_app_badge, R.drawable.ic_notification_badge_white)
            setImageViewResource(R.id.island_status_badge, statusBadgeRes)

            if (cachedThumb != null) {
                setViewVisibility(R.id.island_thumb_bitmap, View.VISIBLE)
                setViewVisibility(R.id.island_thumb_icon, View.GONE)
                setImageViewBitmap(R.id.island_thumb_bitmap, cachedThumb)
            } else {
                setViewVisibility(R.id.island_thumb_bitmap, View.GONE)
                setViewVisibility(R.id.island_thumb_icon, View.VISIBLE)
                setImageViewResource(R.id.island_thumb_icon, fileIconRes)
            }

            if (appearance.notifProgress) {
                setViewVisibility(R.id.island_progress_row, View.VISIBLE)
                setTextViewText(R.id.island_progress_left, model.leftLabel)
                setTextViewText(R.id.island_progress_right, model.rightLabel)
                setImageViewBitmap(R.id.island_progress_bar, expandedBar)
            } else {
                setViewVisibility(R.id.island_progress_row, View.GONE)
            }

            if (totalCount > 1) {
                setViewVisibility(R.id.island_counter, View.VISIBLE)
                setTextViewText(
                    R.id.island_counter,
                    context.getString(R.string.download_island_position, model.index + 1, totalCount)
                )
                setOnClickPendingIntent(R.id.island_btn_prev, prevIntent)
                setOnClickPendingIntent(R.id.island_btn_next, nextIntent)
                setInt(R.id.island_btn_prev, "setImageAlpha", 255)
                setInt(R.id.island_btn_next, "setImageAlpha", 255)
            } else {
                setViewVisibility(R.id.island_counter, View.INVISIBLE)
                setOnClickPendingIntent(R.id.island_btn_prev, null)
                setOnClickPendingIntent(R.id.island_btn_next, null)
                setInt(R.id.island_btn_prev, "setImageAlpha", 82)
                setInt(R.id.island_btn_next, "setImageAlpha", 82)
            }

            setImageViewResource(R.id.island_btn_primary, model.primaryIconRes)
            setContentDescription(R.id.island_btn_primary, model.primaryDesc)
            setOnClickPendingIntent(R.id.island_btn_primary, model.primaryIntent)
            setInt(R.id.island_btn_primary, "setImageAlpha", if (model.primaryEnabled) 255 else 110)

            setImageViewResource(R.id.island_btn_dismiss, R.drawable.ic_island_close_white)
            setOnClickPendingIntent(R.id.island_btn_dismiss, dismissIntent)
        }

        val collapsed = RemoteViews(context.packageName, R.layout.notification_download_island_collapsed).apply {
            setOnClickPendingIntent(R.id.island_collapsed_root, contentIntent)
            setTextViewText(R.id.island_title, model.title)
            setTextViewText(R.id.island_subtitle, model.subtitle)
            setImageViewResource(R.id.island_app_badge, R.drawable.ic_notification_badge_white)
            setImageViewResource(R.id.island_thumb_icon, fileIconRes)
            setViewVisibility(R.id.island_thumb_bitmap, View.GONE)
            setViewVisibility(R.id.island_thumb_icon, View.VISIBLE)

            if (appearance.notifProgress) {
                setViewVisibility(R.id.island_progress_bar, View.VISIBLE)
                setImageViewBitmap(R.id.island_progress_bar, compactBar)
            } else {
                setViewVisibility(R.id.island_progress_bar, View.GONE)
            }

            setImageViewResource(R.id.island_btn_primary, model.primaryIconRes)
            setContentDescription(R.id.island_btn_primary, model.primaryDesc)
            setOnClickPendingIntent(R.id.island_btn_primary, model.primaryIntent)
            setInt(R.id.island_btn_primary, "setImageAlpha", if (model.primaryEnabled) 255 else 110)

            setImageViewResource(R.id.island_btn_dismiss, R.drawable.ic_island_close_white)
            setOnClickPendingIntent(R.id.island_btn_dismiss, dismissIntent)
        }

        return NotificationCompat.Builder(context, FluxGetDownloadManager.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_24)
            .setColor(Color.WHITE)
            .setContentTitle(model.title)
            .setContentText(model.subtitle)
            .setCustomContentView(collapsed)
            .setCustomBigContentView(expanded)
            .setOngoing(ongoing)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setGroup(DOWNLOAD_GROUP_KEY)
            .setContentIntent(contentIntent)
            .setDeleteIntent(dismissIntent)
            .build()
    }

    private fun truncateLiveTitle(filename: String, maxChars: Int = LIVE_TITLE_MAX_CHARS): String {
        val clean = filename.trim()
        if (clean.length <= maxChars) return clean
        val dotIndex = clean.lastIndexOf('.')
        if (dotIndex > 0 && dotIndex < clean.length - 1) {
            val ext = clean.substring(dotIndex)
            if (ext.length <= 6 && maxChars - ext.length - 1 >= 6) {
                val headLen = maxChars - ext.length - 1
                return clean.substring(0, headLen).trimEnd() + "\u2026" + ext
            }
        }
        return clean.substring(0, (maxChars - 1).coerceAtLeast(1)).trimEnd() + "\u2026"
    }

    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    private fun buildSpotifyLiveProgressStyle(
        progress: Int,
        indeterminate: Boolean,
        paused: Boolean
    ): Notification.ProgressStyle {
        val filled = progress.coerceIn(0, 100)
        val remaining = 100 - filled
        val fillColor = if (paused) LIVE_PAUSED_FILL_COLOR else LIVE_ACTIVE_FILL_COLOR
        return Notification.ProgressStyle().apply {
            setProgress(filled)
            setProgressIndeterminate(indeterminate)
            setStyledByProgress(false)
            setProgressTrackerIcon(DownloadIslandArtwork.spotifyTrackerIcon(paused = paused))
            if (!indeterminate) {
                val segments = buildList {
                    if (filled > 0) add(Notification.ProgressStyle.Segment(filled).setColor(fillColor))
                    if (remaining > 0) add(Notification.ProgressStyle.Segment(remaining).setColor(LIVE_TRACK_COLOR))
                }
                if (segments.isNotEmpty()) {
                    setProgressSegments(segments)
                }
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    private fun postPromotedLiveIslandNotification(
        context: Context,
        nm: NotificationManager,
        item: DownloadItem,
        model: IslandDisplayModel,
        appearance: DownloadAppearance,
        totalCount: Int,
        ongoing: Boolean
    ) {
        val titleSuffix = if (totalCount > 1) "  \u2022  ${model.index + 1}/$totalCount" else ""
        val contentIntent = if (model.completed) openDownloadPendingIntent(context, item.id) else downloadsListPendingIntent(context)

        val builder = Notification.Builder(context, FluxGetDownloadManager.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_24)
            .setLargeIcon(DownloadIslandArtwork.whiteBadgeBitmap(context))
            .setColor(Color.WHITE)
            .setContentTitle(truncateLiveTitle(model.title) + titleSuffix)
            .setContentText(model.liveSubtitle)
            .setOngoing(ongoing)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setContentIntent(contentIntent)
            .setDeleteIntent(islandDismissPendingIntent(context))

        builder.extras.putBoolean(EXTRA_REQUEST_PROMOTED_ONGOING, true)
        ignoreErrors { builder.setRequestPromotedOngoing(true) }

        if (model.shortChipText != null) {
            builder.setShortCriticalText(model.shortChipText)
        }

        if (appearance.notifProgress) {
            builder.setStyle(
                buildSpotifyLiveProgressStyle(
                    progress = model.progress,
                    indeterminate = model.indeterminate,
                    paused = model.paused
                )
            )
        } else {
            builder.setStyle(Notification.BigTextStyle().bigText(model.liveSubtitle))
        }

        if (appearance.notifActions) {
            // Single Pause/Resume (or Open when complete) circular-style primary action.
            val primaryIcon = when {
                model.completed || model.failed -> R.drawable.ic_island_open_white
                model.primaryIconRes == R.drawable.ic_island_play_black -> android.R.drawable.ic_media_play
                else -> android.R.drawable.ic_media_pause
            }
            val primaryLabel = when {
                model.completed || model.failed -> context.getString(R.string.action_open)
                model.primaryIconRes == R.drawable.ic_island_play_black -> context.getString(R.string.action_resume)
                else -> context.getString(R.string.action_pause)
            }
            builder.addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(context, primaryIcon),
                    primaryLabel,
                    model.primaryIntent
                ).build()
            )
            // Cycle button when multiple downloads exist (keeps action count within 3-slot limit).
            if (totalCount > 1) {
                builder.addAction(
                    liveAction(
                        context,
                        R.drawable.ic_island_next_white,
                        R.string.download_island_live_next,
                        islandNextPendingIntent(context)
                    )
                )
            }
            // Dismiss button closes the entire dynamic island.
            builder.addAction(
                liveAction(
                    context,
                    R.drawable.ic_island_close_white,
                    R.string.download_notification_dismiss,
                    islandDismissPendingIntent(context)
                )
            )
        }

        // Update in-place without cancel() so Android 16 keeps the Live Update card anchored smoothly.
        nm.notify(DownloadLiveIslandState.ISLAND_NOTIFICATION_ID, builder.build())
    }

    private fun liveAction(context: Context, iconRes: Int, labelRes: Int, intent: PendingIntent): Notification.Action =
        Notification.Action.Builder(Icon.createWithResource(context, iconRes), context.getString(labelRes), intent).build()

    private fun appearance(context: Context): DownloadAppearance =
        DownloadAppearance.read(PreferenceManager.getDefaultSharedPreferences(context))

    private fun isPushEnabled(context: Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context)[DownloadSettingsKeys.PUSH_NOTIFICATIONS]

    private fun downloadsListPendingIntent(context: Context): PendingIntent =
        PendingIntent.getActivity(
            context, REQ_CODE_ISLAND_OPEN,
            Intent(context, DownloadsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun openDownloadPendingIntent(context: Context, id: Int): PendingIntent =
        PendingIntent.getActivity(
            context, id,
            Intent(context, DownloadsActivity::class.java).apply {
                action = ACTION_OPEN_DOWNLOAD
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(DownloadsActivity.EXTRA_OPEN_ID, id)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun pausePendingIntent(context: Context, id: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context, id,
            Intent(context, DownloadActionReceiver::class.java).apply {
                action = DownloadActionReceiver.ACTION_PAUSE
                putExtra(DownloadActionReceiver.EXTRA_ID, id)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun resumePendingIntent(context: Context, id: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context, id,
            Intent(context, DownloadActionReceiver::class.java).apply {
                action = DownloadActionReceiver.ACTION_RESUME
                putExtra(DownloadActionReceiver.EXTRA_ID, id)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun islandPrevPendingIntent(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context, REQ_CODE_ISLAND_PREV,
            Intent(context, DownloadActionReceiver::class.java).apply {
                action = DownloadActionReceiver.ACTION_ISLAND_PREV
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun islandNextPendingIntent(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context, REQ_CODE_ISLAND_NEXT,
            Intent(context, DownloadActionReceiver::class.java).apply {
                action = DownloadActionReceiver.ACTION_ISLAND_NEXT
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun islandDismissPendingIntent(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context, REQ_CODE_ISLAND_DISMISS,
            Intent(context, DownloadActionReceiver::class.java).apply {
                action = DownloadActionReceiver.ACTION_ISLAND_DISMISS
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun buildPausedProgressText(context: Context, item: DownloadItem): String? {
        val pct = item.progressPercent
        return when {
            pct >= 0 && item.totalBytes > 0 ->
                context.getString(R.string.download_status_progress, pct, formatFileSize(item.bytesDownloaded), formatFileSize(item.totalBytes))
            pct >= 0 ->
                context.getString(R.string.download_status_progress_unknown_total, pct, formatFileSize(item.bytesDownloaded))
            item.bytesDownloaded > 0 ->
                context.getString(R.string.download_status_progress_indeterminate, formatFileSize(item.bytesDownloaded))
            else -> null
        }
    }

    private fun buildSpeedEtaText(context: Context, item: DownloadItem): String? {
        val speed = item.speedBytesPerSec
        if (speed <= 0L) return null
        val eta = DownloadEta.secondsLeft(item)
        return if (eta == null) {
            context.getString(R.string.download_speed_only, formatFileSize(speed))
        } else {
            context.getString(R.string.download_speed_eta, formatFileSize(speed), formatEta(context, eta))
        }
    }

    private fun formatElapsed(seconds: Long): String = when {
        seconds < 60 -> "${seconds}s"
        seconds < 3600 -> "${seconds / 60}m ${seconds % 60}s"
        else -> "${seconds / 3600}h ${(seconds % 3600) / 60}m"
    }
}
