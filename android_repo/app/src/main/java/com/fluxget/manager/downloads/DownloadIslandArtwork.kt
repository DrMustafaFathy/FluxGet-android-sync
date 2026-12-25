package com.fluxget.manager.downloads

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Icon
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import com.fluxget.manager.R

internal object DownloadIslandArtwork {

    private const val BAR_WIDTH_PX = 640
    private const val BAR_HEIGHT_PX = 42
    private const val COMPACT_BAR_WIDTH_PX = 480
    private const val COMPACT_BAR_HEIGHT_PX = 24
    private const val BADGE_SIZE_PX = 96
    private const val TRACKER_SIZE_PX = 40

    @Volatile private var cachedWhiteBadge: Bitmap? = null
    @Volatile private var cachedTrackerIcon: Icon? = null
    @Volatile private var cachedPausedTrackerIcon: Icon? = null

    fun whiteBadgeBitmap(context: Context): Bitmap {
        cachedWhiteBadge?.let { if (!it.isRecycled) return it }
        val bitmap = Bitmap.createBitmap(BADGE_SIZE_PX, BADGE_SIZE_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val drawable = ContextCompat.getDrawable(context, R.drawable.ic_notification_badge_white)
        drawable?.setBounds(0, 0, BADGE_SIZE_PX, BADGE_SIZE_PX)
        drawable?.draw(canvas)
        cachedWhiteBadge = bitmap
        return bitmap
    }

    fun spotifyTrackerIcon(paused: Boolean): Icon {
        if (paused) {
            cachedPausedTrackerIcon?.let { return it }
            return buildTrackerOrbIcon(paused = true).also { cachedPausedTrackerIcon = it }
        }
        cachedTrackerIcon?.let { return it }
        return buildTrackerOrbIcon(paused = false).also { cachedTrackerIcon = it }
    }

    private fun buildTrackerOrbIcon(paused: Boolean): Icon {
        val size = TRACKER_SIZE_PX
        val center = size / 2f
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val glowRadius = size * 0.48f
        val haloAlpha = if (paused) 0x70 else 0xD8
        val midAlpha = if (paused) 0x30 else 0x62
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                center, center, glowRadius,
                intArrayOf(
                    Color.argb(haloAlpha, 255, 255, 255),
                    Color.argb(midAlpha, 255, 255, 255),
                    Color.argb(0, 255, 255, 255)
                ),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(center, center, glowRadius, glowPaint)
        val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (paused) Color.argb(0xDE, 232, 238, 246) else Color.WHITE
        }
        canvas.drawCircle(center, center, if (paused) size * 0.16f else size * 0.19f, corePaint)
        return Icon.createWithBitmap(bitmap)
    }

    fun renderSpotifyProgressBar(
        progress: Int,
        indeterminate: Boolean,
        paused: Boolean,
        completed: Boolean = false,
        compact: Boolean = false,
        phase: Float = 0.5f
    ): Bitmap {
        val w = if (compact) COMPACT_BAR_WIDTH_PX else BAR_WIDTH_PX
        val h = if (compact) COMPACT_BAR_HEIGHT_PX else BAR_HEIGHT_PX
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val cy = h / 2f
        val trackHeight = if (compact) 5.5f else 7.5f
        val trackRadius = trackHeight / 2f
        val padX = if (compact) 10f else 18f
        val usableW = (w - padX * 2f).coerceAtLeast(1f)
        val trackRect = RectF(padX, cy - trackHeight / 2f, padX + usableW, cy + trackHeight / 2f)

        // 1. Translucent dark glass track (Spotify right-hand bar)
        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(0x44, 0xFF, 0xFF, 0xFF)
        }
        canvas.drawRoundRect(trackRect, trackRadius, trackRadius, trackPaint)

        val clampedFraction = when {
            completed -> 1f
            indeterminate -> phase.coerceIn(0f, 1f)
            else -> (progress.coerceIn(0, 100) / 100f)
        }

