package com.yijie.xiangqi.data.knowledge

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.db.SqlDb
import com.yijie.xiangqi.data.db.SqlRow
import com.yijie.xiangqi.data.util.LruCache
import com.yijie.xiangqi.training.Rank
import com.yijie.xiangqi.training.opening.BookEdgeRow
import com.yijie.xiangqi.training.opening.BookPositionRow
import com.yijie.xiangqi.training.opening.OpeningGraph
import com.yijie.xiangqi.training.opening.OpeningSource
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.io.Closeable
import kotlin.random.Random

/** 知识库结构与读取端不兼容。 */
class KnowledgeSchemaException(msg: String) : IllegalStateException(msg)

/** 各表行数（设置页“数据”与调试用）。 */
data class KnowledgeStats(
    val positions: Int,
    val edges: Int,
    val lines: Int,
    val traps: Int,
    val puzzles: Int,
    val endgames: Int,
    val games: Int,
)

/**
 * 只读知识库 `xiangqi_knowledge.db` 的类型化查询（结构见 tools/data_pipeline 的 KnowledgeSchema）。
 * 同时实现 [OpeningSource]，带 LRU 缓存，供 [OpeningGraph] 与陪练开局选着使用。
 *
 * 所有方法是同步阻塞的 SQLite 读取，调用方应在 Dispatchers.IO 上调用（Repository 层负责切线程）。
 */
class KnowledgeBase(private val db: SqlDb, cacheSize: Int = 4096) : OpeningSource, Closeable {

    private val positionCache = LruCache<Long, Optional<BookPositionRow>>(cacheSize)
    private val edgeCache = LruCache<Long, List<BookEdgeRow>>(cacheSize)

    /** 包装可空值，使“不存在”也能被缓存。 */
    data class Optional<T>(val value: T?)

    init {
        validate(db)
    }

    val graph: OpeningGraph by lazy { OpeningGraph(this) }

    val meta: KnowledgeMeta by lazy {
        KnowledgeMeta(db.query("SELECT key, value FROM meta") { it.string(0)!! to (it.string(1) ?: "") }.toMap())
    }

    // ---------------------------------------------------------------- 开局 DAG

    override fun position(key: Long): BookPositionRow? = positionCache.getOrPut(key) {
        Optional(
            db.queryOne(
                "SELECT key, fen, eval_cp, wdl_w, wdl_d, wdl_l, depth, best, games FROM positions WHERE key = ?",
                listOf(key),
            ) { r ->
                val wdl = if (r.isNull(3) || r.isNull(4) || r.isNull(5)) null else intArrayOf(r.int(3), r.int(4), r.int(5))
                BookPositionRow(r.long(0), r.string(1)!!, r.intOrNull(2), wdl, r.int(6), r.string(7), r.int(8))
            },
        )
    }.value

    override fun edges(fromKey: Long): List<BookEdgeRow> = edgeCache.getOrPut(fromKey) {
        db.query(
            "SELECT from_key, to_key, move, name, eco, games, pct, cp_loss, system_id FROM edges WHERE from_key = ? ORDER BY games DESC, id",
            listOf(fromKey),
        ) { r -> BookEdgeRow(r.long(0), r.long(1), r.string(2)!!, r.string(3), r.string(4), r.int(5), r.double(6), r.intOrNull(7), r.string(8)) }
    }

    /** 含胜和负统计的完整边。 */
    fun edgesDetailed(fromKey: Long): List<KnowledgeEdge> =
        db.query("SELECT $EDGE_COLS FROM edges WHERE from_key = ? ORDER BY games DESC, id", listOf(fromKey), ::edge)

    val cacheHits: Long get() = positionCache.hits + edgeCache.hits
    val cacheMisses: Long get() = positionCache.misses + edgeCache.misses

    // ---------------------------------------------------------------- 体系与开局线

    fun systems(): List<OpeningSystem> =
        db.query("SELECT id, name, blurb, games, sort FROM systems ORDER BY sort, id") {
            OpeningSystem(it.string(0)!!, it.string(1)!!, it.string(2)!!, it.int(3), it.int(4))
        }

