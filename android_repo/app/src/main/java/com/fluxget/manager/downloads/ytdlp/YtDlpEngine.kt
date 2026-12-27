package com.fluxget.manager.downloads.ytdlp

import android.content.Context
import android.util.Log
import com.fluxget.manager.R
import com.yausername.aria2c.Aria2c
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToLong

sealed class YtDlpInfoResult {
    data class Success(val info: YtDlpMediaInfo) : YtDlpInfoResult()
    data class Failure(val error: YtDlpError) : YtDlpInfoResult()
}

sealed class YtDlpDownloadResult {
    data class Success(val outputFile: File) : YtDlpDownloadResult()
    data object Cancelled : YtDlpDownloadResult()
    data class Failure(val error: YtDlpError) : YtDlpDownloadResult()
}

sealed class YtDlpUpdateResult {
    data class Updated(val version: String) : YtDlpUpdateResult()
    data class UpToDate(val version: String) : YtDlpUpdateResult()
    data class Failure(val message: String) : YtDlpUpdateResult()
}

/**
 * Clean YouTube-only `yt-dlp` engine built from scratch on `youtubedl-android:0.18.1`:
 * - Multi-connection `aria2c` (`-x 8 -s 8`) for full download speed bypassing single-TCP throttling.
 * - Automatic fallback to native `yt-dlp` with `--http-chunk-size 10M -N 4`.
 * - QuickJS + `--remote-components ejs:github` (auto-disabled if rejected by an older binary).
 * - Cooldown-protected auto-update (`NIGHTLY` -> `STABLE`) when YouTube returns HTTP 403.
 * - Never sends WebView `User-Agent`/`Referer` headers to YouTube.
 */
object YtDlpEngine {

    private const val TAG = "YtDlpEngine"
    private const val PROCESS_PREFIX = "fluxget_yt_"
    private const val PREFS_NAME = "fluxget_ytdlp"
    private const val KEY_LAST_AUTO_UPDATE_MS = "last_auto_update_ms"
    private const val AUTO_UPDATE_COOLDOWN_MS = 6L * 60L * 60L * 1000L

    private val initScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val initMutex = Mutex()
    private val updateMutex = Mutex()
    private val cancelledIds = ConcurrentHashMap.newKeySet<Int>()
    private val activeCancelHooks = ConcurrentHashMap<Int, () -> Unit>()

    @Volatile
    private var initialized = false

    @Volatile
    private var ffmpegReady = false

    @Volatile
    private var aria2cReady = false

    @Volatile
    private var lastInitError: String? = null

    private data class AttemptSpec(
        val label: String,
        val format: String,
        val useAria2c: Boolean,
        val useFfmpegPostProcess: Boolean,
        val playerClientArg: String? = null,
        val clearCache: Boolean = false,
        val useJsRuntime: Boolean = true,
        val useRemoteComponents: Boolean = true,
        val forceIpv4: Boolean = false
    )

    private data class AttemptOutcome(
        val succeeded: Boolean,
        val cancelled: Boolean,
        val outputFile: File? = null,
        val error: YtDlpError? = null,
        val rawErrorText: String = "",
        val hints: Set<String> = emptySet()
    )

    fun initAsync(context: Context) {
        val appContext = context.applicationContext
        initScope.launch { ensureInitialized(appContext) }
    }

    suspend fun ensureInitialized(context: Context): Boolean {
        if (initialized && ffmpegReady && aria2cReady) return true
        val appContext = context.applicationContext
        return initMutex.withLock {
            if (!initialized) {
                try {
                    YoutubeDL.getInstance().init(appContext)
                    initialized = true
                    lastInitError = null
                } catch (e: Throwable) {
                    lastInitError = e.message ?: e.javaClass.simpleName
                    Log.e(TAG, "YoutubeDL init failed", e)
                    return@withLock false
                }
            }
            if (!ffmpegReady) {
                try {
                    FFmpeg.getInstance().init(appContext)
                    ffmpegReady = true
                } catch (e: Throwable) {
                    ffmpegReady = false
                    Log.w(TAG, "FFmpeg init failed; continuing with progressive fallback", e)
                }
            }
            if (!aria2cReady) {
                try {
                    Aria2c.getInstance().init(appContext)
                    aria2cReady = true
                } catch (e: Throwable) {
                    aria2cReady = false
                    Log.w(TAG, "Aria2c init failed; continuing with native yt-dlp downloader", e)
                }
            }
            true
        }
    }

    fun getLastInitError(): String? = lastInitError

