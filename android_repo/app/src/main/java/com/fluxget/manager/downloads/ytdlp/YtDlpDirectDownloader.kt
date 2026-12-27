package com.fluxget.manager.downloads.ytdlp

import android.os.SystemClock
import com.fluxget.manager.downloads.FluxGetDownloadManager
import com.fluxget.manager.downloads.SpeedEtaEstimator
import com.fluxget.manager.downloads.StreamStage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Direct HTTPS stream descriptor extracted by `yt-dlp --dump-single-json`.
 */
data class YtDlpDirectStream(
    val url: String,
    val extension: String,
    val headers: Map<String, String>,
    val expectedBytes: Long?,
    val isAudio: Boolean
)

/**
 * Complete direct-download plan returned by [YtDlpEngine.resolveDirectStreams].
 */
data class YtDlpDirectPlan(
    val streams: List<YtDlpDirectStream>,
    val targetExtension: String,
    val extractAudioFormat: String?,
    val durationSeconds: Long?
)

/**
 * Result of a native direct HTTP/1.1 download attempt.
 */
sealed class YtDlpDirectDownloadResult {
    data class Success(val files: List<File>) : YtDlpDirectDownloadResult()
    data object Cancelled : YtDlpDirectDownloadResult()
    data class Fallback(val reason: String) : YtDlpDirectDownloadResult()
}

/**
 * Native multi-connection HTTP/1.1 downloader for direct YouTube `googlevideo.com` URLs
 * extracted by `yt-dlp`.
 *
 * Mirrors [com.fluxget.manager.downloads.ParallelDownloader] progress semantics:
 * - Every socket `read()` immediately increments an in-memory [AtomicLong].
 * - A steady 200ms ticker feeds [SpeedEtaEstimator] with exact bytes and total size.
 * - Bounded <= 8 MB `Range` requests across up to 6 dedicated HTTP/1.1 TCP sockets
 *   bypass single-stream throttling.
 * - Any HTTP 401/403/404/410/429 or unsupported response cleanly returns
 *   [YtDlpDirectDownloadResult.Fallback] so the caller seamlessly retries via `yt-dlp`.
 */
internal object YtDlpDirectDownloader {

    private const val MAX_CHUNK_BYTES = 8L * 1024L * 1024L
    private const val MAX_CONNECTIONS = 6
    private const val READ_BUFFER_BYTES = 64 * 1024
    private const val PROGRESS_TICK_MS = 200L
    private const val CHUNK_MAX_RETRIES = 3

    private val SKIPPED_REQUEST_HEADERS = setOf(
        "host",
        "content-length",
        "range",
        "connection",
        "accept-encoding"
    )

    private val CONTENT_RANGE_TOTAL_REGEX = Regex("""bytes\s+\d+-\d+/(\d+)""", RegexOption.IGNORE_CASE)
    private val CONTENT_RANGE_STAR_TOTAL_REGEX = Regex("""bytes\s+\*/(\d+)""", RegexOption.IGNORE_CASE)

    private data class ByteChunk(
        val index: Int,
        val start: Long,
        val endInclusive: Long
    )

    private sealed interface StreamOutcome {
        data class Done(val finalSize: Long) : StreamOutcome
        data object Cancelled : StreamOutcome
        data class Fallback(val reason: String) : StreamOutcome
    }

