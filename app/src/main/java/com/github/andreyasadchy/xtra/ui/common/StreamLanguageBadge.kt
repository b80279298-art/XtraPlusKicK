package com.github.andreyasadchy.xtra.ui.common

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.LruCache
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Lightweight mini-flag specification and cached bitmap [Drawable] for optional stream language badges.
 * Renders crisp, authentic mini-flags (Union Jack, Nordic crosses, Portugal split+emblem, Czech chevron,
 * Greek canton+stripes, Turkish crescent, Korean Taegeuk, stars, and tricolors) and caches each rendered
 * tiny bitmap once per `(code, width, height)` for zero per-scroll allocation on TV and Mobile.
 */
object StreamLanguageBadge {

    sealed interface FlagSpec {
        data class Vertical(val colors: IntArray) : FlagSpec
        data class Horizontal(val colors: IntArray, val weights: FloatArray? = null) : FlagSpec
        data class Dot(val bgColor: Int, val dotColor: Int) : FlagSpec
        data object UnionJack : FlagSpec
        data class NordicCross(
            val bgColor: Int,
            val crossColor: Int,
            val innerCrossColor: Int? = null,
        ) : FlagSpec
        data class SplitEmblem(
            val leftColor: Int,
            val rightColor: Int,
            val leftRatio: Float,
            val emblemColor: Int,
        ) : FlagSpec
        data class Chevron(
            val colors: IntArray,
            val triangleColor: Int,
        ) : FlagSpec
        data class CantonCrossStripes(
            val primaryColor: Int,
            val secondaryColor: Int,
            val stripeCount: Int,
        ) : FlagSpec
        data class Crescent(
            val bgColor: Int,
            val fgColor: Int,
        ) : FlagSpec
        data object Korea : FlagSpec
        data class Star(
            val bgColor: Int,
            val starColor: Int,
            val cantonOnly: Boolean = false,
        ) : FlagSpec
        data class HorizontalEmblem(
            val colors: IntArray,
            val emblemBgColor: Int,
            val emblemFgColor: Int,
        ) : FlagSpec
    }

    private val bitmapCache = LruCache<String, Bitmap>(64)

