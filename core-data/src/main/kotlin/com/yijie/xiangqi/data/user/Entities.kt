package com.yijie.xiangqi.data.user

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.yijie.xiangqi.training.fsrs.CardKind
import com.yijie.xiangqi.training.fsrs.MemoryState

/** 卡片来源（cards.source）。 */
object CardSources {
    const val LINE = "line"
    const val TRAP = "trap"
    const val PUZZLE = "puzzle"
    const val ENDGAME = "endgame"
    const val MISTAKE = "mistake"
    const val REPERTOIRE = "repertoire"
}

/**
 * 允许计入个人涨棋体检、走势曲线与实战错题的对局来源（严禁混入名局库、课程与打谱研究）。
 */
object PersonalGameSources {
    val ALL: Set<String> = setOf("sparring", "exam", "import", "paste", "clipboard", "share_link", "file")
    val LIST: List<String> = ALL.toList()
    fun isPersonal(source: String): Boolean = source in ALL
}

/** 错题来源（mistakes.origin）。 */
object MistakeOrigins {
    const val GAME = "game"
    const val REVIEW = "review"
    const val OCR = "ocr"
    const val EDITOR = "editor"
    const val SURVIVAL = "survival"

    /** 是否属于实战/识盘/摆盘/连杀复仇类高优错题（优先进入首页「昨日大漏复仇战」）。 */
    fun isCombatRevenge(origin: String): Boolean =
        origin == GAME || origin == OCR || origin == EDITOR || origin == SURVIVAL
}

/**
 * FSRS 卡片：一张卡 = 一个局面 + 期望着法。
 * fen/expectedMove 为实际朝向；mirrored 表示本卡是知识库原线的左右镜像版本（镜像训练）。
 */
@Entity(
    tableName = "cards",
    indices = [
        Index(value = ["source", "source_id", "step", "mirrored"], unique = true),
        Index(value = ["due"]),
        Index(value = ["kind"]),
        Index(value = ["position_key"]),
    ],
)
data class CardEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** [CardKind.name]。 */
    val kind: String,
    val source: String,
    @ColumnInfo(name = "source_id") val sourceId: Long,
    /** 在来源线中的半回合序号（puzzle/endgame 为 0）。 */
    val step: Int = 0,
    val title: String,
    val fen: String,
    /** 规范 Zobrist 键（min(key, mirrorKey)），用于与开局 DAG、错题关联。 */
    @ColumnInfo(name = "position_key") val positionKey: Long,
    /** 期望着法（UCI，实际朝向）。 */
    @ColumnInfo(name = "expected_move") val expectedMove: String,
    /** 同样可接受的着法（空格分隔 UCI），如开局中同等优秀的分支。 */
    @ColumnInfo(name = "alt_moves") val altMoves: String = "",
    val mirrored: Boolean = false,
    /** 作答方 "red"/"black"。 */
    @ColumnInfo(name = "user_side") val userSide: String,
    /** 在用户段位下的遭遇率 0..1。 */
    @ColumnInfo(name = "encounter_freq") val encounterFreq: Double = 0.5,
    /** 走错时的局势骤降（cp）与胜率骤降（0..1）。 */
    @ColumnInfo(name = "cp_drop") val cpDrop: Int = 0,
    @ColumnInfo(name = "wdl_drop") val wdlDrop: Double = 0.0,
    /** 题目难度分（战术题 rating；其余为 0）。 */
    @ColumnInfo(name = "item_rating") val itemRating: Int = 0,
    val stability: Double = 0.0,
    val difficulty: Double = 0.0,
    val reps: Int = 0,
    val lapses: Int = 0,
    @ColumnInfo(name = "last_review") val lastReview: Long = 0,
    val due: Long = 0,
    /** 指数滑动平均作答用时（ms）。 */
    @ColumnInfo(name = "mean_latency_ms") val meanLatencyMs: Long = 0,
    val suspended: Boolean = false,
    @ColumnInfo(name = "created_at") val createdAt: Long = 0,
) {
    val cardKind: CardKind get() = CardKind.valueOf(kind)
    val memory: MemoryState get() = MemoryState(stability, difficulty, reps, lapses, lastReview, due)
    val acceptedMoves: Set<String> get() = (listOf(expectedMove) + altMoves.split(' ').filter { it.isNotEmpty() }).toSet()

    fun withMemory(m: MemoryState): CardEntity =
        copy(stability = m.stability, difficulty = m.difficulty, reps = m.reps, lapses = m.lapses, lastReview = m.lastReview, due = m.due)
}

