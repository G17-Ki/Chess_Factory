package com.yijie.xiangqi.pipeline

import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Side
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.sql.Connection
import java.sql.DriverManager

/** 知识库 Schema（与 docs/ARCHITECTURE.md §8 及 core-data 的读取端一致）。 */
object KnowledgeSchema {
    const val VERSION = 1

    val DDL = listOf(
        "CREATE TABLE meta(key TEXT PRIMARY KEY NOT NULL, value TEXT NOT NULL)",
        "CREATE TABLE systems(id TEXT PRIMARY KEY NOT NULL, name TEXT NOT NULL, blurb TEXT NOT NULL, games INTEGER NOT NULL, sort INTEGER NOT NULL)",
        """CREATE TABLE positions(key INTEGER PRIMARY KEY NOT NULL, fen TEXT NOT NULL, eval_cp INTEGER, wdl_w INTEGER, wdl_d INTEGER, wdl_l INTEGER,
           depth INTEGER NOT NULL, best TEXT, games INTEGER NOT NULL, ply INTEGER NOT NULL, system_id TEXT)""",
        """CREATE TABLE edges(id INTEGER PRIMARY KEY NOT NULL, from_key INTEGER NOT NULL, to_key INTEGER NOT NULL, move TEXT NOT NULL,
           name TEXT, eco TEXT, games INTEGER NOT NULL, pct REAL NOT NULL, cp_loss INTEGER, system_id TEXT,
           red_wins INTEGER NOT NULL, draws INTEGER NOT NULL, black_wins INTEGER NOT NULL, source TEXT NOT NULL)""",
        "CREATE INDEX idx_edges_from ON edges(from_key)",
        """CREATE TABLE lines(id INTEGER PRIMARY KEY NOT NULL, system_id TEXT, name TEXT NOT NULL, start_fen TEXT NOT NULL, moves TEXT NOT NULL,
           chinese TEXT NOT NULL, kind TEXT NOT NULL, source TEXT NOT NULL, games INTEGER NOT NULL, parent_id INTEGER, comments TEXT,
           preset TEXT, explanation TEXT)""",
        "CREATE INDEX idx_lines_kind ON lines(kind, system_id)",
        "CREATE INDEX idx_lines_preset ON lines(preset)",
        """CREATE TABLE traps(id INTEGER PRIMARY KEY NOT NULL, system_id TEXT, name TEXT NOT NULL, setup TEXT NOT NULL, setup_fen TEXT NOT NULL,
           bait TEXT NOT NULL, refutation TEXT NOT NULL, followup TEXT NOT NULL, safe_move TEXT, safe_plan TEXT NOT NULL, trapper TEXT NOT NULL,
           cp_drop INTEGER NOT NULL, gap_cp INTEGER NOT NULL, bait_pct REAL NOT NULL, eval_setup INTEGER NOT NULL, eval_after INTEGER NOT NULL,
           freq_l5 REAL NOT NULL, freq_l6 REAL NOT NULL, freq_l7 REAL NOT NULL, freq_l8 REAL NOT NULL, freq_l9 REAL NOT NULL,
           explanation TEXT NOT NULL, source TEXT NOT NULL)""",
        "CREATE INDEX idx_traps_system ON traps(system_id)",
        """CREATE TABLE puzzles(id INTEGER PRIMARY KEY NOT NULL, fen TEXT NOT NULL, solution TEXT NOT NULL, kind TEXT NOT NULL, themes TEXT NOT NULL,
           rating INTEGER NOT NULL, gap_cp INTEGER NOT NULL, mate INTEGER, title TEXT NOT NULL, source TEXT NOT NULL, explanation TEXT NOT NULL)""",
        "CREATE INDEX idx_puzzles_kind ON puzzles(kind, rating)",
        """CREATE TABLE endgames(id INTEGER PRIMARY KEY NOT NULL, fen TEXT NOT NULL, title TEXT NOT NULL, category TEXT NOT NULL, goal TEXT NOT NULL,
           difficulty INTEGER NOT NULL, eval_cp INTEGER NOT NULL, mate INTEGER, pv TEXT NOT NULL, source TEXT NOT NULL)""",
        """CREATE TABLE games(id INTEGER PRIMARY KEY NOT NULL, title TEXT NOT NULL, event TEXT NOT NULL, date TEXT NOT NULL, red TEXT NOT NULL,
           black TEXT NOT NULL, result TEXT NOT NULL, start_fen TEXT NOT NULL, moves TEXT NOT NULL, system_id TEXT, source TEXT NOT NULL,
           turning_ply INTEGER NOT NULL, evals TEXT NOT NULL)""",
        "CREATE INDEX idx_games_system ON games(system_id)",
        """CREATE TABLE course_lessons(id TEXT PRIMARY KEY NOT NULL, course TEXT NOT NULL, seq INTEGER NOT NULL, chapter TEXT NOT NULL,
           title TEXT NOT NULL, subtitle TEXT, video_key TEXT NOT NULL, notes TEXT NOT NULL)""",
        """CREATE TABLE course_vars(id TEXT PRIMARY KEY NOT NULL, lesson_id TEXT NOT NULL, line_id INTEGER NOT NULL, parent_id TEXT,
           title TEXT NOT NULL, start_sec INTEGER, end_sec INTEGER, quote TEXT, explanation TEXT, sort INTEGER NOT NULL,
           branch_ply INTEGER NOT NULL DEFAULT 0, verification TEXT NOT NULL DEFAULT 'video')""",
        "CREATE INDEX idx_course_vars_lesson ON course_vars(lesson_id, sort)",
        """CREATE TABLE course_pos(pos_key INTEGER NOT NULL, var_id TEXT NOT NULL, ply INTEGER NOT NULL, next_move TEXT)""",
        "CREATE INDEX idx_course_pos_key ON course_pos(pos_key)",
    )
}

