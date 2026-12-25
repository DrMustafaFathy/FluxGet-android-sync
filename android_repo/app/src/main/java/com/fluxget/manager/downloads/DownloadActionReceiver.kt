package com.fluxget.manager.downloads

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class DownloadActionReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_PAUSE          = "com.fluxget.manager.DOWNLOAD_PAUSE"
        const val ACTION_RESUME         = "com.fluxget.manager.DOWNLOAD_RESUME"
        const val ACTION_CANCEL         = "com.fluxget.manager.DOWNLOAD_CANCEL"
        const val ACTION_DISMISS        = "com.fluxget.manager.DOWNLOAD_DISMISS"
        const val ACTION_ISLAND_PREV    = "com.fluxget.manager.DOWNLOAD_ISLAND_PREV"
        const val ACTION_ISLAND_NEXT    = "com.fluxget.manager.DOWNLOAD_ISLAND_NEXT"
        const val ACTION_ISLAND_DISMISS = "com.fluxget.manager.DOWNLOAD_ISLAND_DISMISS"
        const val EXTRA_ID = "download_id"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val appContext = context.applicationContext

        when (action) {
            ACTION_ISLAND_DISMISS -> {
                DownloadNotificationHelper.dismissIsland(appContext)
                return
            }
            ACTION_ISLAND_PREV, ACTION_ISLAND_NEXT -> {
                val delta = if (action == ACTION_ISLAND_PREV) -1 else 1
                val pendingResult = goAsync()
                FluxGetDownloadManager.init(appContext).invokeOnCompletion {
                    try {
                        DownloadNotificationHelper.stepIsland(appContext, delta)
                    } finally {
                        pendingResult.finish()
                    }
                }
                return
            }
        }

        val id = intent.getIntExtra(EXTRA_ID, -1)
        if (id == -1) return
        if (action == ACTION_DISMISS) {
            DownloadNotificationHelper.dismissProgressNotification(appContext, id)
            return
        }
        DownloadNotificationHelper.recordIslandInteraction(appContext)
        val pendingResult = goAsync()
        FluxGetDownloadManager.init(appContext).invokeOnCompletion {
            try {
                when (action) {
                    ACTION_PAUSE  -> FluxGetDownloadManager.pauseByUser(appContext, id)
                    ACTION_RESUME -> {
                        DownloadNotificationHelper.clearDismissed(id)
                        DownloadLiveIslandState.setLastViewedId(appContext, id)
                        FluxGetDownloadManager.resume(appContext, id)
                    }
                    ACTION_CANCEL -> FluxGetDownloadManager.cancel(appContext, id)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