        if (indeterminate && !completed) {
            // Smooth luminous moving pulse for CONNECTING / unknown total
            val segW = usableW * 0.28f
            val travel = (usableW - segW).coerceAtLeast(1f)
            val startX = padX + travel * clampedFraction
            val endX = startX + segW
            val glowColor = if (paused) Color.argb(0x90, 226, 232, 240) else Color.WHITE
            val segPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    startX, cy, endX, cy,
                    intArrayOf(
                        Color.argb(0, 255, 255, 255),
                        glowColor,
                        Color.argb(0, 255, 255, 255)
                    ),
                    floatArrayOf(0f, 0.5f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRoundRect(
                RectF(startX, cy - trackHeight / 2f, endX, cy + trackHeight / 2f),
                trackRadius,
                trackRadius,
                segPaint
            )
            drawTipGlow(canvas, (startX + endX) / 2f, cy, compact = compact, muted = paused, completed = false)
            return bitmap
        }

        val tipX = (padX + usableW * clampedFraction).coerceIn(padX, padX + usableW)

        // 2. Solid white filled progress bar with subtle luminosity toward the tip
        if (tipX > padX) {
            val fillRect = RectF(padX, cy - trackHeight / 2f, tipX, cy + trackHeight / 2f)
            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = when {
                    completed -> Color.WHITE
                    paused -> Color.argb(0xC2, 0xE2, 0xE8, 0xF0)
                    else -> Color.argb(0xEB, 0xFF, 0xFF, 0xFF)
                }
            }
            canvas.drawRoundRect(fillRect, trackRadius, trackRadius, fillPaint)

            // Signature Spotify bright feathered beam right behind the tip
            if (!paused && tipX - padX > 24f) {
                val beamStart = (tipX - (if (compact) 70f else 120f)).coerceAtLeast(padX)
                val beamPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        beamStart, cy, tipX, cy,
                        intArrayOf(
                            Color.argb(0, 255, 255, 255),
                            Color.argb(0xA8, 255, 255, 255),
                            Color.WHITE
                        ),
                        floatArrayOf(0f, 0.65f, 1f),
                        Shader.TileMode.CLAMP
                    )
                }
                val beamH = trackHeight * 1.45f
                canvas.drawRoundRect(
                    RectF(beamStart, cy - beamH / 2f, tipX, cy + beamH / 2f),
                    beamH / 2f,
                    beamH / 2f,
                    beamPaint
                )
            }
        }

        // 3. Soft glowing feathered orb flare at the leading tip
        drawTipGlow(canvas, tipX, cy, compact = compact, muted = paused, completed = completed)
        return bitmap
    }

    private fun drawTipGlow(
        canvas: Canvas,
        tipX: Float,
        cy: Float,
        compact: Boolean,
        muted: Boolean,
        completed: Boolean
    ) {
        val outerRadius = if (compact) 11f else 20f
        val innerAlpha = when {
            muted -> 0x7A
            completed -> 0xB8
            else -> 0xF2
        }
        val midAlpha = when {
            muted -> 0x26
            completed -> 0x4C
            else -> 0x70
        }
        val auraPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                tipX, cy, outerRadius,
                intArrayOf(
                    Color.argb(innerAlpha, 255, 255, 255),
                    Color.argb(midAlpha, 255, 255, 255),
                    Color.argb(0, 255, 255, 255)
                ),
                floatArrayOf(0f, 0.42f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(tipX, cy, outerRadius, auraPaint)

        // Subtle horizontal flare streak like Spotify's progress head
        if (!muted && !compact) {
            val streakW = 36f
            val streakH = 10f
            val streakPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    tipX, cy, streakW,
                    intArrayOf(
                        Color.argb(0x90, 255, 255, 255),
                        Color.argb(0, 255, 255, 255)
                    ),
                    floatArrayOf(0f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawOval(
                RectF(tipX - streakW, cy - streakH / 2f, tipX + streakW * 0.6f, cy + streakH / 2f),
                streakPaint
            )
        }

        val dotRadius = if (compact) 3.8f else 5.8f
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (muted) Color.argb(0xE0, 0xE2, 0xE8, 0xF0) else Color.WHITE
        }
        canvas.drawCircle(tipX, cy, dotRadius, dotPaint)
    }

    @DrawableRes
    fun fileIconRes(filename: String): Int = when (downloadFileKind(filename)) {
        DownloadFileKind.VIDEO -> R.drawable.ic_island_file_video
        DownloadFileKind.AUDIO -> R.drawable.ic_island_file_audio
        DownloadFileKind.IMAGE -> R.drawable.ic_island_file_image
        DownloadFileKind.DOCUMENT -> R.drawable.ic_island_file_doc
        DownloadFileKind.ARCHIVE -> R.drawable.ic_island_file_archive
        DownloadFileKind.APP -> R.drawable.ic_island_file_app
        DownloadFileKind.OTHER -> R.drawable.ic_island_file_other
    }

    @DrawableRes
    fun statusBadgeRes(status: DownloadStatus): Int = when {
        status in DownloadStatus.ACTIVELY_WORKING -> R.drawable.ic_island_status_active
        status == DownloadStatus.COMPLETE -> R.drawable.ic_island_status_done
        status == DownloadStatus.FAILED -> R.drawable.ic_island_status_error
        else -> R.drawable.ic_island_status_paused
    }
}
