package com.fluxget.manager.downloads

import com.fluxget.manager.util.formatFileSize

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
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.preference.PreferenceManager
import com.fluxget.manager.R
import com.fluxget.manager.appicon.AppIcon
import com.fluxget.manager.settings.downloads.DownloadSettingsKeys
import com.fluxget.manager.util.ignoreErrors
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.fluxget.manager.util.get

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
    private val LIVE_ACCENT_COLOR = Color.rgb(0x6D, 0x64, 0xFF)
    private val LIVE_PAUSED_COLOR = Color.rgb(0x94, 0xA3, 0xB8)
    private val LIVE_TRACK_COLOR = Color.argb(0x48, 0x94, 0xA3, 0xB8)

    private val invisibleTrackerIcon: Icon by lazy {
        Icon.createWithBitmap(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888))
    }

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
    }

    fun clearDismissed(id: Int) {
        dismissedProgressIds.remove(id)
    }

    fun showProgressNotificationThrottled(context: Context, item: DownloadItem) {
        if (shouldPostProgress(item.id)) postProgressNotification(context, item)
    }

    fun showCopyingTempNotificationThrottled(context: Context, item: DownloadItem) {
        if (shouldPostProgress(item.id)) postCopyingTempNotification(context, item)
    }

    private fun notifyReplacing(nm: NotificationManager, item: DownloadItem, notification: Notification) {
        val calm = takeGlobalSlot(force = true)
        nm.cancel(item.id)
        nm.notify(item.id, notification)
        if (calm) return
        val expected = stateKey(item)
        FluxGetDownloadManager.applicationScope.launch {
            delay(REPOST_DELAY_MS)
            val latest = FluxGetDownloadManager.downloadsFlow.value.firstOrNull { it.id == item.id } ?: return@launch
            if (!FluxGetDownloadManager.isRemoved(item.id) && stateKey(latest) == expected) {
                takeGlobalSlot(force = true)
                nm.notify(item.id, notification)
            }
        }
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
        takeGlobalSlot(force = true)
        val nm = context.getSystemService(NotificationManager::class.java)
        val builder = NotificationCompat.Builder(context, FluxGetDownloadManager.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_24)
            .setContentTitle(item.filename)
            .setContentText(context.getString(R.string.download_status_queued))
            .setGroup(DOWNLOAD_GROUP_KEY)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setProgress(0, 0, false)
        if (appearance(context).notifActions) {
            builder.addAction(0, context.getString(R.string.action_pause), pausePendingIntent(context, item.id))
            builder.addAction(0, context.getString(R.string.download_notification_dismiss), dismissPendingIntent(context, item.id))
        }
        nm.notify(item.id, builder.build())
    }

    fun showProgressNotification(context: Context, item: DownloadItem) {
        if (FluxGetDownloadManager.isRemoved(item.id) || item.id in dismissedProgressIds) return
        takeGlobalSlot(force = true)
        postProgressNotification(context, item)
    }

    private fun postProgressNotification(context: Context, item: DownloadItem) {
        if (FluxGetDownloadManager.isRemoved(item.id) || item.id in dismissedProgressIds) return
        val appearance = appearance(context)
        lastProgressPostAt[item.id] = SystemClock.elapsedRealtime()
        val nm = context.getSystemService(NotificationManager::class.java)

        val statusText: String
        val metaText: String?
        val indeterminate: Boolean
        val progress: Int
        val showPause: Boolean

        when (item.status) {
            DownloadStatus.CONNECTING -> {
                val sizeStr = if (item.totalBytes > 0) formatFileSize(item.totalBytes) else null
                statusText = sizeStr ?: context.getString(R.string.download_status_connecting)
                metaText = if (sizeStr != null) context.getString(R.string.download_status_connecting) else null
                indeterminate = true
                progress = 0
                showPause = true
            }
            DownloadStatus.RETRYING -> {
                val pct = item.progressPercent
                val sizeStr = when {
                    item.bytesDownloaded > 0 && pct >= 0 && item.totalBytes > 0 ->
                        context.getString(R.string.download_status_progress, pct, formatFileSize(item.bytesDownloaded), formatFileSize(item.totalBytes))
                    item.bytesDownloaded > 0 && pct >= 0 ->
                        context.getString(R.string.download_status_progress_unknown_total, pct, formatFileSize(item.bytesDownloaded))
                    item.bytesDownloaded > 0 ->
                        context.getString(R.string.download_status_progress_indeterminate, formatFileSize(item.bytesDownloaded))
                    item.totalBytes > 0 -> formatFileSize(item.totalBytes)
                    else -> null
                }
                val retryStr = if (item.retryDelaySec > 0)
                    context.getString(R.string.download_status_retrying_in, item.retryDelaySec)
                else
                    context.getString(R.string.download_status_retrying)
                statusText = sizeStr ?: retryStr
                metaText = if (sizeStr != null) retryStr else null
                indeterminate = true
                progress = 0
                showPause = true
            }
            DownloadStatus.DECRYPTING -> {
                val total = item.segmentsTotal.coerceAtLeast(1)
                statusText = context.getString(R.string.download_status_decrypting)
                metaText = context.getString(R.string.download_status_segment_progress, item.segmentsCompleted, item.segmentsTotal)
                indeterminate = false
                progress = item.segmentsCompleted * 100 / total
                showPause = false
            }
            DownloadStatus.MUXING -> {
                statusText = muxStatusLabel(context, item)
                metaText = null
                val muxFraction = muxProgressFraction(item)
                indeterminate = muxFraction == null
                progress = ((muxFraction ?: 0f) * 100).toInt()
                showPause = false
            }
            DownloadStatus.CONVERTING -> {
                val pct = item.muxProgress
                statusText = context.getString(R.string.download_status_converting, pct)
                metaText = null
                indeterminate = pct <= 0
                progress = pct
                showPause = false
            }
            else -> {
                val pct = item.progressPercent
                val downloaded = formatFileSize(item.bytesDownloaded)
                statusText = if (pct >= 0) {
                    if (item.totalBytes > 0)
                        context.getString(R.string.download_status_progress, pct, downloaded, formatFileSize(item.totalBytes))
                    else
                        context.getString(R.string.download_status_progress_unknown_total, pct, downloaded)
                } else {
                    context.getString(R.string.download_status_progress_indeterminate, downloaded)
                }
                val speedEtaText = if (appearance.notifSpeed) buildSpeedEtaText(context, item) else null
                val segmentText = if (item.segmentsTotal > 0) context.getString(R.string.download_status_segment_progress, item.segmentsCompleted, item.segmentsTotal) else null
                val combinedMeta = listOfNotNull(streamStageLabel(context, item), segmentText, speedEtaText)
                metaText = if (combinedMeta.isEmpty()) null else combinedMeta.joinToString("  \u2022  ")
                indeterminate = pct < 0
                progress = pct.coerceAtLeast(0)
                showPause = item.resumable
            }
        }

        val downloadsPi = downloadsListPendingIntent(context)

        val compactMetaText = when {
            metaText != null && item.status == DownloadStatus.DOWNLOADING -> metaText
            metaText != null -> metaText
            else -> null
        }
        val cleanSizeLine = when {
            item.status in DownloadStatus.TRANSFER_PHASE && item.totalBytes > 0 ->
                "${formatFileSize(item.bytesDownloaded)} / ${formatFileSize(item.totalBytes)}"
            item.status in DownloadStatus.TRANSFER_PHASE && item.bytesDownloaded > 0 ->
                formatFileSize(item.bytesDownloaded)
            else -> statusText
        }
        val contentText = when {
            item.status in DownloadStatus.TRANSFER_PHASE && compactMetaText != null ->
                "$cleanSizeLine\n$compactMetaText"
            item.status in DownloadStatus.TRANSFER_PHASE -> cleanSizeLine
            compactMetaText != null -> "$statusText  \u2022  $compactMetaText"
            else -> statusText
        }
        val liveContentText = when {
            item.status in DownloadStatus.TRANSFER_PHASE && compactMetaText != null ->
                "$cleanSizeLine  \u2022  $compactMetaText"
            item.status in DownloadStatus.TRANSFER_PHASE -> cleanSizeLine
            compactMetaText != null -> "$statusText  \u2022  $compactMetaText"
            else -> statusText
        }

        if (appearance.notifLiveUpdate && canPostLiveUpdates(context)) {
            val posted = runCatching {
                postLiveProgressNotification(
                    context, nm, item, appearance, liveContentText,
                    progress, indeterminate, showPause, downloadsPi
                )
            }.isSuccess
            if (posted) return
        }

        val builder = NotificationCompat.Builder(context, FluxGetDownloadManager.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_24)
            .setContentTitle(item.filename)
            .setContentText(contentText.replace("\n", "  \u2022  "))
            .setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setGroup(DOWNLOAD_GROUP_KEY)
            .setContentIntent(downloadsPi)

        if (!indeterminate && item.status in DownloadStatus.TRANSFER_PHASE) {
            builder.setSubText("$progress%")
        }

        if (appearance.notifProgress) {
            builder.setProgress(100, progress, indeterminate)
        }

        if (appearance.notifActions) {
            if (showPause) {
                builder.addAction(0, context.getString(R.string.action_pause), pausePendingIntent(context, item.id))
            }
            builder.addAction(0, context.getString(R.string.download_notification_dismiss), dismissPendingIntent(context, item.id))
        }

        nm.notify(item.id, builder.build())
    }

    fun showAllocationNotification(context: Context, item: DownloadItem) {
        if (FluxGetDownloadManager.isRemoved(item.id) || item.id in dismissedProgressIds) return
        takeGlobalSlot(force = true)
        val nm = context.getSystemService(NotificationManager::class.java)
        val pct = item.allocationProgress
        val allocStr = context.getString(R.string.download_status_allocating, pct)
        val contentText = if (item.totalBytes > 0)
            "${formatFileSize(item.totalBytes)}  \u2022  $allocStr"
        else
            allocStr
        NotificationCompat.Builder(context, FluxGetDownloadManager.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_24)
            .setContentTitle(item.filename)
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setProgress(100, pct, pct == 0)
            .setGroup(DOWNLOAD_GROUP_KEY)
            .build()
            .let { nm.notify(item.id, it) }
    }

    fun showCopyingTempNotification(context: Context, item: DownloadItem) {
        if (FluxGetDownloadManager.isRemoved(item.id) || item.id in dismissedProgressIds) return
        takeGlobalSlot(force = true)
        postCopyingTempNotification(context, item)
    }

    private fun postCopyingTempNotification(context: Context, item: DownloadItem) {
        if (FluxGetDownloadManager.isRemoved(item.id) || item.id in dismissedProgressIds) return
        lastProgressPostAt[item.id] = SystemClock.elapsedRealtime()
        val nm = context.getSystemService(NotificationManager::class.java)
        val progress = item.copyProgress
        NotificationCompat.Builder(context, FluxGetDownloadManager.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_24)
            .setContentTitle(item.filename)
            .setContentText(context.getString(R.string.download_copying_temp_notification, progress))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setProgress(100, progress, progress == 0)
            .setGroup(DOWNLOAD_GROUP_KEY)
            .build()
            .let { nm.notify(item.id, it) }
    }

    fun showDeletingTempNotification(context: Context, item: DownloadItem) {
        if (FluxGetDownloadManager.isRemoved(item.id) || item.id in dismissedProgressIds) return
        takeGlobalSlot(force = true)
        val nm = context.getSystemService(NotificationManager::class.java)
        NotificationCompat.Builder(context, FluxGetDownloadManager.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_24)
            .setContentTitle(item.filename)
            .setContentText(context.getString(R.string.download_deleting_temp_notification))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setProgress(0, 0, true)
            .setGroup(DOWNLOAD_GROUP_KEY)
            .build()
            .let { nm.notify(item.id, it) }
    }

    fun showStoppedNotification(context: Context, item: DownloadItem) {
        when {
            item.status == DownloadStatus.QUEUED -> showQueuedNotification(context, item)
            item.status != DownloadStatus.PAUSED -> Unit
            else -> when (item.wait) {
                DownloadWait.NETWORK -> showWaitingNetworkNotification(context, item)
                DownloadWait.UNMETERED -> showWaitingUnmeteredNotification(context, item)
                DownloadWait.SCHEDULE -> showWaitingScheduleNotification(context, item)
                DownloadWait.CUSTOM_SCHEDULE -> showWaitingCustomScheduleNotification(context, item)
                DownloadWait.NONE, DownloadWait.SYSTEM -> showPausedNotification(context, item)
            }
        }
    }

    private fun showPausedNotification(context: Context, item: DownloadItem) {
        showWaitingStateNotification(
            context, item,
            label = context.getString(R.string.download_notification_paused),
            includeElapsed = true,
            actionLabel = context.getString(R.string.action_resume),
            actionPendingIntent = resumePendingIntent(context, item.id)
        )
    }

    private fun showWaitingUnmeteredNotification(context: Context, item: DownloadItem) {
        showWaitingStateNotification(
            context, item,
            label = context.getString(R.string.download_notification_waiting_unmetered),
            includeElapsed = true,
            actionLabel = context.getString(R.string.action_pause),
            actionPendingIntent = pausePendingIntent(context, item.id)
        )
    }

    private fun showWaitingNetworkNotification(context: Context, item: DownloadItem) {
        showWaitingStateNotification(
            context, item,
            label = context.getString(R.string.download_notification_waiting_network),
            includeElapsed = true,
            actionLabel = context.getString(R.string.action_pause),
            actionPendingIntent = pausePendingIntent(context, item.id)
        )
    }

    private fun showWaitingScheduleNotification(context: Context, item: DownloadItem) {
        showWaitingStateNotification(
            context, item,
            label = context.getString(R.string.download_notification_waiting_schedule),
            includeElapsed = true,
            actionLabel = context.getString(R.string.action_pause),
            actionPendingIntent = pausePendingIntent(context, item.id)
        )
    }

    private fun showWaitingCustomScheduleNotification(context: Context, item: DownloadItem) {
        showWaitingStateNotification(
            context, item,
            label = context.getString(
                R.string.download_notification_waiting_custom_schedule,
                formatScheduledDateTime(context, item.scheduledStartAtMillis)
            ),
            includeElapsed = false,
            actionLabel = context.getString(R.string.action_pause),
            actionPendingIntent = pausePendingIntent(context, item.id)
        )
    }

    private fun showWaitingStateNotification(
        context: Context,
        item: DownloadItem,
        label: String,
        includeElapsed: Boolean,
        actionLabel: String,
        actionPendingIntent: PendingIntent
    ) {
        if (FluxGetDownloadManager.isRemoved(item.id)) return
        val nm = context.getSystemService(NotificationManager::class.java)
        val pct = item.progressPercent
        val progressText = buildPausedProgressText(context, item)
        val metaLabel = if (includeElapsed) {
            val elapsedSec = item.activeElapsedMs / 1000L
            if (elapsedSec >= 1L) "$label  \u2022  ${formatElapsed(elapsedSec)}" else label
        } else label
        val contentText = if (progressText != null) "$progressText  \u2022  $metaLabel" else metaLabel

        val appearance = appearance(context)
        if (appearance.notifLiveUpdate && canPostLiveUpdates(context)) {
            val liveText = if (progressText != null) "$label  \u2022  $progressText" else label
            val posted = runCatching {
                postLivePausedNotification(
                    context = context,
                    nm = nm,
                    item = item,
                    appearance = appearance,
                    contentText = liveText,
                    progress = pct.coerceAtLeast(0),
                    actionLabel = actionLabel,
                    actionPendingIntent = actionPendingIntent,
                    contentIntent = downloadsListPendingIntent(context)
                )
            }.isSuccess
            if (posted) return
        }

        val builder = NotificationCompat.Builder(context, FluxGetDownloadManager.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_24)
            .setGroup(DOWNLOAD_GROUP_KEY)
            .setContentTitle(item.filename)
            .setContentText(contentText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
            .setOngoing(false)
            .setOnlyAlertOnce(true)
            .setSilent(true)
        if (appearance.notifProgress) {
            builder.setProgress(100, pct.coerceAtLeast(0), false)
        }
        if (appearance.notifActions) {
            builder.addAction(0, actionLabel, actionPendingIntent)
        }
        notifyReplacing(nm, item, builder.build())
    }

    fun showCompleteNotification(context: Context, item: DownloadItem) {
        dismissedProgressIds.remove(item.id)
        lastProgressPostAt.remove(item.id)
        val nm = context.getSystemService(NotificationManager::class.java)
        if (item.file == null && item.contentUri == null) {
            nm.cancel(item.id)
            return
        }

        nm.cancel(item.id)

        if (!isPushEnabled(context)) return

        val openIntent = Intent(context, DownloadsActivity::class.java).apply {
            action = ACTION_OPEN_DOWNLOAD
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(DownloadsActivity.EXTRA_OPEN_ID, item.id)
        }
        val openPi = PendingIntent.getActivity(
            context, item.id, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val downloadsPi = downloadsListPendingIntent(context)

        val appearance = appearance(context)
        val builder = NotificationCompat.Builder(
            context,
            if (appearance.notifQuietComplete) FluxGetDownloadManager.CHANNEL_ID else FluxGetDownloadManager.EVENT_CHANNEL_ID
        )
            .setSmallIcon(R.drawable.ic_notification_24)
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
        if (!isPushEnabled(context)) {
            nm.cancel(item.id)
            return
        }
        val downloadsPi = downloadsListPendingIntent(context)
        NotificationCompat.Builder(context, FluxGetDownloadManager.EVENT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_24)
            .setContentTitle(item.filename)
            .setContentText(context.getString(R.string.download_notification_failed))
            .setGroup(DOWNLOAD_GROUP_KEY)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(downloadsPi)
            .build()
            .let { notifyReplacing(nm, item, it) }
    }

    fun showRetryingNotification(context: Context, item: DownloadItem) {
        lastProgressPostAt.remove(item.id)
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.cancel(item.id)
        if (!isPushEnabled(context)) return
        val downloadsPi = downloadsListPendingIntent(context)
        val retryText = if (item.retryDelaySec > 0)
            context.getString(R.string.download_notification_retrying_in, item.retryDelaySec)
        else
            context.getString(R.string.download_notification_retrying)
        NotificationCompat.Builder(context, FluxGetDownloadManager.EVENT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_24)
            .setContentTitle(item.filename)
            .setContentText(retryText)
            .setGroup(DOWNLOAD_GROUP_KEY)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setOngoing(false)
            .setContentIntent(downloadsPi)
            .build()
            .let {
                takeGlobalSlot(force = true)
                nm.notify(item.id, it)
            }
    }

    @ChecksSdkIntAtLeast(api = Build.VERSION_CODES.BAKLAVA)
    fun supportsLiveUpdates(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA

    @ChecksSdkIntAtLeast(api = Build.VERSION_CODES.BAKLAVA)
    fun canPostLiveUpdates(context: Context): Boolean =
        supportsLiveUpdates() &&
            runCatching { context.getSystemService(NotificationManager::class.java).canPostPromotedNotifications() }.getOrDefault(false)

    private fun liveAccentColor(context: Context, appIcon: AppIcon): Int = when (appIcon) {
        AppIcon.DAYLIGHT, AppIcon.NOIR, AppIcon.MIDNIGHT, AppIcon.DOOMSDAY -> LIVE_ACCENT_COLOR
        else -> ContextCompat.getColor(context, appIcon.backgroundRes)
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
    private fun buildLiveProgressStyle(progress: Int, indeterminate: Boolean, fillColor: Int): Notification.ProgressStyle {
        val filled = progress.coerceIn(0, 100)
        val remaining = 100 - filled
        return Notification.ProgressStyle().apply {
            setProgress(filled)
            setProgressIndeterminate(indeterminate)
            setStyledByProgress(false)
            setProgressTrackerIcon(invisibleTrackerIcon)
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
    private fun postLiveProgressNotification(
        context: Context,
        nm: NotificationManager,
        item: DownloadItem,
        appearance: DownloadAppearance,
        contentText: String,
        progress: Int,
        indeterminate: Boolean,
        showPause: Boolean,
        contentIntent: PendingIntent
    ) {
        val appIcon = AppIcon.current(context)
        val accentColor = liveAccentColor(context, appIcon)
        val builder = Notification.Builder(context, FluxGetDownloadManager.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_24)
            .setColor(accentColor)
            .setContentTitle(truncateLiveTitle(item.filename))
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setContentIntent(contentIntent)

        builder.extras.putBoolean(EXTRA_REQUEST_PROMOTED_ONGOING, true)
        ignoreErrors { builder.setRequestPromotedOngoing(true) }

        if (!indeterminate) {
            builder.setShortCriticalText("$progress%")
        }

        if (appearance.notifProgress) {
            builder.setStyle(buildLiveProgressStyle(progress, indeterminate, accentColor))
        } else {
            builder.setStyle(Notification.BigTextStyle().bigText(contentText))
        }

        if (appearance.notifActions) {
            if (showPause) {
                builder.addAction(
                    liveAction(context, android.R.drawable.ic_media_pause, R.string.action_pause, pausePendingIntent(context, item.id))
                )
            }
            builder.addAction(
                liveAction(context, android.R.drawable.ic_menu_close_clear_cancel, R.string.download_notification_dismiss, dismissPendingIntent(context, item.id))
            )
        }

        nm.notify(item.id, builder.build())
    }

    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    private fun postLivePausedNotification(
        context: Context,
        nm: NotificationManager,
        item: DownloadItem,
        appearance: DownloadAppearance,
        contentText: String,
        progress: Int,
        actionLabel: String,
        actionPendingIntent: PendingIntent,
        contentIntent: PendingIntent
    ) {
        val builder = Notification.Builder(context, FluxGetDownloadManager.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_24)
            .setColor(LIVE_PAUSED_COLOR)
            .setContentTitle(truncateLiveTitle(item.filename))
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setContentIntent(contentIntent)

        builder.extras.putBoolean(EXTRA_REQUEST_PROMOTED_ONGOING, true)
        ignoreErrors { builder.setRequestPromotedOngoing(true) }
        builder.setShortCriticalText("$progress%")

        if (appearance.notifProgress) {
            builder.setStyle(buildLiveProgressStyle(progress, indeterminate = false, fillColor = LIVE_PAUSED_COLOR))
        } else {
            builder.setStyle(Notification.BigTextStyle().bigText(contentText))
        }

        if (appearance.notifActions) {
            builder.addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(context, android.R.drawable.ic_media_play),
                    actionLabel,
                    actionPendingIntent
                ).build()
            )
            builder.addAction(
                liveAction(
                    context,
                    android.R.drawable.ic_menu_close_clear_cancel,
                    R.string.download_notification_dismiss,
                    dismissPendingIntent(context, item.id)
                )
            )
        }

        // Update in-place without cancel() so Android 16 keeps the Live Update card visible when paused.
        nm.notify(item.id, builder.build())
    }

    private fun liveAction(context: Context, iconRes: Int, labelRes: Int, intent: PendingIntent): Notification.Action =
        Notification.Action.Builder(Icon.createWithResource(context, iconRes), context.getString(labelRes), intent).build()

    private fun appearance(context: Context): DownloadAppearance =
        DownloadAppearance.read(PreferenceManager.getDefaultSharedPreferences(context))

    private fun isPushEnabled(context: Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context)[DownloadSettingsKeys.PUSH_NOTIFICATIONS]

    private fun downloadsListPendingIntent(context: Context): PendingIntent =
        PendingIntent.getActivity(
            context, 0,
            Intent(context, DownloadsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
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

    private fun dismissPendingIntent(context: Context, id: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context, id xor 0x40000000,
            Intent(context, DownloadActionReceiver::class.java).apply {
                action = DownloadActionReceiver.ACTION_DISMISS
                putExtra(DownloadActionReceiver.EXTRA_ID, id)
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