    fun system(id: String): OpeningSystem? =
        db.queryOne("SELECT id, name, blurb, games, sort FROM systems WHERE id = ?", listOf(id)) {
            OpeningSystem(it.string(0)!!, it.string(1)!!, it.string(2)!!, it.int(3), it.int(4))
        }

    /** 按体系 / 类型 / 套餐筛选开局线（参数为 null 表示不筛选）。 */
    fun lines(systemId: String? = null, kind: String? = null, preset: LinePreset? = null, limit: Int = 1000): List<BookLine> {
        val where = ArrayList<String>()
        val args = ArrayList<Any?>()
        if (systemId != null) { where += "system_id = ?"; args += systemId }
        if (kind != null) { where += "kind = ?"; args += kind }
        if (preset != null) { where += "preset = ?"; args += preset.dbValue }
        args += limit
        return db.query("SELECT $LINE_COLS FROM lines ${whereClause(where)} ORDER BY games DESC, id LIMIT ?", args, ::line)
    }

    fun line(id: Long): BookLine? = db.queryOne("SELECT $LINE_COLS FROM lines WHERE id = ?", listOf(id), ::line)

    /** 课程树中某线的子线。 */
    fun childLines(parentId: Long): List<BookLine> =
        db.query("SELECT $LINE_COLS FROM lines WHERE parent_id = ? ORDER BY games DESC, id", listOf(parentId), ::line)

    /** 骨架（每体系 5~10 条最重要的主干）。 */
    fun skeletons(systemId: String? = null): List<BookLine> = lines(systemId, LineKinds.SKELETON)

    /** 业 r 先/后手推荐套餐。 */
    fun presetLines(rank: Rank, side: Side): List<BookLine> = lines(preset = LinePreset(rank, side))

    // ---------------------------------------------------------------- 视频课程

    /** 知识库是否带课程表（旧版知识库没有）。 */
    val hasCourses: Boolean by lazy { "course_lessons" in db.tables() && "course_vars" in db.tables() }
    private val hasCourseVarMeta: Boolean by lazy { hasCourses && "branch_ply" in db.columns("course_vars") }
    private val hasCoursePos: Boolean by lazy { hasCourses && "course_pos" in db.tables() }

    fun courseLessons(course: String? = null): List<CourseLesson> {
        if (!hasCourses) return emptyList()
        val where = if (course != null) "WHERE c.course = ?" else ""
        val args: List<Any?> = if (course != null) listOf(course) else emptyList()
        return db.query("SELECT $LESSON_COLS FROM course_lessons c $where ORDER BY c.seq", args, ::lesson)
    }

    fun courseLesson(id: String): CourseLesson? =
        if (!hasCourses) null else db.queryOne("SELECT $LESSON_COLS FROM course_lessons c WHERE c.id = ?", listOf(id), ::lesson)

    /** 某讲的逐着变化（按讲解顺序）。 */
    fun courseVariations(lessonId: String): List<CourseVariation> {
        if (!hasCourses) return emptyList()
        return queryCourseVars("WHERE v.lesson_id = ? ORDER BY v.sort", listOf(lessonId))
    }

    /** 全部课程变化（可按开局体系过滤），按课程顺序与变化顺序返回。 */
    fun allCourseVariations(systemId: String? = null): List<CourseVariation> {
        if (!hasCourses) return emptyList()
        val where = if (systemId != null) "WHERE l.system_id = ?" else ""
        val args: List<Any?> = if (systemId != null) listOf(systemId) else emptyList()
        return queryCourseVars("$where ORDER BY c.seq, v.sort", args)
    }

    /** 按课程名称（对应 `course_lessons.course`）读取该课程系列的全部逐着变化，按讲次与变例顺序返回。 */
    fun courseVariationsByCourse(course: String): List<CourseVariation> {
        if (!hasCourses) return emptyList()
        return queryCourseVars("WHERE c.course = ? ORDER BY c.seq, v.sort", listOf(course))
    }

    /** 某条线路（lines.id）对应的课程变化（若该线来自视频课程）。 */
    fun courseVariationByLineId(lineId: Long): CourseVariation? {
        if (!hasCourses) return null
        return queryCourseVars("WHERE v.line_id = ? LIMIT 1", listOf(lineId)).firstOrNull()
    }