    fun flagSpec(code: String): FlagSpec? = when (code.uppercase()) {
        "FR" -> FlagSpec.Vertical(intArrayOf(0xFF0055A4.toInt(), 0xFFFFFFFF.toInt(), 0xFFEF4135.toInt()))
        "EN" -> FlagSpec.UnionJack
        "DE" -> FlagSpec.Horizontal(intArrayOf(0xFF111111.toInt(), 0xFFDD0000.toInt(), 0xFFFFCE00.toInt()))
        "ES" -> FlagSpec.Horizontal(
            colors = intArrayOf(0xFFAA151B.toInt(), 0xFFF1BF00.toInt(), 0xFFAA151B.toInt()),
            weights = floatArrayOf(1f, 2f, 1f),
        )
        "IT" -> FlagSpec.Vertical(intArrayOf(0xFF009246.toInt(), 0xFFFFFFFF.toInt(), 0xFFCE2B37.toInt()))
        "PT" -> FlagSpec.SplitEmblem(
            leftColor = 0xFF006600.toInt(),
            rightColor = 0xFFFF0000.toInt(),
            leftRatio = 0.40f,
            emblemColor = 0xFFFFCC00.toInt(),
        )
        "RU" -> FlagSpec.Horizontal(intArrayOf(0xFFFFFFFF.toInt(), 0xFF0039A6.toInt(), 0xFFD52B1E.toInt()))
        "UK" -> FlagSpec.Horizontal(intArrayOf(0xFF0057B7.toInt(), 0xFFFFD700.toInt()))
        "PL" -> FlagSpec.Horizontal(intArrayOf(0xFFFFFFFF.toInt(), 0xFFDC143C.toInt()))
        "NL" -> FlagSpec.Horizontal(intArrayOf(0xFFAE1C28.toInt(), 0xFFFFFFFF.toInt(), 0xFF21468B.toInt()))
        "TR" -> FlagSpec.Crescent(bgColor = 0xFFE30A17.toInt(), fgColor = 0xFFFFFFFF.toInt())
        "JA" -> FlagSpec.Dot(bgColor = 0xFFFFFFFF.toInt(), dotColor = 0xFFBC002D.toInt())
        "KO" -> FlagSpec.Korea
        "ZH" -> FlagSpec.Star(bgColor = 0xFFDE2910.toInt(), starColor = 0xFFFFDE00.toInt(), cantonOnly = true)
        "AR" -> FlagSpec.Chevron(
            colors = intArrayOf(0xFF111111.toInt(), 0xFFFFFFFF.toInt(), 0xFF007A3D.toInt()),
            triangleColor = 0xFFCE1126.toInt(),
        )
        "SV" -> FlagSpec.NordicCross(bgColor = 0xFF006AA7.toInt(), crossColor = 0xFFFECC00.toInt())
        "NO" -> FlagSpec.NordicCross(
            bgColor = 0xFFBA0C2F.toInt(),
            crossColor = 0xFFFFFFFF.toInt(),
            innerCrossColor = 0xFF00205B.toInt(),
        )
        "FI" -> FlagSpec.NordicCross(bgColor = 0xFFFFFFFF.toInt(), crossColor = 0xFF003580.toInt())
        "DA" -> FlagSpec.NordicCross(bgColor = 0xFFC8102E.toInt(), crossColor = 0xFFFFFFFF.toInt())
        "CS" -> FlagSpec.Chevron(
            colors = intArrayOf(0xFFFFFFFF.toInt(), 0xFFD7141A.toInt()),
            triangleColor = 0xFF11457E.toInt(),
        )
        "HU" -> FlagSpec.Horizontal(intArrayOf(0xFFCE2939.toInt(), 0xFFFFFFFF.toInt(), 0xFF477050.toInt()))
        "RO" -> FlagSpec.Vertical(intArrayOf(0xFF002B7F.toInt(), 0xFFFCD116.toInt(), 0xFFCE1126.toInt()))
        "EL" -> FlagSpec.CantonCrossStripes(
            primaryColor = 0xFF0D5EAF.toInt(),
            secondaryColor = 0xFFFFFFFF.toInt(),
            stripeCount = 7,
        )
        "TH" -> FlagSpec.Horizontal(
            colors = intArrayOf(
                0xFFA51931.toInt(),
                0xFFFFFFFF.toInt(),
                0xFF2D2A4A.toInt(),
                0xFFFFFFFF.toInt(),
                0xFFA51931.toInt(),
            ),
            weights = floatArrayOf(1f, 1f, 2f, 1f, 1f),
        )
        "VI" -> FlagSpec.Star(bgColor = 0xFFDA251D.toInt(), starColor = 0xFFFFFF00.toInt(), cantonOnly = false)
        "ID" -> FlagSpec.Horizontal(intArrayOf(0xFFCE1126.toInt(), 0xFFFFFFFF.toInt()))
        "BG" -> FlagSpec.Horizontal(intArrayOf(0xFFFFFFFF.toInt(), 0xFF00966E.toInt(), 0xFFD62612.toInt()))
        "SK" -> FlagSpec.HorizontalEmblem(
            colors = intArrayOf(0xFFFFFFFF.toInt(), 0xFF0B4EA2.toInt(), 0xFFEE1C25.toInt()),
            emblemBgColor = 0xFFEE1C25.toInt(),
            emblemFgColor = 0xFFFFFFFF.toInt(),
        )
        else -> null
    }

    /** Returns a cached crisp mini-flag [Bitmap] for both Android Views and Jetpack Compose. */
    fun getFlagBitmap(
        context: Context,
        code: String,
        widthDp: Float = 14f,
        heightDp: Float = 10f,
    ): Bitmap? {
        val normalized = code.uppercase()
        val spec = flagSpec(normalized) ?: return null
        val density = context.resources.displayMetrics.density
        val w = (widthDp * density).roundToInt().coerceAtLeast(1)
        val h = (heightDp * density).roundToInt().coerceAtLeast(1)
        val cacheKey = "$normalized|$w|$h"
        bitmapCache.get(cacheKey)?.takeIf { !it.isRecycled }?.let { return it }

        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val rect = RectF(0f, 0f, w.toFloat(), h.toFloat())
        val radius = (heightDp * 0.2f) * density
        drawFlag(canvas, rect, radius, density, spec)
        bitmapCache.put(cacheKey, bitmap)
        return bitmap
    }

