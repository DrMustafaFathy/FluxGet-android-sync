package com.fluxget.manager.downloads.ytdlp

import android.content.Context
import android.os.SystemClock
import android.system.Os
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
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Clean YouTube-only download job rebuilt from scratch.
 * Uses a monotonic dual-stream progress tracker combined with a real-time physical disk-blocks
 * poller (`Os.stat().st_blocks`) so progress, bytes, and speed update smoothly even when
 * `aria2c` stdout is block-buffered on Android pipes.
 */
internal object YtDlpDownloadJob {

    private const val PROGRESS_PUBLISH_INTERVAL_MS = 250L
    private const val DISK_POLL_INTERVAL_MS = 400L
    private const val PARSER_SPEED_STALE_MS = 2500L
    private const val DISK_SPEED_IDLE_MS = 3000L

    fun stagingDirFor(context: Context, id: Int): File =
        File(context.filesDir, "ytdlp_staging/ytdlp_$id")

    /**
     * Measures actual allocated bytes written to flash inside [dir], avoiding sparse-file
     * false jumps caused by `aria2c --file-allocation=none --split=8`.
     */
    private fun measureStagingBytes(dir: File): Long {
        val files = dir.listFiles() ?: return 0L
        var sum = 0L
        for (file in files) {
            if (!file.isFile) continue
            val name = file.name
            if (name.endsWith(".aria2", ignoreCase = true) ||
                name.endsWith(".ytdl", ignoreCase = true)
            ) {
                continue
            }
            val bytes = try {
                val stat = Os.stat(file.absolutePath)
                val allocated = (stat.st_blocks.coerceAtLeast(0L)) * 512L
                if (stat.st_size > 0L) minOf(allocated, stat.st_size) else allocated
            } catch (_: Throwable) {
                // Only fall back to logical size if POSIX stat itself is unavailable.
                file.length().coerceAtLeast(0L)
            }
            sum += bytes
        }
        return sum
    }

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