    private fun queryCourseVars(tailSql: String, args: List<Any?>): List<CourseVariation> {
        val cols = if (hasCourseVarMeta) {
            "v.id, v.lesson_id, v.line_id, v.parent_id, v.title, v.start_sec, v.end_sec, v.quote, v.explanation, v.sort, v.branch_ply, v.verification"
        } else {
            "v.id, v.lesson_id, v.line_id, v.parent_id, v.title, v.start_sec, v.end_sec, v.quote, v.explanation, v.sort, 0, 'video'"
        }
        val sql = "SELECT $cols FROM course_vars v JOIN course_lessons c ON c.id = v.lesson_id JOIN lines l ON l.id = v.line_id $tailSql"
        val raw = db.query(sql, args) { r ->
            arrayOf<Any?>(
                r.string(0), r.string(1), r.long(2), r.string(3), r.string(4),
                r.intOrNull(5), r.intOrNull(6), r.string(7), r.string(8), r.int(9), r.int(10), r.string(11) ?: "video",
            )
        }
        return raw.mapNotNull { a ->
            val line = line(a[2] as Long) ?: return@mapNotNull null
            CourseVariation(
                id = a[0] as String, lessonId = a[1] as String, line = line, parentId = a[3] as String?, title = a[4] as String,
                startSec = a[5] as Int?, endSec = a[6] as Int?, quote = a[7] as String?, explanation = a[8] as String?, sort = a[9] as Int,
                branchPly = a[10] as Int, verification = a[11] as String,
            )
        }
    }

    /** 规范局面 [posKey] 在课程中的命中列表（供变例星图标注课程推荐着并直达视频讲解）。 */
    fun courseMatchesAt(posKey: Long): List<CoursePositionHit> {
        if (!hasCoursePos) return emptyList()
        val verCol = if (hasCourseVarMeta) "v.verification" else "'video'"
        return db.query(
            """SELECT c.id, c.title, c.chapter, v.id, v.title, v.line_id, p.ply,
               (CASE WHEN trim(l.moves) = '' THEN 0 ELSE length(trim(l.moves)) - length(replace(trim(l.moves), ' ', '')) + 1 END),
               p.next_move, v.start_sec, $verCol
               FROM course_pos p
               JOIN course_vars v ON v.id = p.var_id
               JOIN course_lessons c ON c.id = v.lesson_id
               JOIN lines l ON l.id = v.line_id
               WHERE p.pos_key = ?
               ORDER BY c.seq, v.sort""",
            listOf(posKey),
        ) { r ->
            val lessonId = r.string(0)!!
            CoursePositionHit(
                lessonId = lessonId,
                lessonNumber = lessonId.removePrefix("C"),
                lessonTitle = r.string(1)!!,
                chapter = r.string(2).orEmpty(),
                varId = r.string(3)!!,
                varTitle = r.string(4)!!,
                lineId = r.long(5),
                ply = r.int(6),
                totalPlies = r.int(7),
                nextMoveUci = r.string(8),
                startSec = r.intOrNull(9),
                verification = r.string(10) ?: "video",
            )
        }
    }

    // ---------------------------------------------------------------- 飞刀

    /**
     * @param trapper 设陷方；null 表示双方
     * @param minStars 最低杀伤星级（1..5）
     * @param rank 若给出则按该段位遭遇率降序，否则按骤降分差降序
     */
    fun traps(systemId: String? = null, trapper: Side? = null, minStars: Int = 1, rank: Rank? = null, limit: Int = 500): List<Trap> {
        val where = ArrayList<String>()
        val args = ArrayList<Any?>()
        if (systemId != null) { where += "system_id = ?"; args += systemId }
        if (trapper != null) { where += "trapper = ?"; args += sideValue(trapper) }
        if (minStars > 1) { where += "cp_drop >= ?"; args += Trap.minCpDropForStars(minStars) }
        val order = if (rank != null) "freq_l${rank.level} DESC, cp_drop DESC, id" else "cp_drop DESC, id"
        args += limit
        return db.query("SELECT $TRAP_COLS FROM traps ${whereClause(where)} ORDER BY $order LIMIT ?", args, ::trap)
    }

    fun trap(id: Long): Trap? = db.queryOne("SELECT $TRAP_COLS FROM traps WHERE id = ?", listOf(id), ::trap)

