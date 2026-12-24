package com.yijie.xiangqi.training

import com.yijie.xiangqi.engine.SearchLimit
import com.yijie.xiangqi.engine.SearchResult

/** 业余段位 业5~业9 与其陪练参数（见 docs/ARCHITECTURE.md §5）。 */
enum class Rank(
    val label: String,
    val nodes: Long,
    val multiPv: Int,
    /** softmax 温度（期望得分单位）。 */
    val temperature: Double,
    /** 失误基率 b_r。 */
    val blunderBase: Double,
    /** 开局人类频率指数 α_r 与 cp 容忍 τ_r。 */
    val alpha: Double,
    val tauCp: Double,
    /** 一定不会漏掉的杀棋步数。 */
    val protectMate: Int,
    /** 期望平均 cp 损失（校准目标）。 */
    val targetAcpl: Int,
    /** 失误时可能选中的最大期望得分损失（段位越高，失误越“轻”）。 */
    val blunderMaxLoss: Double,
) {
    L5("业5", 12_000, 8, 0.060, 0.22, 0.85, 220.0, 1, 95, 0.40),
    L6("业6", 30_000, 8, 0.040, 0.15, 0.90, 160.0, 1, 70, 0.32),
    L7("业7", 80_000, 7, 0.025, 0.10, 1.00, 110.0, 3, 48, 0.25),
    L8("业8", 200_000, 6, 0.014, 0.06, 1.00, 75.0, 3, 32, 0.18),
    L9("业9", 600_000, 6, 0.007, 0.03, 1.00, 50.0, 5, 20, 0.12);

    val level: Int get() = ordinal + 5
    val next: Rank? get() = entries.getOrNull(ordinal + 1)

    companion object {
        fun ofLevel(level: Int): Rank = entries[(level - 5).coerceIn(0, entries.size - 1)]
    }
}

enum class Style(val label: String) { AGGRESSIVE("进攻型"), SOLID("稳健型"), TRAPPY("陷阱型") }

/** 引擎搜索抽象：App 端由 PikafishManager 实现，宿主机由 UciEngine 实现。 */
fun interface Searcher {
    suspend fun search(fen: String, limit: SearchLimit, multiPv: Int): SearchResult
}