    suspend fun downloadStreams(
        downloadId: Int,
        plan: YtDlpDirectPlan,
        stagingDir: File,
        stem: String,
        isCancelled: () -> Boolean,
        registerCancelHook: (() -> Unit) -> Unit,
        unregisterCancelHook: () -> Unit,
        onProgress: (downloadedBytes: Long, totalBytes: Long, speedBytesPerSec: Long, stage: StreamStage) -> Unit
    ): YtDlpDirectDownloadResult = withContext(Dispatchers.IO) {
        if (!stagingDir.exists() && !stagingDir.mkdirs()) {
            return@withContext YtDlpDirectDownloadResult.Fallback("Unable to create staging dir")
        }

        val aborted = AtomicBoolean(false)
        val liveCalls = ConcurrentHashMap.newKeySet<Call>()
        fun abortAll() {
            aborted.set(true)
            liveCalls.forEach { runCatching { it.cancel() } }
        }
        fun stopped(): Boolean = aborted.get() || isCancelled()

        registerCancelHook { abortAll() }
        try {
            val streamSizes = LongArray(plan.streams.size) { i ->
                plan.streams[i].expectedBytes?.takeIf { it > 0L } ?: -1L
            }
            val completedBytes = AtomicLong(0L)
            val activeStreamBytes = AtomicLong(0L)
            val currentStage = AtomicReference(
                if (plan.streams.firstOrNull()?.isAudio == true) StreamStage.AUDIO else StreamStage.VIDEO
            )
            val knownTotalBytes = AtomicLong(computeTotal(streamSizes))
            val maxPublishedBytes = AtomicLong(0L)
            val outputFiles = ArrayList<File>(plan.streams.size)

            coroutineScope {
                val speedEstimator = SpeedEtaEstimator()
                speedEstimator.reset(0L, SystemClock.elapsedRealtime())

                val ticker = launch(Dispatchers.IO) {
                    while (isActive && !stopped()) {
                        delay(PROGRESS_TICK_MS)
                        if (stopped()) break
                        val rawDone = completedBytes.get() + activeStreamBytes.get()
                        val done = maxPublishedBytes.accumulateAndGet(rawDone) { prev, next ->
                            if (next > prev) next else prev
                        }
                        if (done <= 0L) continue
                        val total = knownTotalBytes.get().let { known ->
                            if (known > 0L) maxOf(known, done) else -1L
                        }
                        val snap = speedEstimator.sample(done, total, SystemClock.elapsedRealtime())
                        onProgress(done, total, snap.speedBytesPerSec, currentStage.get())
                    }
                }

                try {
                    for (idx in plan.streams.indices) {
                        if (stopped()) return@coroutineScope YtDlpDirectDownloadResult.Cancelled
                        val stream = plan.streams[idx]
                        currentStage.set(if (stream.isAudio) StreamStage.AUDIO else StreamStage.VIDEO)
                        activeStreamBytes.set(0L)

                        val ext = stream.extension.ifBlank { if (stream.isAudio) "m4a" else "mp4" }
                        val roleTag = if (plan.streams.size == 1) "media" else if (stream.isAudio) "audio" else "video"
                        val destFile = File(stagingDir, "${stem}_${roleTag}.$ext")
                        if (destFile.exists()) runCatching { destFile.delete() }

                        val outcome = downloadSingleStream(
                            downloadId = downloadId,
                            stream = stream,
                            destFile = destFile,
                            activeBytes = activeStreamBytes,
                            onKnownSize = { exactSize ->
                                if (exactSize > 0L) {
                                    streamSizes[idx] = exactSize
                                    knownTotalBytes.set(computeTotal(streamSizes))
                                }
                            },
                            liveCalls = liveCalls,
                            isStopped = ::stopped
                        )

                        when (outcome) {
                            is StreamOutcome.Cancelled -> return@coroutineScope YtDlpDirectDownloadResult.Cancelled
                            is StreamOutcome.Fallback -> {
                                runCatching { destFile.delete() }
                                return@coroutineScope YtDlpDirectDownloadResult.Fallback(outcome.reason)
                            }
                            is StreamOutcome.Done -> {
                                streamSizes[idx] = outcome.finalSize
                                knownTotalBytes.set(computeTotal(streamSizes))
                                val newCompleted = completedBytes.addAndGet(outcome.finalSize)
                                activeStreamBytes.set(0L)
                                val done = maxPublishedBytes.accumulateAndGet(newCompleted) { prev, next ->
                                    if (next > prev) next else prev
                                }
                                val total = knownTotalBytes.get().let { known ->
                                    if (known > 0L) maxOf(known, done) else -1L
                                }
                                val snap = speedEstimator.sample(done, total, SystemClock.elapsedRealtime())
                                onProgress(done, total, snap.speedBytesPerSec, currentStage.get())
                                outputFiles.add(destFile)
                            }
                        }
                    }
                    YtDlpDirectDownloadResult.Success(outputFiles)
                } finally {
                    ticker.cancel()
                }
            }
        } catch (_: CancellationException) {
            abortAll()
            YtDlpDirectDownloadResult.Cancelled
        } catch (t: Throwable) {
            abortAll()
            if (isCancelled()) YtDlpDirectDownloadResult.Cancelled
            else YtDlpDirectDownloadResult.Fallback("${t.javaClass.simpleName}: ${t.message}")
        } finally {
            abortAll()
            unregisterCancelHook()
        }
    }

    private fun computeTotal(sizes: LongArray): Long {
        if (sizes.isEmpty() || sizes.any { it <= 0L }) return -1L
        var sum = 0L
        for (s in sizes) sum += s
        return sum
    }

