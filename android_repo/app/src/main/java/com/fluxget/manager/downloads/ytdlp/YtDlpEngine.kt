package com.fluxget.manager.downloads.ytdlp

import android.content.Context
import android.util.Log
import com.fluxget.manager.R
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
import java.io.File
import java.net.URI
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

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
 * Thread-safe wrapper over `youtubedl-android:0.18.1` + `ffmpeg:0.18.1`.
 * Handles lazy off-main-thread initialization, optional QuickJS detection,
 * ephemeral Netscape cookie files (deleted in `finally`), metadata fetch,
 * resumable downloads with progress callbacks, cancellation, and updates.
 */
object YtDlpEngine {

    private const val TAG = "YtDlpEngine"
    private const val PROCESS_PREFIX = "fluxget_ytdlp_"

    private const val PREFS_NAME = "fluxget_ytdlp"
    private const val KEY_LAST_AUTO_UPDATE_MS = "last_auto_update_ms"
    private const val AUTO_UPDATE_COOLDOWN_MS = 6L * 60L * 60L * 1000L

    private val initScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val initMutex = Mutex()
    private val updateMutex = Mutex()
    private val cancelledIds = ConcurrentHashMap.newKeySet<Int>()

    @Volatile
    private var initialized = false

    @Volatile
    private var ffmpegReady = false

    @Volatile
    private var lastInitError: String? = null

    private data class AttemptSpec(
        val label: String,
        val format: String,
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
        val diagSuffix: String = "",
        val hints: Set<String> = emptySet()
    )

    fun initAsync(context: Context) {
        val appContext = context.applicationContext
        initScope.launch {
            ensureInitialized(appContext)
        }
    }

    suspend fun ensureInitialized(context: Context): Boolean {
        if (initialized && ffmpegReady) return true
        val appContext = context.applicationContext
        return initMutex.withLock {
            if (!initialized) {
                try {
                    YoutubeDL.getInstance().init(appContext)
                    initialized = true
                    lastInitError = null
                } catch (e: Throwable) {
                    lastInitError = e.message ?: e.javaClass.simpleName
                    Log.e(TAG, "YoutubeDL initialization failed", e)
                    return@withLock false
                }
            }
            if (!ffmpegReady) {
                try {
                    FFmpeg.getInstance().init(appContext)
                    ffmpegReady = true
                } catch (e: Throwable) {
                    ffmpegReady = false
                    Log.w(TAG, "FFmpeg initialization failed; continuing with yt-dlp only", e)
                }
            }
            true
        }
    }

    fun getLastInitError(): String? = lastInitError

