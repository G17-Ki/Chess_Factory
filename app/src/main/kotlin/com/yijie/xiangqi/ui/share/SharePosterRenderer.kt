package com.yijie.xiangqi.ui.share

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import com.yijie.xiangqi.R
import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.ui.board.ArrowGeometry
import com.yijie.xiangqi.ui.board.ArrowStyle
import com.yijie.xiangqi.ui.board.BadgeStyle
import com.yijie.xiangqi.ui.board.BoardArrow
import com.yijie.xiangqi.ui.board.BoardBadge
import com.yijie.xiangqi.ui.board.BoardGeometry
import com.yijie.xiangqi.ui.board.BoardTextureCache
import com.yijie.xiangqi.ui.board.PieceGlyphStyle
import com.yijie.xiangqi.ui.board.PieceSprites
import com.yijie.xiangqi.ui.theme.BoardPalette
import com.yijie.xiangqi.ui.theme.RicePaperBoardPalette
import com.yijie.xiangqi.ui.theme.WalnutBoardPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt

/**
 * 纯离线新中式战报分享图渲染与导出引擎（DEC-006 Option C）：
 * - 画幅：1080 × 1560 px（ARGB_8888），全离线 android.graphics.Canvas 渲染（< 500ms）；
 * - 复用弈阶立体木雕/象牙棋子精灵、材质棋盘纹理与 BrandKai 书法字体；
 * - 宣纸古韵 / 胡桃木金漆双美学风格；克制朱砂方印与极简「弈阶 · 离线象棋私教」落款，无刺眼渐变与大二维码。
 */
object SharePosterRenderer {
    const val WIDTH = 1080
    const val HEIGHT = 1560
    private const val CACHE_SUBDIR = "share_cards"
    private const val MAX_CACHE_FILES = 12

    private data class PosterTheme(
        val bgTop: Int,
        val bgBottom: Int,
        val borderOuter: Int,
        val borderInner: Int,
        val cornerGold: Int,
        val inkPrimary: Int,
        val inkSecondary: Int,
        val sealRed: Int,
        val sealFill: Int,
        val cardFill: Int,
        val cardStroke: Int,
        val curveRedFill: Int,
        val curveBlackFill: Int,
        val curveLine: Int,
        val boardPalette: BoardPalette,
    )

    private fun themeFor(style: SharePosterStyle): PosterTheme = when (style) {
        SharePosterStyle.PAPER -> PosterTheme(
            bgTop = Color.parseColor("#F8F3E6"),
            bgBottom = Color.parseColor("#ECE1C8"),
            borderOuter = Color.parseColor("#B59E78"),
            borderInner = Color.parseColor("#D4C2A1"),
            cornerGold = Color.parseColor("#9D7B46"),
            inkPrimary = Color.parseColor("#231B15"),
            inkSecondary = Color.parseColor("#655748"),
            sealRed = Color.parseColor("#B82018"),
            sealFill = Color.parseColor("#18B82018"),
            cardFill = Color.parseColor("#FBF8F0"),
            cardStroke = Color.parseColor("#D8C7A8"),
            curveRedFill = Color.parseColor("#35C6362C"),
            curveBlackFill = Color.parseColor("#2A2A2E35"),
            curveLine = Color.parseColor("#A3742A"),
            boardPalette = RicePaperBoardPalette,
        )
        SharePosterStyle.WALNUT -> PosterTheme(
            bgTop = Color.parseColor("#251912"),
            bgBottom = Color.parseColor("#160E09"),
            borderOuter = Color.parseColor("#9B7948"),
            borderInner = Color.parseColor("#543D23"),
            cornerGold = Color.parseColor("#D8B16A"),
            inkPrimary = Color.parseColor("#F5EBD8"),
            inkSecondary = Color.parseColor("#C2AF93"),
            sealRed = Color.parseColor("#E04B3E"),
            sealFill = Color.parseColor("#24E04B3E"),
            cardFill = Color.parseColor("#2D2017"),
            cardStroke = Color.parseColor("#61482D"),
            curveRedFill = Color.parseColor("#42E04B3E"),
            curveBlackFill = Color.parseColor("#450C0907"),
            curveLine = Color.parseColor("#E5BD70"),
            boardPalette = WalnutBoardPalette,
        )
    }

    suspend fun render(
        context: Context,
        payload: SharePosterPayload,
        style: SharePosterStyle,
        hidePlayerNames: Boolean,
        glyphStyle: PieceGlyphStyle = PieceGlyphStyle.TRADITIONAL,
    ): Bitmap = withContext(Dispatchers.Default) {
        val t = themeFor(style)
        val kai = runCatching { ResourcesCompat.getFont(context, R.font.yijie_kai) }.getOrNull()
            ?: Typeface.create(Typeface.SERIF, Typeface.BOLD)
        val sans = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        val sansBold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)

        val bmp = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        drawBackdropAndFrame(canvas, t)
        drawHeaderAndSeal(canvas, payload, t, kai, sans, sansBold, hidePlayerNames)

