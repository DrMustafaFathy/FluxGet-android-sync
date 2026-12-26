package com.fluxget.manager.downloads.ytdlp

import android.content.Context
import android.os.SystemClock
import com.fluxget.manager.downloads.FluxGetDownloadManager
import com.fluxget.manager.downloads.DownloadFileHelper
import com.fluxget.manager.downloads.DownloadItem
import com.fluxget.manager.downloads.DownloadLifecycle
import com.fluxget.manager.downloads.DownloadLog
import com.fluxget.manager.downloads.DownloadNotificationHelper
import com.fluxget.manager.downloads.DownloadPlacement
import com.fluxget.manager.downloads.DownloadStatus
import com.fluxget.manager.downloads.DownloadWorker
import com.fluxget.manager.downloads.StreamStage
import com.fluxget.manager.downloads.withClockStarted
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Executes a `yt-dlp` download inside FluxGet's existing download pipeline,
 * reusing `DownloadForegroundService`, `DownloadNotificationHelper`, `DownloadPlacement`,
 * `DownloadWorker.moveTempToSaf`, and `DownloadLifecycle`.
 */
internal object YtDlpDownloadJob {

    private const val PROGRESS_PUBLISH_INTERVAL_MS = 250L

    fun stagingDirFor(context: Context, id: Int): File =
        File(context.filesDir, "ytdlp_staging/ytdlp_$id")

    suspend fun run(context: Context, initialItem: DownloadItem) {
        val source = initialItem.ytdlp ?: run {
            DownloadLifecycle.fail(context, initialItem, "Missing yt-dlp metadata", scheduleRetry = false)
            return
        }

        val stagingDir = stagingDirFor(context, initialItem.id)
        val placement = DownloadPlacement.of(context, initialItem)
        val baseName = initialItem.filename.substringBeforeLast('.').ifBlank { "video_${initialItem.id}" }
        val ext = source.extension.ifBlank { "mp4" }

        var item = initialItem.withClockStarted().copy(
            status = DownloadStatus.CONNECTING,
            resumable = true,
            streamStage = StreamStage.NONE,
            errorMessage = null,
            speedBytesPerSec = 0L
        )
        FluxGetDownloadManager.publish(item)
        FluxGetDownloadManager.persistDownload(item)
        DownloadNotificationHelper.showProgressNotification(context, item)

        var lastPublishMs = 0L
        var keepStagingForResume = false

        try {
            val result = YtDlpEngine.download(
                context = context,
                downloadId = item.id,
                sourceUrl = source.sourceUrl,
                formatSelector = source.formatSelector,
                outputDir = stagingDir,
                baseNameWithoutExt = baseName,
                targetExtension = ext,
                extractAudioFormat = source.extractAudioFormat,
                cookies = item.cookies.takeIf { it.isNotBlank() },
                useBrowserCookies = item.cookies.isNotBlank(),
                userAgent = item.userAgent,
                referer = item.referer,
                onProgress = { progress ->
                    val now = SystemClock.elapsedRealtime()
                    when (progress) {
                        is YtDlpProgress.Preparing -> {
                            item = item.copy(status = DownloadStatus.CONNECTING, streamStage = StreamStage.NONE)
                            FluxGetDownloadManager.publish(item)
                        }
                        is YtDlpProgress.Downloading -> {
                            if (now - lastPublishMs < PROGRESS_PUBLISH_INTERVAL_MS && progress.percent < 100f) {
                                return@download
                            }
                            lastPublishMs = now
                            val knownTotal = progress.totalBytes?.takeIf { it > 0L }
                                ?: item.totalBytes.takeIf { it > 0L }
                                ?: source.estimatedBytes?.takeIf { it > 0L }
                                ?: -1L
                            val downloaded = progress.downloadedBytes?.takeIf { it >= 0L }
                                ?: if (knownTotal > 0L) ((knownTotal * progress.percent) / 100f).toLong() else item.bytesDownloaded
                            item = item.copy(
                                status = DownloadStatus.DOWNLOADING,
                                bytesDownloaded = downloaded,
                                totalBytes = knownTotal,
                                speedBytesPerSec = progress.speedBytesPerSec ?: 0L,
                                streamStage = StreamStage.VIDEO.takeIf { !source.isAudioOnly } ?: StreamStage.AUDIO
                            )
                            FluxGetDownloadManager.publish(item)
                            DownloadNotificationHelper.showProgressNotificationThrottled(context, item)
                        }
                        is YtDlpProgress.Merging -> {
                            item = item.copy(
                                status = DownloadStatus.MUXING,
                                streamStage = StreamStage.MERGING,
                                speedBytesPerSec = 0L
                            )
                            FluxGetDownloadManager.publish(item)
                            DownloadNotificationHelper.showProgressNotificationThrottled(context, item)
                        }
                        is YtDlpProgress.ExtractingAudio -> {
                            item = item.copy(
                                status = DownloadStatus.CONVERTING,
                                streamStage = StreamStage.AUDIO,
                                speedBytesPerSec = 0L
                            )
                            FluxGetDownloadManager.publish(item)
                            DownloadNotificationHelper.showProgressNotificationThrottled(context, item)
                        }
                    }
                }
            )

            if (DownloadLifecycle.isStopping(item.id)) {
                keepStagingForResume = true
                DownloadLifecycle.settleStopped(context, item)
                return
            }

            when (result) {
                is YtDlpDownloadResult.Cancelled -> {
                    keepStagingForResume = true
                    if (!FluxGetDownloadManager.isRemoved(item.id)) {
                        DownloadLifecycle.settleStopped(context, item)
                    }
                }
                is YtDlpDownloadResult.Failure -> {
                    val msg = YtDlpEngine.localizeError(context, result.error)
                    val retryable = result.error.kind == YtDlpErrorKind.NETWORK
                    keepStagingForResume = retryable
                    DownloadLog.w(item.id, "YTDLP") { "Download failed (${result.error.kind}): ${result.error.detail}" }
                    DownloadLifecycle.fail(context, item, msg, scheduleRetry = retryable)
                }
                is YtDlpDownloadResult.Success -> {
                    finalizeOutput(context, item, result.outputFile, stagingDir, placement)
                }
            }
        } catch (_: CancellationException) {
            keepStagingForResume = true
            if (!FluxGetDownloadManager.isRemoved(item.id)) {
                YtDlpEngine.cancelProcess(item.id)
                DownloadLifecycle.settleStopped(context, item)
            }
        } catch (e: Throwable) {
            if (DownloadLifecycle.isStopping(item.id)) {
                keepStagingForResume = true
                DownloadLifecycle.settleStopped(context, item)
            } else {
                DownloadLog.w(item.id, "YTDLP") { "Unexpected yt-dlp error: ${e.javaClass.simpleName}: ${e.message}" }
                DownloadLifecycle.fail(context, item, e.message ?: "yt-dlp error", scheduleRetry = false)
            }
        } finally {
            if (!keepStagingForResume) {
                runCatching { stagingDir.deleteRecursively() }
            }
        }
    }