    suspend fun getInstalledVersion(context: Context): String? = withContext(Dispatchers.IO) {
        if (!ensureInitialized(context)) return@withContext null
        runCatching {
            YoutubeDL.getInstance().version(context.applicationContext)
        }.getOrNull()?.takeIf { it.isNotBlank() }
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
                    YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE -> YtDlpUpdateResult.UpToDate(version.ifBlank { "latest" })
                    else -> YtDlpUpdateResult.UpToDate(version.ifBlank { "latest" })
                }
            } catch (e: Throwable) {
                Log.e(TAG, "Failed to update yt-dlp", e)
                YtDlpUpdateResult.Failure(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    /**
     * Best-effort automatic yt-dlp update triggered only after YouTube returns HTTP 403 /
     * challenge failures. Tries NIGHTLY first for the newest YouTube fixes, then STABLE.
     * Protected by a cooldown so failing videos never hammer GitHub repeatedly.
     */
    private suspend fun tryAutoUpdateOnYouTubeFailure(appContext: Context): Boolean = updateMutex.withLock {
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val lastMs = prefs.getLong(KEY_LAST_AUTO_UPDATE_MS, 0L)
        val now = System.currentTimeMillis()
        if (lastMs > 0L && now - lastMs < AUTO_UPDATE_COOLDOWN_MS) {
            return@withLock false
        }
        markAutoUpdateAttempted(appContext)
        val channels = listOf(YoutubeDL.UpdateChannel.NIGHTLY, YoutubeDL.UpdateChannel.STABLE)
        for (channel in channels) {
            try {
                val status = YoutubeDL.getInstance().updateYoutubeDL(appContext, channel)
                val newVersion = runCatching { YoutubeDL.getInstance().version(appContext) }.getOrNull().orEmpty()
                Log.i(TAG, "Auto-update yt-dlp ($channel) status=$status version=$newVersion")
                if (status == YoutubeDL.UpdateStatus.DONE) {
                    return@withLock true
                }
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
        cancelProcessById("$PROCESS_PREFIX$downloadId")
    }

    fun cancelProcessById(processId: String) {
        runCatching {
            YoutubeDL.getInstance().destroyProcessById(processId)
        }
    }

    fun newInfoProcessId(): String = "${PROCESS_PREFIX}info_${UUID.randomUUID()}"

    fun clearCancelled(downloadId: Int) {
        cancelledIds.remove(downloadId)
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
        val matched = YtFbUrlMatcher.extract(rawUrl)
            ?: return@withContext YtDlpInfoResult.Failure(
                YtDlpError(YtDlpErrorKind.PARSE_OR_UNSUPPORTED, "Unsupported URL")
            )
        val appContext = context.applicationContext
        if (!ensureInitialized(appContext)) {
            return@withContext YtDlpInfoResult.Failure(
                YtDlpError(YtDlpErrorKind.ENGINE_INIT, lastInitError.orEmpty())
            )
        }

        val cookieFile = if (useBrowserCookies && !cookies.isNullOrBlank()) {
            writeEphemeralCookieFile(appContext, matched.url, cookies)
        } else {
            null
        }
        try {
            val isYouTube = matched.platform == MediaPlatform.YOUTUBE
            val request = YoutubeDLRequest(matched.url).apply {
                addOption("--dump-single-json")
                addOption("--no-playlist")
                addOption("--no-warnings")
                addOption("--skip-download")
                addOption("--socket-timeout", "25")
                addOption("--retries", "2")
                applyCommonOptions(
                    context = appContext,
                    cookieFile = cookieFile,
                    userAgent = userAgent,
                    referer = referer,
                    isYouTube = isYouTube,
                    useJsRuntime = true,
                    useRemoteComponents = true
                )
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
            val classified = YtDlpOutputParser.classifyError(e.message)
            YtDlpInfoResult.Failure(classified)
        } finally {
            safeDelete(cookieFile)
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
        cookies: String? = null,
        userAgent: String = "",
        referer: String = "",
        useBrowserCookies: Boolean = false,
        onProgress: (YtDlpProgress) -> Unit
    ): YtDlpDownloadResult = withContext(Dispatchers.IO) {
        cancelledIds.remove(downloadId)
        val appContext = context.applicationContext
        if (!ensureInitialized(appContext)) {
            return@withContext YtDlpDownloadResult.Failure(
                YtDlpError(YtDlpErrorKind.ENGINE_INIT, lastInitError.orEmpty())
            )
        }

        if (!outputDir.exists() && !outputDir.mkdirs()) {
            return@withContext YtDlpDownloadResult.Failure(
                YtDlpError(YtDlpErrorKind.UNKNOWN, "Unable to create staging directory")
            )
        }

        val matched = YtFbUrlMatcher.extract(sourceUrl)
        val targetUrl = matched?.url ?: sourceUrl
        val isYouTube = matched?.platform == MediaPlatform.YOUTUBE
        val hasQuickJs = File(appContext.applicationInfo.nativeLibraryDir, "libqjs.so").exists()
        val cookieFile = if (useBrowserCookies && !cookies.isNullOrBlank()) {
            writeEphemeralCookieFile(appContext, targetUrl, cookies)
        } else {
            null
        }
        val processId = "$PROCESS_PREFIX$downloadId"
        val safeStem = "media_$downloadId"
        val outputTemplate = File(outputDir, "$safeStem.%(ext)s").absolutePath
        val primaryFormat = resolveDownloadFormat(formatSelector, targetExtension, extractAudioFormat, ffmpegReady)
        val hlsOrProgressiveFormat = resolveResilientFormat(formatSelector, targetExtension, extractAudioFormat)
        val progressiveFormat = resolveDownloadFormat(formatSelector, targetExtension, extractAudioFormat, ffmpegAvailable = false)

        val initialAttempts = mutableListOf(
            AttemptSpec(
                label = "primary",
                format = primaryFormat,
                useFfmpegPostProcess = ffmpegReady
            )
        )
        if (isYouTube) {
            initialAttempts.add(
                AttemptSpec(
                    label = "yt_tv_hls",
                    format = hlsOrProgressiveFormat,
                    useFfmpegPostProcess = false,
                    playerClientArg = "youtube:player_client=tv,web_embedded,web",
                    clearCache = true
                )
            )
            initialAttempts.add(
                AttemptSpec(
                    label = "yt_android_ipv4",
                    format = progressiveFormat,
                    useFfmpegPostProcess = false,
                    playerClientArg = "youtube:player_client=android,ios,mweb",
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

            fun recordLineHint(line: String) {
                val lower = line.lowercase()
                if (!lower.contains("warning:") && !lower.contains("error:")) return
                synchronized(capturedHints) {
                    when {
                        lower.contains("sabr") -> capturedHints.add("sabr")
                        lower.contains("po token") || lower.contains("pot ") -> capturedHints.add("po-token")
                        lower.contains("no supported javascript runtime") || lower.contains("js runtime") -> capturedHints.add("js-runtime")
                        lower.contains("n challenge") || lower.contains("n-challenge") -> capturedHints.add("n-challenge")
                        lower.contains("remote component") || lower.contains("ejs") -> capturedHints.add("ejs")
                        lower.contains("signature") || lower.contains("sig ") -> capturedHints.add("sig")
                        lower.contains("no such option") -> capturedHints.add("bad-flag")
                        lower.contains("403") -> capturedHints.add("403")
                    }
                }
            }

            var attemptErrorText = ""
            var diagTag = ""
            var exitSuccess = false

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
                    if (spec.forceIpv4) {
                        addOption("-4")
                    }
                    if (spec.clearCache) {
                        addOption("--rm-cache-dir")
                    }
                    if (!spec.playerClientArg.isNullOrBlank()) {
                        addOption("--extractor-args", spec.playerClientArg)
                    }
                    addOption("-o", outputTemplate)
                    if (extractAudioFormat != null && spec.useFfmpegPostProcess) {
                        addOption("-x")
                        addOption("--audio-format", extractAudioFormat)
                        addOption("--audio-quality", "0")
                    } else if (targetExtension.equals("mp4", true) && spec.useFfmpegPostProcess && spec.format.contains('+')) {
                        addOption("--merge-output-format", "mp4")
                    }
                    applyCommonOptions(
                        context = appContext,
                        cookieFile = cookieFile,
                        userAgent = userAgent,
                        referer = referer,
                        isYouTube = isYouTube,
                        useJsRuntime = spec.useJsRuntime,
                        useRemoteComponents = spec.useRemoteComponents
                    )
                }

                val response = YoutubeDL.getInstance().execute(request, processId) { progress, etaInSeconds, line ->
                    if (!line.isNullOrBlank()) {
                        recordLineHint(line)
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
                        Log.w(TAG, "Ignoring yt-dlp progress callback error", cbErr)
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
                    exitSuccess = true
                    diagTag = "exit=0-invalid"
                } else {
                    val callbackErr = synchronized(capturedErrorLine) { capturedErrorLine.toString() }
                    attemptErrorText = listOf(callbackErr, response.err, response.out)
                        .filter { !it.isNullOrBlank() }
                        .joinToString("\n")
                    attemptErrorText.lineSequence().forEach { recordLineHint(it) }
                    diagTag = "exit=${response.exitCode}"
                }
            } catch (e: Throwable) {
                if (downloadId in cancelledIds ||
                    e.message?.contains("canceled", ignoreCase = true) == true ||
                    e.message?.contains("destroyed", ignoreCase = true) == true
                ) {
                    return AttemptOutcome(succeeded = false, cancelled = true)
                }
                val callbackErr = synchronized(capturedErrorLine) { capturedErrorLine.toString() }
                attemptErrorText = listOf(callbackErr, e.message)
                    .filter { !it.isNullOrBlank() }
                    .joinToString("\n")
                attemptErrorText.lineSequence().forEach { recordLineHint(it) }
                diagTag = "err=${e.javaClass.simpleName}"
            }

            val classified = if (exitSuccess) {
                YtDlpError(YtDlpErrorKind.INVALID_OUTPUT, attemptErrorText)
            } else {
                YtDlpOutputParser.classifyError(attemptErrorText)
            }
            val hintsSnapshot = synchronized(capturedHints) { LinkedHashSet(capturedHints) }
            val hintStr = hintsSnapshot.take(3).joinToString(",")
            val parts = buildList {
                add("v=${installedVersion.ifBlank { "?" }}")
                add(diagTag)
                add("ffmpeg=$ffmpegReady")
                add("qjs=$hasQuickJs")
                if (didAutoUpdate) add("upd=true")
                if (hintStr.isNotEmpty()) add("hints=$hintStr")
            }
            val fullDiag = parts.joinToString(", ")
            val detailWithDiag = if (classified.detail.isNotBlank()) {
                "${classified.detail} [$fullDiag]"
            } else {
                fullDiag
            }
            Log.w(TAG, "yt-dlp attempt '${spec.label}' failed ($fullDiag, fmt=${spec.format}, ipv4=${spec.forceIpv4}, rc=${spec.useRemoteComponents}): $attemptErrorText")
            return AttemptOutcome(
                succeeded = false,
                cancelled = false,
                error = classified.copy(detail = detailWithDiag),
                rawErrorText = attemptErrorText,
                diagSuffix = fullDiag,
                hints = hintsSnapshot
            )
        }

        try {
            runCatching { onProgress(YtDlpProgress.Preparing) }

            var installedVersion = runCatching { YoutubeDL.getInstance().version(appContext) }.getOrNull().orEmpty()
            var lastFailure: YtDlpError? = null
            var disableJsOnRetry = false
            var disableRemoteComponentsOnRetry = false
            var saw403OrChallenge = false
            var unrecoverableHit = false
            val allHints = LinkedHashSet<String>()

            fun executeBatch(batch: List<AttemptSpec>, didAutoUpdate: Boolean): File? {
                for (i in batch.indices) {
                    var spec = batch[i].copy(
                        useJsRuntime = batch[i].useJsRuntime && !disableJsOnRetry,
                        useRemoteComponents = batch[i].useRemoteComponents && !disableRemoteComponentsOnRetry
                    )
                    if (i > 0 || didAutoUpdate) {
                        cleanPartialFiles(outputDir)
                    }

                    // Allow one immediate same-spec retry if an older yt-dlp rejects a newer flag.
                    var flagRetriesLeft = 1
                    while (true) {
                        val outcome = runAttempt(spec, installedVersion, didAutoUpdate)
                        if (outcome.cancelled) return null
                        if (outcome.succeeded && outcome.outputFile != null) return outcome.outputFile

                        allHints.addAll(outcome.hints)
                        val lowerErr = outcome.rawErrorText.lowercase()
                        val unsupportedRemoteComponents = lowerErr.contains("no such option") && lowerErr.contains("remote-components")
                        val unsupportedJsRuntime = lowerErr.contains("no such option") && (lowerErr.contains("js-runtimes") || lowerErr.contains("js-runtime"))

                        if (flagRetriesLeft > 0 && (unsupportedRemoteComponents || unsupportedJsRuntime)) {
                            flagRetriesLeft--
                            if (unsupportedRemoteComponents) {
                                disableRemoteComponentsOnRetry = true
                                spec = spec.copy(useRemoteComponents = false)
                            }
                            if (unsupportedJsRuntime) {
                                disableJsOnRetry = true
                                spec = spec.copy(useJsRuntime = false)
                            }
                            Log.w(TAG, "Retrying '${spec.label}' without unsupported flag (rc=${spec.useRemoteComponents}, js=${spec.useJsRuntime})")
                            continue
                        }

                        if (lowerErr.contains("quickjs") || lowerErr.contains("libqjs") || lowerErr.contains("js runtime")) {
                            disableJsOnRetry = true
                        }
                        if (lowerErr.contains("403") || lowerErr.contains("forbidden") ||
                            lowerErr.contains("n challenge") || lowerErr.contains("signature") ||
                            lowerErr.contains("unable to download video data")
                        ) {
                            saw403OrChallenge = true
                        }

                        outcome.error?.let { lastFailure = it }
                        val kind = outcome.error?.kind
                        val unrecoverable = when (kind) {
                            YtDlpErrorKind.DRM_PROTECTED,
                            YtDlpErrorKind.AGE_RESTRICTED,
                            YtDlpErrorKind.REGION_BLOCKED,
                            YtDlpErrorKind.UNAVAILABLE,
                            YtDlpErrorKind.LIVE_UNSUPPORTED -> true
                            YtDlpErrorKind.PRIVATE_OR_LOGIN -> !lowerErr.contains("not a bot")
                            else -> false
                        }
                        if (unrecoverable) {
                            unrecoverableHit = true
                        }
                        break
                    }
                    if (unrecoverableHit || downloadId in cancelledIds) break
                }
                return null
            }

            executeBatch(initialAttempts, didAutoUpdate = false)?.let { file ->
                return@withContext YtDlpDownloadResult.Success(file)
            }
            if (downloadId in cancelledIds) {
                return@withContext YtDlpDownloadResult.Cancelled
            }

            // If YouTube rejected all initial attempts with 403 / challenge failure, try one
            // automatic yt-dlp update (NIGHTLY -> STABLE, cooldown-protected) and retry cleanly.
            if (isYouTube && !unrecoverableHit && saw403OrChallenge) {
                val updated = tryAutoUpdateOnYouTubeFailure(appContext)
                if (downloadId in cancelledIds) {
                    return@withContext YtDlpDownloadResult.Cancelled
                }
                if (updated) {
                    installedVersion = runCatching { YoutubeDL.getInstance().version(appContext) }.getOrNull().orEmpty()
                    disableJsOnRetry = false
                    disableRemoteComponentsOnRetry = false
                    runCatching { onProgress(YtDlpProgress.Preparing) }
                    val postUpdateAttempts = listOf(
                        AttemptSpec(
                            label = "post_update_primary",
                            format = primaryFormat,
                            useFfmpegPostProcess = ffmpegReady,
                            clearCache = true
                        ),
                        AttemptSpec(
                            label = "post_update_android_ipv4",
                            format = progressiveFormat,
                            useFfmpegPostProcess = false,
                            playerClientArg = "youtube:player_client=android,tv,web",
                            forceIpv4 = true
                        )
                    )
                    executeBatch(postUpdateAttempts, didAutoUpdate = true)?.let { file ->
                        return@withContext YtDlpDownloadResult.Success(file)
                    }
                    if (downloadId in cancelledIds) {
                        return@withContext YtDlpDownloadResult.Cancelled
                    }
                }
            }

            val baseError = lastFailure ?: YtDlpError(
                YtDlpErrorKind.UNKNOWN,
                "Download failed [v=${installedVersion.ifBlank { "?" }}, ffmpeg=$ffmpegReady, qjs=$hasQuickJs]"
            )
            val missingHints = allHints.filterNot { baseError.detail.contains(it) }.take(4)
            val finalError = if (missingHints.isNotEmpty()) {
                baseError.copy(detail = "${baseError.detail} {${missingHints.joinToString(",")}}")
            } else {
                baseError
            }
            YtDlpDownloadResult.Failure(finalError)
        } finally {
            safeDelete(cookieFile)
            cancelledIds.remove(downloadId)
        }
    }

    private fun resolveDownloadFormat(
        formatSelector: String,
        targetExtension: String,
        extractAudioFormat: String?,
        ffmpegAvailable: Boolean
    ): String {
        if (ffmpegAvailable || !formatSelector.contains('+')) {
            return formatSelector
        }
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

    private fun YoutubeDLRequest.applyCommonOptions(
        context: Context,
        cookieFile: File?,
        userAgent: String,
        referer: String,
        isYouTube: Boolean,
        useJsRuntime: Boolean,
        useRemoteComponents: Boolean
    ) {
        if (useJsRuntime) {
            val qjs = File(context.applicationInfo.nativeLibraryDir, "libqjs.so")
            if (qjs.exists()) {
                addOption("--js-runtimes", "quickjs:${qjs.absolutePath}")
                // Allow yt-dlp to fetch the EJS challenge-solver scripts required with QuickJS.
                if (isYouTube && useRemoteComponents) {
                    addOption("--remote-components", "ejs:github")
                }
            }
        }
        if (cookieFile != null && cookieFile.exists()) {
            addOption("--cookies", cookieFile.absolutePath)
        }
        // Do not override YouTube User-Agent/Referer with WebView ("wv") headers:
        // mismatched client headers cause HTTP 403 on YouTube media streams.
        if (!isYouTube) {
            if (userAgent.isNotBlank()) {
                addOption("--user-agent", userAgent)
            }
            if (referer.isNotBlank()) {
                addOption("--referer", referer)
            }
        }
    }

    private fun cleanPartialFiles(dir: File) {
        dir.listFiles()?.forEach { file ->
            if (file.isFile && (
                    file.name.endsWith(".part", true) ||
                        file.name.endsWith(".ytdl", true) ||
                        file.name.endsWith(".temp", true)
                    )
            ) {
                safeDelete(file)
            }
        }
    }

    private fun writeEphemeralCookieFile(context: Context, url: String, rawCookies: String): File? {
        if (rawCookies.isBlank()) return null
        val host = runCatching { URI(url).host?.lowercase() }.getOrNull() ?: return null
        val domain = when {
            host.endsWith("youtube.com") || host.endsWith("youtu.be") -> ".youtube.com"
            host.endsWith("facebook.com") || host.endsWith("fb.watch") || host.endsWith("fb.com") -> ".facebook.com"
            host.endsWith("tiktok.com") -> ".tiktok.com"
            else -> ".$host"
        }
        val lines = buildList {
            add("# Netscape HTTP Cookie File")
            for (pair in rawCookies.split(';')) {
                val trimmed = pair.trim()
                val eq = trimmed.indexOf('=')
                if (eq <= 0) continue
                val name = trimmed.substring(0, eq).trim()
                val value = trimmed.substring(eq + 1).trim()
                if (name.isEmpty()) continue
                add("$domain\tTRUE\t/\tTRUE\t0\t$name\t$value")
            }
        }
        if (lines.size <= 1) return null
        return runCatching {
            val file = File.createTempFile("ytdlp_ck_", ".txt", context.cacheDir)
            file.writeText(lines.joinToString("\n") + "\n")
            file
        }.getOrNull()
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