    private fun buildRequest(url: String, headers: Map<String, String>, rangeHeader: String? = null): Request {
        val builder = Request.Builder().url(url)
        for ((k, v) in headers) {
            if (k.isBlank() || v.isBlank()) continue
            if (k.lowercase() in SKIPPED_REQUEST_HEADERS) continue
            runCatching { builder.header(k, v) }
        }
        if (rangeHeader != null) {
            builder.header("Range", rangeHeader)
        }
        return builder.build()
    }

    private suspend fun downloadSingleStream(
        downloadId: Int,
        stream: YtDlpDirectStream,
        destFile: File,
        activeBytes: AtomicLong,
        onKnownSize: (Long) -> Unit,
        liveCalls: MutableSet<Call>,
        isStopped: () -> Boolean
    ): StreamOutcome {
        val client = FluxGetDownloadManager.rangedHttpClient

        // 1. Probe with a 1-byte Range request to confirm exact Content-Length & 206 support.
        val probeReq = buildRequest(stream.url, stream.headers, "bytes=0-0")
        val probeCall = client.newCall(probeReq)
        liveCalls.add(probeCall)
        val totalSize: Long
        val supportsRange: Boolean
        try {
            probeCall.execute().use { resp ->
                if (isStopped()) return StreamOutcome.Cancelled
                val code = resp.code
                when (code) {
                    206 -> {
                        val rangeHeader = resp.header("Content-Range").orEmpty()
                        val parsed = CONTENT_RANGE_TOTAL_REGEX.find(rangeHeader)?.groupValues?.getOrNull(1)?.toLongOrNull()
                            ?: CONTENT_RANGE_STAR_TOTAL_REGEX.find(rangeHeader)?.groupValues?.getOrNull(1)?.toLongOrNull()
                            ?: stream.expectedBytes?.takeIf { it > 0L }
                            ?: -1L
                        totalSize = parsed
                        supportsRange = parsed > 0L
                    }
                    200 -> {
                        val len = resp.body.contentLength().takeIf { it > 0L }
                            ?: stream.expectedBytes?.takeIf { it > 0L }
                            ?: -1L
                        totalSize = len
                        supportsRange = false
                    }
                    else -> {
                        return StreamOutcome.Fallback("Probe HTTP $code")
                    }
                }
            }
        } catch (e: IOException) {
            return if (isStopped()) StreamOutcome.Cancelled else StreamOutcome.Fallback("Probe error: ${e.message}")
        } finally {
            liveCalls.remove(probeCall)
        }

        if (totalSize > 0L) onKnownSize(totalSize)

        // Single-socket exact-byte fallback if server ignores Range or didn't report length.
        if (!supportsRange || totalSize <= 0L) {
            return downloadUnranged(downloadId, stream, destFile, activeBytes, onKnownSize, liveCalls, isStopped)
        }

        // 2. Partition into bounded <= 8 MB chunks and download over dedicated HTTP/1.1 sockets.
        val chunks = ArrayList<ByteChunk>()
        var offset = 0L
        var idx = 0
        while (offset < totalSize) {
            val end = minOf(offset + MAX_CHUNK_BYTES - 1L, totalSize - 1L)
            chunks.add(ByteChunk(idx++, offset, end))
            offset = end + 1L
        }

        val nextChunkIdx = AtomicInteger(0)
        val failureReason = AtomicReference<String?>(null)
        val workerCount = minOf(MAX_CONNECTIONS, chunks.size)
        val abortChunks = AtomicBoolean(false)

        RandomAccessFile(destFile, "rw").use { raf ->
            val channel = raf.channel
            val writeMutex = Mutex() // Guards rare retry rewind accounting only, NOT pwrite itself.

            coroutineScope {
                val jobs = List(workerCount) {
                    launch(Dispatchers.IO) {
                        val buffer = ByteArray(READ_BUFFER_BYTES)
                        while (!isStopped() && !abortChunks.get() && failureReason.get() == null) {
                            val i = nextChunkIdx.getAndIncrement()
                            if (i >= chunks.size) break
                            val chunk = chunks[i]
                            var chunkWritten = 0L
                            val expectedLen = chunk.endInclusive - chunk.start + 1L
                            var attempt = 0

                            while (chunkWritten < expectedLen && !isStopped() && !abortChunks.get()) {
                                val reqStart = chunk.start + chunkWritten
                                val req = buildRequest(stream.url, stream.headers, "bytes=$reqStart-${chunk.endInclusive}")
                                val call = client.newCall(req)
                                liveCalls.add(call)
                                var retryable = false
                                var fatalHttp: Int? = null
                                var lastErr: String? = null
                                try {
                                    call.execute().use { resp ->
                                        val code = resp.code
                                        if (code != 206 && !(code == 200 && reqStart == 0L && chunk.endInclusive == totalSize - 1L)) {
                                            if (code == 401 || code == 403 || code == 404 || code == 410 || code == 429) {
                                                fatalHttp = code
                                            } else {
                                                retryable = code >= 500
                                                lastErr = "Chunk HTTP $code"
                                            }
                                        } else {
                                            val input = resp.body.byteStream()
                                            var pos = reqStart
                                            while (!isStopped() && !abortChunks.get() && chunkWritten < expectedLen) {
                                                val maxToRead = minOf(buffer.size.toLong(), expectedLen - chunkWritten).toInt()
                                                val read = input.read(buffer, 0, maxToRead)
                                                if (read <= 0) break
                                                val bb = ByteBuffer.wrap(buffer, 0, read)
                                                while (bb.hasRemaining()) {
                                                    pos += channel.write(bb, pos)
                                                }
                                                chunkWritten += read
                                                activeBytes.addAndGet(read.toLong())
                                                FluxGetDownloadManager.noteActivity(downloadId)
                                            }
                                            if (chunkWritten < expectedLen && !isStopped() && !abortChunks.get()) {
                                                retryable = true
                                                lastErr = "Short chunk ($chunkWritten/$expectedLen)"
                                            }
                                        }
                                    }
                                } catch (e: IOException) {
                                    if (!isStopped() && !abortChunks.get()) {
                                        retryable = true
                                        lastErr = e.message ?: e.javaClass.simpleName
                                    }
                                } finally {
                                    liveCalls.remove(call)
                                }

                                if (isStopped() || abortChunks.get()) break
                                if (chunkWritten >= expectedLen) break

                                if (fatalHttp != null) {
                                    failureReason.compareAndSet(null, "Chunk HTTP $fatalHttp")
                                    abortChunks.set(true)
                                    liveCalls.forEach { runCatching { it.cancel() } }
                                    break
                                }

                                attempt++
                                if (!retryable || attempt > CHUNK_MAX_RETRIES) {
                                    failureReason.compareAndSet(null, lastErr ?: "Chunk failed")
                                    abortChunks.set(true)
                                    liveCalls.forEach { runCatching { it.cancel() } }
                                    break
                                }
                                // Keep progress accounting honest before retrying partial chunk.
                                writeMutex.withLock {
                                    delay(350L * attempt)
                                }
                            }
                        }
                    }
                }
                jobs.forEach { it.join() }
            }
        }

        if (isStopped()) return StreamOutcome.Cancelled
        failureReason.get()?.let { return StreamOutcome.Fallback(it) }

        val finalLen = destFile.length()
        if (finalLen < totalSize) {
            return StreamOutcome.Fallback("Incomplete file ($finalLen/$totalSize)")
        }
        return StreamOutcome.Done(finalLen)
    }

