package com.yijie.xiangqi.pipeline

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.TerminalStatus
import java.io.File
import java.sql.DriverManager

/**
 * 终检门：重新打开生成的数据库，独立复核每一个入库着法的合法性与结构一致性。
 * 任何非法着都会使管线失败（非法着必须为 0）。
 */
object KnowledgeGate {
    data class Result(val checked: LinkedHashMap<String, Int>, val illegal: LinkedHashMap<String, Int>, val samples: List<String>) {
        val totalIllegal: Int get() = illegal.values.sum()
        val totalChecked: Int get() = checked.values.sum()
    }

    fun verify(file: File): Result {
        val checked = LinkedHashMap<String, Int>()
        val illegal = LinkedHashMap<String, Int>()
        val samples = ArrayList<String>()
        fun ok(t: String, n: Int = 1) { checked[t] = (checked[t] ?: 0) + n }
        fun bad(t: String, msg: String) { illegal[t] = (illegal[t] ?: 0) + 1; if (samples.size < 30) samples += "$t: $msg" }

        /** 从 fen 依次走 moves，返回成功走完的局面或 null。 */
        fun replay(table: String, fen: String, moves: String, id: Any): Position? {
            val p = try { Fen.parse(fen, strict = false) } catch (e: Exception) { bad(table, "#$id FEN 非法 $fen"); return null }
            for (u in moves.split(' ').filter { it.isNotEmpty() }) {
                val m = Move.parseOrNull(u)
                if (m == null || !p.isLegal(m)) { bad(table, "#$id 非法着 $u @ ${Fen.format(p)}"); return null }
                p.makeMove(m)
                ok("$table.moves")
            }
            return p
        }

        DriverManager.getConnection("jdbc:sqlite:${file.absolutePath}").use { c ->
            val st = c.createStatement()
            // positions：FEN 合法且规范键一致
            val fenOf = HashMap<Long, String>()
            st.executeQuery("SELECT key, fen, best FROM positions").use { rs ->
                while (rs.next()) {
                    val k = rs.getLong(1); val fen = rs.getString(2)
                    val p = try { Fen.parse(fen, strict = false) } catch (e: Exception) { bad("positions", "FEN $fen"); continue }
                    if (p.canonicalKey != k || !p.isCanonical) bad("positions", "规范键不一致 $fen") else ok("positions")
                    rs.getString(3)?.let { b -> if (Move.parseOrNull(b)?.let(p::isLegal) != true) bad("positions.best", "$b @ $fen") else ok("positions.best") }
                    fenOf[k] = fen
                }
            }
            st.executeQuery("SELECT id, from_key, to_key, move FROM edges").use { rs ->
                while (rs.next()) {
                    val fen = fenOf[rs.getLong(2)]
                    if (fen == null) { bad("edges", "#${rs.getInt(1)} 缺少起点局面"); continue }
                    val p = Fen.parse(fen, strict = false)
                    val m = Move.parseOrNull(rs.getString(4))
                    if (m == null || !p.isLegal(m)) { bad("edges", "#${rs.getInt(1)} 非法着 ${rs.getString(4)} @ $fen"); continue }
                    p.makeMove(m)
                    if (p.canonicalKey != rs.getLong(3)) bad("edges", "#${rs.getInt(1)} 终点键不一致") else ok("edges")
                    if (rs.getLong(3) !in fenOf) bad("edges", "#${rs.getInt(1)} 缺少终点局面")
                }
            }
            st.executeQuery("SELECT id, start_fen, moves FROM lines").use { rs ->
                while (rs.next()) if (replay("lines", rs.getString(2), rs.getString(3), rs.getInt(1)) != null) ok("lines")
            }
            // 课程变化：必须指向存在的线路与课程，分支起点不越界
            st.executeQuery(
                "SELECT v.id, l.id, c.id, v.start_sec, v.end_sec, v.branch_ply, l.moves FROM course_vars v LEFT JOIN lines l ON l.id = v.line_id LEFT JOIN course_lessons c ON c.id = v.lesson_id",
            ).use { rs ->
                while (rs.next()) {
                    val id = rs.getString(1)
                    val moveCount = rs.getString(7)?.split(' ')?.count { it.isNotEmpty() } ?: 0
                    val branchPly = rs.getInt(6)
                    when {
                        rs.getObject(2) == null -> bad("course_vars", "$id 指向不存在的线路")
                        rs.getObject(3) == null -> bad("course_vars", "$id 指向不存在的课程")
                        rs.getObject(4) != null && rs.getObject(5) != null && rs.getInt(5) < rs.getInt(4) -> bad("course_vars", "$id 时间段倒置")
                        branchPly < 0 || branchPly > moveCount -> bad("course_vars", "$id branch_ply=$branchPly 越界($moveCount)")
                        else -> ok("course_vars")
                    }
                }
            }
            st.executeQuery(
                "SELECT p.var_id, v.id FROM course_pos p LEFT JOIN course_vars v ON v.id = p.var_id",
            ).use { rs ->
                while (rs.next()) {
                    if (rs.getObject(2) == null) bad("course_pos", "${rs.getString(1)} 指向不存在的课程变化") else ok("course_pos")
                }
            }
            st.executeQuery("SELECT id, setup, setup_fen, bait, refutation, followup, safe_move, safe_plan FROM traps").use { rs ->
                while (rs.next()) {
                    val id = rs.getInt(1)
                    val setupFen = rs.getString(3)
                    val viaSetup = replay("traps", Position.START_FEN, rs.getString(2), id) ?: continue
                    if (Fen.format(viaSetup).substringBefore(' ') != setupFen.substringBefore(' ')) { bad("traps", "#$id setup 与 setup_fen 不符"); continue }
                    val trapLine = listOf(rs.getString(4), rs.getString(5), rs.getString(6)).joinToString(" ")
                    replay("traps", setupFen, trapLine, id) ?: continue
                    val safe = listOfNotNull(rs.getString(7), rs.getString(8)).joinToString(" ")
                    replay("traps", setupFen, safe, id) ?: continue
                    ok("traps")
                }
            }
            st.executeQuery("SELECT id, fen, solution, kind FROM puzzles").use { rs ->
                while (rs.next()) {
                    val end = replay("puzzles", rs.getString(2), rs.getString(3), rs.getInt(1)) ?: continue
                    if (rs.getString(4) == "mate" && end.terminalStatus() != TerminalStatus.CHECKMATE && end.terminalStatus() != TerminalStatus.STALEMATE) {
                        bad("puzzles", "#${rs.getInt(1)} 杀法题答案未将死")
                    } else ok("puzzles")
                }
            }
            st.executeQuery("SELECT id, fen, pv FROM endgames").use { rs ->
                while (rs.next()) {
                    val p0 = Fen.parse(rs.getString(2), strict = false)
                    if (p0.terminalStatus() != null) { bad("endgames", "#${rs.getInt(1)} 起始局面已终局"); continue }
                    if (replay("endgames", rs.getString(2), rs.getString(3), rs.getInt(1)) != null) ok("endgames")
                }
            }
            st.executeQuery("SELECT id, start_fen, moves, evals FROM games").use { rs ->
                while (rs.next()) {
                    val n = rs.getString(3).split(' ').count { it.isNotEmpty() }
                    if (rs.getString(4).split(',').size != n + 1) bad("games", "#${rs.getInt(1)} 评估曲线长度不符")
                    if (replay("games", rs.getString(2), rs.getString(3), rs.getInt(1)) != null) ok("games")
                }
            }
        }
        return Result(checked, illegal, samples)
    }
}