        when (payload) {
            is SharePosterPayload.ReviewReport -> {
                val boardBottom = drawPosterBoard(
                    canvas, payload.boardFen, payload.orientation, payload.lastMove, payload.arrows, payload.badges,
                    t.boardPalette, kai, glyphStyle, top = 236f, maxW = 660f, maxH = 780f,
                )
                drawBoardCaption(canvas, payload.boardCaption, boardBottom + 36f, t, sansBold)
                drawReviewMetrics(canvas, payload.metrics, t, kai, sans, top = 1074f)
                drawMiniWinCurve(canvas, payload.winCurve, payload.highlightPly, t, top = 1184f, height = 74f)
                drawCoachQuote(canvas, payload.coachQuote, t, sans, sansBold, top = 1278f, bottom = 1446f)
            }
            is SharePosterPayload.StrikeMoment -> {
                val boardBottom = drawPosterBoard(
                    canvas, payload.boardFen, payload.orientation, payload.lastMove, payload.arrows, payload.badges,
                    t.boardPalette, kai, glyphStyle, top = 236f, maxW = 748f, maxH = 884f,
                )
                drawBoardCaption(canvas, payload.boardCaption, boardBottom + 36f, t, sansBold)
                drawStrikeTags(canvas, payload.tags, t, sansBold, centerY = 1186f)
                drawCoachQuote(canvas, payload.coachQuote, t, sans, sansBold, top = 1236f, bottom = 1446f)
            }
            is SharePosterPayload.GrowthCheckup -> {
                drawGrowthCheckupBody(canvas, payload, t, kai, sans, sansBold)
            }
        }