/** 复习日志（每次作答一行）。 */
@Entity(
    tableName = "review_logs",
    indices = [Index(value = ["card_id"]), Index(value = ["at"]), Index(value = ["kind", "at"])],
)
data class ReviewLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "card_id") val cardId: Long,
    val kind: String,
    val at: Long,
    /** FSRS 评分 1..4。 */
    val rating: Int,
    val correct: Boolean,
    @ColumnInfo(name = "latency_ms") val latencyMs: Long,
    @ColumnInfo(name = "cp_loss") val cpLoss: Int? = null,
    @ColumnInfo(name = "played_move") val playedMove: String? = null,
    @ColumnInfo(name = "item_rating") val itemRating: Int = 0,
    @ColumnInfo(name = "timed_out") val timedOut: Boolean = false,
    @ColumnInfo(name = "stability_after") val stabilityAfter: Double,
    @ColumnInfo(name = "due_after") val dueAfter: Long,
)

/** 用户开局库：一条线（来自推荐套餐、知识库、OBK 导入或手动编辑）。 */
@Entity(
    tableName = "repertoire",
    indices = [Index(value = ["source", "source_ref"], unique = true), Index(value = ["preset"])],
)
data class RepertoireEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** 用户执的一方 "red"/"black"。 */
    val side: String,
    @ColumnInfo(name = "start_fen") val startFen: String,
    /** 空格分隔 UCI。 */
    val moves: String,
    val chinese: String = "",
    val notes: String = "",
    @ColumnInfo(name = "system_id") val systemId: String? = null,
    /** 套餐标签 "L7|red"（非套餐为 null）。 */
    val preset: String? = null,
    /** "knowledge" / "obk" / "import" / "user"。 */
    val source: String,
    /** 来源内唯一引用（知识库 line id、OBK 文件名+序号等），配合 source 去重。 */
    @ColumnInfo(name = "source_ref") val sourceRef: String,
    /** 被用户剪枝（不再出卡、不在陪练中使用）。 */
    val pruned: Boolean = false,
    @ColumnInfo(name = "created_at") val createdAt: Long = 0,
    @ColumnInfo(name = "updated_at") val updatedAt: Long = 0,
)

/** 导入开局库（OBK 等）的逐着统计，规范朝向存储，可作为用户侧 OpeningSource。 */
@Entity(
    tableName = "repertoire_moves",
    indices = [Index(value = ["book", "position_key", "move"], unique = true), Index(value = ["position_key"])],
)
data class RepertoireMoveEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** 导入书名（文件名）。 */
    val book: String,
    @ColumnInfo(name = "position_key") val positionKey: Long,
    /** 规范朝向局面 FEN。 */
    val fen: String,
    /** 规范朝向 UCI。 */
    val move: String,
    @ColumnInfo(name = "to_key") val toKey: Long,
    val score: Int? = null,
    val win: Int = 0,
    val draw: Int = 0,
    val loss: Int = 0,
    val memo: String? = null,
)