class KnowledgeDbWriter(private val file: File) : AutoCloseable {
    private val conn: Connection

    init {
        file.parentFile?.mkdirs()
        file.delete()
        conn = DriverManager.getConnection("jdbc:sqlite:${file.absolutePath}")
        conn.autoCommit = false
        conn.createStatement().use { st -> KnowledgeSchema.DDL.forEach(st::executeUpdate) }
    }

    private fun uci(moves: List<Move>) = moves.joinToString(" ") { it.uci }

    fun meta(values: Map<String, String>) {
        conn.prepareStatement("INSERT INTO meta VALUES(?,?)").use { ps ->
            for ((k, v) in values) { ps.setString(1, k); ps.setString(2, v); ps.addBatch() }
            ps.executeBatch()
        }
    }

    fun systems(list: List<SystemSeed>, games: Map<String, Int>) {
        conn.prepareStatement("INSERT INTO systems VALUES(?,?,?,?,?)").use { ps ->
            for (s in list) {
                ps.setString(1, s.id); ps.setString(2, s.name); ps.setString(3, s.blurb); ps.setInt(4, games[s.id] ?: s.games); ps.setInt(5, s.sort)
                ps.addBatch()
            }
            ps.executeBatch()
        }
    }

    fun book(nodes: Collection<BookNode>, edges: List<BookEdge>) {
        conn.prepareStatement("INSERT INTO positions VALUES(?,?,?,?,?,?,?,?,?,?,?)").use { ps ->
            for (n in nodes) {
                ps.setLong(1, n.key); ps.setString(2, n.fen)
                if (n.evalRed != null) ps.setInt(3, n.evalRed!!) else ps.setNull(3, java.sql.Types.INTEGER)
                val w = n.wdlRed
                for (i in 0..2) if (w != null) ps.setInt(4 + i, w[i]) else ps.setNull(4 + i, java.sql.Types.INTEGER)
                ps.setInt(7, n.depth); ps.setString(8, n.best); ps.setInt(9, n.games); ps.setInt(10, n.ply); ps.setString(11, n.systemId.ifEmpty { null })
                ps.addBatch()
            }
            ps.executeBatch()
        }
        conn.prepareStatement("INSERT INTO edges(from_key,to_key,move,name,eco,games,pct,cp_loss,system_id,red_wins,draws,black_wins,source) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)").use { ps ->
            for (e in edges) {
                ps.setLong(1, e.fromKey); ps.setLong(2, e.toKey); ps.setString(3, e.move.uci)
                ps.setString(4, e.acc.name); ps.setString(5, e.acc.eco); ps.setInt(6, e.acc.total); ps.setDouble(7, Math.round(e.pct * 10) / 10.0)
                if (e.cpLoss != null) ps.setInt(8, e.cpLoss!!) else ps.setNull(8, java.sql.Types.INTEGER)
                ps.setString(9, e.systemId); ps.setInt(10, e.acc.redWins); ps.setInt(11, e.acc.draws); ps.setInt(12, e.acc.blackWins)
                ps.setString(
                    13,
                    listOfNotNull(
                        if (e.acc.fromGames) "games" else null,
                        if (e.acc.fromSeed) "seed" else null,
                        if (e.acc.fromCourse) "course" else null,
                    ).joinToString("+"),
                )
                ps.addBatch()
            }
            ps.executeBatch()
        }
    }