    // ---------------------------------------------------------------- 四层盘面反查（左右镜像自动对齐，零数据库迁移）

    private data class TrapIndexEntry(
        val trap: Trap,
        val stage: TrapHitStage,
        val rawKey: Long,
        val rawMirrorKey: Long,
    )

    /** 懒加载 321 把飞刀双阶段 canonicalKey 内存索引（仅建一次，< 5ms）。 */
    private val trapKeyIndex: Map<Long, List<TrapIndexEntry>> by lazy {
        val map = HashMap<Long, MutableList<TrapIndexEntry>>(1024)
        for (t in traps(limit = 2000)) {
            val setupPos = runCatching { Fen.parse(t.setupFen, strict = false) }.getOrNull() ?: continue
            map.getOrPut(setupPos.canonicalKey) { ArrayList(2) } += TrapIndexEntry(
                trap = t,
                stage = TrapHitStage.ON_SETUP,
                rawKey = setupPos.key,
                rawMirrorKey = setupPos.mirrorKey,
            )
            if (setupPos.isLegal(t.bait)) {
                val baitPos = setupPos.copy().also { it.makeMove(t.bait) }
                map.getOrPut(baitPos.canonicalKey) { ArrayList(2) } += TrapIndexEntry(
                    trap = t,
                    stage = TrapHitStage.AFTER_BAIT,
                    rawKey = baitPos.key,
                    rawMirrorKey = baitPos.mirrorKey,
                )
            }
        }
        map
    }

    /** O(1) 镜像无关飞刀反查（同时覆盖设伏前 ON_SETUP 与贪吃/误走后 AFTER_BAIT）。 */
    fun lookupTraps(pos: Position, backPlies: Int = 0): List<TrapPositionHit> {
        val entries = trapKeyIndex[pos.canonicalKey] ?: return emptyList()
        val out = ArrayList<TrapPositionHit>(entries.size)
        for (e in entries) {
            val direct = pos.key == e.rawKey
            val mirrored = !direct && pos.key == e.rawMirrorKey
            if (!direct && !mirrored) continue
            val bait = if (mirrored) e.trap.bait.mirror() else e.trap.bait
            val ref = if (mirrored) e.trap.refutation.mirror() else e.trap.refutation
            val safe = e.trap.safeMove?.let { if (mirrored) it.mirror() else it }
            val legal = when (e.stage) {
                TrapHitStage.ON_SETUP -> pos.isLegal(bait)
                TrapHitStage.AFTER_BAIT -> pos.isLegal(ref)
            }
            if (!legal) continue
            out += TrapPositionHit(
                trap = e.trap,
                stage = e.stage,
                mirrored = mirrored,
                bait = bait,
                refutation = ref,
                safeMove = safe?.takeIf { e.stage != TrapHitStage.ON_SETUP || pos.isLegal(it) },
                backPlies = backPlies,
            )
        }
        return out.sortedWith(
            compareBy<TrapPositionHit> { if (it.stage == TrapHitStage.AFTER_BAIT) 0 else 1 }
                .thenByDescending { it.trap.cpDrop }
                .thenBy { it.trap.id },
        )
    }

    /** 三层本地知识库即时反查（飞刀库 → 48 讲课程 → 27,659 节点开局树），全部支持左右镜像对齐。 */
    fun lookupPosition(pos: Position): PositionLookupResult {
        val trapHits = lookupTraps(pos, backPlies = 0)
        val mirrored = !pos.isCanonical
        val courseHits = courseMatchesAt(pos.canonicalKey).map { hit ->
            val raw = hit.nextMoveUci?.let(Move::parseOrNull)
            val actual = raw?.let { m ->
                val cand = if (mirrored) m.mirror() else m
                when {
                    pos.isLegal(cand) -> cand
                    pos.isLegal(m) -> m
                    else -> null
                }
            }
            CourseLookupHit(hit = hit, mirrored = mirrored, actualNextMove = actual)
        }
        val opening = graph.lookup(pos)
        return PositionLookupResult(traps = trapHits, courses = courseHits, opening = opening)
    }