    private fun downloadUnranged(
        downloadId: Int,
        stream: YtDlpDirectStream,
        destFile: File,
        activeBytes: AtomicLong,
        onKnownSize: (Long) -> Unit,
        liveCalls: MutableSet<Call>,
        isStopped: () -> Boolean
    ): StreamOutcome {
        val req = buildRequest(stream.url, stream.headers, rangeHeader = null)
        val call = FluxGetDownloadManager.rangedHttpClient.newCall(req)
        liveCalls.add(call)
        return try {
            call.execute().use { resp ->
                if (isStopped()) return StreamOutcome.Cancelled
                if (!resp.isSuccessful) return StreamOutcome.Fallback("GET HTTP ${resp.code}")
                val contentLen = resp.body.contentLength().takeIf { it > 0L }
                if (contentLen != null) onKnownSize(contentLen)

                val buffer = ByteArray(READ_BUFFER_BYTES)
                var written = 0L
                destFile.outputStream().use { out ->
                    val input = resp.body.byteStream()
                    while (!isStopped()) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        out.write(buffer, 0, read)
                        written += read
                        activeBytes.addAndGet(read.toLong())
                        FluxGetDownloadManager.noteActivity(downloadId)
                    }
                }
                if (isStopped()) return StreamOutcome.Cancelled
                if (written <= 0L) return StreamOutcome.Fallback("Empty direct response")
                if (contentLen != null && written < contentLen) {
                    return StreamOutcome.Fallback("Truncated stream ($written/$contentLen)")
                }
                StreamOutcome.Done(written)
            }
        } catch (e: IOException) {
            if (isStopped()) StreamOutcome.Cancelled else StreamOutcome.Fallback("GET error: ${e.message}")
        } finally {
            liveCalls.remove(call)
        }
    }
}
