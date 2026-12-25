package com.fluxget.manager.downloads

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class DownloadActionReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_PAUSE   = "com.fluxget.manager.DOWNLOAD_PAUSE"
        const val ACTION_RESUME  = "com.fluxget.manager.DOWNLOAD_RESUME"
        const val ACTION_CANCEL  = "com.fluxget.manager.DOWNLOAD_CANCEL"
        const val ACTION_DISMISS = "com.fluxget.manager.DOWNLOAD_DISMISS"
        const val EXTRA_ID = "download_id"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra(EXTRA_ID, -1)
        if (id == -1) return
        val action = intent.action
        val appContext = context.applicationContext
        if (action == ACTION_DISMISS) {
            DownloadNotificationHelper.dismissProgressNotification(appContext, id)
            return
        }
        val pendingResult = goAsync()
        FluxGetDownloadManager.init(appContext).invokeOnCompletion {
            try {
                when (action) {
                    ACTION_PAUSE  -> FluxGetDownloadManager.pauseByUser(appContext, id)
                    ACTION_RESUME -> {
                        DownloadNotificationHelper.clearDismissed(id)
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