    private suspend fun finalizeOutput(
        context: Context,
        currentItem: DownloadItem,
        stagedFile: File,
        stagingDir: File,
        placement: DownloadPlacement
    ) {
        val actualExt = stagedFile.extension.lowercase().ifBlank { currentItem.ytdlp?.extension ?: "mp4" }
        val base = currentItem.filename.substringBeforeLast('.').ifBlank { "video_${currentItem.id}" }
        val finalFilename = DownloadFileHelper.sanitizeFileName("$base.$actualExt")
        val fileSize = stagedFile.length()

        if (placement.viaTemp) {
            val ready = currentItem.copy(
                file = stagedFile,
                filename = finalFilename,
                bytesDownloaded = fileSize,
                totalBytes = fileSize,
                speedBytesPerSec = 0L,
                streamStage = StreamStage.NONE
            )
            DownloadWorker.moveTempToSaf(context, ready)
            return
        }

        val targetFile = withContext(Dispatchers.IO) {
            val dir = placement.directoryFor(finalFilename)
            dir.mkdirs()
            val dest = DownloadFileHelper.uniqueFile(dir, finalFilename)
            if (!stagedFile.renameTo(dest)) {
                stagedFile.inputStream().use { input ->
                    dest.outputStream().use { output -> input.copyTo(output) }
                }
                stagedFile.delete()
            }
            dest
        }

        runCatching { stagingDir.deleteRecursively() }
        val done = currentItem.copy(
            file = targetFile,
            filename = targetFile.name,
            bytesDownloaded = targetFile.length(),
            totalBytes = targetFile.length(),
            speedBytesPerSec = 0L,
            streamStage = StreamStage.NONE
        )
        DownloadLifecycle.complete(context, done)
    }
}