    suspend fun getInstalledVersion(context: Context): String? = withContext(Dispatchers.IO) {
        if (!ensureInitialized(context)) return@withContext null
        runCatching { YoutubeDL.getInstance().version(context.applicationContext) }
            .getOrNull()?.takeIf { it.isNotBlank() }
    }

    suspend fun updateEngine(context: Context): YtDlpUpdateResult = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        if (!ensureInitialized(appContext)) {
            return@withContext YtDlpUpdateResult.Failure(
                lastInitError ?: appContext.getString(R.string.ytdlp_error_engine_init)
            )
        }
        updateMutex.withLock {
            try {
                val status = YoutubeDL.getInstance().updateYoutubeDL(appContext, YoutubeDL.UpdateChannel.STABLE)
                val version = runCatching { YoutubeDL.getInstance().version(appContext) }.getOrNull().orEmpty()
                markAutoUpdateAttempted(appContext)
                when (status) {
                    YoutubeDL.UpdateStatus.DONE -> YtDlpUpdateResult.Updated(version.ifBlank { "latest" })
                    else -> YtDlpUpdateResult.UpToDate(version.ifBlank { "latest" })
                }
            } catch (e: Throwable) {
                Log.e(TAG, "Failed to update yt-dlp", e)
                YtDlpUpdateResult.Failure(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    private suspend fun tryAutoUpdateOn403(appContext: Context): Boolean = updateMutex.withLock {
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val lastMs = prefs.getLong(KEY_LAST_AUTO_UPDATE_MS, 0L)
        val now = System.currentTimeMillis()
        if (lastMs > 0L && now - lastMs < AUTO_UPDATE_COOLDOWN_MS) return@withLock false
        markAutoUpdateAttempted(appContext)
        for (channel in listOf(YoutubeDL.UpdateChannel.NIGHTLY, YoutubeDL.UpdateChannel.STABLE)) {
            try {
                val status = YoutubeDL.getInstance().updateYoutubeDL(appContext, channel)
                val ver = runCatching { YoutubeDL.getInstance().version(appContext) }.getOrNull().orEmpty()
                Log.i(TAG, "Auto-update yt-dlp ($channel) status=$status version=$ver")
                if (status == YoutubeDL.UpdateStatus.DONE) return@withLock true
                if (status == YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE && channel == YoutubeDL.UpdateChannel.NIGHTLY) {
                    return@withLock false
                }
            } catch (e: Throwable) {
                Log.w(TAG, "Auto-update yt-dlp ($channel) failed: ${e.message}")
            }
        }
        false
    }

    private fun markAutoUpdateAttempted(appContext: Context) {
        runCatching {
            appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putLong(KEY_LAST_AUTO_UPDATE_MS, System.currentTimeMillis())
                .apply()
        }
    }

    fun cancelProcess(downloadId: Int) {
        cancelledIds.add(downloadId)
        activeCancelHooks.remove(downloadId)?.let { hook -> runCatching { hook() } }
        cancelProcessById("$PROCESS_PREFIX$downloadId")
    }

    fun registerCancelHook(downloadId: Int, hook: () -> Unit) {
        activeCancelHooks[downloadId] = hook
        if (downloadId in cancelledIds) {
            activeCancelHooks.remove(downloadId)?.let { runCatching { it() } }
        }
    }

    fun unregisterCancelHook(downloadId: Int) {
        activeCancelHooks.remove(downloadId)
    }

    fun isCancelled(downloadId: Int): Boolean = downloadId in cancelledIds

    fun cancelProcessById(processId: String) {
        runCatching { YoutubeDL.getInstance().destroyProcessById(processId) }
    }

    fun newInfoProcessId(): String = "${PROCESS_PREFIX}info_${UUID.randomUUID()}"

    fun clearCancelled(downloadId: Int) {
        cancelledIds.remove(downloadId)
    }

    /**
     * Uses `yt-dlp --dump-single-json -f <selector>` strictly as an extractor to retrieve
     * direct HTTPS stream URLs, exact `http_headers`, and sizes so [YtDlpDirectDownloader]
     * can download them natively with exact real-time byte & speed tracking.
     *
     * Returns `null` when streams are non-direct (e.g. HLS/DASH), FFmpeg is missing for
     * merging/audio conversion, or extraction fails — letting callers fall back seamlessly
     * to [download].
     */
    suspend fun resolveDirectStreams(
        context: Context,
        downloadId: Int,
        sourceUrl: String,
        formatSelector: String,
        targetExtension: String,
        extractAudioFormat: String? = null
    ): YtDlpDirectPlan? = withContext(Dispatchers.IO) {
        val matched = YtFbUrlMatcher.extractYouTube(sourceUrl) ?: return@withContext null
        val appContext = context.applicationContext
        if (!ensureInitialized(appContext)) return@withContext null
        if (downloadId in cancelledIds) return@withContext null

        val primaryFormat = resolveFormat(formatSelector, targetExtension, extractAudioFormat, ffmpegReady)
        val processId = "$PROCESS_PREFIX$downloadId"

        try {
            val request = YoutubeDLRequest(matched.url).apply {
                addOption("-f", primaryFormat)
                addOption("--dump-single-json")
                addOption("--no-playlist")
                addOption("--no-warnings")
                addOption("--skip-download")
                addOption("--socket-timeout", "20")
                addOption("--retries", "1")
                applyJsOptions(appContext, useJsRuntime = true, useRemoteComponents = true)
            }
            val response = YoutubeDL.getInstance().execute(request, processId)
            if (downloadId in cancelledIds) return@withContext null
            val jsonText = response.out.orEmpty().trim()
            if (response.exitCode != 0 || jsonText.isEmpty()) return@withContext null

            val root = JSONObject(jsonText)
            val durationSec = root.optDouble("duration", -1.0)
                .takeIf { it.isFinite() && it > 0.0 }
                ?.roundToLong()

            val streams = parseDirectStreams(root) ?: return@withContext null
            if (streams.isEmpty()) return@withContext null

            val needsFfmpeg = streams.size >= 2 || extractAudioFormat != null
            if (needsFfmpeg && !YtDlpFfmpegRunner.isAvailable(appContext)) {
                return@withContext null
            }

            YtDlpDirectPlan(
                streams = streams,
                targetExtension = targetExtension.ifBlank { "mp4" },
                extractAudioFormat = extractAudioFormat,
                durationSeconds = durationSec
            )
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.i(TAG, "Direct stream resolution skipped (${t.javaClass.simpleName}): ${t.message}")
            null
        }
    }

    private fun parseDirectStreams(root: JSONObject): List<YtDlpDirectStream>? {
        val reqArr = root.optJSONArray("requested_formats")
        if (reqArr != null && reqArr.length() > 0) {
            val list = ArrayList<YtDlpDirectStream>(reqArr.length())
            for (i in 0 until reqArr.length()) {
                val obj = reqArr.optJSONObject(i) ?: return null
                val stream = parseSingleStream(obj, fallbackHeaders = root.optJSONObject("http_headers"))
                    ?: return null
                list.add(stream)
            }
            return list
        }
        val single = parseSingleStream(root, fallbackHeaders = null) ?: return null
        return listOf(single)
    }

    private fun parseSingleStream(obj: JSONObject, fallbackHeaders: JSONObject?): YtDlpDirectStream? {
        val url = obj.optString("url").takeIf { it.startsWith("https://", true) || it.startsWith("http://", true) }
            ?: return null
        val protocol = obj.optString("protocol").lowercase()
        if (protocol.isNotEmpty() && protocol != "https" && protocol != "http") {
            return null
        }
        // Reject manifest URLs even if protocol field is missing.
        val lowerUrl = url.lowercase()
        if (lowerUrl.contains(".m3u8") || lowerUrl.contains(".mpd") || lowerUrl.contains("/hls_playlist/")) {
            return null
        }
        val headersObj = obj.optJSONObject("http_headers") ?: fallbackHeaders
        val headers = LinkedHashMap<String, String>()
        if (headersObj != null) {
            val keys = headersObj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val value = headersObj.optString(key)
                if (key.isNotBlank() && value.isNotBlank()) headers[key] = value
            }
        }
        val filesize = obj.optLong("filesize", -1L).takeIf { it > 0L }
            ?: obj.optLong("filesize_approx", -1L).takeIf { it > 0L }
        val vcodec = obj.optString("vcodec").lowercase()
        val acodec = obj.optString("acodec").lowercase()
        val isAudio = (vcodec == "none" || vcodec.isEmpty()) && acodec != "none" && acodec.isNotEmpty()
        val ext = obj.optString("ext").lowercase().ifBlank { if (isAudio) "m4a" else "mp4" }
        return YtDlpDirectStream(
            url = url,
            extension = ext,
            headers = headers,
            expectedBytes = filesize,
            isAudio = isAudio
        )
    }

    suspend fun fetchInfo(
        context: Context,
        rawUrl: String,
        cookies: String? = null,
        userAgent: String = "",
        referer: String = "",
        useBrowserCookies: Boolean = false,
        processId: String = newInfoProcessId()
    ): YtDlpInfoResult = withContext(Dispatchers.IO) {
        val matched = YtFbUrlMatcher.extractYouTube(rawUrl)
            ?: return@withContext YtDlpInfoResult.Failure(
                YtDlpError(YtDlpErrorKind.PARSE_OR_UNSUPPORTED, "Only YouTube URLs are handled by yt-dlp")
            )
        val appContext = context.applicationContext
        if (!ensureInitialized(appContext)) {
            return@withContext YtDlpInfoResult.Failure(
                YtDlpError(YtDlpErrorKind.ENGINE_INIT, lastInitError.orEmpty())
            )
        }
        try {
            val request = YoutubeDLRequest(matched.url).apply {
                addOption("--dump-single-json")
                addOption("--no-playlist")
                addOption("--no-warnings")
                addOption("--skip-download")
                addOption("--socket-timeout", "25")
                addOption("--retries", "2")
                applyJsOptions(appContext, useJsRuntime = true, useRemoteComponents = true)
            }
            val response = YoutubeDL.getInstance().execute(request, processId)
            val json = response.out.orEmpty().trim()
            if (json.isEmpty()) {
                return@withContext YtDlpInfoResult.Failure(
                    YtDlpOutputParser.classifyError(response.err)
                )
            }
            when (val parsed = FormatBuilder.parse(json, rawUrl, matched)) {
                is YtDlpParseResult.Success -> YtDlpInfoResult.Success(parsed.info)
                is YtDlpParseResult.Failure -> YtDlpInfoResult.Failure(parsed.error)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            val msg = e.message.orEmpty()
            if (msg.contains("canceled", ignoreCase = true) || msg.contains("destroyed", ignoreCase = true)) {
                throw CancellationException(msg, e)
            }
            YtDlpInfoResult.Failure(YtDlpOutputParser.classifyError(msg))
        }
    }

    suspend fun download(
        context: Context,
        downloadId: Int,
        sourceUrl: String,
        formatSelector: String,
        outputDir: File,
        baseNameWithoutExt: String,
        targetExtension: String,
        extractAudioFormat: String? = null,
        onResetProgress: () -> Unit = {},
        onProgress: (YtDlpProgress) -> Unit
    ): YtDlpDownloadResult = withContext(Dispatchers.IO) {
        cancelledIds.remove(downloadId)
        val appContext = context.applicationContext
        if (!ensureInitialized(appContext)) {
            return@withContext YtDlpDownloadResult.Failure(
                YtDlpError(YtDlpErrorKind.ENGINE_INIT, lastInitError.orEmpty())
            )
        }
        val matched = YtFbUrlMatcher.extractYouTube(sourceUrl)
            ?: return@withContext YtDlpDownloadResult.Failure(
                YtDlpError(YtDlpErrorKind.PARSE_OR_UNSUPPORTED, "Only YouTube URLs are handled by yt-dlp")
            )
        if (!outputDir.exists() && !outputDir.mkdirs()) {
            return@withContext YtDlpDownloadResult.Failure(
                YtDlpError(YtDlpErrorKind.UNKNOWN, "Unable to create staging directory")
            )
        }

        val targetUrl = matched.url
        val hasQuickJs = File(appContext.applicationInfo.nativeLibraryDir, "libqjs.so").exists()
        val hasAria2cBin = aria2cReady && File(appContext.applicationInfo.nativeLibraryDir, "libaria2c.so").exists()
        val processId = "$PROCESS_PREFIX$downloadId"
        val safeStem = "yt_$downloadId"
        val outputTemplate = File(outputDir, "$safeStem.%(ext)s").absolutePath
        val primaryFormat = resolveFormat(formatSelector, targetExtension, extractAudioFormat, ffmpegReady)
        val fallbackFormat = resolveResilientFormat(formatSelector, targetExtension, extractAudioFormat)

        val initialAttempts = buildList {
            if (hasAria2cBin) {
                add(
                    AttemptSpec(
                        label = "primary_aria2c",
                        format = primaryFormat,
                        useAria2c = true,
                        useFfmpegPostProcess = ffmpegReady
                    )
                )
            }
            add(
                AttemptSpec(
                    label = "primary_native",
                    format = primaryFormat,
                    useAria2c = false,
                    useFfmpegPostProcess = ffmpegReady
                )
            )
            add(
                AttemptSpec(
                    label = "fallback_tv_android_ipv4",
                    format = fallbackFormat,
                    useAria2c = false,
                    useFfmpegPostProcess = false,
                    playerClientArg = "youtube:player_client=tv,android,web",
                    clearCache = true,
                    forceIpv4 = true
                )
            )
        }

        fun runAttempt(
            spec: AttemptSpec,
            installedVersion: String,
            didAutoUpdate: Boolean
        ): AttemptOutcome {
            val capturedErrorLine = StringBuilder()
            val capturedHints = LinkedHashSet<String>()

            fun recordHint(line: String) {
                val lower = line.lowercase()
                if (!lower.contains("warning:") && !lower.contains("error:")) return
                synchronized(capturedHints) {
                    when {
                        lower.contains("sabr") -> capturedHints.add("sabr")
                        lower.contains("po token") || lower.contains("pot ") -> capturedHints.add("po-token")
                        lower.contains("no supported javascript runtime") || lower.contains("js runtime") -> capturedHints.add("js-runtime")
                        lower.contains("n challenge") || lower.contains("n-challenge") -> capturedHints.add("n-challenge")
                        lower.contains("remote component") || lower.contains("ejs") -> capturedHints.add("ejs")
                        lower.contains("aria2") -> capturedHints.add("aria2")
                        lower.contains("no such option") -> capturedHints.add("bad-flag")
                        lower.contains("403") -> capturedHints.add("403")
                    }
                }
            }

            var attemptErrorText = ""
            var diagTag = ""
            var invalidOutput = false

            try {
                val request = YoutubeDLRequest(targetUrl).apply {
                    addOption("-f", spec.format)
                    addOption("--no-playlist")
                    addOption("--no-mtime")
                    addOption("--newline")
                    addOption("--continue")
                    addOption("--retries", "3")
                    addOption("--fragment-retries", "3")
                    addOption("--socket-timeout", "30")
                    addOption("--buffer-size", "16K")
                    addOption("-o", outputTemplate)

                    if (spec.forceIpv4) addOption("-4")
                    if (spec.clearCache) addOption("--rm-cache-dir")
                    if (!spec.playerClientArg.isNullOrBlank()) {
                        addOption("--extractor-args", spec.playerClientArg)
                    }

                    if (spec.useAria2c) {
                        addOption("--downloader", "libaria2c.so")
                        addOption(
                            "--downloader-args",
                            "aria2c:--continue=true --max-connection-per-server=8 --split=8 --min-split-size=1M --file-allocation=none --summary-interval=1 --console-log-level=notice --show-console-readout=false --enable-color=false --download-result=hide"
                        )
                    } else {
                        // Break YouTube's single-stream throttling into 10MB chunks and parallelize fragments.
                        addOption("--http-chunk-size", "10M")
                        addOption("-N", "4")
                    }

                    if (extractAudioFormat != null && spec.useFfmpegPostProcess) {
                        addOption("-x")
                        addOption("--audio-format", extractAudioFormat)
                        addOption("--audio-quality", "0")
                    } else if (targetExtension.equals("mp4", true) && spec.useFfmpegPostProcess && spec.format.contains('+')) {
                        addOption("--merge-output-format", "mp4")
                    }

                    applyJsOptions(
                        context = appContext,
                        useJsRuntime = spec.useJsRuntime,
                        useRemoteComponents = spec.useRemoteComponents
                    )
                }

                val response = YoutubeDL.getInstance().execute(request, processId) { progress, etaInSeconds, line ->
                    if (!line.isNullOrBlank()) {
                        recordHint(line)
                        if (line.contains("ERROR:", ignoreCase = true) ||
                            (line.contains("Postprocessing", ignoreCase = true) && line.contains("fail", ignoreCase = true))
                        ) {
                            synchronized(capturedErrorLine) {
                                capturedErrorLine.setLength(0)
                                capturedErrorLine.append(line.trim())
                            }
                        }
                    }
                    try {
                        val parsed = YtDlpOutputParser.parseLine(line)
                        if (parsed != null) {
                            onProgress(parsed)
                        } else if (progress >= 0f) {
                            onProgress(
                                YtDlpProgress.Downloading(
                                    percent = progress.coerceIn(0f, 100f),
                                    downloadedBytes = null,
                                    totalBytes = null,
                                    speedBytesPerSec = null,
                                    etaSeconds = etaInSeconds.takeIf { it >= 0L }
                                )
                            )
                        }
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (cbErr: Throwable) {
                        Log.w(TAG, "Ignoring progress callback error", cbErr)
                    }
                }

                if (downloadId in cancelledIds) {
                    return AttemptOutcome(succeeded = false, cancelled = true)
                }

                if (response.exitCode == 0) {
                    val outputFile = findCompletedOutput(outputDir, safeStem, baseNameWithoutExt, targetExtension)
                    if (outputFile != null && isValidMediaOutput(outputFile)) {
                        return AttemptOutcome(succeeded = true, cancelled = false, outputFile = outputFile)
                    }
                    if (outputFile != null) {
                        safeDelete(outputFile)
                        attemptErrorText = "Output file was empty or invalid HTML"
                    } else {
                        attemptErrorText = "No output file produced"
                    }
                    invalidOutput = true
                    diagTag = "exit=0-invalid"
                } else {
                    val cbErr = synchronized(capturedErrorLine) { capturedErrorLine.toString() }
                    attemptErrorText = listOf(cbErr, response.err, response.out)
                        .filter { !it.isNullOrBlank() }
                        .joinToString("\n")
                    attemptErrorText.lineSequence().forEach { recordHint(it) }
                    diagTag = "exit=${response.exitCode}"
                }
            } catch (e: Throwable) {
                if (downloadId in cancelledIds ||
                    e.message?.contains("canceled", ignoreCase = true) == true ||
                    e.message?.contains("destroyed", ignoreCase = true) == true
                ) {
                    return AttemptOutcome(succeeded = false, cancelled = true)
                }
                val cbErr = synchronized(capturedErrorLine) { capturedErrorLine.toString() }
                attemptErrorText = listOf(cbErr, e.message)
                    .filter { !it.isNullOrBlank() }
                    .joinToString("\n")
                attemptErrorText.lineSequence().forEach { recordHint(it) }
                diagTag = "err=${e.javaClass.simpleName}"
            }

            val classified = if (invalidOutput) {
                YtDlpError(YtDlpErrorKind.INVALID_OUTPUT, attemptErrorText)
            } else {
                YtDlpOutputParser.classifyError(attemptErrorText)
            }
            val hintsSnapshot = synchronized(capturedHints) { LinkedHashSet(capturedHints) }
            val parts = buildList {
                add("v=${installedVersion.ifBlank { "?" }}")
                add(diagTag)
                add("aria2=${spec.useAria2c}")
                add("qjs=$hasQuickJs")
                add("ffmpeg=$ffmpegReady")
                if (didAutoUpdate) add("upd=true")
                if (hintsSnapshot.isNotEmpty()) add("hints=${hintsSnapshot.take(3).joinToString(",")}")
            }
            val fullDiag = parts.joinToString(", ")
            val detail = if (classified.detail.isNotBlank()) "${classified.detail} [$fullDiag]" else fullDiag
            Log.w(TAG, "YouTube attempt '${spec.label}' failed ($fullDiag): $attemptErrorText")
            return AttemptOutcome(
                succeeded = false,
                cancelled = false,
                error = classified.copy(detail = detail),
                rawErrorText = attemptErrorText,
                hints = hintsSnapshot
            )
        }

        try {
            runCatching { onProgress(YtDlpProgress.Preparing) }

            var installedVersion = runCatching { YoutubeDL.getInstance().version(appContext) }.getOrNull().orEmpty()
            var lastFailure: YtDlpError? = null
            var disableJs = false
            var disableRemoteComponents = false
            var saw403OrChallenge = false
            var unrecoverableHit = false
            val allHints = LinkedHashSet<String>()

            fun executeBatch(batch: List<AttemptSpec>, didAutoUpdate: Boolean): File? {
                for (i in batch.indices) {
                    var spec = batch[i].copy(
                        useJsRuntime = batch[i].useJsRuntime && !disableJs,
                        useRemoteComponents = batch[i].useRemoteComponents && !disableRemoteComponents
                    )
                    if (i > 0 || didAutoUpdate) {
                        cleanPartialFiles(outputDir)
                        runCatching { onResetProgress() }
                    }

                    var flagRetriesLeft = 1
                    while (true) {
                        val outcome = runAttempt(spec, installedVersion, didAutoUpdate)
                        if (outcome.cancelled) return null
                        if (outcome.succeeded && outcome.outputFile != null) return outcome.outputFile

                        allHints.addAll(outcome.hints)
                        val lowerErr = outcome.rawErrorText.lowercase()
                        val badRc = lowerErr.contains("no such option") && lowerErr.contains("remote-components")
                        val badJs = lowerErr.contains("no such option") && (lowerErr.contains("js-runtimes") || lowerErr.contains("js-runtime"))
                        if (flagRetriesLeft > 0 && (badRc || badJs)) {
                            flagRetriesLeft--
                            if (badRc) {
                                disableRemoteComponents = true
                                spec = spec.copy(useRemoteComponents = false)
                            }
                            if (badJs) {
                                disableJs = true
                                spec = spec.copy(useJsRuntime = false)
                            }
                            continue
                        }

                        if (lowerErr.contains("quickjs") || lowerErr.contains("libqjs") || lowerErr.contains("js runtime")) {
                            disableJs = true
                        }
                        if (lowerErr.contains("403") || lowerErr.contains("forbidden") ||
                            lowerErr.contains("n challenge") || lowerErr.contains("signature") ||
                            lowerErr.contains("unable to download video data")
                        ) {
                            saw403OrChallenge = true
                        }

                        outcome.error?.let { lastFailure = it }
                        val unrecoverable = when (outcome.error?.kind) {
                            YtDlpErrorKind.DRM_PROTECTED,
                            YtDlpErrorKind.AGE_RESTRICTED,
                            YtDlpErrorKind.REGION_BLOCKED,
                            YtDlpErrorKind.UNAVAILABLE,
                            YtDlpErrorKind.LIVE_UNSUPPORTED -> true
                            YtDlpErrorKind.PRIVATE_OR_LOGIN -> !lowerErr.contains("not a bot")
                            else -> false
                        }
                        if (unrecoverable) unrecoverableHit = true
                        break
                    }
                    if (unrecoverableHit || downloadId in cancelledIds) break
                }
                return null
            }

            executeBatch(initialAttempts, didAutoUpdate = false)?.let {
                return@withContext YtDlpDownloadResult.Success(it)
            }
            if (downloadId in cancelledIds) return@withContext YtDlpDownloadResult.Cancelled

            if (!unrecoverableHit && saw403OrChallenge && tryAutoUpdateOn403(appContext)) {
                if (downloadId in cancelledIds) return@withContext YtDlpDownloadResult.Cancelled
                installedVersion = runCatching { YoutubeDL.getInstance().version(appContext) }.getOrNull().orEmpty()
                disableJs = false
                disableRemoteComponents = false
                runCatching { onProgress(YtDlpProgress.Preparing) }
                val retryBatch = buildList {
                    if (hasAria2cBin) {
                        add(
                            AttemptSpec(
                                label = "post_update_aria2c",
                                format = primaryFormat,
                                useAria2c = true,
                                useFfmpegPostProcess = ffmpegReady,
                                clearCache = true
                            )
                        )
                    }
                    add(
                        AttemptSpec(
                            label = "post_update_native",
                            format = fallbackFormat,
                            useAria2c = false,
                            useFfmpegPostProcess = false,
                            playerClientArg = "youtube:player_client=tv,android,web",
                            forceIpv4 = true
                        )
                    )
                }
                executeBatch(retryBatch, didAutoUpdate = true)?.let {
                    return@withContext YtDlpDownloadResult.Success(it)
                }
                if (downloadId in cancelledIds) return@withContext YtDlpDownloadResult.Cancelled
            }

            val baseError = lastFailure ?: YtDlpError(
                YtDlpErrorKind.UNKNOWN,
                "Download failed [v=${installedVersion.ifBlank { "?" }}, aria2=$hasAria2cBin, qjs=$hasQuickJs, ffmpeg=$ffmpegReady]"
            )
            val extraHints = allHints.filterNot { baseError.detail.contains(it) }.take(4)
            val finalError = if (extraHints.isNotEmpty()) {
                baseError.copy(detail = "${baseError.detail} {${extraHints.joinToString(",")}}")
            } else {
                baseError
            }
            YtDlpDownloadResult.Failure(finalError)
        } finally {
            cancelledIds.remove(downloadId)
        }
    }

    private fun resolveFormat(
        formatSelector: String,
        targetExtension: String,
        extractAudioFormat: String?,
        ffmpegAvailable: Boolean
    ): String {
        if (ffmpegAvailable || !formatSelector.contains('+')) return formatSelector
        if (extractAudioFormat != null || targetExtension.equals("m4a", true) || targetExtension.equals("mp3", true)) {
            return "bestaudio[ext=m4a]/bestaudio/best"
        }
        val heightMatch = Regex("""height[=<]+(\d+)""").find(formatSelector)?.groupValues?.getOrNull(1)
        return if (heightMatch != null) {
            "best[height<=$heightMatch][ext=mp4]/best[height<=$heightMatch]/best[ext=mp4]/best"
        } else {
            "best[ext=mp4]/best"
        }
    }

    private fun resolveResilientFormat(
        formatSelector: String,
        targetExtension: String,
        extractAudioFormat: String?
    ): String {
        if (extractAudioFormat != null || targetExtension.equals("m4a", true) || targetExtension.equals("mp3", true)) {
            return "bestaudio[protocol^=m3u8]/bestaudio[ext=m4a]/bestaudio/best"
        }
        val heightMatch = Regex("""height[=<]+(\d+)""").find(formatSelector)?.groupValues?.getOrNull(1)
        return if (heightMatch != null) {
            "best[protocol^=m3u8][height<=$heightMatch]/best[height<=$heightMatch][ext=mp4]/best[height<=$heightMatch]/best[protocol^=m3u8]/best[ext=mp4]/best"
        } else {
            "best[protocol^=m3u8]/best[ext=mp4]/best"
        }
    }

    fun localizeError(context: Context, error: YtDlpError): String {
        val detail = error.detail.trim()
        return when (error.kind) {
            YtDlpErrorKind.PRIVATE_OR_LOGIN -> context.getString(R.string.ytdlp_error_private_login)
            YtDlpErrorKind.AGE_RESTRICTED -> context.getString(R.string.ytdlp_error_age_restricted)
            YtDlpErrorKind.REGION_BLOCKED -> context.getString(R.string.ytdlp_error_region_blocked)
            YtDlpErrorKind.UNAVAILABLE -> context.getString(R.string.ytdlp_error_unavailable)
            YtDlpErrorKind.PARSE_OR_UNSUPPORTED -> {
                val base = context.getString(R.string.ytdlp_error_parse_or_browser)
                if (detail.isNotEmpty() && !base.contains(detail, ignoreCase = true)) "$base ($detail)" else base
            }
            YtDlpErrorKind.DRM_PROTECTED -> context.getString(R.string.ytdlp_error_drm)
            YtDlpErrorKind.NETWORK -> context.getString(R.string.ytdlp_error_network)
            YtDlpErrorKind.LIVE_UNSUPPORTED -> context.getString(R.string.ytdlp_error_live)
            YtDlpErrorKind.ENGINE_INIT -> {
                val base = context.getString(R.string.ytdlp_error_engine_init)
                if (detail.isNotEmpty()) "$base ($detail)" else base
            }
            YtDlpErrorKind.INVALID_OUTPUT -> {
                val base = context.getString(R.string.ytdlp_error_invalid_output)
                if (detail.isNotEmpty()) "$base ($detail)" else base
            }
            YtDlpErrorKind.UNKNOWN -> context.getString(R.string.ytdlp_error_unknown, detail).trim()
        }
    }

    private fun YoutubeDLRequest.applyJsOptions(
        context: Context,
        useJsRuntime: Boolean,
        useRemoteComponents: Boolean
    ) {
        if (!useJsRuntime) return
        val qjs = File(context.applicationInfo.nativeLibraryDir, "libqjs.so")
        if (qjs.exists()) {
            addOption("--js-runtimes", "quickjs:${qjs.absolutePath}")
            if (useRemoteComponents) {
                addOption("--remote-components", "ejs:github")
            }
        }
    }

    private fun cleanPartialFiles(dir: File) {
        dir.listFiles()?.forEach { file ->
            if (file.isFile && (
                    file.name.endsWith(".part", true) ||
                        file.name.endsWith(".ytdl", true) ||
                        file.name.endsWith(".aria2", true) ||
                        file.name.endsWith(".temp", true)
                    )
            ) {
                safeDelete(file)
            }
        }
    }

    private fun findCompletedOutput(dir: File, safeStem: String, baseName: String, expectedExt: String): File? {
        val safeExact = File(dir, "$safeStem.$expectedExt")
        if (safeExact.isFile && safeExact.length() > 0L) return safeExact
        val exact = File(dir, "$baseName.$expectedExt")
        if (exact.isFile && exact.length() > 0L) return exact
        return dir.listFiles()
            ?.filter { file ->
                file.isFile &&
                    !file.name.endsWith(".part", true) &&
                    !file.name.endsWith(".ytdl", true) &&
                    !file.name.endsWith(".aria2", true) &&
                    !file.name.endsWith(".temp", true) &&
                    file.length() > 0L
            }
            ?.maxByOrNull { it.lastModified() }
    }

    private fun isValidMediaOutput(file: File): Boolean {
        if (!file.isFile || file.length() <= 0L) return false
        return try {
            val header = ByteArray(256)
            val read = file.inputStream().use { it.read(header) }
            if (read <= 0) return false
            val prefix = String(header, 0, read, Charsets.UTF_8).trimStart().lowercase()
            !(prefix.startsWith("<!doctype html") || prefix.startsWith("<html"))
        } catch (_: Exception) {
            false
        }
    }

    private fun safeDelete(file: File?) {
        if (file == null) return
        runCatching { if (file.exists()) file.delete() }
    }
}