    fun courses(lessons: List<CourseLessonRow>, vars: List<CourseVarRow>, positions: List<CoursePosRow> = emptyList()) {
        conn.prepareStatement("INSERT INTO course_lessons VALUES(?,?,?,?,?,?,?,?)").use { ps ->
            for (l in lessons) {
                ps.setString(1, l.id); ps.setString(2, l.course); ps.setInt(3, l.seq); ps.setString(4, l.chapter); ps.setString(5, l.title)
                ps.setString(6, l.subtitle); ps.setString(7, l.videoKey); ps.setString(8, l.notes)
                ps.addBatch()
            }
            ps.executeBatch()
        }
        conn.prepareStatement("INSERT INTO course_vars VALUES(?,?,?,?,?,?,?,?,?,?,?,?)").use { ps ->
            for (v in vars) {
                ps.setString(1, v.id); ps.setString(2, v.lessonId); ps.setInt(3, v.seedIndex + 1); ps.setString(4, v.parentId); ps.setString(5, v.title)
                if (v.startSec != null) ps.setInt(6, v.startSec) else ps.setNull(6, java.sql.Types.INTEGER)
                if (v.endSec != null) ps.setInt(7, v.endSec) else ps.setNull(7, java.sql.Types.INTEGER)
                ps.setString(8, v.quote); ps.setString(9, v.explanation); ps.setInt(10, v.sort)
                ps.setInt(11, v.branchPly); ps.setString(12, v.verification)
                ps.addBatch()
            }
            ps.executeBatch()
        }
        if (positions.isNotEmpty()) {
            conn.prepareStatement("INSERT INTO course_pos VALUES(?,?,?,?)").use { ps ->
                for (p in positions) {
                    ps.setLong(1, p.posKey); ps.setString(2, p.varId); ps.setInt(3, p.ply); ps.setString(4, p.nextMove)
                    ps.addBatch()
                }
                ps.executeBatch()
            }
        }
    }

    fun lines(rows: List<LineRow>) {
        conn.prepareStatement("INSERT INTO lines VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)").use { ps ->
            for ((i, l) in rows.withIndex()) {
                val start = Fen.parse(l.startFen, strict = false)
                ps.setInt(1, i + 1); ps.setString(2, l.systemId); ps.setString(3, l.name); ps.setString(4, l.startFen); ps.setString(5, uci(l.moves))
                ps.setString(6, Notation.lineToChinese(start, l.moves).joinToString(" ")); ps.setString(7, l.kind); ps.setString(8, l.source); ps.setInt(9, l.games)
                if (l.parentIndex != null) ps.setInt(10, l.parentIndex + 1) else ps.setNull(10, java.sql.Types.INTEGER)
                ps.setString(11, if (l.comments.any { it != null }) JsonArray(l.comments.map { if (it == null) JsonNull else JsonPrimitive(it) }).toString() else null)
                ps.setString(12, l.preset); ps.setString(13, l.explanation)
                ps.addBatch()
            }
            ps.executeBatch()
        }
    }