    /**
     * 走步查谱专用反查：优先查当前局面，若当前无飞刀命中，自动回溯最近 2 步历史检查是否刚刚擦过经典飞刀。
     * @param history 按时间从早到晚排列的盘面列表（末元素为当前盘面）。
     */
    fun lookupWalkHistory(history: List<Position>): PositionLookupResult {
        require(history.isNotEmpty())
        val current = lookupPosition(history.last())
        if (current.traps.isNotEmpty() || history.size < 2) return current
        val maxBack = minOf(2, history.size - 1)
        for (back in 1..maxBack) {
            val pastPos = history[history.size - 1 - back]
            val pastTraps = lookupTraps(pastPos, backPlies = back)
            if (pastTraps.isNotEmpty()) {
                return current.copy(traps = pastTraps)
            }
        }
        return current
    }

    // ---------------------------------------------------------------- 题库

    fun puzzles(kind: String? = null, minRating: Int = 0, maxRating: Int = Int.MAX_VALUE, limit: Int = 200, offset: Int = 0): List<Puzzle> {
        val where = arrayListOf("rating BETWEEN ? AND ?")
        val args = arrayListOf<Any?>(minRating, maxRating)
        if (kind != null) { where += "kind = ?"; args += kind }
        args += limit; args += offset
        return db.query("SELECT $PUZZLE_COLS FROM puzzles ${whereClause(where)} ORDER BY rating, id LIMIT ? OFFSET ?", args, ::puzzle)
    }

    fun puzzle(id: Long): Puzzle? = db.queryOne("SELECT $PUZZLE_COLS FROM puzzles WHERE id = ?", listOf(id), ::puzzle)

    fun puzzleCount(kind: String? = null, minRating: Int = 0, maxRating: Int = Int.MAX_VALUE): Int {
        val where = arrayListOf("rating BETWEEN ? AND ?")
        val args = arrayListOf<Any?>(minRating, maxRating)
        if (kind != null) { where += "kind = ?"; args += kind }
        return db.queryOne("SELECT COUNT(*) FROM puzzles ${whereClause(where)}", args) { it.int(0) } ?: 0
    }

    /** 在评分区间内随机取一题（排除 [exclude]）。用 OFFSET 随机，避免 ORDER BY RANDOM() 全表排序。 */
    fun randomPuzzle(kind: String? = null, minRating: Int = 0, maxRating: Int = Int.MAX_VALUE, exclude: Set<Long> = emptySet(), random: Random = Random.Default): Puzzle? {
        val n = puzzleCount(kind, minRating, maxRating)
        if (n == 0) return null
        val start = random.nextInt(n)
        for (i in 0 until minOf(n, exclude.size + 1)) {
            val p = puzzles(kind, minRating, maxRating, limit = 1, offset = (start + i) % n).firstOrNull() ?: continue
            if (p.id !in exclude) return p
        }
        return null
    }

    /** 评分不低于 [rating] 的下一题（按 rating, id 顺序），用于自适应难度。 */
    fun nextPuzzle(kind: String? = null, rating: Int, afterId: Long = 0): Puzzle? {
        val where = arrayListOf("(rating > ? OR (rating = ? AND id > ?))")
        val args = arrayListOf<Any?>(rating, rating, afterId)
        if (kind != null) { where += "kind = ?"; args += kind }
        return db.queryOne("SELECT $PUZZLE_COLS FROM puzzles ${whereClause(where)} ORDER BY rating, id", args, ::puzzle)
    }

    // ---------------------------------------------------------------- 残局

    fun endgameCategories(): List<String> =
        db.query("SELECT category FROM endgames GROUP BY category ORDER BY MIN(difficulty), category") { it.string(0)!! }

    fun endgames(category: String? = null, difficulty: Int? = null, maxDifficulty: Int? = null, goal: String? = null): List<Endgame> {
        val where = ArrayList<String>()
        val args = ArrayList<Any?>()
        if (category != null) { where += "category = ?"; args += category }
        if (difficulty != null) { where += "difficulty = ?"; args += difficulty }
        if (maxDifficulty != null) { where += "difficulty <= ?"; args += maxDifficulty }
        if (goal != null) { where += "goal = ?"; args += goal }
        return db.query("SELECT $ENDGAME_COLS FROM endgames ${whereClause(where)} ORDER BY difficulty, category, id", args, ::endgame)
    }

