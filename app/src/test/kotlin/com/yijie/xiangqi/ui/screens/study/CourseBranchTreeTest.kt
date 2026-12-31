package com.yijie.xiangqi.ui.screens.study

import com.yijie.xiangqi.core.Fen
import com.yijie.xiangqi.core.Move
import com.yijie.xiangqi.core.Notation
import com.yijie.xiangqi.core.Position
import com.yijie.xiangqi.core.Side
import com.yijie.xiangqi.data.knowledge.BookLine
import com.yijie.xiangqi.data.knowledge.CourseVariation
import com.yijie.xiangqi.data.knowledge.LineKinds
import com.yijie.xiangqi.ui.board.ArrowKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CourseBranchTreeTest {

    /** 极简零依赖 JSON 解析器（仅用于单测直接读取真实回灌的 C03.json / C08.json）。 */
    private class MiniJson(private val s: String) {
        private var i = 0
        fun parse(): Any? { skipWs(); return value() }
        private fun skipWs() { while (i < s.length && s[i] <= ' ') i++ }
        private fun value(): Any? {
            skipWs()
            return when (s[i]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> str()
                't' -> { i += 4; true }
                'f' -> { i += 5; false }
                'n' -> { i += 4; null }
                else -> num()
            }
        }
        private fun obj(): Map<String, Any?> {
            val out = LinkedHashMap<String, Any?>()
            i++ // '{'
            skipWs()
            if (s[i] == '}') { i++; return out }
            while (true) {
                skipWs()
                val k = str()
                skipWs()
                require(s[i++] == ':')
                out[k] = value()
                skipWs()
                when (s[i++]) {
                    '}' -> return out
                    ',' -> continue
                    else -> error("Invalid JSON object at $i")
                }
            }
        }
        private fun arr(): List<Any?> {
            val out = ArrayList<Any?>()
            i++ // '['
            skipWs()
            if (s[i] == ']') { i++; return out }
            while (true) {
                out += value()
                skipWs()
                when (s[i++]) {
                    ']' -> return out
                    ',' -> continue
                    else -> error("Invalid JSON array at $i")
                }
            }
        }
        private fun str(): String {
            require(s[i++] == '"')
            val sb = StringBuilder()
            while (i < s.length) {
                val c = s[i++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> when (val e = s[i++]) {
                        '"', '\\', '/' -> sb.append(e)
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            sb.append(s.substring(i, i + 4).toInt(16).toChar())
                            i += 4
                        }
                        else -> sb.append(e)
                    }
                    else -> sb.append(c)
                }
            }
            error("Unterminated string")
        }
        private fun num(): Number {
            val start = i
            while (i < s.length && s[i] in "-+0123456789.eE") i++
            val tok = s.substring(start, i)
            return tok.toLongOrNull() ?: tok.toDouble()
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun loadLessonJson(code: String): List<CourseVariation> {
        val repoRoot = System.getProperty("yijie.repoRoot")?.let(::File)
        val f = listOfNotNull(
            repoRoot?.let { File(it, "content/huangdanqing-moves/$code.json") },
            File("content/huangdanqing-moves/$code.json"),
            File("../content/huangdanqing-moves/$code.json"),
        ).firstOrNull { it.isFile }
        assertNotNull("找不到真实课程 JSON: $code.json", f)
        val root = MiniJson(f!!.readText()).parse() as Map<String, Any?>
        val vars = root["variations"] as List<Map<String, Any?>>
        return vars.mapIndexed { idx, obj ->
            val startFen = (obj["start_fen"] as? String) ?: Position.START_FEN
            val movesArr = obj["moves"] as List<Map<String, Any?>>
            val pos = Fen.parse(startFen, strict = false)
            val moves = ArrayList<Move>(movesArr.size)
            val chinese = ArrayList<String>(movesArr.size)
            val comments = ArrayList<String?>(movesArr.size)
            for (mObj in movesArr) {
                val m = Move.parse(mObj["ucci"] as String)
                moves += m
                chinese += (mObj["chinese"] as? String) ?: Notation.toChinese(pos, m)
                comments += mObj["comment"] as? String
                pos.makeMove(m)
            }
            val id = obj["variation_id"] as String
            val title = obj["title"] as String
            val expl = obj["source_explanation"] as? String
            CourseVariation(
                id = id,
                lessonId = code,
                line = BookLine(
                    id = (idx + 1).toLong(),
                    systemId = obj["system_id"] as? String,
                    name = title,
                    startFen = startFen,
                    moves = moves,
                    chinese = chinese,
                    kind = LineKinds.COURSE,
                    source = "test",
                    games = 0,
                    parentId = null,
                    comments = comments,
                    preset = null,
                    explanation = expl,
                ),
                parentId = obj["parent_variation_id"] as? String,
                title = title,
                startSec = (obj["start_sec"] as? Number)?.toInt(),
                endSec = (obj["end_sec"] as? Number)?.toInt(),
                quote = obj["source_quote"] as? String,
                explanation = expl,
                sort = idx,
                branchPly = (obj["branch_ply"] as? Number)?.toInt() ?: 0,
                verification = (obj["verification"] as? String) ?: "video",
            )
        }
    }

    @Test
    fun variationNatureParsingAndStripping() {
        assertEquals(VariationNature.MAIN, VariationNature.parse("✅ 主线正着｜稳健推进"))
        assertEquals(VariationNature.SHARP, VariationNature.parse("⚔️ 激斗对攻｜弃马抢攻"))
        assertEquals(VariationNature.BALANCED, VariationNature.parse("⚖️ 均势定式｜对称出子"))
        assertEquals(VariationNature.PRINCIPLE, VariationNature.parse("🧭 核心棋理｜过宫炮基本形"))
        assertEquals(VariationNature.CAUTION, VariationNature.parse("⚠️ 常见误区｜贪卒陷阱"))
        assertEquals(VariationNature.MISTAKE, VariationNature.parse("❌ 明显错着｜反例演示"))
        assertEquals(VariationNature.UNKNOWN, VariationNature.parse("普通说明"))

        assertEquals("主线正着", VariationNature.natureText("✅ 主线正着｜稳健推进"))
        assertEquals("稳健推进", VariationNature.gistText("✅ 主线正着｜稳健推进"))

        // Cycle 4C 执方感知双面变招解析
        val dual = "❌ 红贪打中卒陷阱 / ✅ 黑现代好棋｜红打中卒中计"
        assertEquals(VariationNature.MISTAKE, VariationNature.parseForSide(dual, Side.RED))
        assertEquals(VariationNature.MAIN, VariationNature.parseForSide(dual, Side.BLACK))
        val dualWarn = "⚠️ 红偏缓误区 / ✅ 黑反先好棋｜要点"
        assertEquals(VariationNature.CAUTION, VariationNature.parseForSide(dualWarn, Side.RED))
        assertEquals(VariationNature.MAIN, VariationNature.parseForSide(dualWarn, Side.BLACK))
    }

    @Test
    fun c03OpeningHasSevenBranchesAndCappedCourseArrows() {
        val c03Vars = loadLessonJson("C03")
        assertEquals(13, c03Vars.size)
        val tree = CourseBranchTree(c03Vars)
        val v0 = c03Vars.first() // HDQ-C03-01 炮二平六

        val counts = tree.branchCountByPly(v0)
        assertEquals(7, counts[1])

        val snap0 = tree.snapshot(v0, ply = 0)
        assertEquals(0, snap0.siblingsAtPly.size)
        assertEquals(7, snap0.nextBranches.size)
        assertEquals(1, snap0.nextForkTargetPly)
        assertEquals(7, snap0.nextForkCount)
        assertNull(snap0.prevForkPly)
        assertTrue(snap0.nextBranches.first { it.chinese == "炮二平六" }.isCurrent)
        assertEquals(5, snap0.nextBranches.first { it.chinese == "炮二平五" }.totalLines)

        // 课程分叉箭头上限 4 条，且当前变例续着为 PRIMARY
        val arrows = tree.courseArrows(snap0, maxArrows = 4)
        assertEquals(4, arrows.size)
        assertEquals(v0.line.moves.first(), arrows.first().move)
        assertEquals(ArrowKind.PRIMARY, arrows.first().kind)
    }

    @Test
    fun c08MultiLevelForksInPlaceSwitchAndTreeHierarchy() {
        val c08Vars = loadLessonJson("C08")
        assertEquals(12, c08Vars.size)
        val tree = CourseBranchTree(c08Vars)
        val v05 = c08Vars.first { it.id == "HDQ-C08-05" }
        val v10 = c08Vars.first { it.id == "HDQ-C08-10" }
        val v12 = c08Vars.first { it.id == "HDQ-C08-12" }

        // 1. 整线分叉角标覆盖第 16、18、19、22 步
        val counts = tree.branchCountByPly(v05)
        assertEquals(2, counts[16])
        assertEquals(3, counts[18])
        assertEquals(2, counts[19])
        assertEquals(2, counts[22])

        // 2. 第 10 步单线推进：前方最近分叉雷达指向第 16 步（2 变）
        val snap10 = tree.snapshot(v05, ply = 10)
        assertEquals(1, snap10.siblingsAtPly.size)
        assertEquals(1, snap10.nextBranches.size)
        assertEquals(16, snap10.nextForkTargetPly)
        assertEquals(2, snap10.nextForkCount)

        // 3. 第 17 步（分叉口）：下步 3 变 = 卒7进1(7线 ✅) / 卒5进1(2线 ✅) / 象3进5(1线 ⚠️)
        val snap17 = tree.snapshot(v05, ply = 17)
        assertEquals(3, snap17.nextBranches.size)
        assertEquals(listOf("卒7进1", "卒5进1", "象3进5"), snap17.nextBranches.map { it.chinese })
        assertEquals(listOf(7, 2, 1), snap17.nextBranches.map { it.totalLines })
        assertEquals(VariationNature.MAIN, snap17.nextBranches[0].nature)
        assertEquals(VariationNature.MAIN, snap17.nextBranches[1].nature)
        assertEquals(VariationNature.CAUTION, snap17.nextBranches[2].nature)
        assertTrue(snap17.nextBranches[0].isCurrent)

        // 4. 第 18 步（连续双分叉）：本步 3 变 + 下步 2 变；原地切至卒5进1（v10）保持 ply=18 且保留 3 兄弟
        val snap18 = tree.snapshot(v05, ply = 18)
        assertEquals(3, snap18.siblingsAtPly.size)
        assertEquals(2, snap18.nextBranches.size)
        val snap18Switched = tree.snapshot(v10, ply = 18)
        assertEquals(18, snap18Switched.ply)
        assertEquals(3, snap18Switched.siblingsAtPly.size)
        assertTrue(snap18Switched.siblingsAtPly.first { it.chinese == "卒5进1" }.isCurrent)

        // 5. 末步（v12 共 19 步）：无前方分叉，prevForkPly 指向第 18 步供一键退回看他变
        val snapEnd = tree.snapshot(v12, ply = v12.line.moves.size)
        assertNull(snapEnd.nextForkTargetPly)
        assertEquals(18, snapEnd.prevForkPly)

        // 6. 层次分支树：按真实公共前缀分级，杜绝顺序 parent_id 导致的斜梯坍塌
        val nodes = tree.treeNodes()
        assertEquals(12, nodes.size)
        val byId = nodes.associateBy { it.variation.id }
        assertEquals(0, byId["HDQ-C08-01"]!!.depth)
        assertEquals(1, byId["HDQ-C08-02"]!!.depth)
        assertEquals(1, byId["HDQ-C08-03"]!!.depth)
        assertEquals(2, byId["HDQ-C08-05"]!!.depth)
        assertEquals(2, byId["HDQ-C08-10"]!!.depth)
        assertEquals(2, byId["HDQ-C08-12"]!!.depth)
        assertTrue("最大缩进深度不应坍塌为斜梯", nodes.maxOf { it.depth } <= 4)
        assertEquals("第9回合黑 卒5进1", byId["HDQ-C08-10"]!!.branchMoveLabel)
    }

    @Test
    fun mistakeBranchUsesThreatArrowKind() {
        val pos = Position.startpos()
        val m1 = Move.parse("h2e2")
        val m2 = Move.parse("b2e2")
        val vGood = CourseVariation(
            id = "V1", lessonId = "T1",
            line = BookLine(1, null, "正着", Position.START_FEN, listOf(m1), listOf(Notation.toChinese(pos, m1)), LineKinds.COURSE, "t", 0, null, listOf(null), null, "✅ 正着｜好"),
            parentId = null, title = "正着", startSec = null, endSec = null, quote = null, explanation = "✅ 正着｜好", sort = 0,
        )
        val vBad = CourseVariation(
            id = "V2", lessonId = "T1",
            line = BookLine(2, null, "错着", Position.START_FEN, listOf(m2), listOf(Notation.toChinese(pos, m2)), LineKinds.COURSE, "t", 0, null, listOf(null), null, "❌ 反例｜错"),
            parentId = null, title = "错着", startSec = null, endSec = null, quote = null, explanation = "❌ 反例｜错", sort = 1,
        )
        val tree = CourseBranchTree(listOf(vGood, vBad))
        val arrows = tree.courseArrows(tree.snapshot(vGood, ply = 0))
        assertEquals(2, arrows.size)
        assertEquals(ArrowKind.PRIMARY, arrows.first { it.move == m1 }.kind)
        assertEquals(ArrowKind.THREAT, arrows.first { it.move == m2 }.kind)
    }
}
