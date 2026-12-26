package com.fluxget.manager.downloads.ytdlp

import android.content.Context
import android.os.SystemClock
import com.fluxget.manager.downloads.DownloadFileHelper
import com.fluxget.manager.downloads.DownloadItem
import com.fluxget.manager.downloads.DownloadLifecycle
import com.fluxget.manager.downloads.DownloadLog
import com.fluxget.manager.downloads.DownloadNotificationHelper
import com.fluxget.manager.downloads.DownloadPlacement
import com.fluxget.manager.downloads.DownloadStatus
import com.fluxget.manager.downloads.DownloadWorker
import com.fluxget.manager.downloads.FluxGetDownloadManager
import com.fluxget.manager.downloads.StreamStage
import com.fluxget.manager.downloads.withClockStarted
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Clean YouTube-only download job rebuilt from scratch.
 * Uses a monotonic dual-stream progress tracker so `bytesDownloaded`, `totalBytes`,
 * and percentage NEVER shrink or jump back to 0% when yt-dlp switches from video to audio.
 */
internal object YtDlpDownloadJob {

    private const val PROGRESS_PUBLISH_INTERVAL_MS = 250L

    fun stagingDirFor(context: Context, id: Int): File =
        File(context.filesDir, "ytdlp_staging/ytdlp_$id")

    private class StreamTracker(private val expectedTotalBytes: Long) {
        private var completedBytes = 0L
        private var activePath: String? = null
        private var activeDownloaded = 0L
        private var activeTotal = 0L
        private var maxPublishedDownloaded = 0L
        private var maxPublishedTotal = expectedTotalBytes.coerceAtLeast(0L)
        private var streamIndex = 0

        @Synchronized
        fun reset() {
            completedBytes = 0L
            activePath = null
            activeDownloaded = 0L
            activeTotal = 0L
            maxPublishedDownloaded = 0L
            maxPublishedTotal = expectedTotalBytes.coerceAtLeast(0L)
            streamIndex = 0
        }

        @Synchronized
        fun onStreamStarted(path: String) {
            if (activePath != null && activePath != path) {
                finalizeCurrentStream()
            }
            activePath = path
            activeDownloaded = 0L
            activeTotal = 0L
            streamIndex++
        }

        @Synchronized
        fun onStreamAlreadyDownloaded(path: String) {
            val fileSize = runCatching { File(path).length() }.getOrDefault(0L)
            if (activePath == path) {
                activeDownloaded = maxOf(activeDownloaded, fileSize)
                activeTotal = maxOf(activeTotal, fileSize)
                finalizeCurrentStream()
            } else if (fileSize > 0L) {
                completedBytes += fileSize
            }
        }

        @Synchronized
        fun onProgress(progress: YtDlpProgress.Downloading): Triple<Long, Long, Int> {
            val reportedTotal = progress.totalBytes?.takeIf { it > 0L } ?: 0L
            val reportedDownloaded = progress.downloadedBytes?.takeIf { it >= 0L } ?: 0L

            if (reportedTotal > activeTotal) {
                activeTotal = reportedTotal
            }
            if (reportedDownloaded > activeDownloaded) {
                activeDownloaded = reportedDownloaded
            } else if (reportedDownloaded == 0L && activeTotal > 0L && progress.percent > 0f) {
                val est = ((activeTotal * progress.percent) / 100f).toLong()
                if (est > activeDownloaded) activeDownloaded = est
            }

            val totalDownloaded = completedBytes + activeDownloaded
            if (totalDownloaded > maxPublishedDownloaded) {
                maxPublishedDownloaded = totalDownloaded
            }

            val knownSum = completedBytes + activeTotal
            val bestTotal = maxOf(expectedTotalBytes.coerceAtLeast(0L), knownSum, maxPublishedDownloaded)
            if (bestTotal > maxPublishedTotal) {
                maxPublishedTotal = bestTotal
            }

            val finalTotal = if (maxPublishedTotal > 0L) maxPublishedTotal else -1L
            return Triple(maxPublishedDownloaded, finalTotal, streamIndex)
        }

        private fun finalizeCurrentStream() {
            val diskSize = activePath?.let { path ->
                runCatching { File(path).length() }.getOrDefault(0L)
            } ?: 0L
            val finishedSize = maxOf(diskSize, activeTotal, activeDownloaded)
            completedBytes += finishedSize
            activePath = null
            activeDownloaded = 0L
            activeTotal = 0L
        }
    }

    suspend fun run(context: Context, initialItem: DownloadItem) {
        val source = initialItem.ytdlp ?: run {
            DownloadLifecycle.fail(context, initialItem, "Missing YouTube download metadata", scheduleRetry = false)
            return
        }

        val stagingDir = stagingDirFor(context, initialItem.id)
        val placement = DownloadPlacement.of(context, initialItem)
        val baseName = initialItem.filename.substringBeforeLast('.').ifBlank { "video_${initialItem.id}" }
        val ext = source.extension.ifBlank { "mp4" }
        val initialExpectedTotal = source.estimatedBytes?.takeIf { it > 0L } ?: -1L
        val tracker = StreamTracker(initialExpectedTotal)

        var item = initialItem.withClockStarted().copy(
            status = DownloadStatus.CONNECTING,
            resumable = true,
            totalBytes = initialExpectedTotal,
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
                onResetProgress = {
                    tracker.reset()
                    item = item.copy(
                        status = DownloadStatus.CONNECTING,
                        bytesDownloaded = 0L,
                        totalBytes = initialExpectedTotal,
                        speedBytesPerSec = 0L,
                        streamStage = StreamStage.NONE
                    )
                    FluxGetDownloadManager.publish(item)
                },
                onProgress = { progress ->
                    val now = SystemClock.elapsedRealtime()
                    when (progress) {
                        is YtDlpProgress.Preparing -> {
                            item = item.copy(status = DownloadStatus.CONNECTING, streamStage = StreamStage.NONE)
                            FluxGetDownloadManager.publish(item)
                        }
                        is YtDlpProgress.StreamStarted -> {
                            tracker.onStreamStarted(progress.destinationPath)
                        }
                        is YtDlpProgress.StreamAlreadyDownloaded -> {
                            tracker.onStreamAlreadyDownloaded(progress.destinationPath)
                        }
                        is YtDlpProgress.Downloading -> {
                            val (downloaded, total, streamIdx) = tracker.onProgress(progress)
                            if (now - lastPublishMs < PROGRESS_PUBLISH_INTERVAL_MS && progress.percent < 100f) {
                                return@download
                            }
                            lastPublishMs = now
                            val stage = when {
                                source.isAudioOnly -> StreamStage.AUDIO
                                streamIdx >= 2 -> StreamStage.AUDIO
                                else -> StreamStage.VIDEO
                            }
                            item = item.copy(
                                status = DownloadStatus.DOWNLOADING,
                                bytesDownloaded = downloaded,
                                totalBytes = total,
                                speedBytesPerSec = progress.speedBytesPerSec ?: item.speedBytesPerSec,
                                streamStage = stage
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
                    DownloadLog.w(item.id, "YTDLP") { "YouTube download failed (${result.error.kind}): ${result.error.detail}" }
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
                DownloadLog.w(item.id, "YTDLP") { "Unexpected error: ${e.javaClass.simpleName}: ${e.message}" }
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
        val finalSize = targetFile.length()
        val done = currentItem.copy(
            file = targetFile,
            filename = targetFile.name,
            bytesDownloaded = finalSize,
            totalBytes = finalSize,
            speedBytesPerSec = 0L,
            streamStage = StreamStage.NONE
        )
        DownloadLifecycle.complete(context, done)
    }
}