    fun endgame(id: Long): Endgame? = db.queryOne("SELECT $ENDGAME_COLS FROM endgames WHERE id = ?", listOf(id), ::endgame)

    fun endgameCount(): Int = db.queryOne("SELECT COUNT(*) FROM endgames") { it.int(0) } ?: 0

    // ---------------------------------------------------------------- 名局

    fun games(systemId: String? = null, limit: Int = 100, offset: Int = 0): List<GameSummary> {
        val where = ArrayList<String>()
        val args = ArrayList<Any?>()
        if (systemId != null) { where += "system_id = ?"; args += systemId }
        args += limit; args += offset
        return db.query("SELECT $GAME_SUMMARY_COLS FROM games ${whereClause(where)} ORDER BY id LIMIT ? OFFSET ?", args, ::gameSummary)
    }

    /** 按标题 / 赛事 / 棋手模糊搜索。 */
    fun searchGames(query: String, limit: Int = 100): List<GameSummary> {
        val q = query.trim()
        if (q.isEmpty()) return games(limit = limit)
        val like = "%" + q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
        return db.query(
            "SELECT $GAME_SUMMARY_COLS FROM games WHERE title LIKE ? ESCAPE '\\' OR event LIKE ? ESCAPE '\\' " +
                "OR red LIKE ? ESCAPE '\\' OR black LIKE ? ESCAPE '\\' ORDER BY id LIMIT ?",
            listOf(like, like, like, like, limit),
            ::gameSummary,
        )
    }

    fun game(id: Long): MasterGame? =
        db.queryOne("SELECT $GAME_SUMMARY_COLS, start_fen, moves, evals FROM games WHERE id = ?", listOf(id)) { r ->
            MasterGame(
                gameSummary(r),
                r.string(12)!!,
                parseUciList(r.string(13)),
                r.string(14).orEmpty().split(',').mapNotNull { it.trim().toIntOrNull() },
            )
        }

    /**
     * 名局分页检索（打谱台棋库）：[query] 按空白切分为多个关键词，每个关键词须命中
     * 标题 / 赛事 / 红方 / 黑方 / 来源 / 开局体系名之一；[systemId] 为 null 表示全部体系。
     */
    fun findGames(query: String? = null, systemId: String? = null, limit: Int = 50, offset: Int = 0): List<GameSummary> {
        val (where, args) = gameFilter(query, systemId)
        return db.query(
            "SELECT $GAME_SUMMARY_COLS FROM games ${whereClause(where)} ORDER BY id LIMIT ? OFFSET ?",
            args + listOf(limit, offset),
            ::gameSummary,
        )
    }

    /** 与 [findGames] 相同条件的总数。 */
    fun countGames(query: String? = null, systemId: String? = null): Int {
        val (where, args) = gameFilter(query, systemId)
        return db.queryOne("SELECT COUNT(*) FROM games ${whereClause(where)}", args) { it.int(0) } ?: 0
    }

    private fun gameFilter(query: String?, systemId: String?): Pair<List<String>, List<Any?>> {
        val where = ArrayList<String>()
        val args = ArrayList<Any?>()
        if (systemId != null) { where += "system_id = ?"; args += systemId }
        val terms = query.orEmpty().trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.take(6)
        for (t in terms) {
            val like = "%" + t.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
            where += "(title LIKE ? ESCAPE '\\' OR event LIKE ? ESCAPE '\\' OR red LIKE ? ESCAPE '\\' OR black LIKE ? ESCAPE '\\' " +
                "OR source LIKE ? ESCAPE '\\' OR system_id IN (SELECT id FROM systems WHERE name LIKE ? ESCAPE '\\'))"
            repeat(6) { args += like }
        }
        return where to args
    }

    // ---------------------------------------------------------------- 统计

    fun stats(): KnowledgeStats {
        fun count(t: String) = db.queryOne("SELECT COUNT(*) FROM $t") { it.int(0) } ?: 0
        return KnowledgeStats(count("positions"), count("edges"), count("lines"), count("traps"), count("puzzles"), count("endgames"), count("games"))
    }

    override fun close() {
        positionCache.clear()
        edgeCache.clear()
        db.close()
    }