/** 用户对局（陪练、考试、导入）及其复盘结果。 */
@Entity(tableName = "user_games", indices = [Index(value = ["played_at"]), Index(value = ["source"])])
data class UserGameEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val red: String,
    val black: String,
    /** "1-0" / "0-1" / "1/2-1/2" / "*"。 */
    val result: String,
    @ColumnInfo(name = "start_fen") val startFen: String,
    /** 主线着法（空格分隔 UCI）。 */
    val moves: String,
    /** 原始或导出的 PGN（含变着与注释）。 */
    val pgn: String? = null,
    /** "sparring" / "exam" / "import" / "master"。 */
    val source: String,
    /** 用户执的一方（导入对局为 null）。 */
    @ColumnInfo(name = "user_side") val userSide: String? = null,
    /** 陪练段位（Rank.name）。 */
    val rank: String? = null,
    val style: String? = null,
    @ColumnInfo(name = "played_at") val playedAt: Long,
    /** 复盘结果 JSON（[GameAnalysisJson]）。 */
    @ColumnInfo(name = "analysis_json") val analysisJson: String? = null,
    /** 用户一方准确率 0..100 与平均 cp 损失。 */
    val accuracy: Double? = null,
    val acpl: Int? = null,
    /** 等效段位标签，如 "业7+"。 */
    val performance: String? = null,
)

/** 错题本：一个局面上的一次错着。 */
@Entity(
    tableName = "mistakes",
    indices = [Index(value = ["position_key", "played"], unique = true), Index(value = ["created_at"])],
)
data class MistakeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fen: String,
    @ColumnInfo(name = "position_key") val positionKey: Long,
    val played: String,
    val best: String?,
    @ColumnInfo(name = "cp_loss") val cpLoss: Int,
    @ColumnInfo(name = "win_drop") val winDrop: Double = 0.0,
    /** "review"（卡片作答）/ "game"（对局复盘）。 */
    val origin: String,
    @ColumnInfo(name = "game_id") val gameId: Long? = null,
    @ColumnInfo(name = "card_id") val cardId: Long? = null,
    val ply: Int = 0,
    val explanation: String = "",
    val count: Int = 1,
    val resolved: Boolean = false,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "last_at") val lastAt: Long,
)

/** 每日统计（热力图）。day = 本地时区 epochDay。 */
@Entity(tableName = "daily_stats")
data class DailyStatEntity(
    @PrimaryKey val day: Long,
    val reviews: Int = 0,
    val correct: Int = 0,
    @ColumnInfo(name = "new_cards") val newCards: Int = 0,
    @ColumnInfo(name = "study_ms") val studyMs: Long = 0,
    val games: Int = 0,
    val puzzles: Int = 0,
    val mistakes: Int = 0,
)

/** 段位晋级考试。results 为逗号分隔的 1/0.5/0。 */
@Entity(tableName = "exams", indices = [Index(value = ["started_at"])])
data class ExamEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "target_rank") val targetRank: String,
    @ColumnInfo(name = "started_at") val startedAt: Long,
    @ColumnInfo(name = "finished_at") val finishedAt: Long? = null,
    val results: String = "",
    @ColumnInfo(name = "game_ids") val gameIds: String = "",
    val passed: Boolean? = null,
    /** 报名时的雷达（JSON：维度 → 分数）。 */
    @ColumnInfo(name = "radar_json") val radarJson: String = "{}",
) {
    val resultList: List<Double> get() = results.split(',').mapNotNull { it.trim().toDoubleOrNull() }
}

/** 武器库：从云库/引擎收藏的冷门强着。 */
@Entity(tableName = "weapons", indices = [Index(value = ["position_key", "move"], unique = true)])
data class WeaponEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fen: String,
    @ColumnInfo(name = "position_key") val positionKey: Long,
    /** 实际朝向 UCI。 */
    val move: String,
    val chinese: String,
    val note: String = "",
    /** 云库分（走子方视角）、云库 rank、胜率%。 */
    val score: Int? = null,
    @ColumnInfo(name = "cloud_rank") val cloudRank: Int? = null,
    val winrate: Double? = null,
    /** "chessdb" / "engine" / "obk"。 */
    val source: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)