    fun traps(rows: List<TrapRow>) {
        conn.prepareStatement("INSERT INTO traps(system_id,name,setup,setup_fen,bait,refutation,followup,safe_move,safe_plan,trapper,cp_drop,gap_cp,bait_pct,eval_setup,eval_after,freq_l5,freq_l6,freq_l7,freq_l8,freq_l9,explanation,source) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)").use { ps ->
            for (r in rows) {
                val t = r.trap
                ps.setString(1, r.systemId); ps.setString(2, r.name); ps.setString(3, uci(r.setup)); ps.setString(4, r.setupFen)
                ps.setString(5, t.bait.uci); ps.setString(6, t.refutation.uci); ps.setString(7, uci(t.followup)); ps.setString(8, t.safeMove?.uci)
                ps.setString(9, uci(t.safePlan)); ps.setString(10, if (t.trapper == Side.RED) "red" else "black"); ps.setInt(11, t.cpDrop); ps.setInt(12, t.uniquenessGap)
                ps.setDouble(13, Math.round(t.baitPct * 10) / 10.0); ps.setInt(14, t.evalSetupCp); ps.setInt(15, t.evalAfterRefutationCp)
                for (k in 0 until 5) ps.setDouble(16 + k, Math.round(r.freq[k] * 1000) / 1000.0)
                ps.setString(21, r.explanation); ps.setString(22, r.source)
                ps.addBatch()
            }
            ps.executeBatch()
        }
    }

    fun puzzles(rows: List<PuzzleRow>) {
        conn.prepareStatement("INSERT INTO puzzles(fen,solution,kind,themes,rating,gap_cp,mate,title,source,explanation) VALUES(?,?,?,?,?,?,?,?,?,?)").use { ps ->
            for (r in rows) {
                ps.setString(1, r.fen); ps.setString(2, uci(r.solution)); ps.setString(3, r.kind); ps.setString(4, r.themes.joinToString(","))
                ps.setInt(5, r.rating); ps.setInt(6, r.gapCp); if (r.mate != null) ps.setInt(7, r.mate) else ps.setNull(7, java.sql.Types.INTEGER)
                ps.setString(8, r.title); ps.setString(9, r.source); ps.setString(10, r.explanation)
                ps.addBatch()
            }
            ps.executeBatch()
        }
    }

    fun endgames(rows: List<EndgameRow>) {
        conn.prepareStatement("INSERT INTO endgames(fen,title,category,goal,difficulty,eval_cp,mate,pv,source) VALUES(?,?,?,?,?,?,?,?,?)").use { ps ->
            for (r in rows) {
                ps.setString(1, r.fen); ps.setString(2, r.title); ps.setString(3, r.category); ps.setString(4, r.goal); ps.setInt(5, r.difficulty)
                ps.setInt(6, r.evalCp); if (r.mate != null) ps.setInt(7, r.mate) else ps.setNull(7, java.sql.Types.INTEGER)
                ps.setString(8, uci(r.pv)); ps.setString(9, r.source)
                ps.addBatch()
            }
            ps.executeBatch()
        }
    }

    fun games(rows: List<GameRow>) {
        conn.prepareStatement("INSERT INTO games(title,event,date,red,black,result,start_fen,moves,system_id,source,turning_ply,evals) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)").use { ps ->
            for (r in rows) {
                val g = r.game
                ps.setString(1, Miners.cleanTitle(g.title).ifBlank { "${g.red} 对 ${g.black}" }); ps.setString(2, g.event); ps.setString(3, g.date)
                ps.setString(4, g.red); ps.setString(5, g.black); ps.setString(6, g.result); ps.setString(7, g.startFen); ps.setString(8, uci(g.moves))
                ps.setString(9, r.systemId); ps.setString(10, Miners.sourceLabel(g)); ps.setInt(11, r.turningPly); ps.setString(12, r.evalsRed.joinToString(","))
                ps.addBatch()
            }
            ps.executeBatch()
        }
    }

    fun commitAndVacuum() {
        conn.commit()
        conn.autoCommit = true
        conn.createStatement().use { it.executeUpdate("ANALYZE"); it.executeUpdate("VACUUM") }
    }

    override fun close() = conn.close()
}