    // ---------------------------------------------------------------- 行映射

    private fun line(r: SqlRow): BookLine {
        val moves = parseUciList(r.string(4))
        val chinese = r.string(5).orEmpty().split(' ').filter { it.isNotEmpty() }
        return BookLine(
            id = r.long(0),
            systemId = r.string(1),
            name = r.string(2)!!,
            startFen = r.string(3)!!,
            moves = moves,
            chinese = chinese,
            kind = r.string(6)!!,
            source = r.string(7)!!,
            games = r.int(8),
            parentId = r.longOrNull(9),
            comments = parseComments(r.string(10), moves.size),
            preset = LinePreset.parse(r.string(11)),
            explanation = r.string(12),
        )
    }

    private fun lesson(r: SqlRow): CourseLesson = CourseLesson(
        id = r.string(0)!!, course = r.string(1)!!, seq = r.int(2), chapter = r.string(3).orEmpty(), title = r.string(4)!!,
        subtitle = r.string(5), videoKey = r.string(6)!!, notes = r.string(7).orEmpty(), variationCount = r.int(8),
    )

    private fun trap(r: SqlRow): Trap = Trap(
        id = r.long(0),
        systemId = r.string(1),
        name = r.string(2)!!,
        setup = parseUciList(r.string(3)),
        setupFen = r.string(4)!!,
        bait = parseUciList(r.string(5)).single(),
        refutation = parseUciList(r.string(6)).single(),
        followup = parseUciList(r.string(7)),
        safeMove = r.string(8)?.takeIf { it.isNotBlank() }?.let { parseUciList(it).single() },
        safePlan = parseUciList(r.string(9)),
        trapper = if (r.string(10) == "black") Side.BLACK else Side.RED,
        cpDrop = r.int(11),
        gapCp = r.int(12),
        baitPct = r.double(13),
        evalSetupCp = r.int(14),
        evalAfterCp = r.int(15),
        frequencies = (16..20).map { r.double(it) },
        explanation = r.string(21)!!,
        source = r.string(22)!!,
    )