            return buildSnapshotLocked()
        }

        @Synchronized
        fun onDiskBytes(diskTotalBytes: Long): Triple<Long, Long, Int> {
            if (diskTotalBytes > maxPublishedDownloaded) {
                maxPublishedDownloaded = diskTotalBytes
            }
            return buildSnapshotLocked()
        }

        private fun buildSnapshotLocked(): Triple<Long, Long, Int> {
            val knownSum = completedBytes + activeTotal
            val expected = expectedTotalBytes.coerceAtLeast(0L)
            val hasKnownTotal = expected > 0L || knownSum > 0L || maxPublishedTotal > 0L
            if (hasKnownTotal) {
                val bestTotal = maxOf(expected, knownSum, maxPublishedDownloaded)
                if (bestTotal > maxPublishedTotal) {
                    maxPublishedTotal = bestTotal
                }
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
        val stateLock = Any()

        var item = initialItem.withClockStarted().copy(
            status = DownloadStatus.CONNECTING,
            resumable = true,
            totalBytes = initialExpectedTotal,
            streamStage = StreamStage.NONE,
            muxProgress = 0,
            errorMessage = null,
            speedBytesPerSec = 0L
        )
        YtDlpEngine.clearCancelled(item.id)
        FluxGetDownloadManager.publish(item)
        FluxGetDownloadManager.persistDownload(item)
        DownloadNotificationHelper.showProgressNotification(context, item)

        var lastPublishMs = 0L
        var lastParserSpeedAt = 0L
        var postProcessing = false
        var resetBaseline = false
        var keepStagingForResume = false

        fun isStoppingOrCancelled(): Boolean =
            DownloadLifecycle.isStopping(item.id) || YtDlpEngine.isCancelled(item.id) || FluxGetDownloadManager.isRemoved(item.id)

        try {
            // Primary path: extract direct HTTPS URLs with yt-dlp, then download natively over
            // FluxGet's multi-connection HTTP/1.1 engine with exact real-time bytes, speed, & ETA.
            val directPlan = YtDlpEngine.resolveDirectStreams(
                context = context,
                downloadId = item.id,
                sourceUrl = source.sourceUrl,
                formatSelector = source.formatSelector,
                targetExtension = ext,
                extractAudioFormat = source.extractAudioFormat
            )
            if (isStoppingOrCancelled()) {
                keepStagingForResume = true
                DownloadLifecycle.settleStopped(context, item)
                return
            }

            if (directPlan != null) {
                val directResult = YtDlpDirectDownloader.downloadStreams(
                    downloadId = item.id,
                    plan = directPlan,
                    stagingDir = stagingDir,
                    stem = "yt_${item.id}",
                    isCancelled = ::isStoppingOrCancelled,
                    registerCancelHook = { hook -> YtDlpEngine.registerCancelHook(item.id, hook) },
                    unregisterCancelHook = { YtDlpEngine.unregisterCancelHook(item.id) },
                    onProgress = { downloaded, total, speedBps, stage ->
                        val nextItem = synchronized(stateLock) {
                            item = item.copy(
                                status = DownloadStatus.DOWNLOADING,
                                bytesDownloaded = downloaded,
                                totalBytes = total,
                                speedBytesPerSec = speedBps,
                                streamStage = stage
                            )
                            item
                        }
                        FluxGetDownloadManager.publish(nextItem)
                        DownloadNotificationHelper.showProgressNotificationThrottled(context, nextItem)
                    }
                )

                if (isStoppingOrCancelled() || directResult is YtDlpDirectDownloadResult.Cancelled) {
                    keepStagingForResume = true
                    if (!FluxGetDownloadManager.isRemoved(item.id)) {
                        DownloadLifecycle.settleStopped(context, item)
                    }
                    return
                }

                when (directResult) {
                    is YtDlpDirectDownloadResult.Success -> {
                        val readyFile = postProcessDirectFiles(
                            context = context,
                            downloadId = item.id,
                            plan = directPlan,
                            downloadedFiles = directResult.files,
                            stagingDir = stagingDir,
                            targetExt = ext,
                            isCancelled = ::isStoppingOrCancelled,
                            onStatus = { status, stage, muxPct ->
                                val nextItem = synchronized(stateLock) {
                                    item = item.copy(
                                        status = status,
                                        streamStage = stage,
                                        muxProgress = muxPct,
                                        speedBytesPerSec = 0L
                                    )
                                    item
                                }
                                FluxGetDownloadManager.publish(nextItem)
                                DownloadNotificationHelper.showProgressNotificationThrottled(context, nextItem)
                            }
                        )
                        if (isStoppingOrCancelled()) {
                            keepStagingForResume = true
                            if (!FluxGetDownloadManager.isRemoved(item.id)) {
                                DownloadLifecycle.settleStopped(context, item)
                            }
                            return
                        }
                        if (readyFile != null && readyFile.isFile && readyFile.length() > 0L) {
                            finalizeOutput(context, item, readyFile, stagingDir, placement)
                            return
                        }
                        DownloadLog.w(item.id, "YTDLP") { "Direct FFmpeg post-process failed; falling back to yt-dlp" }
                    }
                    is YtDlpDirectDownloadResult.Fallback -> {
                        DownloadLog.i(item.id, "YTDLP") { "Direct HTTP fallback to yt-dlp: ${directResult.reason}" }
                    }
                    is YtDlpDirectDownloadResult.Cancelled -> return
                }

                // Clean direct temp artifacts and reset item before seamless yt-dlp fallback.
                runCatching { stagingDir.deleteRecursively() }
                val resetItem = synchronized(stateLock) {
                    tracker.reset()
                    item = item.copy(
                        status = DownloadStatus.CONNECTING,
                        bytesDownloaded = 0L,
                        totalBytes = initialExpectedTotal,
                        speedBytesPerSec = 0L,
                        streamStage = StreamStage.NONE,
                        muxProgress = 0
                    )
                    item
                }
                FluxGetDownloadManager.publish(resetItem)
            }

            // Automatic zero-risk fallback for HLS/SABR/edge-case YouTube videos.
            val result = coroutineScope {
                val diskPoller = launch(Dispatchers.IO) {
                    var lastSampleBytes = measureStagingBytes(stagingDir)
                    var lastSampleMs = SystemClock.elapsedRealtime()
                    var lastGrowthMs = lastSampleMs
                    var smoothedSpeed = 0L
                    while (isActive) {
                        delay(DISK_POLL_INTERVAL_MS)
                        val now = SystemClock.elapsedRealtime()
                        val shouldReset = synchronized(stateLock) {
                            if (resetBaseline) {
                                resetBaseline = false
                                true
                            } else {
                                false
                            }
                        }
                        if (shouldReset) {
                            lastSampleBytes = measureStagingBytes(stagingDir)
                            lastSampleMs = now
                            lastGrowthMs = now
                            smoothedSpeed = 0L
                            continue
                        }
                        if (synchronized(stateLock) { postProcessing }) continue
                        val currentBytes = measureStagingBytes(stagingDir)
                        val dtMs = (now - lastSampleMs).coerceAtLeast(1L)
                        val grew = currentBytes > lastSampleBytes
                        if (grew) {
                            val instSpeed = ((currentBytes - lastSampleBytes) * 1000L) / dtMs
                            smoothedSpeed = if (smoothedSpeed <= 0L) instSpeed else (smoothedSpeed * 6L + instSpeed * 4L) / 10L
                            lastGrowthMs = now
                        } else if (now - lastGrowthMs > DISK_SPEED_IDLE_MS) {
                            smoothedSpeed = 0L
                        }
                        lastSampleBytes = currentBytes
                        lastSampleMs = now

                        if (currentBytes <= 0L) continue

                        val toPublish = synchronized(stateLock) {
                            if (postProcessing) return@synchronized null
                            val (downloaded, total, streamIdx) = tracker.onDiskBytes(currentBytes)
                            val wasConnecting = item.status == DownloadStatus.CONNECTING
                            val bytesAdvanced = downloaded > item.bytesDownloaded
                            val parserStale = now - lastParserSpeedAt > PARSER_SPEED_STALE_MS
                            if (!wasConnecting && !bytesAdvanced && !parserStale) {
                                return@synchronized null
                            }
                            if (!wasConnecting && now - lastPublishMs < PROGRESS_PUBLISH_INTERVAL_MS) {
                                return@synchronized null
                            }
                            lastPublishMs = now
                            val stage = when {
                                source.isAudioOnly -> StreamStage.AUDIO
                                streamIdx >= 2 -> StreamStage.AUDIO
                                else -> StreamStage.VIDEO
                            }
                            val effectiveSpeed = if (parserStale) smoothedSpeed else item.speedBytesPerSec
                            item = item.copy(
                                status = DownloadStatus.DOWNLOADING,
                                bytesDownloaded = downloaded,
                                totalBytes = total,
                                speedBytesPerSec = effectiveSpeed,
                                streamStage = stage
                            )
                            item
                        }
                        if (toPublish != null) {
                            FluxGetDownloadManager.publish(toPublish)
                            DownloadNotificationHelper.showProgressNotificationThrottled(context, toPublish)
                        }
                    }
                }
                try {
                    YtDlpEngine.download(
                        context = context,
                        downloadId = item.id,
                        sourceUrl = source.sourceUrl,
                        formatSelector = source.formatSelector,
                        outputDir = stagingDir,
                        baseNameWithoutExt = baseName,
                        targetExtension = ext,
                        extractAudioFormat = source.extractAudioFormat,
                        onResetProgress = {
                            val resetItem = synchronized(stateLock) {
                                resetBaseline = true
                                tracker.reset()
                                postProcessing = false
                                lastParserSpeedAt = 0L
                                item = item.copy(
                                    status = DownloadStatus.CONNECTING,
                                    bytesDownloaded = 0L,
                                    totalBytes = initialExpectedTotal,
                                    speedBytesPerSec = 0L,
                                    streamStage = StreamStage.NONE
                                )
                                item
                            }
                            FluxGetDownloadManager.publish(resetItem)
                        },
                        onProgress = { progress ->
                            val now = SystemClock.elapsedRealtime()
                            when (progress) {
                                is YtDlpProgress.Preparing -> {
                                    val prepItem = synchronized(stateLock) {
                                        postProcessing = false
                                        item = item.copy(status = DownloadStatus.CONNECTING, streamStage = StreamStage.NONE)
                                        item
                                    }
                                    FluxGetDownloadManager.publish(prepItem)
                                }
                                is YtDlpProgress.StreamStarted -> {
                                    tracker.onStreamStarted(progress.destinationPath)
                                }
                                is YtDlpProgress.StreamAlreadyDownloaded -> {
                                    tracker.onStreamAlreadyDownloaded(progress.destinationPath)
                                }
                                is YtDlpProgress.Downloading -> {
                                    val toPublish = synchronized(stateLock) {
                                        if (postProcessing) return@synchronized null
                                        val (downloaded, total, streamIdx) = tracker.onProgress(progress)
                                        val speed = progress.speedBytesPerSec
                                        if (speed != null && speed >= 0L) {
                                            lastParserSpeedAt = now
                                        }
                                        val wasConnecting = item.status == DownloadStatus.CONNECTING
                                        if (!wasConnecting && now - lastPublishMs < PROGRESS_PUBLISH_INTERVAL_MS && progress.percent < 100f) {
                                            return@synchronized null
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
                                            speedBytesPerSec = speed ?: item.speedBytesPerSec,
                                            streamStage = stage
                                        )
                                        item
                                    }
                                    if (toPublish != null) {
                                        FluxGetDownloadManager.publish(toPublish)
                                        DownloadNotificationHelper.showProgressNotificationThrottled(context, toPublish)
                                    }
                                }
                                is YtDlpProgress.Merging -> {
                                    val mergingItem = synchronized(stateLock) {
                                        postProcessing = true
                                        item = item.copy(
                                            status = DownloadStatus.MUXING,
                                            streamStage = StreamStage.MERGING,
                                            speedBytesPerSec = 0L
                                        )
                                        item
                                    }
                                    FluxGetDownloadManager.publish(mergingItem)
                                    DownloadNotificationHelper.showProgressNotificationThrottled(context, mergingItem)
                                }
                                is YtDlpProgress.ExtractingAudio -> {
                                    val extractingItem = synchronized(stateLock) {
                                        postProcessing = true
                                        item = item.copy(
                                            status = DownloadStatus.CONVERTING,
                                            streamStage = StreamStage.AUDIO,
                                            speedBytesPerSec = 0L
                                        )
                                        item
                                    }
                                    FluxGetDownloadManager.publish(extractingItem)
                                    DownloadNotificationHelper.showProgressNotificationThrottled(context, extractingItem)
                                }
                            }
                        }
                    )
                } finally {
                    diskPoller.cancel()
                }
            }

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

    private suspend fun postProcessDirectFiles(
        context: Context,
        downloadId: Int,
        plan: YtDlpDirectPlan,
        downloadedFiles: List<File>,
        stagingDir: File,
        targetExt: String,
        isCancelled: () -> Boolean,
        onStatus: (DownloadStatus, StreamStage, Int) -> Unit
    ): File? {
        if (downloadedFiles.isEmpty()) return null

        val extractFmt = plan.extractAudioFormat?.lowercase()?.takeIf { it.isNotBlank() }
        if (extractFmt != null) {
            val sourceAudio = downloadedFiles.firstOrNull { f ->
                val idx = downloadedFiles.indexOf(f)
                plan.streams.getOrNull(idx)?.isAudio == true
            } ?: downloadedFiles.first()
            if (sourceAudio.extension.equals(extractFmt, ignoreCase = true) && extractFmt == "m4a") {
                return sourceAudio
            }
            val outputFile = File(stagingDir, "yt_${downloadId}_out.$extractFmt")
            onStatus(DownloadStatus.CONVERTING, StreamStage.AUDIO, 0)
            val ok = YtDlpFfmpegRunner.extractAudio(
                context = context,
                inputFile = sourceAudio,
                outputFile = outputFile,
                targetAudioFormat = extractFmt,
                durationSeconds = plan.durationSeconds,
                isCancelled = isCancelled,
                registerCancelHook = { hook -> YtDlpEngine.registerCancelHook(downloadId, hook) },
                unregisterCancelHook = { YtDlpEngine.unregisterCancelHook(downloadId) },
                onProgress = { pct -> onStatus(DownloadStatus.CONVERTING, StreamStage.AUDIO, pct) }
            )
            return if (ok) outputFile else null
        }

        if (downloadedFiles.size == 1) {
            return downloadedFiles.first()
        }

        // Match video and audio by stream metadata rather than assuming array order.
        val videoIdx = plan.streams.indexOfFirst { !it.isAudio }.takeIf { it in downloadedFiles.indices } ?: 0
        val audioIdx = plan.streams.indexOfFirst { it.isAudio }.takeIf { it in downloadedFiles.indices && it != videoIdx }
            ?: (if (videoIdx == 0) 1 else 0)
        val videoFile = downloadedFiles[videoIdx]
        val audioFile = downloadedFiles[audioIdx]
        val mergedExt = when {
            videoFile.extension.equals("webm", true) && audioFile.extension.equals("webm", true) -> "webm"
            targetExt.equals("mp4", true) &&
                videoFile.extension.equals("mp4", true) &&
                (audioFile.extension.equals("m4a", true) || audioFile.extension.equals("mp4", true)) -> "mp4"
            else -> "mkv"
        }
        val outputFile = File(stagingDir, "yt_${downloadId}_merged.$mergedExt")
        onStatus(DownloadStatus.MUXING, StreamStage.MERGING, 0)
        val ok = YtDlpFfmpegRunner.mergeVideoAndAudio(
            context = context,
            videoFile = videoFile,
            audioFile = audioFile,
            outputFile = outputFile,
            durationSeconds = plan.durationSeconds,
            isCancelled = isCancelled,
            registerCancelHook = { hook -> YtDlpEngine.registerCancelHook(downloadId, hook) },
            unregisterCancelHook = { YtDlpEngine.unregisterCancelHook(downloadId) },
            onProgress = { pct -> onStatus(DownloadStatus.MUXING, StreamStage.MERGING, pct) }
        )
        return if (ok) outputFile else null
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