    /** Returns a bounded [Drawable] backed by the cached mini-flag bitmap for Android `TextView`s. */
    fun createFlagDrawable(
        context: Context,
        code: String,
        widthDp: Float = 14f,
        heightDp: Float = 10f,
    ): Drawable? {
        val bitmap = getFlagBitmap(context, code, widthDp, heightDp) ?: return null
        return BitmapDrawable(context.resources, bitmap).apply {
            setBounds(0, 0, bitmap.width, bitmap.height)
        }
    }

    private fun drawFlag(
        canvas: Canvas,
        rect: RectF,
        radius: Float,
        density: Float,
        spec: FlagSpec,
    ) {
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.BUTT
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = 0x38FFFFFF
            strokeWidth = 0.6f * density
        }
        val clipPath = Path().apply {
            addRoundRect(rect, radius, radius, Path.Direction.CW)
        }

        val save = canvas.save()
        canvas.clipPath(clipPath)
        when (spec) {
            is FlagSpec.Vertical -> {
                val step = rect.width() / spec.colors.size
                spec.colors.forEachIndexed { i, c ->
                    fillPaint.color = c
                    val left = rect.left + i * step
                    val right = if (i == spec.colors.lastIndex) rect.right else left + step
                    canvas.drawRect(left, rect.top, right, rect.bottom, fillPaint)
                }
            }
            is FlagSpec.Horizontal -> {
                drawHorizontalStripes(canvas, rect, fillPaint, spec.colors, spec.weights)
            }
            is FlagSpec.Dot -> {
                fillPaint.color = spec.bgColor
                canvas.drawRect(rect, fillPaint)
                fillPaint.color = spec.dotColor
                val r = minOf(rect.width(), rect.height()) * 0.28f
                canvas.drawCircle(rect.centerX(), rect.centerY(), r, fillPaint)
            }
            FlagSpec.UnionJack -> {
                val w = rect.width()
                val h = rect.height()
                val cx = rect.centerX()
                val cy = rect.centerY()
                // Navy background
                fillPaint.color = 0xFF012169.toInt()
                canvas.drawRect(rect, fillPaint)
                // White diagonal saltire
                strokePaint.color = 0xFFFFFFFF.toInt()
                strokePaint.strokeWidth = h * 0.22f
                canvas.drawLine(rect.left, rect.top, rect.right, rect.bottom, strokePaint)
                canvas.drawLine(rect.right, rect.top, rect.left, rect.bottom, strokePaint)
                // Red diagonal saltire
                strokePaint.color = 0xFFC8102E.toInt()
                strokePaint.strokeWidth = h * 0.09f
                canvas.drawLine(rect.left, rect.top, rect.right, rect.bottom, strokePaint)
                canvas.drawLine(rect.right, rect.top, rect.left, rect.bottom, strokePaint)
                // White St George fimbriation
                fillPaint.color = 0xFFFFFFFF.toInt()
                val whiteH = h * 0.34f
                val whiteW = w * 0.24f
                canvas.drawRect(rect.left, cy - whiteH / 2f, rect.right, cy + whiteH / 2f, fillPaint)
                canvas.drawRect(cx - whiteW / 2f, rect.top, cx + whiteW / 2f, rect.bottom, fillPaint)
                // Red St George cross
                fillPaint.color = 0xFFC8102E.toInt()
                val redH = h * 0.20f
                val redW = w * 0.14f
                canvas.drawRect(rect.left, cy - redH / 2f, rect.right, cy + redH / 2f, fillPaint)
                canvas.drawRect(cx - redW / 2f, rect.top, cx + redW / 2f, rect.bottom, fillPaint)
            }
            is FlagSpec.NordicCross -> {
                val w = rect.width()
                val h = rect.height()
                val crossX = rect.left + w * 0.35f
                val crossY = rect.centerY()
                fillPaint.color = spec.bgColor
                canvas.drawRect(rect, fillPaint)
                val outerThick = h * if (spec.innerCrossColor != null) 0.28f else 0.22f
                fillPaint.color = spec.crossColor
                canvas.drawRect(rect.left, crossY - outerThick / 2f, rect.right, crossY + outerThick / 2f, fillPaint)
                canvas.drawRect(crossX - outerThick / 2f, rect.top, crossX + outerThick / 2f, rect.bottom, fillPaint)
                if (spec.innerCrossColor != null) {
                    val innerThick = h * 0.14f
                    fillPaint.color = spec.innerCrossColor
                    canvas.drawRect(rect.left, crossY - innerThick / 2f, rect.right, crossY + innerThick / 2f, fillPaint)
                    canvas.drawRect(crossX - innerThick / 2f, rect.top, crossX + innerThick / 2f, rect.bottom, fillPaint)
                }
            }
            is FlagSpec.SplitEmblem -> {
                val splitX = rect.left + rect.width() * spec.leftRatio
                fillPaint.color = spec.leftColor
                canvas.drawRect(rect.left, rect.top, splitX, rect.bottom, fillPaint)
                fillPaint.color = spec.rightColor
                canvas.drawRect(splitX, rect.top, rect.right, rect.bottom, fillPaint)
                fillPaint.color = spec.emblemColor
                val r = minOf(rect.width(), rect.height()) * 0.24f
                canvas.drawCircle(splitX, rect.centerY(), r, fillPaint)
            }
            is FlagSpec.Chevron -> {
                drawHorizontalStripes(canvas, rect, fillPaint, spec.colors, null)
                fillPaint.color = spec.triangleColor
                val tri = Path().apply {
                    moveTo(rect.left, rect.top)
                    lineTo(rect.left + rect.width() * 0.46f, rect.centerY())
                    lineTo(rect.left, rect.bottom)
                    close()
                }
                canvas.drawPath(tri, fillPaint)
            }
            is FlagSpec.CantonCrossStripes -> {
                val step = rect.height() / spec.stripeCount
                for (i in 0 until spec.stripeCount) {
                    fillPaint.color = if (i % 2 == 0) spec.primaryColor else spec.secondaryColor
                    val top = rect.top + i * step
                    val bottom = if (i == spec.stripeCount - 1) rect.bottom else top + step
                    canvas.drawRect(rect.left, top, rect.right, bottom, fillPaint)
                }
                val cantonW = rect.width() * 0.44f
                val cantonH = rect.height() * 0.56f
                fillPaint.color = spec.primaryColor
                canvas.drawRect(rect.left, rect.top, rect.left + cantonW, rect.top + cantonH, fillPaint)
                fillPaint.color = spec.secondaryColor
                val crossThick = cantonH * 0.22f
                val ccx = rect.left + cantonW / 2f
                val ccy = rect.top + cantonH / 2f
                canvas.drawRect(rect.left, ccy - crossThick / 2f, rect.left + cantonW, ccy + crossThick / 2f, fillPaint)
                canvas.drawRect(ccx - crossThick / 2f, rect.top, ccx + crossThick / 2f, rect.top + cantonH, fillPaint)
            }
            is FlagSpec.Crescent -> {
                fillPaint.color = spec.bgColor
                canvas.drawRect(rect, fillPaint)
                val r = minOf(rect.width(), rect.height()) * 0.28f
                val cx = rect.left + rect.width() * 0.42f
                val cy = rect.centerY()
                fillPaint.color = spec.fgColor
                canvas.drawCircle(cx, cy, r, fillPaint)
                fillPaint.color = spec.bgColor
                canvas.drawCircle(cx + r * 0.34f, cy, r * 0.80f, fillPaint)
                // Small star right of the crescent
                fillPaint.color = spec.fgColor
                drawStar(canvas, fillPaint, cx + r * 1.18f, cy, r * 0.38f)
            }
            FlagSpec.Korea -> {
                val w = rect.width()
                val h = rect.height()
                val cx = rect.centerX()
                val cy = rect.centerY()
                fillPaint.color = 0xFFFFFFFF.toInt()
                canvas.drawRect(rect, fillPaint)
                // Subtle corner trigram marks
                strokePaint.color = 0xFF1A1A1A.toInt()
                strokePaint.strokeWidth = (h * 0.08f).coerceAtLeast(1f)
                val mx = w * 0.16f
                val my = h * 0.20f
                val len = h * 0.16f
                canvas.drawLine(rect.left + mx, rect.top + my + len, rect.left + mx + len, rect.top + my, strokePaint)
                canvas.drawLine(rect.right - mx - len, rect.top + my, rect.right - mx, rect.top + my + len, strokePaint)
                canvas.drawLine(rect.left + mx, rect.bottom - my - len, rect.left + mx + len, rect.bottom - my, strokePaint)
                canvas.drawLine(rect.right - mx - len, rect.bottom - my, rect.right - mx, rect.bottom - my - len, strokePaint)
                // Classic red-top / blue-bottom Taegeuk disc
                val r = minOf(w, h) * 0.28f
                val oval = RectF(cx - r, cy - r, cx + r, cy + r)
                fillPaint.color = 0xFFCD2E3A.toInt()
                canvas.drawArc(oval, 180f, 180f, true, fillPaint)
                fillPaint.color = 0xFF0047A0.toInt()
                canvas.drawArc(oval, 0f, 180f, true, fillPaint)
            }
            is FlagSpec.Star -> {
                fillPaint.color = spec.bgColor
                canvas.drawRect(rect, fillPaint)
                fillPaint.color = spec.starColor
                if (spec.cantonOnly) {
                    val sx = rect.left + rect.width() * 0.24f
                    val sy = rect.top + rect.height() * 0.34f
                    val sr = minOf(rect.width(), rect.height()) * 0.22f
                    drawStar(canvas, fillPaint, sx, sy, sr)
                    val dotR = sr * 0.24f
                    canvas.drawCircle(sx + sr * 1.45f, sy - sr * 0.55f, dotR, fillPaint)
                    canvas.drawCircle(sx + sr * 1.65f, sy + sr * 0.15f, dotR, fillPaint)
                    canvas.drawCircle(sx + sr * 1.35f, sy + sr * 0.75f, dotR, fillPaint)
                } else {
                    val sr = minOf(rect.width(), rect.height()) * 0.34f
                    drawStar(canvas, fillPaint, rect.centerX(), rect.centerY(), sr)
                }
            }
            is FlagSpec.HorizontalEmblem -> {
                drawHorizontalStripes(canvas, rect, fillPaint, spec.colors, null)
                val ex = rect.left + rect.width() * 0.30f
                val ey = rect.centerY()
                val ew = rect.width() * 0.18f
                val eh = rect.height() * 0.44f
                fillPaint.color = spec.emblemFgColor
                canvas.drawRoundRect(ex - ew / 2f - 0.5f, ey - eh / 2f - 0.5f, ex + ew / 2f + 0.5f, ey + eh / 2f + 0.5f, ew * 0.35f, ew * 0.35f, fillPaint)
                fillPaint.color = spec.emblemBgColor
                canvas.drawRoundRect(ex - ew / 2f, ey - eh / 2f, ex + ew / 2f, ey + eh / 2f, ew * 0.30f, ew * 0.30f, fillPaint)
                fillPaint.color = spec.emblemFgColor
                val crossW = ew * 0.22f
                canvas.drawRect(ex - crossW / 2f, ey - eh * 0.32f, ex + crossW / 2f, ey + eh * 0.32f, fillPaint)
                canvas.drawRect(ex - ew * 0.32f, ey - crossW / 2f, ex + ew * 0.32f, ey + crossW / 2f, fillPaint)
            }
        }
        canvas.restoreToCount(save)
        canvas.drawRoundRect(rect, radius, radius, borderPaint)
    }

    private fun drawHorizontalStripes(
        canvas: Canvas,
        rect: RectF,
        paint: Paint,
        colors: IntArray,
        weights: FloatArray?,
    ) {
        if (weights == null || weights.size != colors.size) {
            val step = rect.height() / colors.size
            colors.forEachIndexed { i, c ->
                paint.color = c
                val top = rect.top + i * step
                val bottom = if (i == colors.lastIndex) rect.bottom else top + step
                canvas.drawRect(rect.left, top, rect.right, bottom, paint)
            }
            return
        }
        val total = weights.sum().coerceAtLeast(1f)
        var y = rect.top
        colors.forEachIndexed { i, c ->
            paint.color = c
            val nextY = if (i == colors.lastIndex) rect.bottom else y + rect.height() * (weights[i] / total)
            canvas.drawRect(rect.left, y, rect.right, nextY, paint)
            y = nextY
        }
    }

    private fun drawStar(canvas: Canvas, paint: Paint, cx: Float, cy: Float, outerR: Float) {
        val innerR = outerR * 0.42f
        val path = Path()
        for (i in 0 until 10) {
            val r = if (i % 2 == 0) outerR else innerR
            val angle = -PI / 2.0 + i * (PI / 5.0)
            val x = cx + (r * cos(angle)).toFloat()
            val y = cy + (r * sin(angle)).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        canvas.drawPath(path, paint)
    }
}
