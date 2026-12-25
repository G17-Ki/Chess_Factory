package com.yijie.xiangqi.ocr

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Piece
import com.yijie.xiangqi.core.PieceType
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.PositionIssue
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.core.Square
import kotlin.math.exp

/**
 * 端侧识盘后处理结果（纯数据，无 Android 依赖，可全量 JVM 单测）。
 */
data class BoardOcrDecoded(
    /** 还原至标准红下黑上视角后的 FEN（默认红先，用户在摆盘页一键可切换黑先）。 */
    val fen: String,
    /** 需琥珀警戒环诚实标注的棋盘格集合（使用核心库 Square 编码 `rank * 9 + file`）。 */
    val uncertainSquares: Set<Int>,
    /** 规则合法性诊断（含越宫/过河/将帅数量等）。 */
    val issues: List<PositionIssue>,
    /** 是否检测到截屏为“黑下红上”并自动完成了 180° 旋转还原。 */
    val autoFlipped: Boolean,
    /** 识别到的棋子总数。 */
    val pieceCount: Int,
    /** 90 格 Top-1 置信度均值（用于诊断与日志）。 */
    val meanConfidence: Float,
)

/**
 * Stage 3 & Stage 4：Softmax 概率解算、黑下红上 180° 自动翻转还原、
 * 诚实双阈值置信度门控与规则/子力上限软校验。
 */
object BoardOcrPostProcessor {
    const val NUM_CLASSES = 15
    const val TOP1_THRESHOLD = 0.85f
    const val MARGIN_THRESHOLD = 0.30f

    /** 模型输出类索引（0..14）→ 核心库 Piece 编码（与 Python model.py 严格一致）。 */
    val CLASS_TO_PIECE: IntArray = intArrayOf(
        Piece.EMPTY,
        Piece.R_KING,
        Piece.R_ADVISOR,
        Piece.R_ELEPHANT,
        Piece.R_HORSE,
        Piece.R_ROOK,
        Piece.R_CANNON,
        Piece.R_PAWN,
        Piece.B_KING,
        Piece.B_ADVISOR,
        Piece.B_ELEPHANT,
        Piece.B_HORSE,
        Piece.B_ROOK,
        Piece.B_CANNON,
        Piece.B_PAWN,
    )

    fun decode(logits90x15: FloatArray): BoardOcrDecoded {
        require(logits90x15.size == 90 * NUM_CLASSES) { "Expected 1350 logits, got ${logits90x15.size}" }

        // 1. 逐格 Softmax
        val probs = Array(90) { FloatArray(NUM_CLASSES) }
        val preds = IntArray(90)
        val top1s = FloatArray(90)
        val margins = FloatArray(90)
        for (i in 0 until 90) {
            val base = i * NUM_CLASSES
            var maxL = Float.NEGATIVE_INFINITY
            for (c in 0 until NUM_CLASSES) {
                val v = logits90x15[base + c]
                if (v > maxL) maxL = v
            }
            var sumE = 0f
            val pRow = probs[i]
            for (c in 0 until NUM_CLASSES) {
                val e = exp((logits90x15[base + c] - maxL).toDouble()).toFloat()
                pRow[c] = e
                sumE += e
            }
            var bestC = 0
            var best1 = -1f
            var best2 = -1f
            val inv = if (sumE > 0f) 1f / sumE else 1f
            for (c in 0 until NUM_CLASSES) {
                val p = pRow[c] * inv
                pRow[c] = p
                if (p > best1) {
                    best2 = best1
                    best1 = p
                    bestC = c
                } else if (p > best2) {
                    best2 = p
                }
            }
            preds[i] = bestC
            top1s[i] = best1
            margins[i] = (best1 - best2).coerceAtLeast(0f)
        }

        // 2. 多特征“黑下红上”180° 自动方向投票（将帅 + 士象 + 兵卒半区分布）
        val autoFlipped = detectBlackAtBottom(preds, top1s)

        // 3. 映射视觉格 (row=0..9 从上到下, col=0..8 从左到右) → 象棋内核 Square (rank=9-row, file=col)
        val board = IntArray(Square.COUNT)
        val uncertain = LinkedHashSet<Int>()
        var pieceCount = 0
        var confSum = 0f
        for (visIdx in 0 until 90) {
            val srcIdx = if (autoFlipped) 89 - visIdx else visIdx
            val row = visIdx / 9
            val col = visIdx % 9
            val sq = Square.of(col, 9 - row)
            val cls = preds[srcIdx]
            val piece = CLASS_TO_PIECE[cls]
            board[sq] = piece
            if (piece != Piece.EMPTY) pieceCount++
            val t1 = top1s[srcIdx]
            val mg = margins[srcIdx]
            confSum += t1
            // Stage 4 诚实双阈值门控：不确定的宁可标琥珀环，绝不装懂乱猜
            if (t1 < TOP1_THRESHOLD || mg < MARGIN_THRESHOLD) {
                uncertain.add(sq)
            }
        }

        val pos = Position.fromBoard(board, Side.RED)
        val issues = Fen.diagnose(pos)

        // 4. 合并规则冲突格 + 子力超限软校验（如识别出 3 个黑车或 2 个红帅，把同类棋子标黄待核）
        for (issue in issues) {
            issue.square?.let { uncertain.add(it) }
        }
        for (side in Side.entries) {
            for (type in PieceType.entries) {
                val cnt = pos.count(side, type)
                if (cnt > Fen.maxCount(type)) {
                    val target = Piece.of(side, type)
                    for (sq in 0 until Square.COUNT) {
                        if (board[sq] == target) uncertain.add(sq)
                    }
                }
            }
        }

        return BoardOcrDecoded(
            fen = Fen.format(pos),
            uncertainSquares = uncertain,
            issues = issues,
            autoFlipped = autoFlipped,
            pieceCount = pieceCount,
            meanConfidence = confSum / 90f,
        )
    }

    /** 投票判断截屏是否为执黑在下的 180° 视角（红帅/仕/相在上半盘、黑将/士/象在下半盘）。 */
    fun detectBlackAtBottom(preds: IntArray, confs: FloatArray): Boolean {
        var scoreBlackBottom = 0f
        for (idx in 0 until 90) {
            val cls = preds[idx]
            val conf = confs[idx]
            if (cls == 0 || conf < 0.45f) continue
            val row = idx / 9
            val inTopHalf = row <= 4
            val isRed = cls in 1..7
            val pType = if (isRed) cls else cls - 7 // 1=K, 2=A, 3=B, 4=N, 5=R, 6=C, 7=P
            val weight = when (pType) {
                1 -> 10.0f * conf
                2, 3 -> 5.0f * conf
                7 -> 1.2f * conf
                else -> 0.25f * conf
            }
            if (isRed) {
                scoreBlackBottom += if (inTopHalf) weight else -weight
            } else {
                scoreBlackBottom += if (inTopHalf) -weight else weight
            }
        }
        return scoreBlackBottom > 0.5f
    }
}
