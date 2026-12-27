package com.fluxget.manager.downloads.ytdlp

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStreamReader

/**
 * Lightweight runner for the bundled `youtubedl-android` `libffmpeg.so` binary so direct
 * HTTP/1.1 YouTube video + audio downloads can be merged/converted without spawning Python.
 *
 * Parses FFmpeg's `time=HH:MM:SS.xx` output in real time to report 0–99% mux/convert progress.
 */
internal object YtDlpFfmpegRunner {

    private const val TAG = "YtDlpFfmpegRunner"
    private val TIME_REGEX = Regex("""time=(\d{2}):(\d{2}):(\d{2}(?:\.\d+)?)""")

    fun isAvailable(context: Context): Boolean = ffmpegBinary(context).isFile

    private fun ffmpegBinary(context: Context): File =
        File(context.applicationInfo.nativeLibraryDir, "libffmpeg.so")

    private fun buildLdLibraryPath(context: Context): String {
        val candidates = listOf(
            File(context.noBackupFilesDir, "youtubedl-android/packages/ffmpeg/usr/lib"),
            File(context.noBackupFilesDir, "youtubedl-android/packages/python/usr/lib"),
            File(context.noBackupFilesDir, "youtubedl-android/packages/aria2c/usr/lib"),
            File(context.filesDir, "youtubedl-android/packages/ffmpeg/usr/lib")
        )
        val dirs = candidates.filter { it.isDirectory }.map { it.absolutePath }.toMutableList()
        val existing = System.getenv("LD_LIBRARY_PATH")
        if (!existing.isNullOrBlank()) dirs.add(existing)
        return dirs.joinToString(":")
    }

    suspend fun mergeVideoAndAudio(
        context: Context,
        videoFile: File,
        audioFile: File,
        outputFile: File,
        durationSeconds: Long?,
        isCancelled: () -> Boolean,
        registerCancelHook: (() -> Unit) -> Unit,
        unregisterCancelHook: () -> Unit,
        onProgress: (percent: Int) -> Unit
    ): Boolean {
        val args = buildList {
            add("-y")
            add("-hide_banner")
            add("-i")
            add(videoFile.absolutePath)
            add("-i")
            add(audioFile.absolutePath)
            add("-c")
            add("copy")
            add("-map")
            add("0:v:0")
            add("-map")
            add("1:a:0")
            if (outputFile.extension.equals("mp4", ignoreCase = true)) {
                add("-movflags")
                add("+faststart")
            }
            add(outputFile.absolutePath)
        }
        return runCommand(
            context = context,
            args = args,
            outputFile = outputFile,
            durationSeconds = durationSeconds,
            isCancelled = isCancelled,
            registerCancelHook = registerCancelHook,
            unregisterCancelHook = unregisterCancelHook,
            onProgress = onProgress
        )
    }

    suspend fun extractAudio(
        context: Context,
        inputFile: File,
        outputFile: File,
        targetAudioFormat: String,
        durationSeconds: Long?,
        isCancelled: () -> Boolean,
        registerCancelHook: (() -> Unit) -> Unit,
        unregisterCancelHook: () -> Unit,
        onProgress: (percent: Int) -> Unit
    ): Boolean {
        val fmt = targetAudioFormat.lowercase()
        val alreadyCompatible = fmt == "m4a" && inputFile.extension.equals("m4a", ignoreCase = true)
        val args = buildList {
            add("-y")
            add("-hide_banner")
            add("-i")
            add(inputFile.absolutePath)
            add("-vn")
            when {
                alreadyCompatible -> {
                    add("-c:a")
                    add("copy")
                }
                fmt == "mp3" -> {
                    add("-c:a")
                    add("libmp3lame")
                    add("-q:a")
                    add("0")
                }
                fmt == "m4a" || fmt == "aac" -> {
                    add("-c:a")
                    add("aac")
                    add("-b:a")
                    add("192k")
                }
                else -> {
                    add("-c:a")
                    add("copy")
                }
            }
            add(outputFile.absolutePath)
        }
        return runCommand(
            context = context,
            args = args,
            outputFile = outputFile,
            durationSeconds = durationSeconds,
            isCancelled = isCancelled,
            registerCancelHook = registerCancelHook,
            unregisterCancelHook = unregisterCancelHook,
            onProgress = onProgress
        )
    }

    private suspend fun runCommand(
        context: Context,
        args: List<String>,
        outputFile: File,
        durationSeconds: Long?,
        isCancelled: () -> Boolean,
        registerCancelHook: (() -> Unit) -> Unit,
        unregisterCancelHook: () -> Unit,
        onProgress: (percent: Int) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        val bin = ffmpegBinary(context)
        if (!bin.isFile) return@withContext false
        if (isCancelled()) return@withContext false
        if (outputFile.exists()) runCatching { outputFile.delete() }

        val command = ArrayList<String>(args.size + 1)
        command.add(bin.absolutePath)
        command.addAll(args)

        var process: Process? = null
        val lastTail = StringBuilder()
        var lastPct = -1

        try {
            val pb = ProcessBuilder(command).apply {
                redirectErrorStream(true)
                environment().apply {
                    val ldPath = buildLdLibraryPath(context)
                    if (ldPath.isNotBlank()) put("LD_LIBRARY_PATH", ldPath)
                    put("TMPDIR", context.cacheDir.absolutePath)
                }
            }
            process = pb.start()
            val started = process
            registerCancelHook { runCatching { started.destroy() } }

            InputStreamReader(started.inputStream, Charsets.UTF_8).use { reader ->
                val chunk = StringBuilder()
                val buf = CharArray(256)
                while (!isCancelled()) {
                    val n = reader.read(buf)
                    if (n <= 0) break
                    for (i in 0 until n) {
                        val c = buf[i]
                        if (c == '\r' || c == '\n') {
                            if (chunk.isNotEmpty()) {
                                val line = chunk.toString()
                                chunk.setLength(0)
                                recordTail(lastTail, line)
                                if (durationSeconds != null && durationSeconds > 0L) {
                                    parseTimeSeconds(line)?.let { sec ->
                                        val pct = ((sec * 100.0) / durationSeconds.toDouble()).toInt().coerceIn(0, 99)
                                        if (pct > lastPct) {
                                            lastPct = pct
                                            onProgress(pct)
                                        }
                                    }
                                }
                            }
                        } else {
                            chunk.append(c)
                        }
                    }
                }
            }

            if (isCancelled()) {
                runCatching { started.destroy() }
                runCatching { outputFile.delete() }
                return@withContext false
            }

            val exitCode = started.waitFor()
            val ok = exitCode == 0 && outputFile.isFile && outputFile.length() > 0L
            if (!ok) {
                Log.w(TAG, "FFmpeg failed (exit=$exitCode): $lastTail")
                runCatching { outputFile.delete() }
            }
            ok
        } catch (t: Throwable) {
            Log.w(TAG, "FFmpeg execution failed: ${t.javaClass.simpleName}: ${t.message}")
            runCatching { process?.destroy() }
            runCatching { outputFile.delete() }
            false
        } finally {
            unregisterCancelHook()
        }
    }

    private fun recordTail(tail: StringBuilder, line: String) {
        if (tail.length > 1000) tail.delete(0, 500)
        tail.append(line).append('\n')
    }

    private fun parseTimeSeconds(line: String): Double? {
        val m = TIME_REGEX.find(line) ?: return null
        val h = m.groupValues[1].toLongOrNull() ?: return null
        val min = m.groupValues[2].toLongOrNull() ?: return null
        val s = m.groupValues[3].toDoubleOrNull() ?: return null
        return h * 3600.0 + min * 60.0 + s
    }
}
