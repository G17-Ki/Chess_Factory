package com.yijie.xiangqi.ui.board

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Typeface
import android.util.LruCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import com.yijie.xiangqi.core.Piece
import com.yijie.xiangqi.ui.theme.BoardPalette
import kotlin.math.ceil

/**
 * 立体圆棋精灵：按（棋子, 像素直径, 配色, 字形）渲染一次并缓存，保证高分屏下锐利。
 *
 * 精灵高度 = 直径 + 侧面厚度；落影不画进精灵，由绘制层按抬起高度动态绘制。
 * 层次：侧面厚度 → 顶面径向光照 → 外缘倒角 → 外圈雕刻凹槽 → 内圈朱/墨色凹槽 → 刻字（含受光边）→ 高光。
 */
object PieceSprites {
    const val THICKNESS = 0.075f

    data class Key(val piece: Int, val diameter: Int, val palette: BoardPalette, val glyph: PieceGlyphStyle, val typeface: Typeface?)

    private val cache = object : LruCache<Key, ImageBitmap>(64) {}

    fun get(key: Key): ImageBitmap = cache.get(key) ?: render(key).also { cache.put(key, it) }

    /** 精灵相对棋子顶面圆心的高度（像素）。 */
    fun spriteHeight(diameter: Int): Int = diameter + ceil(diameter * THICKNESS).toInt() + 2

    private fun render(key: Key): ImageBitmap {
        val d = key.diameter
        val p = key.palette
        val r = d / 2f
        val thick = d * THICKNESS
        val bmp = Bitmap.createBitmap(d + 2, spriteHeight(d), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val cx = r + 1f
        val cy = r + 1f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)

        // 1. 侧面厚度：向下错位的深色圆柱侧面
        paint.shader = LinearGradient(0f, cy, 0f, cy + r + thick, p.pieceEdge.toArgb(), darken(p.pieceEdge, 0.55f).toArgb(), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy + thick, r, paint)
        c.drawRect(cx - r, cy, cx + r, cy + thick, paint)

        // 2. 顶面：左上方柔光的径向渐变
        paint.shader = RadialGradient(
            cx - r * 0.38f, cy - r * 0.42f, r * 1.75f,
            intArrayOf(p.pieceFaceLight.toArgb(), p.pieceFaceMid.toArgb(), p.pieceFaceDark.toArgb()),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP,
        )
        c.drawCircle(cx, cy, r, paint)
        paint.shader = null

        // 3. 外缘倒角：顶面边缘的细暗线 + 内侧受光线
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = maxOf(1f, r * 0.035f)
        paint.color = darken(p.pieceFaceDark, 0.7f).copy(alpha = 0.75f).toArgb()
        c.drawCircle(cx, cy, r - paint.strokeWidth / 2f, paint)
        paint.strokeWidth = maxOf(1f, r * 0.03f)
        paint.color = Color.White.copy(alpha = 0.55f).toArgb()
        c.drawCircle(cx, cy, r * 0.935f, paint)

        // 4. 外圈雕刻凹槽：暗槽 + 右下受光边
        val ink = if (Piece.isRed(key.piece)) p.redInk else p.blackInk
        groove(c, paint, cx, cy, r * 0.855f, r * 0.05f, p.pieceGroove.copy(alpha = 0.85f), p.pieceFaceLight)
        // 5. 内圈：朱/墨色细凹槽
        groove(c, paint, cx, cy, r * 0.765f, r * 0.04f, ink.copy(alpha = 0.92f), p.pieceFaceLight)
        paint.style = Paint.Style.FILL

        // 6. 刻字：先画右下偏移的浅色受光边，再画墨字（填充 + 细描边加粗）
        val glyph = key.glyph.glyph(key.piece).toString()
        paint.typeface = key.typeface ?: Typeface.create(Typeface.SERIF, Typeface.BOLD)
        paint.textSize = r * 1.12f
        paint.textAlign = Paint.Align.CENTER
        val bounds = Rect()
        paint.getTextBounds(glyph, 0, glyph.length, bounds)
        val baseY = cy - bounds.exactCenterY()
        paint.style = Paint.Style.FILL_AND_STROKE
        paint.strokeJoin = Paint.Join.ROUND
        paint.strokeWidth = r * 0.045f
        paint.color = Color.White.copy(alpha = 0.7f).toArgb()
        c.drawText(glyph, cx + r * 0.028f, baseY + r * 0.032f, paint)
        paint.color = darken(ink, 0.55f).copy(alpha = 0.55f).toArgb()
        paint.maskFilter = BlurMaskFilter(maxOf(0.5f, r * 0.02f), BlurMaskFilter.Blur.NORMAL)
        c.drawText(glyph, cx - r * 0.012f, baseY - r * 0.014f, paint)
        paint.maskFilter = null
        paint.color = ink.toArgb()
        c.drawText(glyph, cx, baseY, paint)
        paint.style = Paint.Style.FILL

        // 7. 高光：左上方的柔和反光
        paint.shader = RadialGradient(
            cx - r * 0.34f, cy - r * 0.5f, r * 0.75f,
            intArrayOf(Color.White.copy(alpha = 0.34f).toArgb(), Color.White.copy(alpha = 0f).toArgb()),
            floatArrayOf(0f, 1f), Shader.TileMode.CLAMP,
        )
        c.drawCircle(cx, cy, r, paint)
        paint.shader = null

        bmp.prepareToDraw()
        return bmp.asImageBitmap()
    }

    private fun groove(c: Canvas, paint: Paint, cx: Float, cy: Float, radius: Float, width: Float, dark: Color, light: Color) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = maxOf(1f, width * 0.8f)
        paint.color = light.copy(alpha = 0.9f).toArgb()
        c.drawCircle(cx + width * 0.35f, cy + width * 0.35f, radius, paint)
        paint.strokeWidth = maxOf(1f, width)
        paint.color = dark.toArgb()
        c.drawCircle(cx, cy, radius, paint)
    }

    private fun darken(c: Color, f: Float) = Color(c.red * f, c.green * f, c.blue * f, c.alpha)
}
