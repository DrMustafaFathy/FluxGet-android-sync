package com.fluxget.manager.downloads.ytdlp

import kotlin.math.roundToLong

/**
 * Pure-Kotlin parser rebuilt from scratch for both native `yt-dlp` and `aria2c` progress output,
 * stream boundary markers (`Destination:`), post-processing phases, and error classification.
 */
object YtDlpOutputParser {

    private val DESTINATION_REGEX = Regex("""\[download]\s+Destination:\s+(.+)""", RegexOption.IGNORE_CASE)
    private val ALREADY_DOWNLOADED_REGEX = Regex("""\[download]\s+(.+?)\s+has already been downloaded""", RegexOption.IGNORE_CASE)

    // Matches native yt-dlp progress lines including "~", "Unknown B/s", and optional ETA.
    private val YTDLP_PROGRESS_REGEX = Regex(
        """\[download]\s+(\d+(?:\.\d+)?)%\s+of\s+~?\s*(\d+(?:\.\d+)?)\s*([KMGTP]?i?B)(?:\s+at\s+(?:(\d+(?:\.\d+)?)\s*([KMGTP]?i?B)/s|Unknown(?:\s+B/s)?))?(?:\s+ETA\s+(\d+:\d{2}(?::\d{2})?|Unknown))?""",
        RegexOption.IGNORE_CASE
    )

    // Matches yt-dlp percentage-only lines (e.g. when total size is momentarily unknown).
    private val YTDLP_PERCENT_ONLY_REGEX = Regex(
        """\[download]\s+(\d+(?:\.\d+)?)%""",
        RegexOption.IGNORE_CASE
    )

    // Matches aria2c progress lines: [#2089b0 400.0KiB/33.2MiB(1%) CN:8 DL:1.8MiB ETA:4m51s]
    private val ARIA2_PROGRESS_REGEX = Regex(
        """\[#[0-9a-fA-F]+\s+(\d+(?:\.\d+)?)\s*([KMGTP]?i?B)\s*/\s*(\d+(?:\.\d+)?)\s*([KMGTP]?i?B)\s*\((\d+(?:\.\d+)?)%\)(?:.*?DL:\s*(\d+(?:\.\d+)?)\s*([KMGTP]?i?B))?(?:.*?ETA:\s*([0-9dhms]+))?""",
        RegexOption.IGNORE_CASE
    )

    fun parseLine(line: String?): YtDlpProgress? {
        if (line.isNullOrBlank()) return null
        val trimmed = line.trim()

        if (trimmed.startsWith("[Merger]", true) ||
            trimmed.contains("Merging formats into", true) ||
            trimmed.startsWith("[Fixup", true)
        ) {
            return YtDlpProgress.Merging(trimmed)
        }

        if (trimmed.startsWith("[ExtractAudio]", true) || trimmed.contains("Extracting audio", true)) {
            return YtDlpProgress.ExtractingAudio(trimmed)
        }

        DESTINATION_REGEX.find(trimmed)?.let { m ->
            val path = m.groupValues[1].trim()
            if (path.isNotEmpty()) return YtDlpProgress.StreamStarted(path)
        }

        ALREADY_DOWNLOADED_REGEX.find(trimmed)?.let { m ->
            val path = m.groupValues[1].trim()
            if (path.isNotEmpty()) return YtDlpProgress.StreamAlreadyDownloaded(path)
        }

        ARIA2_PROGRESS_REGEX.find(trimmed)?.let { m ->
            val downloaded = parseBytes(m.groupValues[1], m.groupValues[2])
            val total = parseBytes(m.groupValues[3], m.groupValues[4])
            val pct = m.groupValues[5].toFloatOrNull()?.coerceIn(0f, 100f) ?: 0f
            val speed = if (m.groupValues[6].isNotEmpty() && m.groupValues[7].isNotEmpty()) {
                parseBytes(m.groupValues[6], m.groupValues[7])
            } else null
            val eta = parseAria2EtaSeconds(m.groupValues[8])
            return YtDlpProgress.Downloading(
                percent = pct,
                downloadedBytes = downloaded,
                totalBytes = total,
                speedBytesPerSec = speed,
                etaSeconds = eta
            )
        }

        YTDLP_PROGRESS_REGEX.find(trimmed)?.let { m ->
            val pct = m.groupValues[1].toFloatOrNull()?.coerceIn(0f, 100f) ?: return null
            val total = parseBytes(m.groupValues[2], m.groupValues[3])
            val downloaded = total?.let { ((it * pct) / 100.0).roundToLong() }
            val speed = if (m.groupValues[4].isNotEmpty() && m.groupValues[5].isNotEmpty()) {
                parseBytes(m.groupValues[4], m.groupValues[5])
            } else null
            val eta = parseColonEtaSeconds(m.groupValues[6])
            return YtDlpProgress.Downloading(
                percent = pct,
                downloadedBytes = downloaded,
                totalBytes = total,
                speedBytesPerSec = speed,
                etaSeconds = eta
            )
        }

        YTDLP_PERCENT_ONLY_REGEX.find(trimmed)?.let { m ->
            val pct = m.groupValues[1].toFloatOrNull()?.coerceIn(0f, 100f) ?: return null
            return YtDlpProgress.Downloading(
                percent = pct,
                downloadedBytes = null,
                totalBytes = null,
                speedBytesPerSec = null,
                etaSeconds = null
            )
        }

        return null
    }