    private fun puzzle(r: SqlRow): Puzzle = Puzzle(
        id = r.long(0),
        fen = r.string(1)!!,
        solution = parseUciList(r.string(2)),
        kind = r.string(3)!!,
        themes = r.string(4).orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() },
        rating = r.int(5),
        gapCp = r.int(6),
        mate = r.intOrNull(7),
        title = r.string(8)!!,
        source = r.string(9)!!,
        explanation = r.string(10)!!,
    )

    private fun endgame(r: SqlRow): Endgame = Endgame(
        id = r.long(0),
        fen = r.string(1)!!,
        title = r.string(2)!!,
        category = r.string(3)!!,
        goal = r.string(4)!!,
        difficulty = r.int(5),
        evalCp = r.int(6),
        mate = r.intOrNull(7),
        pv = parseUciList(r.string(8)),
        source = r.string(9)!!,
    )

    private fun gameSummary(r: SqlRow): GameSummary = GameSummary(
        id = r.long(0),
        title = r.string(1)!!,
        event = r.string(2)!!,
        date = r.string(3)!!,
        red = r.string(4)!!,
        black = r.string(5)!!,
        result = r.string(6)!!,
        systemId = r.string(7),
        source = r.string(8)!!,
        turningPly = r.int(9),
        plies = r.int(10),
        // r.string(11) 为 start_fen 占位，摘要中不需要
    )

    private fun edge(r: SqlRow): KnowledgeEdge = KnowledgeEdge(
        r.long(0), r.long(1), r.long(2), r.string(3)!!, r.string(4), r.string(5), r.int(6), r.double(7),
        r.intOrNull(8), r.string(9), r.int(10), r.int(11), r.int(12), r.string(13)!!,
    )

    companion object {
        const val SUPPORTED_SCHEMA = 1

        /** 读取端依赖的表与列；缺失即视为不兼容。 */
        val REQUIRED: Map<String, Set<String>> = mapOf(
            "meta" to setOf("key", "value"),
            "systems" to setOf("id", "name", "blurb", "games", "sort"),
            "positions" to setOf("key", "fen", "eval_cp", "wdl_w", "wdl_d", "wdl_l", "depth", "best", "games", "ply", "system_id"),
            "edges" to setOf("id", "from_key", "to_key", "move", "name", "eco", "games", "pct", "cp_loss", "system_id", "red_wins", "draws", "black_wins", "source"),
            "lines" to setOf("id", "system_id", "name", "start_fen", "moves", "chinese", "kind", "source", "games", "parent_id", "comments", "preset", "explanation"),
            "traps" to setOf(
                "id", "system_id", "name", "setup", "setup_fen", "bait", "refutation", "followup", "safe_move", "safe_plan", "trapper",
                "cp_drop", "gap_cp", "bait_pct", "eval_setup", "eval_after", "freq_l5", "freq_l6", "freq_l7", "freq_l8", "freq_l9", "explanation", "source",
            ),
            "puzzles" to setOf("id", "fen", "solution", "kind", "themes", "rating", "gap_cp", "mate", "title", "source", "explanation"),
            "endgames" to setOf("id", "fen", "title", "category", "goal", "difficulty", "eval_cp", "mate", "pv", "source"),
            "games" to setOf("id", "title", "event", "date", "red", "black", "result", "start_fen", "moves", "system_id", "source", "turning_ply", "evals"),
        )

        /** 校验结构与版本；不兼容抛出 [KnowledgeSchemaException]。 */
        fun validate(db: SqlDb) {
            val tables = db.tables()
            for ((t, cols) in REQUIRED) {
                if (t !in tables) throw KnowledgeSchemaException("知识库缺少表 $t")
                val missing = cols - db.columns(t)
                if (missing.isNotEmpty()) throw KnowledgeSchemaException("知识库表 $t 缺少列 $missing")
            }
            val v = db.queryOne("SELECT value FROM meta WHERE key = 'schema_version'") { it.string(0) }?.toIntOrNull()
            if (v != SUPPORTED_SCHEMA) throw KnowledgeSchemaException("知识库版本 $v 与读取端 $SUPPORTED_SCHEMA 不一致")
        }

        private const val LESSON_COLS = "c.id, c.course, c.seq, c.chapter, c.title, c.subtitle, c.video_key, c.notes, " +
            "(SELECT COUNT(*) FROM course_vars v WHERE v.lesson_id = c.id)"
        private const val LINE_COLS = "id, system_id, name, start_fen, moves, chinese, kind, source, games, parent_id, comments, preset, explanation"
        private const val TRAP_COLS = "id, system_id, name, setup, setup_fen, bait, refutation, followup, safe_move, safe_plan, trapper, " +
            "cp_drop, gap_cp, bait_pct, eval_setup, eval_after, freq_l5, freq_l6, freq_l7, freq_l8, freq_l9, explanation, source"
        private const val PUZZLE_COLS = "id, fen, solution, kind, themes, rating, gap_cp, mate, title, source, explanation"
        private const val ENDGAME_COLS = "id, fen, title, category, goal, difficulty, eval_cp, mate, pv, source"
        private const val GAME_SUMMARY_COLS = "id, title, event, date, red, black, result, system_id, source, turning_ply, " +
            "(CASE WHEN trim(moves) = '' THEN 0 ELSE length(trim(moves)) - length(replace(trim(moves), ' ', '')) + 1 END), start_fen"
        private const val EDGE_COLS = "id, from_key, to_key, move, name, eco, games, pct, cp_loss, system_id, red_wins, draws, black_wins, source"

        private val json = Json { ignoreUnknownKeys = true }

        private fun whereClause(conds: List<String>) = if (conds.isEmpty()) "" else "WHERE " + conds.joinToString(" AND ")

        private fun sideValue(s: Side) = if (s == Side.RED) "red" else "black"

        /** comments 为 JSON 数组（元素为字符串或 null）；长度不足时补 null。 */
        internal fun parseComments(s: String?, n: Int): List<String?> {
            if (s.isNullOrBlank()) return List(n) { null }
            val arr = runCatching { json.parseToJsonElement(s) as? JsonArray }.getOrNull() ?: return List(n) { null }
            val list = arr.map { e -> if (e is JsonNull) null else e.jsonPrimitive.contentOrNull?.takeIf { it.isNotBlank() } }
            return List(n) { list.getOrNull(it) }
        }
    }
}