        drawColophon(canvas, t, kai, sans)
        bmp
    }

    private fun drawBoardCaption(canvas: Canvas, caption: String, baselineY: Float, t: PosterTheme, sansBold: Typeface) {
        val captionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = sansBold
            textSize = 24f
            textAlign = Paint.Align.CENTER
            color = t.inkSecondary
        }
        canvas.drawText(caption, WIDTH / 2f, baselineY, captionPaint)
    }

    private fun drawBackdropAndFrame(canvas: Canvas, t: PosterTheme) {
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, 0f, HEIGHT.toFloat(), t.bgTop, t.bgBottom, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), bgPaint)

        // 柔和四周宣纸/暗木晕边
        val vigPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                WIDTH / 2f, HEIGHT * 0.42f, HEIGHT * 0.68f,
                intArrayOf(Color.TRANSPARENT, Color.argb(26, 0, 0, 0)),
                floatArrayOf(0.55f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), vigPaint)

        // 双线中式典雅外框
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.4f
            color = t.borderOuter
        }
        canvas.drawRoundRect(RectF(28f, 28f, WIDTH - 28f, HEIGHT - 28f), 14f, 14f, stroke)
        stroke.strokeWidth = 1.2f
        stroke.color = t.borderInner
        canvas.drawRoundRect(RectF(40f, 40f, WIDTH - 40f, HEIGHT - 40f), 10f, 10f, stroke)

        // 四角回纹 L 装饰
        val cornerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 4f
            strokeCap = Paint.Cap.SQUARE
            color = t.cornerGold
        }
        val arm = 26f
        val pad = 40f
        for ((cx, sx) in listOf(pad to 1f, WIDTH - pad to -1f)) {
            for ((cy, sy) in listOf(pad to 1f, HEIGHT - pad to -1f)) {
                canvas.drawLine(cx, cy + sy * arm, cx, cy, cornerPaint)
                canvas.drawLine(cx, cy, cx + sx * arm, cy, cornerPaint)
            }
        }
    }

    private fun drawHeaderAndSeal(
        canvas: Canvas,
        payload: SharePosterPayload,
        t: PosterTheme,
        kai: Typeface,
        sans: Typeface,
        sansBold: Typeface,
        hidePlayerNames: Boolean,
    ) {
        val left = 72f
        val maxTextWidth = 710f

        val kickerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = sansBold
            textSize = 23f
            letterSpacing = 0.08f
            color = t.cornerGold
        }
        canvas.drawText(payload.kicker, left, 102f, kickerPaint)

        val displayTitle = when (payload) {
            is SharePosterPayload.ReviewReport -> payload.displayTitle(hidePlayerNames)
            is SharePosterPayload.StrikeMoment -> payload.title
            is SharePosterPayload.GrowthCheckup -> payload.title
        }
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = kai
            textSize = 48f
            color = t.inkPrimary
        }
        // 长标题自适应缩放字号（48 → 32px），超长再折行 2 行，确保关键招法名零截断
        var fittedSize = 48f
        while (fittedSize > 32f && titlePaint.measureText(displayTitle) > maxTextWidth) {
            fittedSize -= 2f
            titlePaint.textSize = fittedSize
        }
        val subBaselineY: Float
        if (titlePaint.measureText(displayTitle) <= maxTextWidth) {
            canvas.drawText(displayTitle, left, 158f, titlePaint)
            subBaselineY = 198f
        } else {
            val titleLayout = StaticLayout.Builder.obtain(displayTitle, 0, displayTitle.length, titlePaint, maxTextWidth.roundToInt())
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(2f, 1.0f)
                .setMaxLines(2)
                .setEllipsize(TextUtils.TruncateAt.END)
                .build()
            canvas.save()
            canvas.translate(left, 114f)
            titleLayout.draw(canvas)
            canvas.restore()
            subBaselineY = (114f + titleLayout.height + 24f).coerceAtMost(214f)
        }

        val subText = when (payload) {
            is SharePosterPayload.ReviewReport -> payload.subtitle(hidePlayerNames)
            is SharePosterPayload.StrikeMoment -> payload.subtitle
            is SharePosterPayload.GrowthCheckup -> payload.subtitle
        }
        val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = sans
            textSize = 24f
            color = t.inkSecondary
        }
        val ellipsizedSub = TextUtils.ellipsize(subText, subPaint, maxTextWidth, TextUtils.TruncateAt.END).toString()
        canvas.drawText(ellipsizedSub, left, subBaselineY, subPaint)

        // 右上角新中式朱砂方印
        val sealW = 172f
        val sealH = 128f
        val sealCx = WIDTH - 72f - sealW / 2f
        val sealCy = 142f
        canvas.save()
        canvas.rotate(-5f, sealCx, sealCy)
        val outer = RectF(sealCx - sealW / 2f, sealCy - sealH / 2f, sealCx + sealW / 2f, sealCy + sealH / 2f)
        val inner = RectF(outer.left + 8f, outer.top + 8f, outer.right - 8f, outer.bottom - 8f)

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = t.cardFill
        }
        canvas.drawRoundRect(outer, 12f, 12f, fillPaint)
        fillPaint.color = t.sealFill
        canvas.drawRoundRect(inner, 8f, 8f, fillPaint)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 4.2f
            color = t.sealRed
        }
        canvas.drawRoundRect(outer, 12f, 12f, borderPaint)
        borderPaint.strokeWidth = 1.8f
        canvas.drawRoundRect(inner, 8f, 8f, borderPaint)

        val sealMain = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = kai
            textAlign = Paint.Align.CENTER
            color = t.sealRed
            textSize = if (payload.sealTitle.length <= 3) 44f else 32f
        }
        // 3A-P2-2: 印章文字超宽时自适应缩字，防止「大漏↓100%」等文案冲破朱砂方框
        while (sealMain.textSize > 20f && sealMain.measureText(payload.sealTitle) > sealW - 28f) {
            sealMain.textSize -= 2f
        }
        val mainFm = sealMain.fontMetrics
        val mainBaseline = sealCy - 10f - (mainFm.ascent + mainFm.descent) / 2f
        canvas.drawText(payload.sealTitle, sealCx, mainBaseline, sealMain)

        val sealSub = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = sansBold
            textAlign = Paint.Align.CENTER
            color = t.sealRed
            alpha = 220
            textSize = 19f
        }
        while (sealSub.textSize > 14f && sealSub.measureText(payload.sealSubtitle) > sealW - 28f) {
            sealSub.textSize -= 1f
        }
        canvas.drawText(payload.sealSubtitle, sealCx, outer.bottom - 18f, sealSub)
        canvas.restore()
    }

    private fun drawPosterBoard(
        canvas: Canvas,
        boardFen: String,
        orientation: com.yijie.xiangqi.core.Side,
        lastMove: com.yijie.xiangqi.core.Move?,
        arrows: List<BoardArrow>,
        badges: List<BoardBadge>,
        palette: BoardPalette,
        kai: Typeface,
        glyphStyle: PieceGlyphStyle,
        top: Float,
        maxW: Float,
        maxH: Float,
    ): Float {
        val g = BoardGeometry(maxW, maxH, orientation, showCoordinates = true)
        val ox = (WIDTH - maxW) / 2f
        val oy = top

        canvas.save()
        canvas.translate(ox, oy)

        val c = g.cell
        val corner = c * 0.16f
        val boardRect = RectF(g.left, g.top, g.left + g.boardWidth, g.top + g.boardHeight)

        // 柔和棋盘落影
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(54, 0, 0, 0)
        }
        canvas.drawRoundRect(
            RectF(boardRect.left + 4f, boardRect.top + 10f, boardRect.right + 4f, boardRect.bottom + 10f),
            corner + 4f,
            corner + 4f,
            shadowPaint,
        )

        // 纹理棋盘底面
        val clipPath = Path().apply { addRoundRect(boardRect, corner, corner, Path.Direction.CW) }
        canvas.save()
        canvas.clipPath(clipPath)
        val texBmp = BoardTextureCache.getOrCreate(
            BoardTextureCache.Key(g.boardWidth.roundToInt().coerceAtLeast(1), g.boardHeight.roundToInt().coerceAtLeast(1), palette),
        ).asAndroidBitmap()
        canvas.drawBitmap(texBmp, null, boardRect, Paint(Paint.FILTER_BITMAP_FLAG))
        canvas.restore()

        // 木/纸边线倒角
        val bevelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            color = palette.boardEdgeDark.toArgb()
        }
        canvas.drawRoundRect(boardRect, corner, corner, bevelPaint)

        // 外双框与网格
        val lw = (c * 0.025f).coerceAtLeast(1.4f)
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = lw * 2.4f
            color = palette.frame.toArgb()
        }
        val frameGap = c * 0.13f
        canvas.drawRect(
            g.gridLeft - frameGap,
            g.gridTop - frameGap,
            g.gridRight + frameGap,
            g.gridBottom + frameGap,
            linePaint,
        )
        linePaint.color = palette.line.toArgb()
        linePaint.strokeWidth = lw
        for (row in 0..9) canvas.drawLine(g.xOfColumn(0), g.yOfRow(row), g.xOfColumn(8), g.yOfRow(row), linePaint)
        for (col in 0..8) {
            if (col == 0 || col == 8) {
                canvas.drawLine(g.xOfColumn(col), g.yOfRow(0), g.xOfColumn(col), g.yOfRow(9), linePaint)
            } else {
                canvas.drawLine(g.xOfColumn(col), g.yOfRow(0), g.xOfColumn(col), g.yOfRow(4), linePaint)
                canvas.drawLine(g.xOfColumn(col), g.yOfRow(5), g.xOfColumn(col), g.yOfRow(9), linePaint)
            }
        }
        for ((r0, r1) in listOf(0 to 2, 7 to 9)) {
            canvas.drawLine(g.xOfColumn(3), g.yOfRow(r0), g.xOfColumn(5), g.yOfRow(r1), linePaint)
            canvas.drawLine(g.xOfColumn(5), g.yOfRow(r0), g.xOfColumn(3), g.yOfRow(r1), linePaint)
        }
        linePaint.strokeWidth = lw * 1.5f
        canvas.drawRect(g.gridLeft, g.gridTop, g.gridRight, g.gridBottom, linePaint)

        // 兵炮位十字星
        linePaint.strokeWidth = lw
        val gap = c * 0.085f
        val arm = c * 0.2f
        for ((file, rank) in BoardGeometry.STAR_POINTS) {
            val sq = rank * 9 + file
            val p = g.center(sq)
            val col = g.column(sq)
            for (sx in listOf(-1, 1)) {
                if ((col == 0 && sx < 0) || (col == 8 && sx > 0)) continue
                for (sy in listOf(-1, 1)) {
                    val x0 = p.x + sx * gap
                    val y0 = p.y + sy * gap
                    canvas.drawLine(x0 + sx * arm, y0, x0, y0, linePaint)
                    canvas.drawLine(x0, y0, x0, y0 + sy * arm, linePaint)
                }
            }
        }

        // 楚河漢界
        val riverPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = kai
            textAlign = Paint.Align.CENTER
            textSize = c * 0.58f
            color = palette.riverText.toArgb()
        }
        val riverY = (g.yOfRow(4) + g.yOfRow(5)) / 2f
        val fm = riverPaint.fontMetrics
        val baseline = riverY - (fm.ascent + fm.descent) / 2f
        for ((ch, col) in listOf("楚" to 1.3f, "河" to 2.7f, "漢" to 5.3f, "界" to 6.7f)) {
            canvas.drawText(ch, g.gridLeft + col * c, baseline, riverPaint)
        }

        // 纵线坐标
        val coordPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = kai
            textAlign = Paint.Align.CENTER
            textSize = c * 0.34f
            color = palette.coordinate.toArgb()
        }
        val cfm = coordPaint.fontMetrics
        val cShift = -(cfm.ascent + cfm.descent) / 2f
        for (col in 0..8) {
            val x = g.xOfColumn(col)
            canvas.drawText(g.fileLabel(col, bottom = false), x, g.labelY(bottom = false) + cShift, coordPaint)
            canvas.drawText(g.fileLabel(col, bottom = true), x, g.labelY(bottom = true) + cShift, coordPaint)
        }

        // 上一手角框
        lastMove?.let { mv ->
            val lmPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = (c * 0.045f).coerceAtLeast(2.2f)
                strokeCap = Paint.Cap.ROUND
                color = palette.lastMove.toArgb()
            }
            val half = c * 0.46f
            val len = c * 0.16f
            for ((sq, alpha) in listOf(mv.from to 170, mv.to to 245)) {
                lmPaint.alpha = alpha
                val p = g.center(sq)
                for (sx in listOf(-1, 1)) for (sy in listOf(-1, 1)) {
                    val x = p.x + sx * half
                    val y = p.y + sy * half
                    canvas.drawLine(x - sx * len, y, x, y, lmPaint)
                    canvas.drawLine(x, y, x, y - sy * len, lmPaint)
                }
            }
        }

        // 立体棋子精灵
        val pos = runCatching { Fen.parse(boardFen, strict = false) }.getOrElse { com.yijie.xiangqi.core.Position.startpos() }
        val diameter = g.pieceDiameter.roundToInt().coerceAtLeast(16)
        val r = diameter / 2f
        val pieceShadow = Paint(Paint.ANTI_ALIAS_FLAG)
        val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        for (sq in 0 until 90) {
            val p = pos[sq]
            if (p == 0) continue
            val center = g.center(sq)
            val scx = center.x + r * 0.06f
            val scy = center.y + r * 0.16f
            pieceShadow.shader = RadialGradient(
                scx, scy, r * 1.04f,
                intArrayOf(palette.pieceShadow.copy(alpha = 0.45f).toArgb(), Color.TRANSPARENT),
                floatArrayOf(0.58f, 1f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(scx, scy, r * 1.04f, pieceShadow)
            val sprite = PieceSprites.get(PieceSprites.Key(p, diameter, palette, glyphStyle, kai)).asAndroidBitmap()
            canvas.drawBitmap(sprite, center.x - (r + 1f), center.y - (r + 1f), bmpPaint)
        }

        // 箭头与招法徽章
        for (arrow in arrows) drawPosterArrow(canvas, g, arrow)
        val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        for (badge in badges) drawPosterBadge(canvas, g, badge, badgeTextPaint)

        canvas.restore()
        return oy + boardRect.bottom
    }

    private fun drawPosterArrow(canvas: Canvas, g: BoardGeometry, arrow: BoardArrow) {
        val shape = ArrowGeometry.build(g.center(arrow.move.from), g.center(arrow.move.to), g.cell, ArrowStyle.shaftHalfWidth(arrow.kind)) ?: return
        val path = Path().apply {
            moveTo(shape.points[0].x, shape.points[0].y)
            for (i in 1 until shape.points.size) lineTo(shape.points[i].x, shape.points[i].y)
            close()
        }
        val (c0, c1) = ArrowStyle.colors(arrow.kind)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            shader = LinearGradient(
                shape.tail.x, shape.tail.y, shape.tip.x, shape.tip.y,
                c0.copy(alpha = 0.84f).toArgb(), c1.copy(alpha = 0.84f).toArgb(),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawPath(path, fill)
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = g.cell * 0.025f
            strokeJoin = Paint.Join.ROUND
            color = Color.argb(165, 255, 255, 255)
        }
        canvas.drawPath(path, stroke)
    }

    private fun drawPosterBadge(canvas: Canvas, g: BoardGeometry, badge: BoardBadge, textPaint: Paint) {
        val center = g.center(badge.square)
        val c = g.cell
        val bx = center.x + c * 0.36f
        val by = center.y - c * 0.36f
        val r = c * 0.21f
        val col = BadgeStyle.color(badge.badge).toArgb()
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = Color.argb(80, 0, 0, 0)
        canvas.drawCircle(bx, by + r * 0.14f, r * 1.06f, p)
        p.color = Color.WHITE
        canvas.drawCircle(bx, by, r * 1.08f, p)
        p.color = col
        canvas.drawCircle(bx, by, r, p)
        val sym = badge.badge.symbol
        textPaint.textSize = if (sym.length >= 2) r * 1.0f else r * 1.28f
        val fm = textPaint.fontMetrics
        canvas.drawText(sym, bx, by - (fm.ascent + fm.descent) / 2f, textPaint)
    }

    private fun drawReviewMetrics(
        canvas: Canvas,
        metrics: List<PosterMetric>,
        t: PosterTheme,
        kai: Typeface,
        sans: Typeface,
        top: Float,
    ) {
        if (metrics.isEmpty()) return
        val left = 72f
        val totalW = WIDTH - 144f
        val gap = 18f
        val cardW = (totalW - gap * (metrics.size - 1)) / metrics.size
        val cardH = 92f

        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = t.cardFill }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
            color = t.cardStroke
        }
        val valPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = kai
            textAlign = Paint.Align.CENTER
            textSize = 36f
        }
        val lblPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = sans
            textAlign = Paint.Align.CENTER
            textSize = 21f
            color = t.inkSecondary
        }

        metrics.forEachIndexed { i, m ->
            val x = left + i * (cardW + gap)
            val rect = RectF(x, top, x + cardW, top + cardH)
            canvas.drawRoundRect(rect, 14f, 14f, fill)
            canvas.drawRoundRect(rect, 14f, 14f, stroke)
            valPaint.color = if (m.emphasize) t.sealRed else t.inkPrimary
            valPaint.textSize = 36f
            while (valPaint.textSize > 24f && valPaint.measureText(m.value) > cardW - 22f) {
                valPaint.textSize -= 2f
            }
            canvas.drawText(m.value, rect.centerX(), top + 48f, valPaint)
            canvas.drawText(m.label, rect.centerX(), top + 78f, lblPaint)
        }
    }

    /** 阶段涨棋体检战报图主体（1080×1560 新中式宣纸/胡桃木数据可视化版式）。 */
    private fun drawGrowthCheckupBody(
        canvas: Canvas,
        payload: SharePosterPayload.GrowthCheckup,
        t: PosterTheme,
        kai: Typeface,
        sans: Typeface,
        sansBold: Typeface,
    ) {
        val left = 72f
        val right = WIDTH - 72f
        val cardFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = t.cardFill }
        val cardStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.6f
            color = t.cardStroke
        }
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = kai
            textSize = 30f
            color = t.inkPrimary
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = sans
            textSize = 21f
            color = t.inkSecondary
        }

        // 1. 顶部 3 项核心体检指标卡
        drawReviewMetrics(canvas, payload.metrics, t, kai, sans, top = 246f)

        // 3A-P3-5: 按弱点数动态收紧弱点卡片高度，多余空间优雅回补给趋势折线图
        val weakCount = payload.topWeaknesses.take(2).size
        val weakH = when (weakCount) {
            0 -> 156f
            1 -> 196f
            else -> 298f
        }
        val extraChartH = when (weakCount) {
            0 -> 92f
            1 -> 64f
            else -> 0f
        }

        // 2. 准确率水墨走势折线卡
        val chartRect = RectF(left, 366f, right, 692f + extraChartH)
        canvas.drawRoundRect(chartRect, 18f, 18f, cardFill)
        canvas.drawRoundRect(chartRect, 18f, 18f, cardStroke)
        canvas.drawText("实战准确率走势", chartRect.left + 30f, chartRect.top + 48f, titlePaint)
        val rightMeta = payload.proFootnote ?: "最近 ${payload.accuracySeries.size} 盘个人复盘"
        subPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText(rightMeta, chartRect.right - 30f, chartRect.top + 46f, subPaint)
        subPaint.textAlign = Paint.Align.LEFT

        val plotLeft = chartRect.left + 74f
        val plotRight = chartRect.right - 38f
        val plotTop = chartRect.top + 84f
        val plotBottom = chartRect.bottom - 44f
        val plotW = plotRight - plotLeft
        val plotH = plotBottom - plotTop

        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.2f
            color = t.cardStroke
            alpha = 175
        }
        val yLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = sans
            textSize = 18f
            textAlign = Paint.Align.RIGHT
            color = t.inkSecondary
        }
        val minVal = 35f
        val maxVal = 100f
        fun yFor(acc: Float): Float {
            val norm = ((acc.coerceIn(minVal, maxVal) - minVal) / (maxVal - minVal))
            return plotBottom - norm * plotH
        }
        for (tick in listOf(40, 60, 80, 100)) {
            val ty = yFor(tick.toFloat())
            canvas.drawLine(plotLeft, ty, plotRight, ty, gridPaint)
            canvas.drawText("$tick%", plotLeft - 12f, ty + 6f, yLabelPaint)
        }

        val pts = payload.accuracySeries
        if (pts.size >= 2) {
            fun xFor(i: Int): Float = plotLeft + (i.toFloat() / (pts.size - 1)) * plotW
            val linePath = Path()
            val areaPath = Path()
            pts.forEachIndexed { i, v ->
                val x = xFor(i)
                val y = yFor(v)
                if (i == 0) {
                    linePath.moveTo(x, y)
                    areaPath.moveTo(x, plotBottom)
                    areaPath.lineTo(x, y)
                } else {
                    linePath.lineTo(x, y)
                    areaPath.lineTo(x, y)
                }
            }
            areaPath.lineTo(xFor(pts.lastIndex), plotBottom)
            areaPath.close()

            val areaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, plotTop, 0f, plotBottom,
                    t.curveRedFill, Color.TRANSPARENT,
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawPath(areaPath, areaPaint)

            val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 4.6f
                strokeJoin = Paint.Join.ROUND
                strokeCap = Paint.Cap.ROUND
                color = t.sealRed
            }
            canvas.drawPath(linePath, strokePaint)

            val dotBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = t.cardFill }
            val dotFg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = t.sealRed }
            val valTag = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = sansBold
                textSize = 20f
                textAlign = Paint.Align.CENTER
                color = t.inkPrimary
            }
            val peakIdx = pts.indices.maxByOrNull { pts[it] } ?: 0
            pts.forEachIndexed { i, v ->
                val x = xFor(i)
                val y = yFor(v)
                val isLast = i == pts.lastIndex
                canvas.drawCircle(x, y, if (isLast) 9.5f else 6.5f, dotBg)
                canvas.drawCircle(x, y, if (isLast) 6.5f else 4.2f, dotFg)
                if (i == 0 || isLast || (i == peakIdx && pts.size >= 4)) {
                    val tx = when {
                        i == 0 -> plotLeft + 34f
                        isLast -> plotRight - 34f
                        else -> x.coerceIn(plotLeft + 34f, plotRight - 34f)
                    }
                    // 3A-P3-5: 首尾点遇陡升/陡降线段时自动落到折线下方，避免百分比与红线重叠
                    val steepIntoAbove = (i == 0 && pts[1] > v + 5f) || (isLast && pts[i - 1] > v + 5f)
                    val ty = when {
                        y < plotTop + 34f -> y + 32f
                        steepIntoAbove && y < plotBottom - 34f -> y + 30f
                        else -> y - 16f
                    }
                    canvas.drawText("${v.roundToInt()}%", tx, ty, valTag)
                }
            }
            // X 轴首尾说明
            val xFoot = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = sans
                textSize = 18f
                color = t.inkSecondary
            }
            canvas.drawText("较早对局", plotLeft, chartRect.bottom - 14f, xFoot)
            xFoot.textAlign = Paint.Align.RIGHT
            canvas.drawText("最近一盘", plotRight, chartRect.bottom - 14f, xFoot)
        } else {
            val singleMsg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = sansBold
                textSize = 24f
                textAlign = Paint.Align.CENTER
                color = t.inkSecondary
            }
            val tip = if (pts.size == 1) "首盘精准度 ${pts[0].roundToInt()}% · 再复盘 2 盘解锁完整走势折线"
            else "再复盘 3 盘解锁完整实战走势折线"
            canvas.drawText(tip, chartRect.centerX(), (plotTop + plotBottom) / 2f + 8f, singleMsg)
        }

        // 3. 三阶段失分分布条
        val phaseTop = chartRect.bottom + 26f
        val phaseRect = RectF(left, phaseTop, right, phaseTop + 180f)
        canvas.drawRoundRect(phaseRect, 18f, 18f, cardFill)
        canvas.drawRoundRect(phaseRect, 18f, 18f, cardStroke)
        canvas.drawText("三阶段失分分布", phaseRect.left + 30f, phaseRect.top + 48f, titlePaint)
        subPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText(
            if (payload.phaseTotalErrors > 0) "累计 ${payload.phaseTotalErrors} 处漏着/大漏" else "全盘零明显漏着",
            phaseRect.right - 30f,
            phaseRect.top + 46f,
            subPaint,
        )
        subPaint.textAlign = Paint.Align.LEFT

        val barL = phaseRect.left + 30f
        val barR = phaseRect.right - 30f
        val barT = phaseRect.top + 74f
        val barB = barT + 30f
        val barW = barR - barL
        val phaseColors = listOf(t.sealRed, t.curveLine, Color.parseColor("#4B6B8A"))
        val phaseLabels = listOf(
            "开局 1~10回" to payload.phaseOpeningPct,
            "中局 11~30回" to payload.phaseMiddlePct,
            "残局 30回+" to payload.phaseEndgamePct,
        )
        val barBgPath = Path().apply { addRoundRect(RectF(barL, barT, barR, barB), 15f, 15f, Path.Direction.CW) }
        canvas.save()
        canvas.clipPath(barBgPath)
        canvas.drawRect(barL, barT, barR, barB, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = t.cardStroke })
        if (payload.phaseTotalErrors > 0) {
            var cx = barL
            phaseLabels.forEachIndexed { idx, (_, pct) ->
                val segW = if (idx == 2) (barR - cx).coerceAtLeast(0f) else barW * (pct / 100f)
                if (segW > 0f) {
                    canvas.drawRect(cx, barT, cx + segW, barB, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = phaseColors[idx] })
                    cx += segW
                }
            }
        }
        canvas.restore()

        val legendY = phaseRect.bottom - 26f
        val legPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = sansBold
            textSize = 22f
            color = t.inkPrimary
        }
        phaseLabels.forEachIndexed { idx, (name, pct) ->
            val lx = barL + idx * (barW / 3f)
            canvas.drawCircle(lx + 9f, legendY - 7f, 8f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = phaseColors[idx] })
            canvas.drawText("$name $pct%", lx + 24f, legendY, legPaint)
        }

        // 4. 头号薄弱环节诊断卡（按弱点数动态贴合高度，消除单弱点底部多余留白）
        val weakTop = phaseRect.bottom + 26f
        val weakRect = RectF(left, weakTop, right, weakTop + weakH)
        canvas.drawRoundRect(weakRect, 18f, 18f, cardFill)
        canvas.drawRoundRect(weakRect, 18f, 18f, cardStroke)
        canvas.drawText("头号弱点与专治处方", weakRect.left + 30f, weakRect.top + 48f, titlePaint)
        subPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText("由实战大漏母题自动归因", weakRect.right - 30f, weakRect.top + 46f, subPaint)
        subPaint.textAlign = Paint.Align.LEFT

        if (payload.topWeaknesses.isEmpty()) {
            val okPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = kai
                textSize = 32f
                textAlign = Paint.Align.CENTER
                color = t.inkPrimary
            }
            canvas.drawText("近期实战发挥稳健，暂无集中战术短板", weakRect.centerX(), weakRect.centerY() + 18f, okPaint)
        } else {
            payload.topWeaknesses.take(2).forEachIndexed { idx, (name, share) ->
                val rowTop = weakRect.top + 78f + idx * 104f
                val accent = if (idx == 0) t.sealRed else t.curveLine
                val pillRect = RectF(weakRect.left + 30f, rowTop, weakRect.left + 102f, rowTop + 36f)
                canvas.drawRoundRect(pillRect, 10f, 10f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent; alpha = 36 })
                val numPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = sansBold
                    textSize = 21f
                    textAlign = Paint.Align.CENTER
                    color = accent
                }
                canvas.drawText("TOP ${idx + 1}", pillRect.centerX(), rowTop + 25f, numPaint)

                val wTitle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = sansBold
                    textSize = 26f
                    color = t.inkPrimary
                }
                canvas.drawText(name, pillRect.right + 16f, rowTop + 27f, wTitle)

                val pctPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = kai
                    textSize = 28f
                    textAlign = Paint.Align.RIGHT
                    color = accent
                }
                canvas.drawText("$share%", weakRect.right - 30f, rowTop + 28f, pctPaint)

                val trackL = weakRect.left + 30f
                val trackR = weakRect.right - 30f
                val trackT = rowTop + 52f
                val trackB = trackT + 16f
                canvas.drawRoundRect(RectF(trackL, trackT, trackR, trackB), 8f, 8f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = t.cardStroke; alpha = 150 })
                val fillR = trackL + (trackR - trackL) * (share.coerceIn(5, 100) / 100f)
                canvas.drawRoundRect(RectF(trackL, trackT, fillR, trackB), 8f, 8f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent })
            }
        }

        // 5. 私教总评
        drawCoachQuote(canvas, payload.coachQuote, t, sans, sansBold, top = weakRect.bottom + 26f, bottom = 1446f)
    }

    private fun drawMiniWinCurve(
        canvas: Canvas,
        curve: List<Float>,
        highlightPly: Int,
        t: PosterTheme,
        top: Float,
        height: Float,
    ) {
        val left = 72f
        val right = WIDTH - 72f
        val rect = RectF(left, top, right, top + height)

        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = t.cardFill }
        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.4f
            color = t.cardStroke
        }
        canvas.drawRoundRect(rect, 12f, 12f, bg)
        canvas.drawRoundRect(rect, 12f, 12f, border)

        val midY = rect.centerY()
        val midPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.2f
            color = t.cardStroke
        }
        canvas.drawLine(rect.left + 12f, midY, rect.right - 12f, midY, midPaint)

        if (curve.size < 2) return
        val padX = 16f
        val padY = 10f
        val plotW = rect.width() - padX * 2
        val plotH = rect.height() - padY * 2

        fun xAt(i: Int) = rect.left + padX + (i.toFloat() / (curve.size - 1)) * plotW
        fun yAt(w: Float) = rect.top + padY + (1f - w.coerceIn(0f, 1f)) * plotH

        val linePath = Path()
        val areaPath = Path()
        curve.forEachIndexed { i, w ->
            val x = xAt(i)
            val y = yAt(w)
            if (i == 0) {
                linePath.moveTo(x, y)
                areaPath.moveTo(x, midY)
                areaPath.lineTo(x, y)
            } else {
                linePath.lineTo(x, y)
                areaPath.lineTo(x, y)
            }
        }
        areaPath.lineTo(xAt(curve.lastIndex), midY)
        areaPath.close()

        // 上半红方优势区填充，下半黑方优势区填充
        canvas.save()
        canvas.clipRect(rect.left, rect.top, rect.right, midY)
        canvas.drawPath(areaPath, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = t.curveRedFill })
        canvas.restore()

        canvas.save()
        canvas.clipRect(rect.left, midY, rect.right, rect.bottom)
        canvas.drawPath(areaPath, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = t.curveBlackFill })
        canvas.restore()

        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
            color = t.curveLine
        }
        canvas.drawPath(linePath, linePaint)

        // 高光转折点标记
        val hi = highlightPly.coerceIn(0, curve.lastIndex)
        val hx = xAt(hi)
        val hy = yAt(curve[hi])
        canvas.drawCircle(hx, hy, 8f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
        canvas.drawCircle(hx, hy, 5.5f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = t.sealRed })
    }

    private fun drawStrikeTags(
        canvas: Canvas,
        tags: List<String>,
        t: PosterTheme,
        sansBold: Typeface,
        centerY: Float,
    ) {
        if (tags.isEmpty()) return
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = sansBold
            textSize = 23f
            color = t.sealRed
        }
        val padH = 22f
        val pillH = 48f
        val gap = 16f
        val widths = tags.map { textPaint.measureText(it) + padH * 2 }
        val totalW = widths.sum() + gap * (tags.size - 1)
        var x = (WIDTH - totalW) / 2f

        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = t.sealFill }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.6f
            color = t.sealRed
            alpha = 180
        }
        val fm = textPaint.fontMetrics
        val baseline = centerY - (fm.ascent + fm.descent) / 2f
        tags.forEachIndexed { idx, tag ->
            val w = widths[idx]
            val rect = RectF(x, centerY - pillH / 2f, x + w, centerY + pillH / 2f)
            canvas.drawRoundRect(rect, 24f, 24f, fill)
            canvas.drawRoundRect(rect, 24f, 24f, stroke)
            canvas.drawText(tag, x + padH, baseline, textPaint)
            x += w + gap
        }
    }

    private fun drawCoachQuote(
        canvas: Canvas,
        quote: String,
        t: PosterTheme,
        sans: Typeface,
        sansBold: Typeface,
        top: Float,
        bottom: Float,
    ) {
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = sans
            textSize = 27f
            color = t.inkPrimary
        }
        val cardWidth = WIDTH - 144f
        val textW = (cardWidth - 64f).roundToInt().coerceAtLeast(100)
        val layout = StaticLayout.Builder.obtain(quote, 0, quote.length, bodyPaint, textW)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(6f, 1.0f)
            .setMaxLines(3)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()

        // 卡片高度随正文行数自适应，消除短句下方的多余空白
        val maxH = (bottom - top).coerceAtLeast(112f)
        val adaptiveH = (56f + layout.height + 24f).coerceIn(112f, maxH)
        val cardTop = top + (maxH - adaptiveH) * 0.4f
        val rect = RectF(72f, cardTop, WIDTH - 72f, cardTop + adaptiveH)

        canvas.drawRoundRect(rect, 16f, 16f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = t.cardFill })
        canvas.drawRoundRect(
            rect, 16f, 16f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 1.5f
                color = t.cardStroke
            },
        )
        // 左侧朱砂竖印线
        canvas.drawRoundRect(
            RectF(rect.left + 16f, rect.top + 18f, rect.left + 23f, rect.bottom - 18f),
            4f, 4f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = t.sealRed },
        )

        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = sansBold
            textSize = 22f
            color = t.sealRed
        }
        canvas.drawText("私教点睛", rect.left + 40f, rect.top + 42f, labelPaint)

        canvas.save()
        canvas.translate(rect.left + 40f, rect.top + 56f)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun drawColophon(canvas: Canvas, t: PosterTheme, kai: Typeface, sans: Typeface) {
        val divY = 1468f
        canvas.drawLine(
            72f, divY, WIDTH - 72f, divY,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                strokeWidth = 1.2f
                color = t.borderInner
            },
        )
        val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = kai
            textSize = 25f
            color = t.inkPrimary
        }
        canvas.drawText("弈阶 · 离线象棋私教", 72f, 1506f, brandPaint)

        val tailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = sans
            textSize = 21f
            textAlign = Paint.Align.RIGHT
            color = t.inkSecondary
        }
        canvas.drawText("纯离线 Pikafish 引擎 · 零广告", WIDTH - 72f, 1505f, tailPaint)
    }

    // ---------------------------------------------------------------- 文件导出 / 分享 / 相册保存

    /** 写入应用专属缓存目录 `cacheDir/share_cards/`，清理陈旧文件，返回 File + FileProvider Uri。 */
    suspend fun writeToShareCache(context: Context, bitmap: Bitmap, filePrefix: String): Pair<File, Uri> =
        withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, CACHE_SUBDIR).apply { mkdirs() }
            cleanupStaleCache(dir)
            val safePrefix = filePrefix.replace(Regex("[^a-zA-Z0-9_-]"), "").ifEmpty { "poster" }
            val file = File(dir, "yijie_${safePrefix}_${System.currentTimeMillis()}.png")
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                out.flush()
            }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            file to uri
        }

    fun launchSystemShare(context: Context, uri: Uri, title: String = "分享弈阶战报图") {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, title).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    /** 零存储权限写入系统相册 `Pictures/YiJie/`（Android 10+ MediaStore 标准接口）。 */
    suspend fun saveToGallery(context: Context, bitmap: Bitmap, filePrefix: String): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val fileName = "YiJie_${filePrefix}_${System.currentTimeMillis()}.png"
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/YiJie")
                        put(MediaStore.Images.Media.IS_PENDING, 1)
                    }
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@runCatching false
                resolver.openOutputStream(uri)?.use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                    out.flush()
                } ?: return@runCatching false
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                    resolver.update(uri, done, null, null)
                }
                true
            }.getOrDefault(false)
        }

    private fun cleanupStaleCache(dir: File) {
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".png") } ?: return
        val cutoff = System.currentTimeMillis() - 24L * 60 * 60 * 1000
        val sorted = files.sortedByDescending { it.lastModified() }
        sorted.forEachIndexed { idx, f ->
            if (idx >= MAX_CACHE_FILES || f.lastModified() < cutoff) f.delete()
        }
    }
}