    fun classifyError(rawStderr: String?): YtDlpError {
        val text = rawStderr.orEmpty().trim()
        val lower = text.lowercase()
        val concise = extractErrorLine(text)

        val kind = when {
            lower.contains("drm") || lower.contains("widevine") || lower.contains("encrypted") ->
                YtDlpErrorKind.DRM_PROTECTED
            lower.contains("sign in to confirm your age") || lower.contains("age-restricted") ||
                lower.contains("age restricted") ->
                YtDlpErrorKind.AGE_RESTRICTED
            lower.contains("private video") || lower.contains("this video is private") ||
                lower.contains("login required") || lower.contains("log in") ||
                lower.contains("sign in") || lower.contains("members-only") ||
                lower.contains("cookies-from-browser") || lower.contains("must be logged in") ->
                YtDlpErrorKind.PRIVATE_OR_LOGIN
            lower.contains("available in your country") || lower.contains("geo") ||
                lower.contains("blocked it in your country") ->
                YtDlpErrorKind.REGION_BLOCKED
            lower.contains("this live event") || lower.contains("is live") ||
                lower.contains("live stream") ->
                YtDlpErrorKind.LIVE_UNSUPPORTED
            lower.contains("cannot parse data") || lower.contains("no video formats found") ||
                lower.contains("unsupported url") || lower.contains("unable to extract") ||
                lower.contains("http error 403") ->
                YtDlpErrorKind.PARSE_OR_UNSUPPORTED
            lower.contains("video unavailable") || lower.contains("has been removed") ||
                lower.contains("does not exist") || lower.contains("http error 404") ||
                lower.contains("not found") || lower.contains("no longer available") ->
                YtDlpErrorKind.UNAVAILABLE
            lower.contains("unable to download webpage") || lower.contains("timed out") ||
                lower.contains("timeout") || lower.contains("connection reset") ||
                lower.contains("temporary failure in name resolution") ||
                lower.contains("network is unreachable") || lower.contains("no address associated") ||
                lower.contains("http error 5") || lower.contains("http error 429") ->
                YtDlpErrorKind.NETWORK
            else -> YtDlpErrorKind.UNKNOWN
        }
        return YtDlpError(kind, concise)
    }

    fun parseBytes(numberStr: String, unitStr: String): Long? {
        val value = numberStr.toDoubleOrNull() ?: return null
        val multiplier = when (unitStr.uppercase()) {
            "B" -> 1.0
            "KIB" -> 1024.0
            "MIB" -> 1024.0 * 1024.0
            "GIB" -> 1024.0 * 1024.0 * 1024.0
            "TIB" -> 1024.0 * 1024.0 * 1024.0 * 1024.0
            "KB" -> 1000.0
            "MB" -> 1000.0 * 1000.0
            "GB" -> 1000.0 * 1000.0 * 1000.0
            "TB" -> 1000.0 * 1000.0 * 1000.0 * 1000.0
            else -> return null
        }
        return (value * multiplier).roundToLong().takeIf { it >= 0L }
    }

    private fun parseColonEtaSeconds(raw: String): Long? {
        if (raw.isBlank() || raw.equals("unknown", true)) return null
        val parts = raw.split(':').mapNotNull { it.toLongOrNull() }
        return when (parts.size) {
            2 -> parts[0] * 60L + parts[1]
            3 -> parts[0] * 3600L + parts[1] * 60L + parts[2]
            else -> null
        }
    }

    private fun parseAria2EtaSeconds(raw: String): Long? {
        if (raw.isBlank()) return null
        var total = 0L
        var matched = false
        for (m in Regex("""(\d+)([dhms])""", RegexOption.IGNORE_CASE).findAll(raw)) {
            val v = m.groupValues[1].toLongOrNull() ?: continue
            matched = true
            total += when (m.groupValues[2].lowercase()) {
                "d" -> v * 86400L
                "h" -> v * 3600L
                "m" -> v * 60L
                "s" -> v
                else -> 0L
            }
        }
        return if (matched) total else null
    }

    private fun extractErrorLine(text: String): String {
        if (text.isBlank()) return ""
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val errorLine = lines.lastOrNull { it.startsWith("ERROR:", ignoreCase = true) }
            ?: lines.lastOrNull { it.contains("ERROR:", ignoreCase = true) }
            ?: lines.lastOrNull()
            ?: ""
        val stripped = errorLine.indexOf("ERROR:", ignoreCase = true)
            .takeIf { it >= 0 }
            ?.let { errorLine.substring(it + 6) }
            ?: errorLine
        return stripped.trim().take(240)
    }
}